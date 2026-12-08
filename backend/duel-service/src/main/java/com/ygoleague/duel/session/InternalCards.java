package com.ygoleague.duel.session;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Which cards the engine can play (YGO-132), for the league app's duel lobby: editor decks can hold any card, not only a
 * tested pool's. Behind {@link InternalAuth} like the rest of {@code /internal/**}.
 * <ul>
 *   <li>{@code POST /internal/cards/support} with {@code {"passcodes": [...]}} (catalog passcodes, any artwork): each
 *   card's {@code playable} (the engine has its data and script) and {@code tested} (it's in a tested pool), and the
 *   tested pools' names</li>
 * </ul>
 */
@RestController
@RequestMapping("/internal/cards")
public class InternalCards {

    static final int MAX_CARDS = 500;

    public record Request(List<Integer> passcodes) {}

    public record Card(int passcode, boolean playable, boolean tested) {}

    public record Support(List<Card> cards, List<String> testedPools) {}

    private final EngineHolder engine;
    private final TestedPools pools;

    public InternalCards(EngineHolder engine, TestedPools pools) {
        this.engine = engine;
        this.pools = pools;
    }

    @PostMapping("/support")
    public Support support(@RequestBody Request request) {
        List<Integer> passcodes = request.passcodes() == null ? List.of() : request.passcodes();
        if (passcodes.size() > MAX_CARDS) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "too many cards");
        var e = engine.get();
        return new Support(passcodes.stream().distinct()
                .map(p -> new Card(p, e.playable(p), pools.tested(p))).toList(), pools.names());
    }
}
