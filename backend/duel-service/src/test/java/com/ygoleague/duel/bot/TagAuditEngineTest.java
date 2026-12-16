package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.TestEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tag audit (YGO-199) as a test: the real engine judges every 2008 card whose targeting effect the bot starts
 * itself, so a change to tools/card_tags.py or to the filter matcher can't quietly make a tag wrong again (Shield Crush
 * was read as "attack position" for a year because nobody had it in a deck). Needs the native core:
 * ./gradlew :duel-service:engineTest. The full report: ./gradlew :duel-service:tagAudit
 */
@Tag("engine")
class TagAuditEngineTest {

    /** The differences left on purpose, and why: anything new here is a tag to fix or a reason to add. */
    static final Map<String, String> KNOWN = Map.ofEntries(
            // a comparison with numbers only the duel knows
            Map.entry("A Rival Appears!", "same Level as a monster in your hand"),
            Map.entry("Armed Dragon LV5", "ATK up to the monster sent as the cost"),
            Map.entry("Cyber Laser Dragon", "ATK or DEF at least this card's ATK"),
            Map.entry("Double Attack", "lower Level than the discarded monster"),
            Map.entry("Elemental HERO Thunder Giant", "original ATK below this card's ATK"),
            // the cost is chosen first, from more cards than the target
            Map.entry("Elemental HERO Tempest", "the cost: any other card you control"),
            Map.entry("Gift of the Martyr", "the cost: any monster you control"),
            // what the filter matcher can't say
            Map.entry("Crystal Beast Cobalt Eagle", "archetypes (set:) aren't matched"),
            Map.entry("Tornado", "zone spelltrap includes the Field Zone"),
            Map.entry("De-Spell", "\"a Spell, or face-down\" reads as no filter"));

    /**
     * Cards whose tags were wrong before YGO-198/199: each must reach the target prompt and match, the second-target
     * cards in every prompt (their further targets are in the tag's `also`).
     */
    static final List<String> MUST_MATCH = List.of("Shield Crush", "Book of Moon", "Block Attack",
            "Burial from a Different Dimension", "Spiritualism", "Book of Taiyou", "Monster Reborn",
            "Mystic Box", "Book of Life", "Different Dimension Gate", "Two-Pronged Attack", "Offering to the Snake Deity");

    @Test
    void theEngineAndTheTagsAgreeOnTargets() throws Exception {
        CardTags tags = CardTags.shipped();
        List<TagAudit.Result> results = TagAudit.audit(TestEngine.get(), Path.of("pools/tcg-2008-03-01.tsv"), tags,
                c -> true, Runtime.getRuntime().availableProcessors());
        Set<Integer> corrected = TagAudit.corrected(Path.of("pools/tag-overrides.jsonl"));

        Set<String> differ = TagAudit.differences(results, corrected).stream().map(r -> r.card().name())
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(differ).as("cards whose engine targets and tag targets differ (see the tagAudit report)")
                .isSubsetOf(KNOWN.keySet());

        for (String name : MUST_MATCH) {
            TagAudit.Result r = results.stream().filter(x -> x.card().name().equals(name)).findFirst().orElseThrow();
            assertThat(r.skipped()).as(name + " reaches its target prompt").isNull();
            assertThat(r.mismatched()).as(name + " matches the engine").isFalse();
        }
        // the boards keep reaching most cards: a broken board would pass the checks above by probing nothing
        assertThat(results.stream().filter(r -> r.skipped() == null).count()).isGreaterThan(130);
    }

    /**
     * Every other pool once it's tagged (the 2017 pool after bots-2017-tags): its targeting cards against the engine on
     * boards from its own Normal Monsters. A difference fails until the tag is fixed or the reason joins KNOWN.
     */
    @Test
    void theOtherTaggedPoolsToo() throws Exception {
        CardTags tags = CardTags.shipped();
        Set<Integer> tagged = tags.all().stream().map(CardTags.Card::code).collect(Collectors.toSet());
        Set<Integer> corrected = TagAudit.corrected(Path.of("pools/tag-overrides.jsonl"));
        try (var files = java.nio.file.Files.list(Path.of("pools"))) {
            for (Path pool : files.filter(p -> p.toString().endsWith(".tsv")).sorted().toList()) {
                if (pool.getFileName().toString().equals("tcg-2008-03-01.tsv")) continue;   // the test above
                Set<Integer> codes = java.nio.file.Files.readAllLines(pool).stream().map(l -> l.split("\t")[0])
                        .filter(c -> c.matches("\\d+")).map(Integer::valueOf).collect(Collectors.toSet());
                if (codes.stream().filter(tagged::contains).count() < codes.size() * 9 / 10) continue;   // not tagged yet
                List<TagAudit.Result> results = TagAudit.audit(TestEngine.get(), pool, tags,
                        c -> codes.contains(c.code()), Runtime.getRuntime().availableProcessors());
                assertThat(TagAudit.differences(results, corrected).stream().map(r -> r.card().name()).toList())
                        .as(pool + ": cards whose engine targets and tag targets differ").isSubsetOf(KNOWN.keySet());
            }
        }
    }
}
