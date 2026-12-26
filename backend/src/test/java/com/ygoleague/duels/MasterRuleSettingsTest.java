package com.ygoleague.duels;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ygoleague.duel.api.DuelSpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** YGO-189: a duel's Master Rule, and settings stored or sent before it. */
class MasterRuleSettingsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void aMatchStoredBeforeTheMasterRuleReadsAsTheCurrentOne() {
        Matches.Settings old = JSON.readValue("""
                {"banList": 12, "startingLp": 8000, "startingHand": 5, "drawPerTurn": 1, "bestOf": 3, "turnSeconds": null,
                 "firstTurn": "RPS"}""", Matches.Settings.class);
        assertThat(old.masterRule()).isEqualTo(5);
        assertThat(old.bestOf()).isEqualTo(3);
        assertThat(Matches.describe(old)).doesNotContain("Master Rule");
    }

    @Test
    void aChosenMasterRuleIsKeptAndDescribed() {
        Matches.Settings s = JSON.readValue("""
                {"bestOf": 1, "masterRule": 3}""", Matches.Settings.class);
        assertThat(s.masterRule()).isEqualTo(3);
        assertThat(Matches.describe(s)).contains("Master Rule 3");
    }

    @Test
    void aPracticeDuelWithoutOneIsTheCurrentOne() {
        Practice.Settings s = JSON.readValue("""
                {"deck": "abc", "startingLp": 8000}""", Practice.Settings.class);
        assertThat(s.masterRule()).isEqualTo(5);
        assertThat(s.hardBot()).as("YGO-263: an older page's request plays today's bot").isFalse();
    }

    @Test
    void theHardBotIsOptedInTo() {
        Practice.Settings s = JSON.readValue("""
                {"deck": "abc", "hardBot": true}""", Practice.Settings.class);
        assertThat(s.hardBot()).isTrue();
        GauntletBotDuels.Start old = JSON.readValue("""
                {"botId": "b1"}""", GauntletBotDuels.Start.class);
        assertThat(old.hardBot()).as("missing: today's bot (normalized in Practice.Settings)").isNull();
    }

    @Test
    void masterRulesMapToTheEnginesPresets() {
        assertThat(DuelSpec.Ruleset.masterRule(1)).isEqualTo(DuelSpec.Ruleset.MR1);
        assertThat(DuelSpec.Ruleset.masterRule(3)).isEqualTo(DuelSpec.Ruleset.MR3);
        assertThat(DuelSpec.Ruleset.masterRule(DuelSpec.Ruleset.CURRENT_MASTER_RULE)).isEqualTo(DuelSpec.Ruleset.MR5);
        assertThatThrownBy(() -> DuelSpec.Ruleset.masterRule(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DuelSpec.Ruleset.masterRule(6)).isInstanceOf(IllegalArgumentException.class);
    }
}
