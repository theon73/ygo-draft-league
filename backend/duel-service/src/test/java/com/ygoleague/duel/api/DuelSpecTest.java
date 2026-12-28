package com.ygoleague.duel.api;

import com.ygoleague.duel.api.DuelSpec.Controller;
import com.ygoleague.duel.api.DuelSpec.Ruleset;
import com.ygoleague.duel.api.DuelSpec.Zone;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DuelSpec as JSON: what's left out gets its default, so specs saved now still read when fields are added. */
class DuelSpecTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void theSmallestSpecGetsEveryDefault() {
        DuelSpec spec = json.readValue("""
                {"seed": 42, "players": [{"deck": {"main": [15025844]}}, {}]}""", DuelSpec.class);
        assertThat(spec.seed()).isEqualTo(42L);
        assertThat(spec.firstPlayer()).isNull();
        assertThat(spec.rules()).isEqualTo(new DuelSpec.Rules(Ruleset.MR5, 8000, 5, 1));
        DuelSpec.Player p0 = spec.players().get(0), p1 = spec.players().get(1);
        assertThat(p0.controller()).isEqualTo(Controller.BOT);
        assertThat(p0.deck().main()).containsExactly(15025844);
        assertThat(p0.deck().extra()).isEmpty();
        assertThat(p0.effects()).isEmpty();
        assertThat(p0.startingBoard()).isEmpty();
        assertThat(p1.deck()).isEqualTo(DuelSpec.Deck.EMPTY);
        assertThat(p0.startingLp(spec.rules())).isEqualTo(8000);
    }

    /** YGO-243: a deck from before aces reads as having none; one with an ace keeps it. */
    @Test
    void aDeckWithoutAnAceHasNone() {
        DuelSpec old = json.readValue("""
                {"seed": 1, "players": [{"deck": {"main": [15025844], "extra": []}}, {}]}""", DuelSpec.class);
        assertThat(old.players().get(0).deck().ace()).isEmpty();
        assertThat(old.players().get(1).deck().ace()).isEmpty();
        assertThat(new DuelSpec.Deck(java.util.List.of(15025844), null).ace()).isEmpty();
        DuelSpec.Deck deck = new DuelSpec.Deck(java.util.List.of(15025844), null, java.util.List.of(15025844));
        assertThat(json.readValue(json.writeValueAsString(deck), DuelSpec.Deck.class)).isEqualTo(deck);
    }

    /** YGO-151: specs from before the reveal read as not revealed. */
    @Test
    void theRevealIsOffUnlessAsked() {
        assertThat(json.readValue("{\"seed\": 1, \"players\": [{}, {}]}", DuelSpec.class).reveal()).isFalse();
        assertThat(json.readValue("{\"seed\": 1, \"players\": [{}, {}], \"reveal\": true}", DuelSpec.class).reveal()).isTrue();
        assertThat(json.readTree(json.writeValueAsString(new DuelSpec(1L, null, java.util.List.of(
                new DuelSpec.Player(null, null, null, null, null, null, null, null),
                new DuelSpec.Player(null, null, null, null, null, null, null, null)), null))).get("reveal").booleanValue()).isFalse();
    }

    /** YGO-291: specs saved before the secure shuffle replay the old way; nothing else is taken. */
    @Test
    void aSpecFromBeforeTheSecureShuffleKeepsTheOldOne() {
        assertThat(json.readValue("{\"seed\": 1, \"players\": [{}, {}]}", DuelSpec.class).shuffle()).isEqualTo(DuelSpec.LEGACY_SHUFFLE);
        assertThat(json.readValue("{\"seed\": 1, \"players\": [{}, {}], \"shuffle\": 2}", DuelSpec.class).shuffle())
                .isEqualTo(DuelSpec.SECURE_SHUFFLE);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> json.readValue("{\"seed\": 1, \"players\": [{}, {}], \"shuffle\": 3}",
                DuelSpec.class)).hasStackTraceContaining("shuffle must be");
    }

    @Test
    void aPlayerSavedBeforePersonalitiesPlaysBalanced() {
        // YGO-186: specs saved before the field read without one; a blank one is none.
        DuelSpec old = json.readValue("""
                {"seed": 1, "players": [{"plan": "fiends"}, {"personality": " "}]}""", DuelSpec.class);
        assertThat(old.players().get(0).personality()).isNull();
        assertThat(old.players().get(1).personality()).isNull();
        DuelSpec bold = json.readValue("""
                {"seed": 1, "players": [{"personality": "aggressive"}, {}]}""", DuelSpec.class);
        assertThat(bold.players().getFirst().personality()).isEqualTo("aggressive");
    }

    @Test
    void theTurnClockIsOptionalAndBounded() {
        // Rules saved before the clock (YGO-148) read without one.
        DuelSpec old = json.readValue("""
                {"seed": 1, "rules": {"startingLp": 4000}, "players": [{}, {}]}""", DuelSpec.class);
        assertThat(old.rules().turnSeconds()).isNull();
        DuelSpec timed = json.readValue("""
                {"seed": 1, "rules": {"turnSeconds": 180}, "players": [{}, {}]}""", DuelSpec.class);
        assertThat(timed.rules().turnSeconds()).isEqualTo(180);
        assertThatThrownBy(() -> new DuelSpec.Rules(null, null, null, null, 10)).hasMessageContaining("turnSeconds");
    }

    @Test
    void aPlayerOverridesTheRulesForThemselvesOnly() {
        DuelSpec spec = json.readValue("""
                {"seed": 1, "rules": {"startingLp": 4000, "startingHand": 6},
                 "players": [{"startingLp": 16000, "drawPerTurn": 2}, {}]}""", DuelSpec.class);
        DuelSpec.Player boss = spec.players().get(0), other = spec.players().get(1);
        assertThat(boss.startingLp(spec.rules())).isEqualTo(16000);
        assertThat(boss.startingHand(spec.rules())).isEqualTo(6);
        assertThat(boss.drawPerTurn(spec.rules())).isEqualTo(2);
        assertThat(other.startingLp(spec.rules())).isEqualTo(4000);
        assertThat(other.drawPerTurn(spec.rules())).isEqualTo(1);
    }

    @Test
    void readsAStartingBoard() {
        DuelSpec spec = json.readValue("""
                {"seed": 1, "players": [{}, {"startingBoard": [
                  {"card": 89631139, "zone": "MONSTER", "sequence": 2},
                  {"card": 44095762, "zone": "SPELL_TRAP", "faceDown": true}]}]}""", DuelSpec.class);
        List<DuelSpec.BoardCard> board = spec.players().get(1).startingBoard();
        assertThat(board.get(0)).isEqualTo(new DuelSpec.BoardCard(89631139, Zone.MONSTER, 2, false, false));
        assertThat(board.get(1).faceDown()).isTrue();
        assertThat(board.get(1).defense()).isTrue();   // face-down is always defense
    }

    @Test
    void refusesWhatCantBeADuel() {
        assertThatThrownBy(() -> new DuelSpec(null, null, List.of(), null)).hasMessageContaining("seed");
        assertThatThrownBy(() -> json.readValue("""
                {"seed": 1, "players": [{}]}""", DuelSpec.class)).hasRootCauseMessage("a duel needs exactly 2 players, got 1");
        assertThatThrownBy(() -> json.readValue("""
                {"seed": 1, "players": [{}, {}], "firstPlayer": 2}""", DuelSpec.class))
                .hasRootCauseMessage("firstPlayer must be 0, 1 or absent (a coin toss), got 2");
        assertThatThrownBy(() -> new DuelSpec.Rules(null, 0, null, null)).hasMessageContaining("startingLp must be positive");
        assertThatThrownBy(() -> new DuelSpec.BoardCard(1, Zone.GRAVEYARD, 0, null, null))
                .hasMessageContaining("only Monster and Spell & Trap Zones take a sequence");
        assertThatThrownBy(() -> new DuelSpec.BoardCard(1, Zone.MONSTER, 5, null, null)).hasMessageContaining("0 to 4");
    }
}
