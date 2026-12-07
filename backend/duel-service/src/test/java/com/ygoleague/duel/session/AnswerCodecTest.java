package com.ygoleague.duel.session;

import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Message.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A human's answers are checked against the prompt before the core sees them. */
class AnswerCodecTest {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final CardRef A = new CardRef(1, 0, 0x02, 0, 0), B = new CardRef(2, 0, 0x02, 1, 0), C = new CardRef(3, 1, 0x04, 0, 1);

    static JsonNode json(String s) {
        return JSON.readTree(s);
    }

    static byte[] encode(Prompt p, String answer) throws Exception {
        return AnswerCodec.encode(p, json(answer), null);
    }

    @Test
    void mainPhaseCommandsMustBeOnOffer() throws Exception {
        SelectIdleCmd idle = new SelectIdleCmd(0, List.of(A), List.of(), List.of(), List.of(A, B), List.of(), List.of(),
                false, true, false);
        assertThat(encode(idle, "{\"action\": 3, \"index\": 1}")).isEqualTo(Answers.command(3, 1));
        assertThat(encode(idle, "{\"action\": 7}")).isEqualTo(Answers.command(7, 0));
        assertThatThrownBy(() -> encode(idle, "{\"action\": 0, \"index\": 1}")).hasMessageContaining("isn't one of the choices");
        assertThatThrownBy(() -> encode(idle, "{\"action\": 6}")).hasMessageContaining("isn't available");   // can't battle
        assertThatThrownBy(() -> encode(idle, "{\"action\": \"7\"}")).hasMessageContaining("whole number");
    }

    @Test
    void cardSelectionsRespectMinMaxAndCancel() throws Exception {
        SelectCard select = new SelectCard(0, false, 1, 2, List.of(A, B, C));
        assertThat(encode(select, "{\"cards\": [2, 0]}")).isEqualTo(Answers.cards(List.of(2, 0)));
        assertThatThrownBy(() -> encode(select, "{\"cards\": []}")).hasMessageContaining("pick 1 to 2 cards");
        assertThatThrownBy(() -> encode(select, "{\"cards\": [0, 1, 2]}")).hasMessageContaining("pick 1 to 2 cards");
        assertThatThrownBy(() -> encode(select, "{\"cards\": [1, 1]}")).hasMessageContaining("picked twice");
        assertThatThrownBy(() -> encode(select, "{\"cards\": [3]}")).hasMessageContaining("isn't one of the choices");
        assertThatThrownBy(() -> encode(select, "{\"cancel\": true}")).hasMessageContaining("can't be cancelled");
    }

    @Test
    void chainsCanBePassedUnlessForced() throws Exception {
        Activatable a = new Activatable(A, 0, 0);
        assertThat(encode(new SelectChain(0, 0, false, 0, 0, List.of(a)), "{\"pass\": true}")).isEqualTo(Answers.none());
        assertThatThrownBy(() -> encode(new SelectChain(0, 0, true, 0, 0, List.of(a)), "{\"pass\": true}"))
                .hasMessageContaining("can't be passed");
    }

    @Test
    void zonesMustBeFree() throws Exception {
        // Player 1 picks one zone; their Monster Zones 0 and 1 are taken.
        SelectPlace place = new SelectPlace(1, 1, 0b11, false);
        assertThat(encode(place, "{\"zones\": [{\"player\": 1, \"location\": 4, \"sequence\": 2}]}"))
                .containsExactly(1, 4, 2);
        assertThatThrownBy(() -> encode(place, "{\"zones\": [{\"player\": 1, \"location\": 4, \"sequence\": 0}]}"))
                .hasMessageContaining("can't be picked");
        assertThatThrownBy(() -> encode(place, "{\"zones\": []}")).hasMessageContaining("pick 1 zone");
    }

    @Test
    void positionsAndDeclarationsMustBeAllowed() throws Exception {
        SelectPosition pos = new SelectPosition(0, 1, 0x1 | 0x8);
        assertThat(encode(pos, "{\"position\": 8}")).isEqualTo(Answers.index(8));
        assertThatThrownBy(() -> encode(pos, "{\"position\": 4}")).hasMessageContaining("isn't allowed");
        assertThatThrownBy(() -> encode(pos, "{\"position\": 9}")).hasMessageContaining("isn't allowed");

        AnnounceAttribute attr = new AnnounceAttribute(0, 1, 0b1011);
        assertThat(encode(attr, "{\"bits\": 2}")).isEqualTo(Answers.attribute(2));
        assertThatThrownBy(() -> encode(attr, "{\"bits\": 4}")).hasMessageContaining("declare 1");
        assertThatThrownBy(() -> encode(attr, "{\"bits\": 3}")).hasMessageContaining("declare 1");
    }

    @Test
    void sortsAndCountersAreChecked() throws Exception {
        SortCards sort = new SortCards(0, false, List.of(A, B, C));
        assertThat(encode(sort, "{\"order\": [2, 0, 1]}")).containsExactly(2, 0, 1);
        assertThatThrownBy(() -> encode(sort, "{\"order\": [0, 0, 1]}")).hasMessageContaining("every card once");

        SelectCounter counters = new SelectCounter(0, 0x1, 3, List.of(new CounterCard(A, 2), new CounterCard(B, 2)));
        assertThat(encode(counters, "{\"take\": [2, 1]}")).isEqualTo(Answers.counters(new int[]{2, 1}));
        assertThatThrownBy(() -> encode(counters, "{\"take\": [3, 0]}")).hasMessageContaining("doesn't have 3");
        assertThatThrownBy(() -> encode(counters, "{\"take\": [1, 1]}")).hasMessageContaining("take 3 counters");
    }

    @Test
    void anAnswerIsAnObject() {
        assertThatThrownBy(() -> AnswerCodec.encode(new SelectYesNo(0, 0), json("true"), null)).hasMessageContaining("JSON object");
        assertThatThrownBy(() -> AnswerCodec.encode(new SelectYesNo(0, 0), null, null)).hasMessageContaining("JSON object");
    }
}
