package com.ygoleague.duel.session;

import com.ygoleague.duel.engine.Message;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** What players are told about cards and effects (YGO-112). */
class ViewsTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    static final Views.Texts TEXTS = new Views.Texts() {
        public int catalogCode(int code) {
            return code == 511000561 ? 111000561 : code;   // engine/passcodes.tsv's one renumbered card
        }

        public String name(int code) {
            return code == 12580477 ? "Raigeki" : code == 511000561 ? "Get Your Game On!" : null;
        }

        public String describe(long description) {
            return description == (12580477L << 20) ? "Destroy all monsters your opponent controls" : null;
        }
    };

    @Test
    void aPromptsCardsGetTheirTypeAndBoardCardsKeepTheirs() {
        // YGO-201: a Deck search lists monsters, Spells and Traps apart, so the prompt's cards say which they are
        Views.Texts typed = new Views.Texts() {
            public int catalogCode(int code) { return code; }
            public String name(int code) { return "card " + code; }
            public String describe(long description) { return null; }
            public Integer type(int code) { return code == 12580477 ? 0x2 : 0x21; }
        };
        JsonNode node = JSON.readTree("""
                {"kind": "SelectCard", "cards": [
                  {"code": 12580477, "controller": 0, "location": 1, "sequence": 3},
                  {"code": 0, "controller": 0, "location": 1, "sequence": 4}],
                 "board": {"code": 46986414, "type": 17, "location": 4}}""");
        Views.label(node, typed);
        assertThat(node.at("/cards/0/type").intValue()).isEqualTo(0x2);
        assertThat(node.at("/cards/1/type").isMissingNode()).as("a hidden card stays hidden").isTrue();
        assertThat(node.at("/board/type").intValue()).as("a board card's own type stays").isEqualTo(17);
    }

    /** YGO-243: the page reads a player's first ace summon from the summon's own {@code ace}. */
    @Test
    void aSummonSaysWhetherItIsThePlayersAce() {
        Message.CardRef card = new Message.CardRef(69140098, 0, 4, 2, 1);
        assertThat(Views.message(JSON, new Message.Summoning(Message.MSG_SUMMONING, card, true)).get("ace").booleanValue()).isTrue();
        JsonNode plain = Views.message(JSON, new Message.Summoning(Message.MSG_SUMMONING, card));
        assertThat(plain.get("ace").booleanValue()).isFalse();
        assertThat(plain.get("kind").asString()).isEqualTo("Summoning");
    }

    @Test
    void cardsGetNamesAndTheCatalogsNumbersEffectsTheirText() {
        JsonNode node = JSON.readTree("""
                {"kind": "SelectChain", "chains": [
                  {"card": {"code": 12580477, "controller": 0, "location": 2, "sequence": 0}, "description": %d},
                  {"card": {"code": 511000561, "controller": 0, "location": 8, "sequence": 1}, "description": 5},
                  {"card": {"code": 0, "controller": 1, "location": 8, "sequence": 2}, "description": 0}]}"""
                .formatted(12580477L << 20));
        Views.label(node, TEXTS);
        JsonNode chains = node.get("chains");
        assertThat(chains.at("/0/card/name").asString()).isEqualTo("Raigeki");
        assertThat(chains.at("/0/descriptionText").asString()).isEqualTo("Destroy all monsters your opponent controls");
        assertThat(chains.at("/1/card/code").intValue()).isEqualTo(111000561);
        assertThat(chains.at("/1/card/name").asString()).isEqualTo("Get Your Game On!");
        assertThat(chains.at("/1/descriptionText").isMissingNode()).isTrue();   // a system string: no text yet
        assertThat(chains.at("/2/card/name").isMissingNode()).isTrue();          // hidden stays nameless
    }

    /** YGO-151: a prompt names the opponent's hand card only when the board shows their hand (revealed), never a deck card. */
    @Test
    void theOpponentsHandIsVisibleOnlyOnARevealedBoard() {
        com.ygoleague.duel.engine.Board.Card inHand = new com.ygoleague.duel.engine.Board.Card(12580477, 1, 0x02, 0, 0x1, true, 2, 0, 0, 0, 0, 0);
        var hidden = board(java.util.List.of());
        var revealed = board(java.util.List.of(inHand));
        var handRef = new com.ygoleague.duel.engine.Message.CardRef(12580477, 1, 0x02, 0, 0x1);
        var deckRef = new com.ygoleague.duel.engine.Message.CardRef(12580477, 1, 0x01, 0, 0x1);
        assertThat(Views.visible(handRef, hidden)).isFalse();
        assertThat(Views.visible(handRef, revealed)).isTrue();
        assertThat(Views.visible(deckRef, revealed)).isFalse();
    }

    /** YGO-188: of the opponent's Extra Deck, a prompt names only the face-up cards the board shows; Xyz materials always. */
    @Test
    void theOpponentsFaceUpExtraDeckCardsAndXyzMaterialsAreVisible() {
        var pendulum = new com.ygoleague.duel.engine.Board.Card(14920218, 1, 0x40, 3, 0x5, true, 0x1000021, 4, 0, 0, 1800, 0);
        var empty = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), java.util.List.of(), 0,
                java.util.List.of(), java.util.List.of(), 30, 0);
        var them = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), java.util.List.of(), 0,
                java.util.List.of(), java.util.List.of(), 30, 15, java.util.List.of(pendulum));
        var board = new com.ygoleague.duel.engine.Board(0, 0, 0x4, 1, new int[]{8000, 8000}, empty, them, java.util.List.of(), java.util.List.of());
        assertThat(Views.visible(new com.ygoleague.duel.engine.Message.CardRef(14920218, 1, 0x40, 3, 0x5), board)).isTrue();
        assertThat(Views.visible(new com.ygoleague.duel.engine.Message.CardRef(84013237, 1, 0x40, 4, 0xa), board)).isFalse();
        assertThat(Views.visible(new com.ygoleague.duel.engine.Message.CardRef(84013237, 1, 0x84, 0, 0), board)).isTrue();
    }

    private static com.ygoleague.duel.engine.Board board(java.util.List<com.ygoleague.duel.engine.Board.Card> theirHand) {
        var empty = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), java.util.List.of(), 0,
                java.util.List.of(), java.util.List.of(), 30, 0);
        var them = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), theirHand, 1,
                java.util.List.of(), java.util.List.of(), 30, 0);
        return new com.ygoleague.duel.engine.Board(0, 0, 0x4, 1, new int[]{8000, 8000}, empty, them, java.util.List.of(), java.util.List.of());
    }

    /** YGO-224: Dragged Down into the Grave shows you their hand, then you pick from it: the pick names the cards shown. */
    @Test
    void aHandCardJustShownToYouIsNamedInThePick() {
        var ref = new com.ygoleague.duel.engine.Message.CardRef(12580477, 1, 0x02, 0, 0x1);
        var shown = new com.ygoleague.duel.engine.Message.Confirm(0, java.util.List.of(ref));
        var toThem = new com.ygoleague.duel.engine.Message.Confirm(1, java.util.List.of(ref));
        var drawn = new com.ygoleague.duel.engine.Message.Move(
                new com.ygoleague.duel.engine.Message.CardRef(0, 1, 0x01, 0, 0), new com.ygoleague.duel.engine.Message.CardRef(0, 1, 0x02, 1, 0), 0);
        var other = new com.ygoleague.duel.engine.Message.CardRef(55144522, 1, 0x02, 0, 0x1);
        assertThat(Views.visible(ref, recent(java.util.List.of(shown)))).isTrue();
        assertThat(Views.visible(other, recent(java.util.List.of(shown)))).as("another card at that place").isFalse();
        assertThat(Views.visible(ref, recent(java.util.List.of(toThem)))).as("shown to the other player").isFalse();
        assertThat(Views.visible(ref, recent(java.util.List.of(shown, drawn)))).as("their hand changed since").isFalse();
    }

    private static com.ygoleague.duel.engine.Board recent(java.util.List<com.ygoleague.duel.engine.Message> recent) {
        var b = board(java.util.List.of());
        return new com.ygoleague.duel.engine.Board(0, 0, 0x4, 1, new int[]{8000, 8000}, b.me(), b.opponent(), java.util.List.of(), recent);
    }

    @Test
    void optionsGetTheirTexts() {
        JsonNode node = JSON.readTree("{\"kind\": \"SelectOption\", \"player\": 0, \"options\": [%d, 7]}".formatted(12580477L << 20));
        Views.label(node, TEXTS);
        assertThat(node.at("/optionTexts/0").asString()).isEqualTo("Destroy all monsters your opponent controls");
        assertThat(node.at("/optionTexts/1").isNull()).isTrue();
    }
}
