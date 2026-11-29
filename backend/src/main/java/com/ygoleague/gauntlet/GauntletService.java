package com.ygoleague.gauntlet;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.league.InviteCodes;
import java.security.SecureRandom;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * Gauntlet (YGO-43): a standalone pick-one-of-three deck draft (see PLANNING.md §4 "Other game
 * modes"). Anyone signed in creates one for a format and invites people by link; each player drafts
 * at their own pace, and their picks are their deck.
 *
 * <p>Only players see a Gauntlet (others get 404, like leagues). It ends when every player has
 * finished, or earlier when the owner ends it; then joining closes and private picks are revealed.
 * The offer logic itself is {@link OfferGenerator}'s, free of Spring.
 */
@Service
public class GauntletService {

    public enum Status { OPEN, ENDED }

    public record Format(LocalDate tcgCutoff, Long banListId, String banList) {}

    public record GauntletSummary(String id, String name, String ownerName, Status status, Format format, int players,
                                  int deckSize, int yourPicks, boolean youFinished, Instant createdAt) {}

    public record PlayerView(String playerId, String name, Long avatarPasscode, int picks, boolean finished, boolean you) {}

    /**
     * @param picksVisible whether other players' picks can be seen now (public picks, or ended)
     * @param joinCode     the invite link's code (every player may share it); null once ended
     */
    public record GauntletView(String id, String name, String ownerName, boolean youOwn, Status status, Format format,
                               GauntletSettings settings, boolean picksVisible, String joinCode, List<PlayerView> players,
                               PlayerView you, Instant createdAt, Instant endedAt) {}

    /**
     * The offer on the table: pick {@code pickNumber} of {@code deckSize}, with each card's text by
     * card id (players read it to choose; the catalog card shape has none).
     */
    public record OfferView(int pickNumber, int deckSize, CardKind kind, List<CatalogCard> cards, Map<Long, String> texts,
                            Map<Long, List<SynergyIndex.Chip>> synergy, Map<Long, Integer> tiers, List<PackageOption> packages) {}

    /**
     * One package on offer at the start of a draft (YGO-44): its 5 cards (repeats for copies), their
     * tiers, and their average tier ({@code score}, null when none are rated).
     */
    public record PackageOption(String name, String strategy, String why, List<CatalogCard> cards, Map<Long, Integer> tiers,
                                Double score) {}

    /** One pick; {@code tier} is the card's value tier (1 to 6, {@link CardRatings}), null when unrated. */
    public record Pick(int pickNumber, CatalogCard card, Integer tier) {}

    /**
     * A deck so far. {@code score} is the average tier of its rated picks (null when none are
     * rated): a rough strength score, shown live (Theo, 2026-11-29). Every deck has the same size,
     * so averages compare fairly.
     */
    public record DeckView(String playerId, String name, boolean finished, int deckSize, List<Pick> picks, Double score,
                           String packageName) {}

    public record InvitePreview(String name, String ownerName, Status status, Format format, int players,
                                GauntletSettings settings, String gauntletId) {}

    /** What creating a Gauntlet takes; settings fields are optional (defaults). */
    public record CreateRequest(String name, LocalDate tcgCutoff, Long banListId, GauntletSettings settings) {}

    private static final int DEFAULT_MAX_COPIES = 3;
    private static final SecureRandom SEEDS = new SecureRandom();

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublicIds ids;
    private final SynergyIndexCache synergy;
    private final CardRatings ratings;
    private final GauntletPackages packages;

    public GauntletService(JdbcClient jdbc, ObjectMapper json, PublicIds ids, SynergyIndexCache synergy, CardRatings ratings,
                           GauntletPackages packages) {
        this.jdbc = jdbc;
        this.json = json;
        this.ids = ids;
        this.synergy = synergy;
        this.ratings = ratings;
        this.packages = packages;
    }

    // ---- Creating and joining -------------------------------------------------------------------

    @Transactional
    public String create(CreateRequest req, CurrentUser user) {
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 80) throw bad("A name of 1 to 80 characters is needed");
        if (req.tcgCutoff() == null) throw bad("Choose a format: a TCG cutoff date");
        GauntletSettings settings;
        try {
            settings = req.settings() == null ? GauntletSettings.defaults() : req.settings();
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage());
        }
        Long revision = req.banListId() == null ? null : officialRevision(req.banListId());
        if (mainDeckPool(req.tcgCutoff(), null).size() < settings.offerSize()) {
            throw bad("That format has too few cards for a Gauntlet");
        }
        long id = jdbc.sql("""
                        insert into gauntlet (owner_user_id, name, tcg_cutoff, ban_list_revision_id, settings, join_code)
                        values (:u, :n, :c, :r, cast(:s as jsonb), :j) returning id""")
                .param("u", user.userId()).param("n", name).param("c", req.tcgCutoff())
                .param("r", revision, java.sql.Types.BIGINT).param("s", json.writeValueAsString(settings))
                .param("j", InviteCodes.next()).query(Long.class).single();
        addPlayer(id, user.userId());
        return ids.encode(PublicIdType.GAUNTLET, id);
    }

    /** What an invite link leads to; works signed out (the code is the secret). */
    @Transactional(readOnly = true)
    public InvitePreview preview(String code, CurrentUser user) {
        Row g = byCode(code);
        Optional<Long> me = user == null ? Optional.empty() : playerId(g.id, user.userId());
        return new InvitePreview(g.name, g.ownerName, g.status, g.format, playerCount(g.id), g.settings,
                me.isPresent() ? ids.encode(PublicIdType.GAUNTLET, g.id) : null);
    }

    /** Joins through an invite link; joining twice is fine. Returns the Gauntlet's id. */
    @Transactional
    public String join(String code, CurrentUser user) {
        Row g = byCode(code);
        if (playerId(g.id, user.userId()).isEmpty()) {
            if (g.status == Status.ENDED) throw new ResponseStatusException(HttpStatus.GONE, "This Gauntlet has ended");
            addPlayer(g.id, user.userId());
        }
        return ids.encode(PublicIdType.GAUNTLET, g.id);
    }

    // ---- Reading --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<GauntletSummary> mine(CurrentUser user) {
        return jdbc.sql("""
                        select g.id, g.name, o.display_name as owner_name, g.status, g.tcg_cutoff, g.ban_list_revision_id,
                               g.settings::text as settings, g.created_at, me.finished_at,
                               (select count(*) from gauntlet_player p where p.gauntlet_id = g.id) as players,
                               (select count(*) from gauntlet_offer f where f.player_id = me.id and f.chosen_card_id is not null) as picks
                        from gauntlet g join gauntlet_player me on me.gauntlet_id = g.id and me.user_id = :u
                        join app_user o on o.id = g.owner_user_id
                        order by g.created_at desc""")
                .param("u", user.userId())
                .query((rs, n) -> new GauntletSummary(ids.encode(PublicIdType.GAUNTLET, rs.getLong("id")), rs.getString("name"),
                        rs.getString("owner_name"), Status.valueOf(rs.getString("status")),
                        format(rs.getObject("tcg_cutoff", LocalDate.class), (Long) rs.getObject("ban_list_revision_id")),
                        rs.getInt("players"), settings(rs.getString("settings")).deckSize(), rs.getInt("picks"),
                        rs.getTimestamp("finished_at") != null, rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    @Transactional(readOnly = true)
    public GauntletView view(String gauntletId, CurrentUser user) {
        Row g = require(gauntletId, user);
        return view(g, user);
    }

    private GauntletView view(Row g, CurrentUser user) {
        List<PlayerView> players = jdbc.sql("""
                        select p.id, u.id as user_id, u.display_name, u.avatar_passcode, p.finished_at,
                               (select count(*) from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null) as picks
                        from gauntlet_player p join app_user u on u.id = p.user_id
                        where p.gauntlet_id = :g order by p.joined_at, p.id""")
                .param("g", g.id)
                .query((rs, n) -> new PlayerView(ids.encode(PublicIdType.GAUNTLET_PLAYER, rs.getLong("id")),
                        rs.getString("display_name"), (Long) rs.getObject("avatar_passcode"), rs.getInt("picks"),
                        rs.getTimestamp("finished_at") != null, rs.getLong("user_id") == user.userId()))
                .list();
        PlayerView you = players.stream().filter(PlayerView::you).findFirst().orElse(null);
        return new GauntletView(ids.encode(PublicIdType.GAUNTLET, g.id), g.name, g.ownerName, g.ownerId == user.userId(),
                g.status, g.format, g.settings, picksVisible(g), g.status == Status.OPEN ? g.joinCode : null, players, you,
                g.createdAt, g.endedAt);
    }

    /** A player's deck so far: always your own; someone else's when picks are public or it has ended. */
    @Transactional(readOnly = true)
    public DeckView deck(String gauntletId, String playerId, CurrentUser user) {
        Row g = require(gauntletId, user);
        long pid = ids.decode(PublicIdType.GAUNTLET_PLAYER, playerId).orElseThrow(GauntletService::notFound);
        record Owner(long userId, String name, boolean finished) {}
        Owner p = jdbc.sql("""
                        select p.user_id, u.display_name, p.finished_at from gauntlet_player p join app_user u on u.id = p.user_id
                        where p.id = :p and p.gauntlet_id = :g""")
                .param("p", pid).param("g", g.id)
                .query((rs, n) -> new Owner(rs.getLong("user_id"), rs.getString("display_name"), rs.getTimestamp("finished_at") != null))
                .optional().orElseThrow(GauntletService::notFound);
        boolean own = p.userId() == user.userId();
        if (!own && !picksVisible(g)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Picks are private until the drafting ends");
        }
        List<long[]> picks = jdbc.sql("""
                        select pick_number, chosen_card_id from gauntlet_offer
                        where player_id = :p and chosen_card_id is not null order by pick_number""")
                .param("p", pid).query((rs, n) -> new long[] {rs.getInt(1), rs.getLong(2)}).list();
        Map<Long, CatalogCard> cards = cards(picks.stream().map(x -> x[1]).distinct().toList(), g.banRevision);
        List<Pick> deck = picks.stream().map(x -> {
            CatalogCard card = cards.get(x[1]);
            return new Pick((int) x[0], card, ratings.tier(card.passcode()));
        }).toList();
        String packageName = jdbc.sql("select package_name from gauntlet_offer where player_id = :p and package_name is not null limit 1")
                .param("p", pid).query(String.class).optional().orElse(null);
        return new DeckView(playerId, p.name(), p.finished(), g.settings.deckSize(), deck, average(deck.stream().map(Pick::tier).toList()),
                packageName);
    }

    /** The average of the rated tiers, to one decimal; null when none are rated. */
    private static Double average(List<Integer> tiers) {
        var rated = tiers.stream().filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).summaryStatistics();
        return rated.getCount() == 0 ? null : Math.round(rated.getAverage() * 10) / 10.0;
    }

    /**
     * The deck as a Dueling Nexus / YGOPro {@code .ydk} file: one passcode per line under {@code #main}.
     * Same visibility as {@link #deck}.
     */
    @Transactional(readOnly = true)
    public String ydk(String gauntletId, String playerId, CurrentUser user) {
        DeckView deck = deck(gauntletId, playerId, user);
        StringBuilder out = new StringBuilder("#created by YGO Draft League (Gauntlet)\n#main\n");
        deck.picks().forEach(p -> out.append(p.card().passcode()).append('\n'));
        return out.append("#extra\n!side\n").toString();
    }

    // ---- Drafting -------------------------------------------------------------------------------

    /**
     * Your current offer, making it if needed (the offer is stored once made, so reloading shows
     * the same cards). Empty when your deck is complete or the Gauntlet has ended.
     */
    @Transactional
    public Optional<OfferView> offer(String gauntletId, CurrentUser user) {
        Row g = require(gauntletId, user);
        Player me = player(g.id, user.userId());
        if (g.status == Status.ENDED || me.finishedAt != null) return Optional.empty();
        lockPlayer(me.id);
        return Optional.of(currentOffer(g, me));
    }

    /** Takes one card from the current offer; returns the next offer, or empty when done. */
    @Transactional
    public Optional<OfferView> pick(String gauntletId, int pickNumber, long cardId, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.status == Status.ENDED) throw conflict("This Gauntlet has ended");
        Player me = player(g.id, user.userId());
        if (me.finishedAt != null) throw conflict("Your deck is already complete");
        lockPlayer(me.id);
        OfferView current = currentOffer(g, me);
        if (current.packages() != null) throw conflict("Choose a package first");
        if (current.pickNumber() != pickNumber) throw conflict("That offer has already been picked from; reload");
        if (current.cards().stream().noneMatch(c -> c.cardId() == cardId)) throw bad("That card isn't in the offer");
        jdbc.sql("update gauntlet_offer set chosen_card_id = :c, picked_at = now() where player_id = :p and pick_number = :n")
                .param("c", cardId).param("p", me.id).param("n", pickNumber).update();
        if (pickNumber >= g.settings.deckSize()) {
            jdbc.sql("update gauntlet_player set finished_at = now() where id = :p").param("p", me.id).update();
            endIfEveryoneFinished(g.id);
            return Optional.empty();
        }
        return Optional.of(currentOffer(g, me));
    }

    /**
     * Takes one of the packages on offer at the start of the draft: its cards become your first
     * picks. Returns the next offer.
     */
    @Transactional
    public Optional<OfferView> choosePackage(String gauntletId, String name, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.status == Status.ENDED) throw conflict("This Gauntlet has ended");
        Player me = player(g.id, user.userId());
        lockPlayer(me.id);
        OfferView current = currentOffer(g, me);
        if (current.packages() == null) throw conflict("There's no package to choose; reload");
        PackageOption chosen = current.packages().stream().filter(o -> o.name().equals(name)).findFirst()
                .orElseThrow(() -> bad("That package isn't on offer"));
        Map<Long, CardKind> kinds = kinds(chosen.cards().stream().map(CatalogCard::cardId).toList());
        int n = 0;
        for (CatalogCard card : chosen.cards()) {
            n++;
            jdbc.sql("""
                            insert into gauntlet_offer (player_id, pick_number, kind, card_ids, chosen_card_id, picked_at, package_name)
                            values (:p, :n, :k, :c, :id, now(), :name)""")
                    .param("p", me.id).param("n", n).param("k", kinds.get(card.cardId()).name())
                    .param("c", new Long[] {card.cardId()}).param("id", card.cardId()).param("name", name).update();
        }
        jdbc.sql("update gauntlet_package_offer set chosen = :c, chosen_at = now() where player_id = :p")
                .param("c", name).param("p", me.id).update();
        return Optional.of(currentOffer(g, me));
    }

    /** The owner ends the drafting early: joining closes, unfinished decks stay as they are, picks are revealed. */
    @Transactional
    public GauntletView end(String gauntletId, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.ownerId != user.userId()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the Gauntlet's creator can end it");
        if (g.status == Status.OPEN) {
            jdbc.sql("update gauntlet set status = 'ENDED', ended_at = now() where id = :g").param("g", g.id).update();
        }
        return view(load(g.id).orElseThrow(), user);
    }

    private void endIfEveryoneFinished(long gauntletId) {
        jdbc.sql("""
                        update gauntlet set status = 'ENDED', ended_at = now()
                        where id = :g and status = 'OPEN'
                          and not exists (select 1 from gauntlet_player p where p.gauntlet_id = :g and p.finished_at is null)""")
                .param("g", gauntletId).update();
    }

    /** The open offer, or a new one for the next pick. Callers hold the player's row lock. */
    private OfferView currentOffer(Row g, Player me) {
        if (g.settings.packages()) {
            Optional<OfferView> opening = packageOffer(g, me);
            if (opening.isPresent()) return opening.get();
        }
        record Open(int pickNumber, CardKind kind, List<Long> cardIds) {}
        var open = jdbc.sql("""
                        select pick_number, kind, card_ids from gauntlet_offer
                        where player_id = :p and chosen_card_id is null order by pick_number limit 1""")
                .param("p", me.id)
                .query((rs, n) -> new Open(rs.getInt("pick_number"),
                        rs.getString("kind") == null ? null : CardKind.valueOf(rs.getString("kind")), longs(rs.getArray("card_ids"))))
                .optional();
        List<SynergyIndex.PastOffer> history = history(me.id);
        List<Long> drafted = history.stream().map(SynergyIndex.PastOffer::chosen).toList();
        if (open.isPresent()) return offerView(g, open.get().pickNumber(), open.get().kind(), open.get().cardIds(), drafted);
        Map<Long, Integer> picked = new HashMap<>();
        drafted.forEach(id -> picked.merge(id, 1, Integer::sum));
        int pickNumber = drafted.size() + 1;
        List<CardKind> packageKinds = jdbc.sql("select kind from gauntlet_offer where player_id = :p and package_name is not null order by pick_number")
                .param("p", me.id).query(String.class).list().stream().map(CardKind::valueOf).toList();
        CardKind kind = OfferGenerator.schedule(g.settings, me.seed, packageKinds).get(pickNumber - 1);
        OfferGenerator.Synergy links = OfferGenerator.Synergy.NONE;
        if (g.settings.synergy() && !drafted.isEmpty()) {
            SynergyIndex index = synergy.get();
            links = new OfferGenerator.Synergy(index.due(history, g.format.tcgCutoff()), index.boosted(drafted), g.settings.synergyWeight());
        }
        List<Long> pool = mainDeckPool(g.format.tcgCutoff(), kind);
        if (g.settings.packages()) {
            // Cards that are dead without their partners only ever come inside packages.
            Set<Long> exclusive = packages.exclusive();
            pool = pool.stream().filter(id -> !exclusive.contains(id)).toList();
        }
        List<Long> cards = OfferGenerator.offer(me.seed, pickNumber, g.settings.offerSize(), pool,
                copyLimits(g.banRevision), DEFAULT_MAX_COPIES, picked, links);
        if (cards.isEmpty()) throw conflict("The format has no cards left to offer");
        jdbc.sql("insert into gauntlet_offer (player_id, pick_number, kind, card_ids) values (:p, :n, :k, :c)")
                .param("p", me.id).param("n", pickNumber).param("k", kind == null ? null : kind.name(), java.sql.Types.VARCHAR)
                .param("c", cards.toArray(Long[]::new)).update();
        return offerView(g, pickNumber, kind, cards, drafted);
    }

    /**
     * The opening package choice while it's pending: made (and stored) on first view from the
     * packages that fit this Gauntlet. Empty once a package is chosen, when none fit, or when the
     * player already has picks.
     */
    private Optional<OfferView> packageOffer(Row g, Player me) {
        record Stored(String options, String chosen) {}
        Optional<Stored> stored = jdbc.sql("select options::text, chosen from gauntlet_package_offer where player_id = :p")
                .param("p", me.id).query((rs, n) -> new Stored(rs.getString(1), rs.getString(2))).optional();
        List<StoredOption> options;
        if (stored.isPresent()) {
            if (stored.get().chosen() != null) return Optional.empty();
            options = List.of(json.readValue(stored.get().options(), StoredOption[].class));
        } else {
            boolean started = jdbc.sql("select exists (select 1 from gauntlet_offer where player_id = :p)").param("p", me.id)
                    .query(Boolean.class).single();
            if (started) return Optional.empty();
            options = choosePackages(g, me.seed);
            jdbc.sql("insert into gauntlet_package_offer (player_id, options) values (:p, cast(:o as jsonb))")
                    .param("p", me.id).param("o", json.writeValueAsString(options)).update();
        }
        if (options.isEmpty()) return Optional.empty();
        Map<Long, CatalogCard> cards = cards(options.stream().flatMap(o -> o.cardIds().stream()).distinct().toList(), g.banRevision);
        List<PackageOption> views = options.stream().map(o -> {
            List<CatalogCard> list = o.cardIds().stream().map(cards::get).toList();
            Map<Long, Integer> tiers = new LinkedHashMap<>();
            list.forEach(c -> { Integer t = ratings.tier(c.passcode()); if (t != null) tiers.put(c.cardId(), t); });
            return new PackageOption(o.name(), o.strategy(), o.why(), list, tiers,
                    average(list.stream().map(c -> ratings.tier(c.passcode())).toList()));
        }).toList();
        return Optional.of(new OfferView(1, g.settings.deckSize(), null, List.of(), Map.of(), Map.of(), Map.of(), views));
    }

    /** A package as offered and stored (gauntlet_package_offer.options). */
    record StoredOption(String name, String strategy, String why, List<Long> cardIds) {}

    private static final int PACKAGES_OFFERED = 3;

    /**
     * Up to 3 packages that fit this Gauntlet: every card released by the cutoff, within the ban
     * list's copy limits, and kinds that fit the proportions. One at random, then the closest in
     * average tier among different strategies, so the choice is between plans of similar strength.
     */
    private List<StoredOption> choosePackages(Row g, long seed) {
        Map<Long, Integer> limits = copyLimits(g.banRevision);
        List<GauntletPackages.Resolved> fitting = packages.all().stream()
                .filter(p -> !p.latestRelease().isAfter(g.format.tcgCutoff()))
                .filter(p -> OfferGenerator.fits(g.settings, p.kinds()))
                .filter(p -> p.cardIds().stream().collect(java.util.stream.Collectors.groupingBy(id -> id, java.util.stream.Collectors.counting()))
                        .entrySet().stream().allMatch(e -> e.getValue() <= limits.getOrDefault(e.getKey(), DEFAULT_MAX_COPIES)))
                .toList();
        if (fitting.isEmpty()) return List.of();
        Map<Long, CatalogCard> cards = cards(fitting.stream().flatMap(p -> p.cardIds().stream()).distinct().toList(), null);
        Map<String, Double> score = new HashMap<>();
        for (var p : fitting) {
            Double avg = average(p.cardIds().stream().map(id -> ratings.tier(cards.get(id).passcode())).toList());
            score.put(p.name(), avg == null ? 2.0 : avg);
        }
        java.util.SplittableRandom rng = new java.util.SplittableRandom(OfferGenerator.mix(seed, 0));
        List<GauntletPackages.Resolved> left = new ArrayList<>(fitting);
        List<GauntletPackages.Resolved> picked = new ArrayList<>(List.of(left.remove(rng.nextInt(left.size()))));
        double anchor = score.get(picked.getFirst().name());
        while (picked.size() < PACKAGES_OFFERED && !left.isEmpty()) {
            Set<String> strategies = picked.stream().map(GauntletPackages.Resolved::strategy).collect(java.util.stream.Collectors.toSet());
            List<GauntletPackages.Resolved> candidates = left.stream().filter(p -> !strategies.contains(p.strategy())).toList();
            if (candidates.isEmpty()) candidates = left;
            // Among the 3 closest in average tier, pick one at random, so offers vary.
            List<GauntletPackages.Resolved> closest = candidates.stream()
                    .sorted(java.util.Comparator.comparingDouble(p -> Math.abs(score.get(p.name()) - anchor)))
                    .limit(3).toList();
            GauntletPackages.Resolved next = closest.get(rng.nextInt(closest.size()));
            picked.add(next);
            left.remove(next);
        }
        return picked.stream().map(p -> new StoredOption(p.name(), p.strategy(), p.why(), p.cardIds())).toList();
    }

    /** Each card's kind (monster, spell or trap) by id. */
    private Map<Long, CardKind> kinds(List<Long> cardIds) {
        Map<Long, CardKind> out = new HashMap<>();
        jdbc.sql("select id, frame_type from card where id in (:ids)").param("ids", cardIds)
                .query((rs, n) -> Map.entry(rs.getLong(1), CardKind.ofFrame(rs.getString(2)))).list()
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    /** The player's picks so far, in order (chosen offers only). */
    private List<SynergyIndex.PastOffer> history(long playerId) {
        return jdbc.sql("""
                        select pick_number, card_ids, chosen_card_id from gauntlet_offer
                        where player_id = :p and chosen_card_id is not null order by pick_number""")
                .param("p", playerId)
                .query((rs, n) -> new SynergyIndex.PastOffer(rs.getInt(1), longs(rs.getArray(2)), rs.getLong(3)))
                .list();
    }

    /** Offered cards with their text and, against the cards drafted before it, why each fits (always shown). */
    private OfferView offerView(Row g, int pickNumber, CardKind kind, List<Long> cardIds, List<Long> drafted) {
        Map<Long, CatalogCard> cards = cards(cardIds, g.banRevision);
        Map<Long, String> texts = new LinkedHashMap<>();
        jdbc.sql("select id, description from card where id in (:ids)").param("ids", cardIds)
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getString(2))).list().forEach(e -> texts.put(e.getKey(), e.getValue()));
        Map<Long, List<SynergyIndex.Chip>> chips = new LinkedHashMap<>();
        if (!drafted.isEmpty()) {
            SynergyIndex index = synergy.get();
            for (long id : cardIds) {
                List<SynergyIndex.Chip> c = index.chips(id, drafted);
                if (!c.isEmpty()) chips.put(id, c);
            }
        }
        Map<Long, Integer> tiers = new LinkedHashMap<>();
        for (long id : cardIds) {
            Integer t = ratings.tier(cards.get(id).passcode());
            if (t != null) tiers.put(id, t);
        }
        return new OfferView(pickNumber, g.settings.deckSize(), kind, cardIds.stream().map(cards::get).toList(), texts, chips, tiers, null);
    }

    // ---- The format -----------------------------------------------------------------------------

    /** Main Deck cards released by the cutoff, of one kind (or all when {@code kind} is null), in id order. */
    private List<Long> mainDeckPool(LocalDate cutoff, CardKind kind) {
        String frames = switch (kind == null ? "ALL" : kind.name()) {
            case "MONSTER" -> "('normal', 'effect', 'ritual', 'normal_pendulum', 'effect_pendulum', 'ritual_pendulum')";
            case "SPELL" -> "('spell')";
            case "TRAP" -> "('trap')";
            default -> "('normal', 'effect', 'ritual', 'normal_pendulum', 'effect_pendulum', 'ritual_pendulum', 'spell', 'trap')";
        };
        return jdbc.sql("select id from card where tcg_date <= :c and frame_type in " + frames + " order by id")
                .param("c", cutoff).query(Long.class).list();
    }

    /** Copies allowed per listed card (0 for Forbidden); cards not listed allow 3. */
    private Map<Long, Integer> copyLimits(Long revision) {
        if (revision == null) return Map.of();
        return jdbc.sql("select card_id, status from ban_list_entry where revision_id = :r").param("r", revision)
                .query((rs, n) -> Map.entry(rs.getLong(1), com.ygoleague.banlist.BanStatus.valueOf(rs.getString(2)).maxCopies()))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private Long officialRevision(long banListId) {
        return jdbc.sql("""
                        select r.id from ban_list l join ban_list_revision r on r.ban_list_id = l.id
                        where l.id = :id and l.official_key is not null order by r.revision desc limit 1""")
                .param("id", banListId).query(Long.class).optional()
                .orElseThrow(() -> bad("Choose one of the official ban lists"));
    }

    private Format format(LocalDate cutoff, Long revision) {
        if (revision == null) return new Format(cutoff, null, null);
        return jdbc.sql("select l.id, l.name from ban_list_revision r join ban_list l on l.id = r.ban_list_id where r.id = :r")
                .param("r", revision).query((rs, n) -> new Format(cutoff, rs.getLong(1), rs.getString(2))).single();
    }

    /** Catalog cards by id, in the Cards page's shape, with their status on the Gauntlet's list. */
    private Map<Long, CatalogCard> cards(List<Long> cardIds, Long revision) {
        if (cardIds.isEmpty()) return Map.of();
        return jdbc.sql("""
                        select c.id, c.name, c.card_type, c.archetype, c.tcg_date, c.passcodes[1] as passcode, b.status,
                               c.race, c.attribute, c.level, c.rank, c.link_rating, c.atk, c.def
                        from card c left join ban_list_entry b on b.revision_id = :rev and b.card_id = c.id
                        where c.id in (:ids)""")
                .param("rev", revision, java.sql.Types.BIGINT).param("ids", cardIds)
                .query((rs, n) -> new CatalogCard(rs.getLong("id"), rs.getString("name"), rs.getString("card_type"),
                        rs.getString("archetype"), rs.getObject("tcg_date", LocalDate.class), rs.getLong("passcode"),
                        rs.getString("status"), rs.getString("race"), rs.getString("attribute"), (Integer) rs.getObject("level"),
                        (Integer) rs.getObject("rank"), (Integer) rs.getObject("link_rating"), (Integer) rs.getObject("atk"),
                        (Integer) rs.getObject("def")))
                .list().stream().collect(Collectors.toMap(CatalogCard::cardId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    // ---- Rows and access ------------------------------------------------------------------------

    private record Row(long id, long ownerId, String ownerName, String name, Format format, Long banRevision,
                       GauntletSettings settings, String joinCode, Status status, Instant createdAt, Instant endedAt) {}

    private record Player(long id, long seed, Instant finishedAt) {}

    /** The Gauntlet, if the caller plays in it; 404 otherwise (as for leagues). */
    private Row require(String gauntletId, CurrentUser user) {
        long id = ids.decode(PublicIdType.GAUNTLET, gauntletId).orElseThrow(GauntletService::notFound);
        if (playerId(id, user.userId()).isEmpty()) throw notFound();
        return load(id).orElseThrow(GauntletService::notFound);
    }

    private Row byCode(String code) {
        Long id = jdbc.sql("select id from gauntlet where join_code = :c").param("c", code).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This invite link isn't valid"));
        return load(id).orElseThrow();
    }

    private Optional<Row> load(long id) {
        return jdbc.sql("""
                        select g.id, g.owner_user_id, o.display_name as owner_name, g.name, g.tcg_cutoff, g.ban_list_revision_id,
                               g.settings::text as settings, g.join_code, g.status, g.created_at, g.ended_at
                        from gauntlet g join app_user o on o.id = g.owner_user_id where g.id = :id""")
                .param("id", id)
                .query((rs, n) -> {
                    Long rev = (Long) rs.getObject("ban_list_revision_id");
                    return new Row(rs.getLong("id"), rs.getLong("owner_user_id"), rs.getString("owner_name"), rs.getString("name"),
                            format(rs.getObject("tcg_cutoff", LocalDate.class), rev), rev, settings(rs.getString("settings")),
                            rs.getString("join_code"), Status.valueOf(rs.getString("status")), instant(rs, "created_at"),
                            instant(rs, "ended_at"));
                })
                .optional();
    }

    private Optional<Long> playerId(long gauntletId, long userId) {
        return jdbc.sql("select id from gauntlet_player where gauntlet_id = :g and user_id = :u")
                .param("g", gauntletId).param("u", userId).query(Long.class).optional();
    }

    private Player player(long gauntletId, long userId) {
        return jdbc.sql("select id, seed, finished_at from gauntlet_player where gauntlet_id = :g and user_id = :u")
                .param("g", gauntletId).param("u", userId)
                .query((rs, n) -> new Player(rs.getLong("id"), rs.getLong("seed"), instant(rs, "finished_at")))
                .single();
    }

    /** One request at a time per player, so two tabs can't make or take the same pick twice. */
    private void lockPlayer(long playerId) {
        jdbc.sql("select id from gauntlet_player where id = :p for update").param("p", playerId).query(Long.class).single();
    }

    private void addPlayer(long gauntletId, long userId) {
        jdbc.sql("insert into gauntlet_player (gauntlet_id, user_id, seed) values (:g, :u, :s) on conflict do nothing")
                .param("g", gauntletId).param("u", userId).param("s", SEEDS.nextLong()).update();
    }

    private int playerCount(long gauntletId) {
        return jdbc.sql("select count(*) from gauntlet_player where gauntlet_id = :g").param("g", gauntletId)
                .query(Integer.class).single();
    }

    private static boolean picksVisible(Row g) {
        return g.settings.picksPublic() || g.status == Status.ENDED;
    }

    private GauntletSettings settings(String stored) {
        return json.readValue(stored, GauntletSettings.class);
    }

    private static List<Long> longs(Array array) throws SQLException {
        List<Long> out = new ArrayList<>();
        for (Object o : (Object[]) array.getArray()) out.add(((Number) o).longValue());
        return out;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such Gauntlet");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
