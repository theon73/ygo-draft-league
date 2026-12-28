package com.ygoleague.duel.bot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the tag reader reads since YGO-276 (tools/card_tags.py; docs/bot-card-rules.md, "Tag reader for 2017 scripts"):
 * the Fusion and Ritual helpers, Xyz attaching, locks on players, functions written in place for every card, and more
 * of the costs.
 */
class TagReader2017Test {

    static final int POLYMERIZATION = 24094653, ABSORB_FUSION = 71422989, BLACK_LUSTER_RITUAL = 55761792,
            NUMBER_101 = 48739166, URGENT_TUNING = 94634433, ANTI_MAGIC_ARROWS = 97120394, CALMING_MAGIC = 51773900,
            METAMORPHOSIS = 46411259, ENEMY_CONTROLLER = 98045062, SCAPEGOAT = 73915051, DRAGON_ICE = 64262809,
            CARD_TRADER = 48712195, CALL_OF_THE_HAUNTED = 97077563, FIREWALL = 94804055, CRYSTAL_PAIR = 47121070,
            IMMORTAL_OF_THUNDER = 84926738;

    static CardTags.Effect first(int code) {
        return CardTags.shipped().effects(code).getFirst();
    }

    @Test
    void fusionAndRitualSpellsSummon() {
        assertThat(first(POLYMERIZATION).does("fusionsummon")).isTrue();
        assertThat(first(POLYMERIZATION).zone()).isEqualTo("extra");
        assertThat(first(ABSORB_FUSION).does("fusionsummon")).isTrue();   // Fusion.SummonEffOP in an ordinary effect
        assertThat(first(BLACK_LUSTER_RITUAL).does("ritualsummon")).isTrue();
        assertThat(first(BLACK_LUSTER_RITUAL).zone()).isEqualTo("hand");
        assertThat(first(URGENT_TUNING).does("synchrosummon")).isTrue();
    }

    @Test
    void number101AttachesTheOpponentsMonster() {
        CardTags.Effect e = first(NUMBER_101);
        assertThat(e.does("attach")).isTrue();
        assertThat(e.side()).isEqualTo("opp");
        assertThat(e.detaches()).isEqualTo(2);
    }

    @Test
    void locksSayWhoTheyReach() {
        assertThat(first(ANTI_MAGIC_ARROWS).does("no-activate")).isTrue();
        assertThat(first(ANTI_MAGIC_ARROWS).side()).isEqualTo("both");   // "neither player can activate"
        assertThat(first(CALMING_MAGIC).does("no-summon")).isTrue();
        // A restriction on the player's own summons is what the card costs, not what it does.
        assertThat(first(SCAPEGOAT).does("specialsummon")).isTrue();
        assertThat(first(SCAPEGOAT).cost()).containsExactly("lock-self");
    }

    @Test
    void costsPaidInTheTargetFunctionAreRead() {
        // Metamorphosis' cost function only sets a label; the Tribute is paid in its target function.
        assertThat(first(METAMORPHOSIS).tributes()).isEqualTo(1);
        // Enemy Controller pays a Tribute for one of its two modes only: left unread, so its other mode stays payable.
        assertThat(first(ENEMY_CONTROLLER).tributes()).isZero();
        assertThat(first(ENEMY_CONTROLLER).doubtful()).isTrue();
        assertThat(first(DRAGON_ICE).discards()).isEqualTo(1);   // Cost.Discard written over several lines
        assertThat(first(CARD_TRADER).cost()).containsExactly("return-to-deck");
    }

    @Test
    void functionsWrittenInPlaceAreReadForEveryCard() {
        // Call of the Haunted's "destroy it when the monster leaves", Firewall's negation from a face-up Trap.
        List<CardTags.Effect> haunted = CardTags.shipped().effects(CALL_OF_THE_HAUNTED);
        assertThat(haunted.getFirst().does("specialsummon")).isTrue();
        assertThat(haunted).anyMatch(e -> e.when().equals("continuous") && e.does("destroy"));
        assertThat(CardTags.shipped().effects(FIREWALL)).anyMatch(e -> e.when().equals("quick:attack") && e.does("negate-attack"));
        assertThat(first(CRYSTAL_PAIR).does("place")).isTrue();
    }

    @Test
    void theImmortalOfThunderKeepsNoTaggedEffect() {
        // Its flip's 3000 LP comes with a 5000 loss no tag holds (pools/tag-overrides.jsonl).
        assertThat(CardTags.shipped().effects(IMMORTAL_OF_THUNDER)).isEmpty();
    }
}
