package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.gauntlet.GauntletService.StoredOption;
import com.ygoleague.gauntlet.StatsTally.Played;
import com.ygoleague.gauntlet.StatsTally.Rates;
import com.ygoleague.gauntlet.StatsTally.Shown;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Gauntlet stats (YGO-77): cards, bundles and players across every Gauntlet, archived ones included, or those made from
 * one preset. Everyone signed in sees them (Theo, 2026-12-03). The arithmetic is {@link StatsTally}'s.
 *
 * <ul>
 *   <li><b>Cards:</b> how often each was offered on its own (not inside a bundle or package) and taken, the decks holding
 *       it, and the games those decks won and lost in confirmed results.
 *   <li><b>Bundles</b> (starter and mid-draft): the same, by their stable id ({@link GauntletBundles.Family#id()}); older
 *       offers, which stored only a name, are matched by the bundle's current name.
 *   <li><b>Players:</b> Gauntlets, finished decks, games won and lost, their ladder rating ({@link GauntletLadder}, across every
 *       Gauntlet whatever the filter), and the average score of their finished decks
 *       (as it stood when finished; decks finished before that was stored count with their score now).
 *   <li><b>By tier:</b> pick rate by the tier a card had when it was offered (offers from before YGO-77 use its tier now).
 *   <li><b>Against its tier</b> (YGO-219): each card's pick rate beside the one its tier would have had in the same
 *       offers, flagged when far off ({@link PickRateModel}).
 * </ul>
 *
 * <p>A player's draft counts once its drafting has ended <b>and</b> that player has a confirmed result in it (YGO-96,
 * Theo 2026-12-04, sharpening YGO-80's "drafts aren't real until they've concluded"): a test draft nobody plays never
 * counts. Until then it adds nothing to card, bundle or by-tier stats, the totals, or the player's Gauntlets, decks and
 * average deck score; a Gauntlet counts in the preset counts and totals once one of its drafts does. Judged per player:
 * in a Gauntlet where one player never plays, only theirs is left out. A Gauntlet with a result is kept when deleted
 * ({@link GauntletService#keptOnDelete}), so nothing counted here can be deleted outright. Confirmed results count
 * wherever they were played, as on the ladder.
 */
@Service
public class GauntletStats {

    /** A preset filter option: its id ({@code all}, a built-in's, or {@code custom}), name and how many Gauntlets it has. */
    public record PresetCount(String id, String name, int gauntlets) {}

    /** {@code games}: games in confirmed results (YGO-78: results are sittings of games). */
    public record Totals(int gauntlets, int decks, int games, int offers) {}

    /** Pick rate by the tier cards had when offered; {@code tier} null is unrated. */
    public record TierRow(Integer tier, int offered, int picked, Double pickRate) {}

    /** {@code pickVsTier}: its pick rate against its tier's (YGO-219, {@link PickRateModel}); null below the sample. */
    public record CardRow(long cardId, String name, Long passcode, String kind, Integer tier, Rates rates, PickRateModel.Verdict pickVsTier) {}

    /** {@code id} is the bundle's stable id (null for one no longer in the files, known by {@code name}); {@code tier} its tier now. */
    public record BundleRow(Integer id, String name, boolean starter, Integer tier, Rates rates) {}

    /**
     * @param winRate       share of games won, shown from {@value StatsTally#MIN_GAMES} games
     * @param averageScore  the average score of their finished decks
     * @param rating        their ladder rating (YGO-78), rounded; null before their first game
     */
    public record PlayerRow(String name, Long avatarPasscode, boolean you, int gauntlets, int decks, int gamesWon, int gamesLost,
                            Double winRate, Double recentWinRate, Double averageScore, Integer rating, boolean provisional, String userId) {}

    /** {@code recent}: the offers the recent pick rate covers; {@code recentGames}: the games the recent win rate covers. */
    public record StatsView(String preset, List<PresetCount> presets, Totals totals, List<TierRow> tiers, List<CardRow> cards,
                            List<BundleRow> bundles, List<PlayerRow> players, int minOffers, int minGames, int recent, int recentGames) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final GauntletService gauntlets;
    private final CardRatings ratings;
    private final GauntletBundles bundles;
    private final BundleRatings bundleRatings;

    private final GauntletLadder ladder;
    private final com.ygoleague.common.PublicIds ids;

    public GauntletStats(JdbcClient jdbc, ObjectMapper json, GauntletService gauntlets, CardRatings ratings, GauntletBundles bundles,
                         BundleRatings bundleRatings, GauntletLadder ladder, com.ygoleague.common.PublicIds ids) {
        this.ladder = ladder;
        this.ids = ids;
        this.jdbc = jdbc;
        this.json = json;
        this.gauntlets = gauntlets;
        this.ratings = ratings;
        this.bundles = bundles;
        this.bundleRatings = bundleRatings;
    }

    /** {@code ended}: its drafting has concluded (YGO-80); a player's draft in it counts once they've played (YGO-96). */
    private record G(long id, String preset, boolean ended) {}

    private record P(long id, long gauntletId, long userId, String name, Long avatar, boolean finished, BigDecimal finalScore, int picks) {}

    private record Offer(long playerId, Instant at, List<Long> cardIds, List<Integer> tiers, Long chosen, String chosenBundle, String bundleName,
                         Integer bundleId, boolean bundlePart, String packageName) {}

    private record Match(long a, long b, int gamesA, int gamesB, Instant at) {}

    @Transactional(readOnly = true)
    public StatsView stats(String presetFilter, CurrentUser user) {
        String filter = presetFilter == null || presetFilter.isBlank() ? "all" : presetFilter;
        if (!filter.equals("all") && !filter.equals(GauntletPresets.CUSTOM)
                && GauntletPresets.BUILT_IN.stream().noneMatch(p -> p.id().equals(filter))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No such preset");
        }

        // Every Gauntlet with its preset (worked out from its settings when it was made before presets were stored).
        List<G> all = jdbc.sql("select id, settings::text, preset, status from gauntlet").query((rs, n) -> {
            GauntletSettings s = json.readValue(rs.getString(2), GauntletSettings.class);
            String preset = rs.getString(3) != null ? rs.getString(3) : GauntletPresets.classify(s);
            return new G(rs.getLong(1), preset, "ENDED".equals(rs.getString(4)));
        }).list();
        // Players with a confirmed result (YGO-96): their drafts are the ones that count, in Gauntlets whose drafting ended.
        // Games against the bot (YGO-212) never count, so neither the bot's draft nor a draft only played against it does.
        Set<Long> playedPlayers = new HashSet<>(jdbc.sql("""
                        select m.player_a_id from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id and r.status = 'CONFIRMED'
                        where not m.against_bot
                        union
                        select m.player_b_id from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id and r.status = 'CONFIRMED'
                        where not m.against_bot""")
                .query(Long.class).list());
        Set<Long> playedGauntlets = playedPlayers.isEmpty() ? Set.of() : new HashSet<>(jdbc.sql(
                        "select distinct gauntlet_id from gauntlet_player where id in (:p)").param("p", playedPlayers).query(Long.class).list());
        List<G> concluded = all.stream().filter(g -> g.ended() && playedGauntlets.contains(g.id())).toList();
        List<PresetCount> presets = new ArrayList<>();
        presets.add(new PresetCount("all", "All Gauntlets", concluded.size()));
        for (GauntletPresets.Preset p : GauntletPresets.BUILT_IN) {
            presets.add(new PresetCount(p.id(), p.name(), (int) concluded.stream().filter(g -> g.preset().equals(p.id())).count()));
        }
        presets.add(new PresetCount(GauntletPresets.CUSTOM, "Custom", (int) concluded.stream().filter(g -> g.preset().equals(GauntletPresets.CUSTOM)).count()));

        // Results count from every Gauntlet in scope; drafts only from concluded ones, and only players who've played.
        List<G> scope = all.stream().filter(g -> filter.equals("all") || g.preset().equals(filter)).toList();
        Set<Long> scopeIds = scope.stream().map(G::id).collect(Collectors.toSet());
        Set<Long> visible = scope.stream().filter(g -> g.ended() && playedGauntlets.contains(g.id())).map(G::id).collect(Collectors.toSet());

        List<P> players = scopeIds.isEmpty() ? List.of() : jdbc.sql("""
                        select p.id, p.gauntlet_id, p.user_id, u.display_name, u.avatar_passcode, p.finished_at is not null, p.final_score,
                               (select count(*) from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null)
                        from gauntlet_player p join app_user u on u.id = p.user_id where p.gauntlet_id in (:g)""")
                .param("g", scopeIds)
                .query((rs, n) -> new P(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), (Long) rs.getObject(5), rs.getBoolean(6),
                        rs.getBigDecimal(7), rs.getInt(8)))
                .list();
        Map<Long, P> playerById = players.stream().collect(Collectors.toMap(P::id, Function.identity()));
        Set<Long> visiblePlayers = players.stream().filter(p -> visible.contains(p.gauntletId()) && playedPlayers.contains(p.id()))
                .map(P::id).collect(Collectors.toSet());

        List<Offer> offers = visiblePlayers.isEmpty() ? List.of() : jdbc.sql("""
                        select player_id, offered_at, card_ids, card_tiers, chosen_card_id, chosen_bundle, bundle_name, bundle_id, bundle_part,
                               package_name
                        from gauntlet_offer where player_id in (:p)""")
                .param("p", visiblePlayers)
                .query((rs, n) -> new Offer(rs.getLong(1), rs.getTimestamp(2).toInstant(), longs(rs.getArray(3)), ints(rs.getArray(4)),
                        (Long) rs.getObject(5), rs.getString(6), rs.getString(7), (Integer) rs.getObject(8), rs.getBoolean(9), rs.getString(10)))
                .list();

        // Walkovers (YGO-149: the opponent left, or forfeited) count on the ladder but say nothing about the cards.
        List<Match> matches = scopeIds.isEmpty() ? List.of() : jdbc.sql("""
                        select m.player_a_id, m.player_b_id, r.games_a, r.games_b, m.created_at
                        from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id and r.status = 'CONFIRMED'
                        where m.gauntlet_id in (:g) and not m.walkover and not m.against_bot""")
                .param("g", scopeIds)
                .query((rs, n) -> new Match(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4), rs.getTimestamp(5).toInstant()))
                .list();

        // ---- What each visible deck holds, and how each played ----
        Map<Long, Set<Long>> deckCards = new HashMap<>();
        Map<Long, Set<String>> deckBundles = new HashMap<>();   // bundle keys
        Map<String, Integer> idByName = bundles.definitions().stream().filter(d -> d.id() != null)
                .collect(Collectors.toMap(GauntletBundles.Definition::name, GauntletBundles.Definition::id, (a, b) -> a));
        Map<String, String> nameOfKey = new HashMap<>();
        for (Offer o : offers) {
            if (o.chosen() == null) continue;
            deckCards.computeIfAbsent(o.playerId(), k -> new HashSet<>()).add(o.chosen());
            // A bundle taken mid-draft, from the offer it was in (its other picks only repeat the name); starters below.
            if (o.chosenBundle() != null && !o.bundlePart()) {
                Integer id = o.bundleId() != null ? o.bundleId() : idByName.get(o.chosenBundle());
                deckBundles.computeIfAbsent(o.playerId(), k -> new HashSet<>()).add(key(id, o.chosenBundle(), nameOfKey));
            }
        }
        Map<Long, List<Played>> playedBy = new HashMap<>();   // by player
        for (Match m : matches) {
            playedBy.computeIfAbsent(m.a(), k -> new ArrayList<>()).add(new Played(m.at(), m.gamesA(), m.gamesB()));
            playedBy.computeIfAbsent(m.b(), k -> new ArrayList<>()).add(new Played(m.at(), m.gamesB(), m.gamesA()));
        }

        // ---- Cards ----
        Map<Long, List<Shown>> cardShown = new HashMap<>();
        Map<Integer, int[]> byTier = new LinkedHashMap<>();   // tier (0 = unrated) -> offered, picked
        Map<Long, Long> passcodes = passcodes(offers.stream().flatMap(o -> o.cardIds().stream()).collect(Collectors.toSet()));
        int offerCount = 0;
        List<PickRateModel.Offer> modelOffers = new ArrayList<>();
        for (Offer o : offers) {
            // Only real choices: an offer that's been answered, not the rows a bundle or package filled.
            if (o.chosen() == null || o.bundlePart() || o.packageName() != null) continue;
            offerCount++;
            Set<Long> seen = new HashSet<>();
            List<Object> choices = new ArrayList<>();
            List<String> groups = new ArrayList<>();
            int takenAt = -1;
            for (int i = 0; i < o.cardIds().size(); i++) {
                long id = o.cardIds().get(i);
                if (!seen.add(id)) continue;
                boolean taken = o.chosenBundle() == null && o.chosen() == id;
                cardShown.computeIfAbsent(id, k -> new ArrayList<>()).add(new Shown(o.at(), taken));
                Integer tier = o.tiers() != null && i < o.tiers().size() ? o.tiers().get(i)
                        : passcodes.containsKey(id) ? ratings.tier(passcodes.get(id)) : null;
                int[] t = byTier.computeIfAbsent(tier == null ? 0 : tier, k -> new int[2]);
                t[0]++;
                if (taken) t[1]++;
                if (taken) takenAt = choices.size();
                choices.add(id);
                groups.add(PickRateModel.tierKey(tier));
            }
            if (o.bundleName() != null) {
                if (o.chosenBundle() != null) takenAt = choices.size();
                choices.add(PickRateModel.BUNDLE);
                groups.add(PickRateModel.BUNDLE);
            }
            if (takenAt >= 0) modelOffers.add(new PickRateModel.Offer(choices, groups, takenAt));
        }
        PickRateModel model = new PickRateModel(modelOffers, StatsTally.MIN_OFFERS);
        Map<Long, Integer> cardDecks = new HashMap<>();
        Map<Long, List<Played>> cardPlayed = new HashMap<>();
        deckCards.forEach((player, cards) -> cards.forEach(c -> {
            cardDecks.merge(c, 1, Integer::sum);
            cardPlayed.computeIfAbsent(c, k -> new ArrayList<>()).addAll(playedBy.getOrDefault(player, List.of()));
        }));
        Set<Long> cardIds = new HashSet<>(cardShown.keySet());
        cardIds.addAll(cardDecks.keySet());
        List<CardRow> cards = catalog(cardIds).stream().map(c -> new CardRow(c.id(), c.name(), c.passcode(), c.kind(),
                c.passcode() == null ? null : ratings.tier(c.passcode()),
                StatsTally.rates(cardShown.getOrDefault(c.id(), List.of()), cardDecks.getOrDefault(c.id(), 0),
                        cardPlayed.getOrDefault(c.id(), List.of())), model.of(c.id()))).toList();
        List<TierRow> tiers = new ArrayList<>();
        for (int t : new int[] {1, 2, 3, 4, 5, 6, 0}) {
            int[] v = byTier.get(t);
            if (v != null) tiers.add(new TierRow(t == 0 ? null : t, v[0], v[1], StatsTally.ratio(v[1], v[0])));
        }

        // ---- Bundles ----
        Map<String, List<Shown>> bundleShown = new HashMap<>();
        Set<String> starterKeys = new HashSet<>();
        for (Offer o : offers) {
            if (o.chosen() == null || o.bundlePart() || o.packageName() != null || o.bundleName() == null) continue;
            Integer id = o.bundleId() != null ? o.bundleId() : idByName.get(o.bundleName());
            bundleShown.computeIfAbsent(key(id, o.bundleName(), nameOfKey), k -> new ArrayList<>())
                    .add(new Shown(o.at(), o.chosenBundle() != null));
        }
        if (!visiblePlayers.isEmpty()) {
            record PackageOffer(long playerId, String options, String chosen, Instant at) {}
            List<PackageOffer> packageOffers = jdbc.sql("""
                            select player_id, options::text, chosen, coalesce(chosen_at, offered_at) from gauntlet_package_offer
                            where chosen is not null and player_id in (:p)""")
                    .param("p", visiblePlayers)
                    .query((rs, n) -> new PackageOffer(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getTimestamp(4).toInstant())).list();
            for (PackageOffer po : packageOffers) {
                for (StoredOption option : json.readValue(po.options(), StoredOption[].class)) {
                    Integer id = option.id() != null ? option.id() : idByName.get(option.name());
                    String k = key(id, option.name(), nameOfKey);
                    starterKeys.add(k);
                    boolean taken = option.name().equals(po.chosen());
                    bundleShown.computeIfAbsent(k, x -> new ArrayList<>()).add(new Shown(po.at(), taken));
                    if (taken) deckBundles.computeIfAbsent(po.playerId(), x -> new HashSet<>()).add(k);
                }
            }
        }
        Map<String, Integer> bundleDecks = new HashMap<>();
        Map<String, List<Played>> bundlePlayed = new HashMap<>();
        deckBundles.forEach((player, keys) -> keys.forEach(k -> {
            bundleDecks.merge(k, 1, Integer::sum);
            bundlePlayed.computeIfAbsent(k, x -> new ArrayList<>()).addAll(playedBy.getOrDefault(player, List.of()));
        }));
        Map<Integer, GauntletBundles.Resolved> resolvedById = bundles.all().stream().filter(b -> b.id() != null)
                .collect(Collectors.toMap(GauntletBundles.Resolved::id, Function.identity(), (a, b) -> a));
        Set<String> bundleKeys = new HashSet<>(bundleShown.keySet());
        bundleKeys.addAll(bundleDecks.keySet());
        List<BundleRow> bundleRows = bundleKeys.stream().map(k -> {
            Integer id = k.startsWith("#") ? Integer.valueOf(k.substring(1)) : null;
            GauntletBundles.Resolved b = id == null ? null : resolvedById.get(id);
            String name = b != null ? b.name() : nameOfKey.get(k);
            boolean starter = b != null ? b.starter() : starterKeys.contains(k);
            Integer tier = b == null ? null : bundleRatings.tier(b.set(), b.name(), b.passcodes());
            return new BundleRow(id, name, starter, tier, StatsTally.rates(bundleShown.getOrDefault(k, List.of()),
                    bundleDecks.getOrDefault(k, 0), bundlePlayed.getOrDefault(k, List.of())));
        }).sorted(java.util.Comparator.comparing(BundleRow::name)).toList();

        // ---- Players ----
        Map<Long, List<P>> byUser = players.stream().collect(Collectors.groupingBy(P::userId, LinkedHashMap::new, Collectors.toList()));
        List<PlayerRow> playerRows = new ArrayList<>();
        Map<Long, Elo.Rating> elo = ladder.replay().ratings();
        byUser.forEach((userId, rows) -> {
            P first = rows.getFirst();
            List<Played> played = rows.stream().flatMap(p -> playedBy.getOrDefault(p.id(), List.of()).stream()).toList();
            Rates r = StatsTally.rates(List.of(), 0, played);
            List<P> drafted = rows.stream().filter(p -> visiblePlayers.contains(p.id())).toList();
            List<Double> scores = drafted.stream().filter(P::finished)
                    .map(p -> p.finalScore() != null ? Double.valueOf(p.finalScore().doubleValue()) : gauntlets.deckScore(p.gauntletId(), p.id()))
                    .filter(java.util.Objects::nonNull).toList();
            Double average = scores.isEmpty() ? null : Math.round(scores.stream().mapToDouble(Double::doubleValue).average().orElseThrow() * 100) / 100.0;
            playerRows.add(new PlayerRow(first.name(), first.avatar(), userId == user.userId(),
                    (int) drafted.stream().filter(p -> p.picks() > 0).count(), (int) drafted.stream().filter(P::finished).count(),
                    r.gamesWon(), r.gamesLost(), r.winRate(), r.recentWinRate(), average,
                    elo.containsKey(userId) ? (int) Math.round(elo.get(userId).rating()) : null,
                    elo.containsKey(userId) && elo.get(userId).provisional(), ids.encode(com.ygoleague.common.PublicIdType.USER, userId)));
        });
        playerRows.removeIf(p -> p.gauntlets() == 0 && p.gamesWon() + p.gamesLost() == 0);
        playerRows.sort(java.util.Comparator.comparing(PlayerRow::name, String.CASE_INSENSITIVE_ORDER));

        Totals totals = new Totals(visible.size(), (int) players.stream().filter(p -> visiblePlayers.contains(p.id()) && p.finished()).count(),
                matches.stream().mapToInt(m -> m.gamesA() + m.gamesB()).sum(), offerCount);
        return new StatsView(filter, presets, totals, tiers, cards, bundleRows, playerRows, StatsTally.MIN_OFFERS, StatsTally.MIN_GAMES,
                StatsTally.RECENT, StatsTally.RECENT_GAMES);
    }

    /** A bundle's key: its id when known ("#12"), else its name ("n:Black Luster Soldier"). Remembers a name for each. */
    private static String key(Integer id, String name, Map<String, String> nameOfKey) {
        String k = id != null ? "#" + id : "n:" + name;
        nameOfKey.putIfAbsent(k, name);
        return k;
    }

    private record Catalog(long id, String name, Long passcode, String kind) {}

    private List<Catalog> catalog(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("select id, name, passcodes[1], card_type from card where id in (:ids) order by name")
                .param("ids", ids)
                .query((rs, n) -> {
                    String type = rs.getString(4);
                    String kind = type.startsWith("Spell") ? "SPELL" : type.startsWith("Trap") ? "TRAP" : "MONSTER";
                    return new Catalog(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), kind);
                }).list();
    }

    private Map<Long, Long> passcodes(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, Long> out = new HashMap<>();
        jdbc.sql("select id, passcodes[1] from card where id in (:ids)").param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getLong(2))).list().forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    private static List<Long> longs(Array array) throws SQLException {
        List<Long> out = new ArrayList<>();
        if (array == null) return out;
        for (Object o : (Object[]) array.getArray()) out.add(((Number) o).longValue());
        return out;
    }

    private static List<Integer> ints(Array array) throws SQLException {
        if (array == null) return null;
        List<Integer> out = new ArrayList<>();
        for (Object o : (Object[]) array.getArray()) out.add(o == null ? null : ((Number) o).intValue());
        return out;
    }
}
