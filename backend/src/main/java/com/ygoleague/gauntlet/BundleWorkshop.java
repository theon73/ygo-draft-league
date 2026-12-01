package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.BanStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * The bundle workshop (YGO-51): site admins go through the cards flagged for a package on the card
 * rating page, make bundles with them and rate each bundle. It works with lone bundles (Theo: "what
 * bundles is this card in?"); the YAML's variants (YGO-50) still read, but the workshop saves every
 * bundle on its own. Bundles are stored by {@link GauntletBundles} until exported into the bundles
 * file; tiers by {@link BundleRatings}, as on the bundle rating page.
 *
 * <p>A set here is a bundles file and the ratings file of the same name ({@code tcg-2008-03}), which
 * lists every card in the pool: card search, kinds and tiers come from it. Copy limits come from the
 * official ban list of the set's month, when there is one.
 */
@Service
public class BundleWorkshop {

    /**
     * A card as the workshop shows it; {@code passcode} and the rest are null for a name the pool
     * doesn't have. {@code cardId} is its catalog id, for the card preview (null if the catalog lacks it).
     */
    public record Card(String name, Long passcode, String kind, Integer tier, String line, String text, Long cardId, boolean undraftable) {}

    /**
     * A bundle. {@code starter}: only offered as an opening choice, with its {@code strategy}.
     * {@code grouped} is true for a variant of a family written with variants in the committed file:
     * the workshop shows it but leaves it to the YAML.
     */
    public record BundleView(String name, String why, List<Card> cards, List<String> exclusive, BundleRatings.Rating rating,
                             boolean offered, List<String> problems, GauntletBundles.Source source, boolean inFile, boolean grouped,
                             boolean starter, String strategy) {}

    /**
     * A flagged card, with the bundles (starter ones too) that hold it; in none and not marked
     * undraftable, it's still to do.
     */
    public record FlaggedCard(long passcode, String name, String kind, int tier, String line, String text, List<String> bundles, Long cardId,
                              boolean undraftable) {
        public boolean todo() {
            return bundles.isEmpty() && !undraftable;
        }
    }

    /**
     * The set's bundles, flagged cards, the starter strategies in use (to pick from), the cards marked
     * "only in bundles" (by any bundle: the flag belongs to the card), and the Ritual Monsters and
     * Spells in the pool, which always are.
     */
    public record SetView(String set, String banList, List<BundleView> bundles, List<FlaggedCard> flagged, int unexported,
                          List<String> strategies, List<String> exclusiveCards, List<String> alwaysExclusive) {}

    public record SetSummary(String name, int bundles, int flagged, int uncovered, int unexported) {}

    /** A bundle as the editor sends it; {@code starter} (with a {@code strategy}) makes it an opening choice. */
    public record BundleDef(String name, String why, List<String> cards, List<String> exclusive, Boolean starter, String strategy) {
        public BundleDef(String name, String why, List<String> cards, List<String> exclusive) {
            this(name, why, cards, exclusive, false, null);
        }
    }

    /** Saving a bundle: {@code previous} is its name before (null for a new one), so a rename replaces it and keeps its tier. */
    public record SaveRequest(String previous, BundleDef bundle) {}

    private static final Pattern MONTHLY_SET = Pattern.compile("tcg-(\\d{4})-(\\d{2})");

    private final GauntletBundles bundles;
    private final BundleRatings bundleRatings;
    private final CardRatings cardRatings;
    private final JdbcClient jdbc;

    BundleWorkshop(GauntletBundles bundles, BundleRatings bundleRatings, CardRatings cardRatings, JdbcClient jdbc) {
        this.bundles = bundles;
        this.bundleRatings = bundleRatings;
        this.cardRatings = cardRatings;
        this.jdbc = jdbc;
    }

    public List<SetSummary> sets() {
        List<String> ratingSets = cardRatings.sets().stream().map(CardRatings.SetSummary::name).toList();
        return bundles.sets().stream().filter(ratingSets::contains).map(set -> {
            SetView v = view(set);
            return new SetSummary(set, v.bundles().size(), v.flagged().size(),
                    (int) v.flagged().stream().filter(FlaggedCard::todo).count(), v.unexported());
        }).toList();
    }

    public SetView view(String set) {
        Ctx ctx = ctx(set);
        List<BundleView> all = bundles.families(set).stream().flatMap(sf -> bundleViews(set, sf, ctx).stream()).toList();
        Map<String, List<String>> holding = new HashMap<>();
        for (BundleView b : all) {
            b.cards().stream().map(Card::name).distinct().forEach(n -> holding.computeIfAbsent(n, k -> new ArrayList<>()).add(b.name()));
        }
        List<FlaggedCard> flagged = ctx.pool().values().stream().filter(CardRatings.RatedCard::flagged)
                .map(c -> new FlaggedCard(c.passcode(), c.name(), c.kind(), c.tier(), c.line(), c.text(),
                        holding.getOrDefault(c.name(), List.of()), ctx.ids().get(c.passcode()), c.undraftable()))
                .toList();
        List<String> strategies = all.stream().map(BundleView::strategy).filter(Objects::nonNull).distinct().sorted().toList();
        List<String> exclusiveCards = all.stream().flatMap(b -> b.exclusive().stream()).distinct().sorted().toList();
        return new SetView(set, ctx.limits().banList(), all, flagged, bundles.unexported(set), strategies, exclusiveCards, rituals(ctx.pool().keySet()));
    }

    /** Cards in the set's pool whose name contains {@code q}: names starting with it first, then alphabetical; at most 20. */
    public List<Card> search(String set, String q) {
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        if (needle.length() < 2) return List.of();
        Map<Long, Long> ids = cardIds();
        return pool(set).values().stream()
                .filter(c -> c.name().toLowerCase(Locale.ROOT).contains(needle))
                .sorted(Comparator.comparing((CardRatings.RatedCard c) -> !c.name().toLowerCase(Locale.ROOT).startsWith(needle))
                        .thenComparing(c -> c.name().toLowerCase(Locale.ROOT)))
                .limit(20).map(c -> card(c, ids)).toList();
    }

    public BundleView save(String set, SaveRequest req, CurrentUser user) {
        if (req == null || req.bundle() == null) throw bad("Send the bundle");
        BundleDef def = req.bundle();
        String name = def.name() == null ? "" : def.name().strip();
        List<String> cards = def.cards() == null ? List.of() : def.cards();
        // "Only in bundles" is the card's: a card any bundle marks stays marked here too, plus any the editor ticked.
        Set<String> marked = new java.util.HashSet<>(globalExclusive(set));
        if (def.exclusive() != null) marked.addAll(def.exclusive());
        List<String> exclusive = cards.stream().filter(marked::contains).distinct().toList();
        boolean starter = Boolean.TRUE.equals(def.starter());
        GauntletBundles.Family family = new GauntletBundles.Family(name, def.why(), exclusive,
                List.of(new GauntletBundles.Variant(name, null, cards, List.of())), true, starter, starter ? def.strategy() : null);
        String previous = req.previous() == null || req.previous().isBlank() ? null : req.previous();
        Map<String, CardRatings.RatedCard> pool = pool(set);
        List<String> problems = new ArrayList<>(family.problems(n -> pool.containsKey(n) && EXTRA_DECK.equals(pool.get(n).kind())));
        cards.stream().distinct().filter(n -> !pool.containsKey(n)).forEach(n -> problems.add("'" + n + "' isn't in the " + set + " pool"));
        cards.stream().distinct().filter(n -> pool.containsKey(n) && pool.get(n).undraftable())
                .forEach(n -> problems.add(n + " is marked undraftable; clear that on the card rating page first"));
        if (!problems.isEmpty()) throw bad(String.join("; ", problems));
        if (previous != null) requireLone(set, previous);
        boolean taken = bundles.definitions().stream().anyMatch(d -> d.name().equals(name) && !name.equals(previous));
        if (taken) throw new ResponseStatusException(HttpStatus.CONFLICT, "There's already a bundle called " + name);
        bundles.save(set, previous, family, user.userId());
        if (previous != null) bundleRatings.rename(set, previous, name);
        return bundles.families(set).stream().filter(sf -> sf.family().name().equals(name)).findFirst()
                .map(sf -> bundleViews(set, sf, ctx(set)).getFirst()).orElseThrow();
    }

    /**
     * Marks a card "only in bundles", or not, everywhere: every bundle holding it (that the workshop
     * edits) is updated, so they agree. The card has to be in a bundle.
     */
    public void setExclusive(String set, String card, boolean exclusive, CurrentUser user) {
        List<GauntletBundles.Family> holding = bundles.families(set).stream().map(GauntletBundles.SetFamily::family)
                .filter(f -> f.single() && f.variants().getFirst().cards().contains(card)).toList();
        if (holding.isEmpty()) throw bad(card + " isn't in a bundle yet");
        for (GauntletBundles.Family f : holding) {
            List<String> ex = new ArrayList<>(f.exclusive());
            ex.remove(card);
            if (exclusive) ex.add(card);
            if (ex.equals(f.exclusive())) continue;
            bundles.save(set, f.name(), new GauntletBundles.Family(f.name(), f.why(), ex, f.variants(), true, f.starter(), f.strategy()), user.userId());
        }
    }

    /**
     * Marks (or clears) a card as undraftable on the card rating page. A card a bundle holds can't be
     * undraftable (Theo, 2026-11-30): take it out of its bundles first.
     */
    public CardRatings.RatedCard markUndraftable(String set, long passcode, boolean value, CurrentUser user) {
        if (value) {
            String name = cardRatings.cards(set).stream().filter(c -> c.passcode() == passcode).map(CardRatings.RatedCard::name).findFirst().orElse(null);
            boolean bundled = name != null && bundles.definitions().stream().anyMatch(d -> d.set().equals(set) && d.cards().contains(name));
            if (bundled) throw new ResponseStatusException(HttpStatus.CONFLICT, name + " is in a bundle, so it can't be undraftable; take it out of its bundles first");
        }
        return cardRatings.markUndraftable(set, passcode, value, user);
    }

    /** Cards any bundle in the set marks "only in bundles". */
    private Set<String> globalExclusive(String set) {
        return bundles.definitions().stream().filter(d -> d.set().equals(set)).flatMap(d -> d.exclusive().stream()).collect(Collectors.toSet());
    }

    /**
     * The cards among these names that are always only in bundles: Ritual Monsters and Ritual Spells,
     * and fusion (and other Extra Deck) monsters, which the draft only ever offers in a bundle.
     */
    private List<String> rituals(Set<String> names) {
        if (names.isEmpty()) return List.of();
        return jdbc.sql("select distinct name from card where name in (:n) and (frame_type in (" + GauntletBundles.ALWAYS_IN_BUNDLES_FRAMES
                        + ") or (frame_type = 'spell' and race = 'Ritual')) order by name")
                .param("n", names).query(String.class).list();
    }

    public void delete(String set, String bundle, CurrentUser user) {
        requireLone(set, bundle);
        bundles.delete(set, bundle, user.userId());
    }

    /** Back to the committed file's version of a bundle (a new one is deleted). */
    public void revert(String set, String bundle) {
        bundles.revert(set, bundle);
    }

    public void rate(String set, String bundle, Integer tier, CurrentUser user) {
        if (tier == null) bundleRatings.unstore(set, bundle);
        else bundleRatings.store(set, bundle, tier, user);
    }

    public String export(String set) {
        pool(set);
        return bundles.export(set);
    }

    // ---- Internals ----------------------------------------------------------------------------

    /** What a request looks up once: the pool, copy limits, catalog ids and which bundles the draft can offer. */
    private record Ctx(Map<String, CardRatings.RatedCard> pool, Limits limits, Map<Long, Long> ids, Set<String> offered) {}

    private Ctx ctx(String set) {
        return new Ctx(pool(set), limits(set), cardIds(), bundles.all().stream().map(GauntletBundles.Resolved::name).collect(Collectors.toSet()));
    }

    /** A family's bundles: one for a lone bundle, one per variant for a family the YAML groups. */
    private List<BundleView> bundleViews(String set, GauntletBundles.SetFamily sf, Ctx ctx) {
        GauntletBundles.Family f = sf.family();
        List<BundleView> out = new ArrayList<>();
        for (GauntletBundles.Definition d : f.definitions(set)) {
            List<Card> cards = d.cards().stream()
                    .map(n -> ctx.pool().containsKey(n) ? card(ctx.pool().get(n), ctx.ids()) : new Card(n, null, null, null, null, null, null, false)).toList();
            List<Long> passcodes = cards.stream().map(Card::passcode).filter(Objects::nonNull).toList();
            out.add(new BundleView(d.name(), d.why(), cards, List.copyOf(d.exclusive()), bundleRatings.rating(set, d.name(), passcodes),
                    ctx.offered().contains(d.name()), problems(cards, ctx.limits()), sf.source(), bundles.inFile(set, f.name()), !f.single(),
                    d.starter(), d.strategy()));
        }
        return out;
    }

    /** The rating kind of Extra Deck cards, which a bundle carries free (YGO-52). */
    private static final String EXTRA_DECK = "Extra Deck";

    /** Why the draft can't (or shouldn't) offer a bundle as is: unknown cards, copy limits. */
    private static List<String> problems(List<Card> cards, Limits limits) {
        List<String> out = new ArrayList<>();
        Map<String, Long> copies = cards.stream().collect(Collectors.groupingBy(Card::name, LinkedHashMap::new, Collectors.counting()));
        for (Map.Entry<String, Long> e : copies.entrySet()) {
            Card c = cards.stream().filter(x -> x.name().equals(e.getKey())).findFirst().orElseThrow();
            if (c.passcode() == null) out.add(e.getKey() + " isn't in this pool");
            int max = limits.max().getOrDefault(e.getKey(), 3);
            if (e.getValue() > max) {
                out.add(max == 0 ? e.getKey() + " is Forbidden on " + limits.banList()
                        : e.getValue() + " copies of " + e.getKey() + "; " + limits.banList() + " allows " + max);
            }
        }
        return out;
    }

    private record Limits(String banList, Map<String, Integer> max) {}

    /** The copy limits of the official list from the set's month ({@code tcg-2008-03}: March 2008), if there is one. */
    private Limits limits(String set) {
        Matcher m = MONTHLY_SET.matcher(set);
        if (!m.matches()) return new Limits("no ban list", Map.of());
        String keyPrefix = "tcg/" + m.group(1) + "-" + m.group(2) + "-";
        record BanList(long revision, String name) {}
        var list = jdbc.sql("""
                        select r.id, l.name from ban_list l join ban_list_revision r on r.ban_list_id = l.id
                        where l.official_key like :k order by l.official_key, r.revision desc limit 1""")
                .param("k", keyPrefix + "%").query((rs, n) -> new BanList(rs.getLong(1), rs.getString(2))).optional();
        if (list.isEmpty()) return new Limits("no ban list", Map.of());
        Map<String, Integer> max = new HashMap<>();
        jdbc.sql("select c.name, e.status from ban_list_entry e join card c on c.id = e.card_id where e.revision_id = :r")
                .param("r", list.get().revision())
                .query((rs, n) -> Map.entry(rs.getString(1), BanStatus.valueOf(rs.getString(2)).maxCopies()))
                .list().forEach(e -> max.put(e.getKey(), e.getValue()));
        return new Limits(list.get().name(), max);
    }

    /** The set's card pool (its ratings file) by name. */
    private Map<String, CardRatings.RatedCard> pool(String set) {
        return cardRatings.cards(set).stream()
                .collect(Collectors.toMap(CardRatings.RatedCard::name, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private static Card card(CardRatings.RatedCard c, Map<Long, Long> ids) {
        return new Card(c.name(), c.passcode(), c.kind(), c.tier(), c.line(), c.text(), ids.get(c.passcode()), c.undraftable());
    }

    private record Ids(String version, Map<Long, Long> byPasscode) {}

    private volatile Ids ids;

    /** Catalog card ids by (first) passcode, reloaded after a catalog change. */
    private Map<Long, Long> cardIds() {
        String version = jdbc.sql("select count(*) || ':' || coalesce(max(updated_at)::text, '') from card").query(String.class).single();
        Ids current = ids;
        if (current != null && current.version().equals(version)) return current.byPasscode();
        Map<Long, Long> map = new HashMap<>();
        jdbc.sql("select passcodes[1], id from card").query((rs, n) -> Map.entry(rs.getLong(1), rs.getLong(2))).list()
                .forEach(e -> map.putIfAbsent(e.getKey(), e.getValue()));
        ids = new Ids(version, map);
        return map;
    }

    /** A bundle the workshop can edit: saved on its own, not one of a family the YAML groups. */
    private void requireLone(String set, String bundle) {
        GauntletBundles.SetFamily sf = bundles.families(set).stream().filter(x -> x.family().name().equals(bundle)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No bundle " + bundle + " in " + set));
        if (!sf.family().single()) throw new ResponseStatusException(HttpStatus.CONFLICT, bundle + " is grouped in the YAML; edit it there");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
