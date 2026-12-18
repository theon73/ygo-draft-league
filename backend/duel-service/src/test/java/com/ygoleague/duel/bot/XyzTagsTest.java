package com.ygoleague.duel.bot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the tags say about Xyz Monsters (YGO-221): the materials an effect detaches, which of the card's texts an effect
 * is (so two effects of one timing are told apart), and the monsters that lose something with no material left.
 */
class XyzTagsTest {

    static final int CASTEL = 82633039, UTOPIA = 84013237;

    @Test
    void readsATagLineWrittenBeforeTheseFields() {
        CardTags tags = CardTags.parse("""
                {"code":1,"name":"Old","kind":"xyz","effects":[{"when":"ignition","actions":["destroy"],"side":"opp","cost":["lp:500"]}]}
                """);
        CardTags.Effect e = tags.effects(1).getFirst();
        assertThat(e.detaches()).isZero();
        assertThat(e.desc()).isNull();
        assertThat(tags.card(1).orElseThrow().needsMaterial()).isFalse();
    }

    @Test
    void readsDetachCostsTextsAndNeedsMaterial() {
        CardTags tags = CardTags.parse("""
                {"code":2,"name":"New","kind":"xyz","needsMaterial":true,"effects":[{"when":"ignition","actions":["todeck"],"cost":["detach:2","lp:500"],"desc":1}]}
                """);
        CardTags.Effect e = tags.effects(2).getFirst();
        assertThat(e.detaches()).isEqualTo(2);
        assertThat(e.lpCost()).isEqualTo(500);
        assertThat(e.desc()).isEqualTo(1);
        assertThat(tags.card(2).orElseThrow().needsMaterial()).isTrue();
    }

    @Test
    void shippedTagsKnowCastelsTwoEffectsAndUtopiasNegation() {
        List<CardTags.Effect> castel = CardTags.shipped().effects(CASTEL);
        assertThat(castel).extracting(CardTags.Effect::detaches).containsExactly(1, 2);
        assertThat(castel).extracting(CardTags.Effect::desc).containsExactly(0, 1);
        assertThat(castel.get(1).does("todeck")).isTrue();

        assertThat(CardTags.shipped().effects(UTOPIA)).anyMatch(e -> e.does("negate-attack") && e.detaches() == 1);
        assertThat(CardTags.shipped().card(UTOPIA).orElseThrow().needsMaterial()).isTrue();
        assertThat(CardTags.shipped().card(CASTEL).orElseThrow().needsMaterial()).isFalse();
    }

    @Test
    void noDetachCostIsLeftUnread() {
        // Every pool card's material costs are read: none is left as "?Cost.DetachFromSelf".
        assertThat(CardTags.shipped().all()).allSatisfy(c -> assertThat(c.effects())
                .noneMatch(e -> e.cost().stream().anyMatch(x -> x.contains("Detach"))));
    }
}
