package com.ygoleague.api.deck;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.BotLibrary;
import com.ygoleague.deck.DeckService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets site admins edit the shared [Bot Decks] library (YGO-153) with the deck editor as it is: for these requests the
 * signed-in user becomes the library's system user, so every ownership check in DeckService passes for its decks.
 *
 * <ul>
 *   <li>{@code /api/decks/{id}/...}: when deck {@code id} is in the library (so links to its decks just work).
 *   <li>Any other {@code /api/decks...} or {@code /api/deck-folders...} call with {@code X-Deck-Library: bots} (the
 *       Decks page while showing the library): listing, creating, importing, folders, moving, deleting.
 * </ul>
 * Only for this request: the session keeps the real user. Runs after Spring Security (a plain servlet filter bean).
 * For every deck request (anyone's), it also keeps decks in step with their folder's ban list (YGO-153).
 * <p>
 * YGO-227: everyone else may look at the library too: their GETs are answered the same way, marked {@link #readOnly},
 * and any other method is refused (403). Only the decks the lobby offers them: hidden ones stay hidden (404).
 */
@Component
public class BotLibraryFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Deck-Library";
    private static final String READ_ONLY = BotLibraryFilter.class.getName() + ".readOnly";

    /** Whether this request reads the [Bot Decks] library for someone who can't change it (YGO-227). */
    static boolean readOnly(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(READ_ONLY));
    }

    private final BotLibrary library;
    private final PublicIds ids;
    private final DeckService decks;

    public BotLibraryFilter(BotLibrary library, PublicIds ids, DeckService decks) {
        this.library = library;
        this.ids = ids;
        this.decks = decks;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/decks") && !path.startsWith("/api/deck-folders");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth != null && auth.getPrincipal() instanceof CurrentUser user)) {
            chain.doFilter(request, response);
            return;
        }
        if (!inLibrary(request)) {
            withFolderFormats(user.userId(), request, response, chain);
            return;
        }
        if (!user.admin()) {
            if (!"GET".equals(request.getMethod())) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Only site admins can change the [Bot Decks] library");
                return;
            }
            Optional<Long> deck = deckInPath(request);
            if (deck.isPresent() && !library.shownDecks().contains(deck.get())) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);   // one the lobby doesn't offer them either
                return;
            }
            request.setAttribute(READ_ONLY, true);
        }
        SecurityContext original = SecurityContextHolder.getContext();
        SecurityContext swapped = SecurityContextHolder.createEmptyContext();
        CurrentUser system = library.asUser();
        swapped.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(system, null, system.getAuthorities()));
        SecurityContextHolder.setContext(swapped);
        try {
            withFolderFormats(system.userId(), request, response, chain);
        } finally {
            SecurityContextHolder.setContext(original);
        }
    }

    /**
     * A deck takes its top-level folder's ban list as its format (YGO-153, DeckService.syncFolderFormats): settled
     * before a read, and again after a change (a deck moved, imported or created in a folder, a format picked on it).
     */
    private void withFolderFormats(long userId, HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        decks.syncFolderFormats(userId);
        chain.doFilter(request, response);
        if (!"GET".equals(request.getMethod())) decks.syncFolderFormats(userId);
    }

    private boolean inLibrary(HttpServletRequest request) {
        Optional<Boolean> owned = deckInPath(request).flatMap(library::owns);
        if (owned.isPresent()) return owned.get();
        return "bots".equals(request.getHeader(HEADER));
    }

    /**
     * The deck {@code /api/decks/{id}/...} names, if any. Decoded as Spring decodes it for the controller (YGO-291): the
     * raw URI's {@code %43S4…} didn't decode to a deck here, so the hidden-deck check passed it by, while the controller
     * read {@code CS4…} and served the deck.
     */
    private Optional<Long> deckInPath(HttpServletRequest request) {
        String[] parts = request.getRequestURI().split("/");
        // "", "api", "decks", "{id}", ...
        if (parts.length <= 3 || !"decks".equals(parts[2])) return Optional.empty();
        String id;
        try {
            id = org.springframework.web.util.UriUtils.decode(parts[3], java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return ids.decode(PublicIdType.DECK, id);
    }
}
