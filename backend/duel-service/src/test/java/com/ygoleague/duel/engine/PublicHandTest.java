package com.ygoleague.duel.engine;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.api.DuelSpec.BoardCard;
import com.ygoleague.duel.api.DuelSpec.Deck;
import com.ygoleague.duel.api.DuelSpec.Player;
import com.ygoleague.duel.api.DuelSpec.Zone;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A hand an effect keeps revealed (YGO-183): Mind on Air shows its controller the opponent's hand on the board, and the
 * opponent's board still shows only the size of the other hand. Needs the native core: ./gradlew :duel-service:engineTest
 */
@Tag("engine")
class PublicHandTest {

    static final int MIND_ON_AIR = 66690411, ELF = 15025844, DARK_MAGICIAN = 46986414;

    @Test
    void mindOnAirShowsTheOpponentsHand() {
        Player me = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(MIND_ON_AIR, Zone.MONSTER, null, null, null)));
        Player them = new Player(null, null, new Deck(Collections.nCopies(40, ELF), null), null, 0, null, null,
                List.of(new BoardCard(DARK_MAGICIAN, Zone.HAND, null, null, null),
                        new BoardCard(ELF, Zone.HAND, null, null, null)));
        try (EngineDuel duel = TestEngine.get().start(new DuelSpec(3L, null, List.of(me, them), 0))) {
            int mine = duel.seatOf(0);
            duel.advance();

            Board.Side theirs = duel.board(mine).opponent();
            assertThat(theirs.hand()).hasSize(theirs.handCount()).allMatch(Board.Card::known);
            assertThat(theirs.hand()).extracting(Board.Card::code).contains(DARK_MAGICIAN, ELF);

            Board.Side mineSeen = duel.board(1 - mine).opponent();   // nothing keeps my hand public
            assertThat(mineSeen.hand()).isEmpty();
            assertThat(mineSeen.handCount()).isEqualTo(duel.board(mine).me().hand().size());
        }
    }
}
