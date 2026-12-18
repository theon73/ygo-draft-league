package com.ygoleague.api.deck;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.BotLibrary;
import com.ygoleague.deck.DeckService.CardHit;
import com.ygoleague.deck.DeckService.DeckSummary;
import com.ygoleague.deck.DeckService.Folder;
import com.ygoleague.deck.DeckService.Library;
import com.ygoleague.deck.DeckService.Placement;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The [Bot Decks] library as a player who isn't a site admin sees it (YGO-227): only the decks the lobby offers them
 * (shown), the folders that hold one, the ban lists they're built for, and nothing deleted.
 */
@Component
class PlayersLibrary {

    private final BotLibrary library;
    private final PublicIds ids;

    PlayersLibrary(BotLibrary library, PublicIds ids) {
        this.library = library;
        this.ids = ids;
    }

    Library of(Library all) {
        Set<Long> shown = library.shownDecks();
        List<DeckSummary> decks = all.decks().stream().filter(d -> shown(d.id(), shown)).toList();
        Map<String, Folder> byId = all.folders().stream().collect(Collectors.toMap(Folder::id, Function.identity()));
        Set<String> used = new HashSet<>();
        for (DeckSummary d : decks) {
            for (Folder f = d.folderId() == null ? null : byId.get(d.folderId()); f != null && used.add(f.id());
                 f = f.parentId() == null ? null : byId.get(f.parentId())) {
                // the deck's folder and every folder above it
            }
        }
        Set<String> groups = decks.stream().flatMap(d -> d.formats() == null ? java.util.stream.Stream.<Placement>empty() : d.formats().stream())
                .map(Placement::group).collect(Collectors.toSet());
        return new Library(all.folders().stream().filter(f -> used.contains(f.id())).toList(), decks, List.of(),
                all.formats() == null ? null : all.formats().stream().filter(g -> groups.contains(g.key())).toList());
    }

    List<CardHit> of(List<CardHit> hits) {
        Set<Long> shown = library.shownDecks();
        return hits.stream().filter(h -> shown(h.deckId(), shown)).toList();
    }

    private boolean shown(String deckId, Set<Long> shown) {
        return ids.decode(PublicIdType.DECK, deckId).map(shown::contains).orElse(false);
    }
}
