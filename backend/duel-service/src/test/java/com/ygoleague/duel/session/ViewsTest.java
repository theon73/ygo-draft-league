package com.ygoleague.duel.session;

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

    private static com.ygoleague.duel.engine.Board board(java.util.List<com.ygoleague.duel.engine.Board.Card> theirHand) {
        var empty = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), java.util.List.of(), 0,
                java.util.List.of(), java.util.List.of(), 30, 0);
        var them = new com.ygoleague.duel.engine.Board.Side(java.util.List.of(), java.util.List.of(), theirHand, 1,
                java.util.List.of(), java.util.List.of(), 30, 0);
        return new com.ygoleague.duel.engine.Board(0, 0, 0x4, 1, new int[]{8000, 8000}, empty, them, java.util.List.of(), java.util.List.of());
    }

    @Test
    void optionsGetTheirTexts() {
        JsonNode node = JSON.readTree("{\"kind\": \"SelectOption\", \"player\": 0, \"options\": [%d, 7]}".formatted(12580477L << 20));
        Views.label(node, TEXTS);
        assertThat(node.at("/optionTexts/0").asString()).isEqualTo("Destroy all monsters your opponent controls");
        assertThat(node.at("/optionTexts/1").isNull()).isTrue();
    }
}
