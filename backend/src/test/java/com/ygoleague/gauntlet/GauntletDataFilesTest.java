package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The hand-edited Gauntlet data files (YGO-44) stay well-formed: the ratings CSV that Theo
 * reviews, and the packages YAML. Card names in packages are checked against the real catalog
 * separately (they need the synced catalog); this checks shape.
 */
class GauntletDataFilesTest {

    @Test
    void theRatingsFileIsClean() throws IOException {
        String csv = read("gauntlet/ratings/tcg-2008-03.csv");
        CardRatings.Parsed parsed = CardRatings.parse(csv);
        assertEquals(List.of(), parsed.problems());
        assertEquals(2715, parsed.tiers().size(), "every card up to March 2008, Main Deck and fusions");
        Set<String> kinds = new HashSet<>();
        for (List<String> row : CardRatings.rows(csv).subList(1, CardRatings.rows(csv).size())) kinds.add(row.getFirst());
        assertEquals(Set.of("Monster", "Spell", "Trap", "Extra Deck"), kinds);
        assertEquals(5, parsed.tiers().get(26202165L), "Sangan: Limited in March 2008");
        assertEquals(6, parsed.tiers().get(53129443L), "Dark Hole: Forbidden in March 2008");
    }

    @Test
    void theUnlockRulesFileIsCleanAndExportsUnchanged() throws IOException {
        // The workshop rewrites the whole file on export: an export with no changes must be the committed file itself.
        String yaml = read("gauntlet/unlocks/tcg-2008-03.yaml");
        long entries = yaml.lines().filter(l -> l.startsWith("  - card:")).count();
        var file = UnlockRules.parse(yaml, "tcg-2008-03");
        assertEquals(entries, file.rules().size(), "no rule left out");
        assertEquals(yaml, UnlockRules.write(file.header(), file.rules(), file.dismissed()));
    }

    @Test
    void everyBundleInTheCommittedFileIsKept() throws IOException {
        // The parser logs and drops malformed bundles; the committed file must lose none of its entries.
        String yaml = read("gauntlet/bundles/tcg-2008-03.yaml");
        // One definition per bundle without variants, and one per variant (YGO-50).
        long families = yaml.lines().filter(l -> l.startsWith("  - name:")).count();
        long withVariants = yaml.lines().filter(l -> l.startsWith("    variants:")).count();
        long variants = yaml.lines().filter(l -> l.startsWith("      - name:")).count();
        long entries = families - withVariants + variants;
        try (InputStream in = new ClassPathResource("gauntlet/bundles/tcg-2008-03.yaml").getInputStream()) {
            List<GauntletBundles.Definition> bundles = GauntletBundles.parse(in, "tcg-2008-03");
            assertEquals(entries, bundles.size());
            assertTrue(bundles.size() >= 23, "at least every ritual pair");
            // Extra Deck cards are extras (YGO-65): at most MAX_CARDS Main Deck cards, the kinds from the ratings file.
            List<List<String>> ratingRows = CardRatings.rows(read("gauntlet/ratings/tcg-2008-03.csv"));
            int kind = ratingRows.getFirst().indexOf("kind"), name = ratingRows.getFirst().indexOf("name");
            java.util.Set<String> extraDeck = ratingRows.stream().skip(1).filter(r -> r.get(kind).equals("Extra Deck")).map(r -> r.get(name))
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> names = new HashSet<>();
            for (GauntletBundles.Definition b : bundles) {
                long main = b.cards().stream().filter(c -> !extraDeck.contains(c)).count();
                assertTrue(b.cards().size() >= GauntletBundles.MIN_CARDS && main <= GauntletBundles.MAX_CARDS, b.name());
                assertTrue(b.cards().containsAll(b.exclusive()), b.name());
                assertTrue(names.add(b.name()), b.name() + " is used twice (ratings and unlocks go by name)");
                // Players read the why on every offer and opening choice (YGO-71): the workshop warns about a missing one, this keeps
                // the committed file from shipping without.
                assertTrue(b.why() != null && !b.why().isBlank(), b.name() + " needs a why");
                assertFalse(b.name().endsWith(" / Main") || b.name().contains(" / Premium"), b.name() + ": a workshop name, not one for players");
            }
        }
    }

    @Test
    void writingTheRatingsFileBackReproducesIt() throws IOException {
        // The rating page's export rewrites this file; untouched rows must come out byte for byte, so its diffs stay small.
        String csv = read("gauntlet/ratings/tcg-2008-03.csv").replace("\r\n", "\n");
        StringBuilder out = new StringBuilder();
        CardRatings.rows(csv).forEach(row -> CardRatings.writeRow(out, row));
        assertEquals(csv, out.toString());
    }

    @Test
    void theReaderHandlesQuotesAndReportsBadRows() {
        var parsed = CardRatings.parse("""
                kind,tier,name,passcode,text
                Spell,2,"Spirit Message \"\"I\"\"",31893528,"A text, with commas"
                Trap,9,Bad Tier,1,x
                Trap,3,Twice,31893528,x
                Monster,x,Not A Number,2,x
                """);
        assertEquals(Map.of(31893528L, 2), parsed.tiers());
        assertEquals(3, parsed.problems().size());
        assertTrue(parsed.problems().getFirst().contains("Bad Tier"), parsed.problems().getFirst());
    }

    @Test
    void everyBundleHasItsOwnStableId() throws IOException {
        // YGO-77: stats follow a bundle by its id through renames, so every bundle has one and none repeat.
        List<GauntletBundles.Family> all = GauntletBundles.parseFamilies(read("gauntlet/bundles/tcg-2008-03.yaml"), "tcg-2008-03");
        Set<Integer> ids = new HashSet<>();
        for (GauntletBundles.Family f : all) {
            assertTrue(f.id() != null && f.id() > 0, f.name() + " needs an id");
            assertTrue(ids.add(f.id()), f.name() + ": id " + f.id() + " is used twice");
        }
    }

    @Test
    void everyStarterBundleHasAStrategyAndFiveMainDeckCards() throws IOException {
        // The opening packages (YGO-44), moved into the bundles file as starter bundles in YGO-51.
        List<GauntletBundles.Family> starters = GauntletBundles.parseFamilies(read("gauntlet/bundles/tcg-2008-03.yaml"), "tcg-2008-03")
                .stream().filter(GauntletBundles.Family::starter).toList();
        long inFile = read("gauntlet/bundles/tcg-2008-03.yaml").lines().filter(l -> l.strip().equals("starter: true")).count();
        assertEquals(inFile, starters.size(), "every starter in the file parses, none skipped as malformed");
        java.util.Set<String> extra = extraDeck();
        for (GauntletBundles.Family f : starters) {
            assertTrue(f.single(), f.name());
            assertTrue(f.strategy() != null && !f.strategy().isBlank(), f.name() + " needs a strategy");
            assertEquals(GauntletBundles.STARTER_CARDS, f.variants().getFirst().cards().stream().filter(c -> !extra.contains(c)).count(),
                    f.name() + " has 5 Main Deck cards (Extra Deck cards are extras, YGO-65)");
        }
        assertTrue(starters.stream().anyMatch(f -> f.name().equals("Exodia") && f.exclusive().size() == 5));
    }

    /** The ratings file's Extra Deck cards, by name. */
    private static java.util.Set<String> extraDeck() throws IOException {
        List<List<String>> rows = CardRatings.rows(read("gauntlet/ratings/tcg-2008-03.csv"));
        int kind = rows.getFirst().indexOf("kind"), name = rows.getFirst().indexOf("name");
        return rows.stream().skip(1).filter(r -> r.get(kind).equals("Extra Deck")).map(r -> r.get(name)).collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void everyCustomArchetypeCardIsInThePool() throws IOException {
        List<List<String>> rows = CardRatings.rows(read("gauntlet/ratings/tcg-2008-03.csv"));
        int name = rows.getFirst().indexOf("name");
        java.util.Set<String> pool = rows.stream().skip(1).map(r -> r.get(name)).collect(java.util.stream.Collectors.toSet());
        var archetypes = CustomArchetypes.parse(read("gauntlet/archetypes/tcg-2008-03.yaml"), "tcg-2008-03.yaml");
        assertTrue(archetypes.stream().anyMatch(a -> a.name().equals("Coin toss")));
        for (var a : archetypes) for (String c : a.cards()) assertTrue(pool.contains(c), a.name() + ": " + c + " isn't in the pool");
        var coin = archetypes.stream().filter(a -> a.name().equals("Coin toss")).findFirst().orElseThrow();
        assertFalse(coin.cards().contains("Dark Sage"), "Dark Sage only mentions Time Wizard's coin toss (Theo)");
    }

    private static String read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
