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
 */
@Component
public class BotLibraryFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Deck-Library";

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
        if (!user.admin() || !inLibrary(request)) {
            withFolderFormats(user.userId(), request, response, chain);
            return;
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
        String[] parts = request.getRequestURI().split("/");
        // "", "api", "decks", "{id}", ...
        if (parts.length > 3 && "decks".equals(parts[2])) {
            Optional<Long> deck = ids.decode(PublicIdType.DECK, parts[3]);
            Optional<Boolean> owned = deck.flatMap(library::owns);
            if (owned.isPresent()) return owned.get();
        }
        return "bots".equals(request.getHeader(HEADER));
    }
}
