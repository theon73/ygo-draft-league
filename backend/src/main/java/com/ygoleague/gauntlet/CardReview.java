package com.ygoleague.gauntlet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * The card review page (YGO-55, site admins): every card in a rating set, one at a time, with all the
 * decisions about it on one screen (tier, how it's offered, its bundles, its unlock rule) and a Done
 * mark ({@link CardRatings#markDone}). Related cards come together ({@link ReviewOrder}).
 *
 * <p>The page edits through the existing rating and workshop endpoints; this adds the queue's order
 * and one export holding the three files a review changes.
 */
@Service
public class CardReview {

    /** A card's place in the queue, with its catalog id (null if the catalog lacks it) for the hover preview. */
    public record QueueCard(long passcode, Long cardId, String group, int groupSize) {}

    private final CardRatings ratings;
    private final GauntletBundles bundles;
    private final BundleWorkshop workshop;
    private final SynergyIndexCache synergy;
    private final JdbcClient jdbc;

    CardReview(CardRatings ratings, GauntletBundles bundles, BundleWorkshop workshop, SynergyIndexCache synergy, JdbcClient jdbc) {
        this.ratings = ratings;
        this.bundles = bundles;
        this.workshop = workshop;
        this.synergy = synergy;
        this.jdbc = jdbc;
    }

    /** Every card in the set, related cards together. */
    public List<QueueCard> order(String set) {
        List<CardRatings.RatedCard> cards = ratings.cards(set);
        record Catalog(long id, String archetype) {}
        Map<Long, Catalog> catalog = new HashMap<>();
        if (!cards.isEmpty()) {
            jdbc.sql("select passcodes[1], id, archetype from card where passcodes[1] in (:p)")
                    .param("p", cards.stream().map(CardRatings.RatedCard::passcode).toList())
                    .query((rs, n) -> Map.entry(rs.getLong(1), new Catalog(rs.getLong(2), rs.getString(3)))).list()
                    .forEach(e -> catalog.putIfAbsent(e.getKey(), e.getValue()));
        }
        SynergyIndex index = synergy.get();
        List<ReviewOrder.Card> input = cards.stream().map(c -> {
            Catalog k = catalog.get(c.passcode());
            return new ReviewOrder.Card(c.passcode(), c.name(), c.kind(), k == null ? null : k.archetype(),
                    k == null ? Set.of() : index.namedArchetypes(k.id()), k == null ? List.of() : index.namedCards(k.id()));
        }).toList();
        // Mid-draft bundles only: a starter mixes cards for a plan (five "Beatdown" monsters), which isn't a link.
        List<List<String>> held = bundles.definitions().stream().filter(d -> d.set().equals(set) && !d.starter())
                .map(GauntletBundles.Definition::cards).toList();
        return ReviewOrder.order(input, held).stream()
                .map(e -> new QueueCard(e.passcode(), catalog.containsKey(e.passcode()) ? catalog.get(e.passcode()).id() : null,
                        e.group(), e.groupSize()))
                .toList();
    }

    /**
     * The three files a review changes, in one zip at their paths under {@code backend/src/main/resources}:
     * the ratings CSV, the bundles YAML and the unlock rules YAML.
     */
    public byte[] export(String set) {
        ratings.cards(set);   // 404 for an unknown set
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            add(zip, "gauntlet/ratings/" + set + ".csv", ratings.export(set));
            add(zip, "gauntlet/bundles/" + set + ".yaml", workshop.export(set));
            add(zip, "gauntlet/unlocks/" + set + ".yaml", workshop.exportRules(set));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void add(ZipOutputStream zip, String path, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
