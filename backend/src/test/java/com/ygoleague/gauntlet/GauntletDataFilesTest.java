package com.ygoleague.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
            for (GauntletBundles.Definition b : bundles) {
                assertTrue(b.cards().size() >= 2 && b.cards().size() <= 5, b.name());
                assertTrue(b.cards().containsAll(b.exclusive()), b.name());
                assertTrue(!b.why().isBlank(), b.name() + " says why");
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
    @SuppressWarnings("unchecked")
    void everyPackageHasANameAStrategyAndFiveCards() throws IOException {
        Map<String, Object> doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(read("gauntlet/packages/tcg-2008-03.yaml"));
        List<Map<String, Object>> packages = (List<Map<String, Object>>) doc.get("packages");
        assertTrue(packages.size() >= 30, "about 30 drafted packages");
        Set<String> names = new HashSet<>();
        for (Map<String, Object> p : packages) {
            String name = (String) p.get("name");
            assertTrue(names.add(name), "duplicate package " + name);
            assertTrue(p.get("strategy") instanceof String s && !s.isBlank(), name + " needs a strategy");
            assertTrue(p.get("why") instanceof String s && !s.isBlank(), name + " needs a why");
            assertEquals(5, ((List<String>) p.get("cards")).size(), name + " has 5 cards");
        }
    }

    @Test
    void theAppReadsEveryPackageAndTheirExclusiveCardsAreInThem() throws IOException {
        try (InputStream in = new ClassPathResource("gauntlet/packages/tcg-2008-03.yaml").getInputStream()) {
            var parsed = GauntletPackages.parse(in, "tcg-2008-03.yaml");
            assertEquals(31, parsed.size(), "none skipped as malformed");
            assertTrue(parsed.stream().anyMatch(p -> p.name().equals("Exodia") && p.exclusive().size() == 5));
        }
    }

    private static String read(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
