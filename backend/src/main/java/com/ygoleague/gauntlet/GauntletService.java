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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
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

    /**
     * Which tab of Your Gauntlets a row sits in (YGO-80), for the viewer: TO_CONFIRM while a result waits on them, else
     * ACTIVE while they can still draft, PAST once it's archived or its drafting ended and no result came in for
     * {@code app.gauntlet.past-after-days} (3), else DRAFTED. A new result brings a past one back to DRAFTED.
     */
    public enum ListTab { ACTIVE, DRAFTED, TO_CONFIRM, PAST }

    /** The card pool: cards released by {@code tcgCutoff}. The ban list fields are always null since YGO-53 (kept for API shape). */
    public record Format(LocalDate tcgCutoff, Long banListId, String banList) {}

    /**
     * @param toConfirm  results reported against you, waiting for you to confirm or dispute (YGO-76)
     * @param hasResults whether any match has been recorded (YGO-76)
     * @param keptOnDelete whether deleting it archives it rather than deleting it (YGO-96: once it has a result)
     * @param archived   deleted by its creator but kept (YGO-80): its players see it under Past, read-only
     * @param tab        where Your Gauntlets lists it (YGO-80)
     */
    public record GauntletSummary(String id, String name, String ownerName, Status status, Format format, int players,
                                  int deckSize, int yourPicks, boolean youFinished, boolean youOwn, Instant createdAt,
                                  int toConfirm, boolean hasResults, boolean keptOnDelete, boolean archived, ListTab tab) {}

    /** {@code userId}: their public user id, for their profile (YGO-84). */
    /** deckName (YGO-100): the player's name for their deck, or the default; deckNameSet: they chose it. */
    /** {@code finishedAt}: when the deck was finished (its last pick), null until then (YGO-132: shown as when it was drafted). */
    /** {@code bot}: the Gauntlet's bot (YGO-212), drafting beside the players. */
    public record PlayerView(String playerId, String name, Long avatarPasscode, int picks, boolean finished, boolean you, String userId,
                             String deckName, boolean deckNameSet, Instant finishedAt, boolean bot) {}

    /**
     * @param picksVisible whether other players' picks can be seen now (public picks, or ended)
     * @param joinCode     the invite link's code (every player may share it); null once ended
     * @param hasResults   whether any match has been recorded (YGO-76)
     * @param keptOnDelete whether deleting it archives it rather than deleting it (YGO-96: once it has a result)
     * @param archivedAt   when its creator deleted it, if it was kept (YGO-80): read-only from then on
     */
    public record GauntletView(String id, String name, String ownerName, boolean youOwn, Status status, Format format,
                               GauntletSettings settings, boolean picksVisible, String joinCode, List<PlayerView> players,
                               PlayerView you, Instant createdAt, Instant endedAt, boolean hasResults, boolean keptOnDelete,
                               Instant archivedAt) {}

    /**
     * The offer on the table: pick {@code pickNumber} of {@code deckSize}, with each card's text by
     * card id (players read it to choose; the catalog card shape has none).
     */
    public record OfferView(int pickNumber, int deckSize, CardKind kind, List<CatalogCard> cards, Map<Long, String> texts,
                            Map<Long, List<SynergyIndex.Chip>> synergy, Map<Long, Integer> tiers, List<PackageOption> packages,
                            BundleOption bundle, Map<Long, String> unlockedBy, Map<Long, List<String>> unlocks, List<LockProgress> locks) {}

    /**
     * Locked cards waiting on an archetype (YGO-54), shown once the player has one of its monsters:
     * {@code have} of the {@code need} monsters, and the cards they'd unlock.
     */
    public record LockProgress(String archetype, int have, int need, List<String> cards) {}

    /**
     * A bundle in an offer (YGO-47), beside its cards: 2 to 7 cards that only work together, taken
     * as one option that uses one pick per Main Deck card ({@code picks}). {@code tier} is the bundle's
     * own value tier ({@link BundleRatings}); {@code tiers} are its cards' (each card's text is in the
     * offer's {@code texts}). {@code extraDeck} are its Extra Deck cards (YGO-52): free, into the Extra
     * Deck, without a pick; {@code cards} are the Main Deck ones.
     */
    public record BundleOption(String name, String why, List<CatalogCard> cards, Map<Long, Integer> tiers, int tier, int picks,
                               List<CatalogCard> extraDeck, List<String> unlocks, String unlockedBy) {}

    /**
     * One package on offer at the start of a draft (YGO-44): its 5 Main Deck cards (repeats for
     * copies), their tiers, and their average tier ({@code score}, null when none are rated). Its
     * Extra Deck cards ({@code extraDeck}, YGO-52) come free.
     */
    public record PackageOption(String name, String strategy, String why, List<CatalogCard> cards, Map<Long, Integer> tiers,
                                Double score, List<CatalogCard> extraDeck) {}

    /**
     * One pick; {@code tier} is the card's value tier (1 to 6, {@link CardRatings}), null when
     * unrated. A card taken in a bundle names it, and carries the bundle's tier instead (a bundle is
     * valued as a whole, so the deck score counts it once per card at that tier). A card with an unlock
     * rule (YGO-54) carries its tier as unlocked, and {@code unlockedBy} says why: during the draft,
     * by the picks before it; once the deck is finished (or the drafting has ended), by the whole deck.
     * {@code tributes} (YGO-69) is how many monsters it takes to summon, null when it's no Tribute
     * Summon ({@link Tributes}).
     */
    public record Pick(int pickNumber, CatalogCard card, Integer tier, String bundle, String unlockedBy, Integer tributes) {}

    /** An Extra Deck card (YGO-52): it came free with a bundle, so it has no pick number of its own. */
    public record ExtraCard(CatalogCard card, String bundle, int pickNumber) {}

    /**
     * A deck so far. {@code score} is the average tier of its rated picks (null when none are
     * rated): a rough strength score, shown live (Theo, 2026-11-29). Every deck has the same size,
     * so averages compare fairly; the Extra Deck ({@code extraDeck}) doesn't count (Theo, 2026-11-30).
     */
    public record DeckView(String playerId, String name, boolean finished, int deckSize, List<Pick> picks, Double score,
                           String packageName, List<ExtraCard> extraDeck, String deckName) {}

    public record InvitePreview(String name, String ownerName, Status status, Format format, int players,
                                GauntletSettings settings, String gauntletId) {}

    /**
     * What creating a Gauntlet takes; settings fields are optional (defaults). {@code banListId} is
     * ignored since YGO-53 (no ban list), kept so older clients still work.
     */
    public record CreateRequest(String name, LocalDate tcgCutoff, Long banListId, GauntletSettings settings, Boolean bot) {
        /** {@code bot} (YGO-212): a bot drafts beside the players; missing reads as none. */
        public CreateRequest {
            bot = Boolean.TRUE.equals(bot);
        }

        public CreateRequest(String name, LocalDate tcgCutoff, Long banListId, GauntletSettings settings) {
            this(name, tcgCutoff, banListId, settings, false);
        }
    }

    private static final int DEFAULT_MAX_COPIES = 3;
    private static final SecureRandom SEEDS = new SecureRandom();

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublicIds ids;
    private final SynergyIndexCache synergy;
    private final CardRatings ratings;
    private final GauntletPackages packages;
    private final GauntletBundles bundles;
    private final BundleRatings bundleRatings;
    private final UnlockRules unlockRules;
    private final CustomArchetypes customArchetypes;
    private final MeasuredPower power;
    private final TransactionTemplate rehearsal;
    private final int pastAfterDays;

    public GauntletService(JdbcClient jdbc, ObjectMapper json, PublicIds ids, SynergyIndexCache synergy, CardRatings ratings,
                           GauntletPackages packages, GauntletBundles bundles, BundleRatings bundleRatings, UnlockRules unlockRules,
                           CustomArchetypes customArchetypes, MeasuredPower power, PlatformTransactionManager tx,
                           @Value("${app.gauntlet.past-after-days:3}") int pastAfterDays) {
        this.power = power;
        this.rehearsal = new TransactionTemplate(tx);
        this.pastAfterDays = pastAfterDays;
        this.jdbc = jdbc;
        this.json = json;
        this.ids = ids;
        this.synergy = synergy;
        this.ratings = ratings;
        this.packages = packages;
        this.bundles = bundles;
        this.bundleRatings = bundleRatings;
        this.unlockRules = unlockRules;
        this.customArchetypes = customArchetypes;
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
        if (mainDeckPool(req.tcgCutoff(), null).size() < settings.offerSize()) {
            throw bad("That format has too few cards for a Gauntlet");
        }
        if (settings.packages() && (settings.starterRange() || settings.starterFairness())) {
            // A range that leaves fewer than three starters would open with a short choice, and odds of 0% for every tier
            // that has one couldn't draw a tier at all (YGO-72): say so now.
            List<StarterChoice.Starter> eligible = eligibleStarters(req.tcgCutoff(), settings);
            String problem = settings.starterRange() ? StarterChoice.problem(eligible, settings.starterTierMin(), settings.starterTierMax()) : null;
            if (problem == null && settings.starterFairness()) problem = StarterChoice.oddsProblem(eligible, settings.starterWeights());
            if (problem != null) throw bad(problem);
        }
        long id = jdbc.sql("""
                        insert into gauntlet (owner_user_id, name, tcg_cutoff, settings, join_code, seed, preset)
                        values (:u, :n, :c, cast(:s as jsonb), :j, :seed, :preset) returning id""")
                .param("u", user.userId()).param("n", name).param("c", req.tcgCutoff()).param("preset", GauntletPresets.classify(settings))
                .param("s", json.writeValueAsString(settings)).param("seed", SEEDS.nextLong())
                .param("j", InviteCodes.next()).query(Long.class).single();
        addPlayer(id, user.userId());
        if (req.bot()) addBot(id);
        return ids.encode(PublicIdType.GAUNTLET, id);
    }

    // ---- The bot (YGO-212) ------------------------------------------------------------------------

    /**
     * The system users bots play as (YGO-212): "Bot" is {@code gauntlet-bot}, "Bot 2" {@code gauntlet-bot-2} and so on, one
     * per seat, since a Gauntlet seats a user once. Bots are recognised by this prefix.
     */
    public static final String BOT_KEY = "gauntlet-bot";

    /** The SQL test for a bot's user, given the {@code app_user} alias. */
    public static String isBot(String alias) {
        return "coalesce(" + alias + ".system_key like '" + BOT_KEY + "%', false)";
    }

    /** At most this many bots in one Gauntlet (a technical cap: each drafts its whole deck when added). */
    public static final int MAX_BOTS = 7;

    /** Bot number {@code n}'s user, made if it's missing (as the bot decks' owner is, {@code BotLibrary}). */
    long botUserId(int n) {
        String key = n == 1 ? BOT_KEY : BOT_KEY + "-" + n;
        jdbc.sql("insert into app_user (display_name, system_key) values (:name, :k) on conflict (system_key) do nothing")
                .param("name", n == 1 ? "Bot" : "Bot " + n).param("k", key).update();
        return jdbc.sql("select id from app_user where system_key = :k").param("k", key).query(Long.class).single();
    }

    /**
     * Any player adds a bot (Theo, 2026-12-16: "players should be able to add more bots when in the gauntlet"), at any
     * time until the Gauntlet is deleted, even after the drafting ended: a bot only drafts its own deck, so it never
     * sees anyone else's. Returns the Gauntlet as it now stands.
     */
    @Transactional
    public GauntletView addBot(String gauntletId, CurrentUser user) {
        Row g = require(gauntletId, user);
        jdbc.sql("select id from gauntlet where id = :g for update").param("g", g.id).query(Long.class).single();   // one add at a time
        addBot(g.id);
        return view(load(g.id).orElseThrow(), user);
    }

    /**
     * Seats the next bot and drafts its whole deck at once (Theo: "all at once at the start"), each pick by
     * {@link GauntletBot} from the offers a player would get. Its picks follow the Gauntlet's visibility setting, as
     * anyone's.
     */
    private void addBot(long gauntletId) {
        List<String> seated = jdbc.sql("select u.system_key from gauntlet_player p join app_user u on u.id = p.user_id "
                        + "where p.gauntlet_id = :g and " + isBot("u")).param("g", gauntletId).query(String.class).list();
        if (seated.size() >= MAX_BOTS) throw bad("A Gauntlet can have at most " + MAX_BOTS + " bots");
        int n = 1;
        while (seated.contains(n == 1 ? BOT_KEY : BOT_KEY + "-" + n)) n++;
        long botUser = botUserId(n);
        addPlayer(gauntletId, botUser);
        Row g = load(gauntletId).orElseThrow();
        Player bot = player(gauntletId, botUser);
        lockPlayer(bot.id);
        for (int guard = 0; guard < 4 * g.settings.deckSize() + 10; guard++) {
            OfferView offer = currentOffer(g, bot);
            GauntletBot.Choice c = GauntletBot.choose(offer, power, bot.seed);
            Optional<OfferView> next = c.pkg() != null ? takePackage(g, bot, c.pkg())
                    : c.bundle() != null ? takeBundle(g, bot, offer.pickNumber(), c.bundle())
                    : takeCard(g, bot, offer.pickNumber(), c.cardId());
            if (next.isEmpty()) return;
        }
        throw new IllegalStateException("the bot's draft didn't finish");
    }

    /** What an invite link leads to; works signed out (the code is the secret). */
    @Transactional(readOnly = true)
    public InvitePreview preview(String code, CurrentUser user) {
        Row g = byCode(code);
        Optional<Long> me = user == null ? Optional.empty() : playerId(g.id, user.userId());
        return new InvitePreview(g.name, g.ownerName, g.status, g.format, playerCount(g.id), g.settings,
                me.isPresent() ? ids.encode(PublicIdType.GAUNTLET, g.id) : null);
    }

    /**
     * Joins through an invite sent from the site (YGO-82): as through the link, while joining is open. Joining twice is
     * fine. Returns the Gauntlet's id.
     */
    @Transactional
    public String joinByInvite(long gauntletId, long userId) {
        Row g = load(gauntletId).filter(x -> x.archivedAt() == null).orElseThrow(GauntletService::notFound);
        if (playerId(g.id, userId).isEmpty()) {
            if (g.status == Status.ENDED) throw new ResponseStatusException(HttpStatus.GONE, "This Gauntlet has ended");
            addPlayer(g.id, userId);
        }
        return ids.encode(PublicIdType.GAUNTLET, g.id);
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

    /** Your Gauntlets, newest first, archived ones included (YGO-80: under Past), each with its tab. */
    @Transactional(readOnly = true)
    public List<GauntletSummary> mine(CurrentUser user) {
        Instant now = Instant.now();
        return jdbc.sql("""
                        select g.id, g.name, o.display_name as owner_name, g.owner_user_id, g.status, g.tcg_cutoff,
                               g.settings::text as settings, g.created_at, me.finished_at, g.ended_at, g.archived_at,
                               (select max(r.reported_at) from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id
                                where m.gauntlet_id = g.id) as last_result,
                               (select count(*) from gauntlet_player p where p.gauntlet_id = g.id) as players,
                               (select count(*) from gauntlet_offer f where f.player_id = me.id and f.chosen_card_id is not null) as picks,
                               (select count(*) from gauntlet_match m join gauntlet_match_report r on r.match_id = m.id
                                where m.gauntlet_id = g.id and r.status = 'PENDING' and r.reported_player is not null
                                  and r.reported_player <> me.id and me.id in (m.player_a_id, m.player_b_id)) as to_confirm,
                               exists (select 1 from gauntlet_match m where m.gauntlet_id = g.id) as has_results
                        from gauntlet g join gauntlet_player me on me.gauntlet_id = g.id and me.user_id = :u
                        join app_user o on o.id = g.owner_user_id
                        order by g.created_at desc""")
                .param("u", user.userId())
                .query((rs, n) -> {
                    Status status = Status.valueOf(rs.getString("status"));
                    boolean finished = rs.getTimestamp("finished_at") != null;
                    boolean hasResults = rs.getBoolean("has_results");
                    Instant archivedAt = instant(rs, "archived_at");
                    int toConfirm = rs.getInt("to_confirm");
                    ListTab tab = tab(status, finished, archivedAt != null, toConfirm, instant(rs, "ended_at"),
                            instant(rs, "last_result"), now, Duration.ofDays(pastAfterDays));
                    return new GauntletSummary(ids.encode(PublicIdType.GAUNTLET, rs.getLong("id")), rs.getString("name"),
                            rs.getString("owner_name"), status, format(rs.getObject("tcg_cutoff", LocalDate.class)),
                            rs.getInt("players"), settings(rs.getString("settings")).deckSize(), rs.getInt("picks"), finished,
                            rs.getLong("owner_user_id") == user.userId(), rs.getTimestamp("created_at").toInstant(), toConfirm,
                            hasResults, keptOnDelete(status, hasResults), archivedAt != null, tab);
                })
                .list();
    }

    /**
     * The tab a Gauntlet sits in for one player (YGO-80). Past is measured from the last result reported (any status), or
     * from the end of the drafting when there's none: quiet for {@code pastAfter} means done with.
     */
    static ListTab tab(Status status, boolean youFinished, boolean archived, int toConfirm, Instant endedAt, Instant lastResult,
                       Instant now, Duration pastAfter) {
        if (archived) return ListTab.PAST;
        if (toConfirm > 0) return ListTab.TO_CONFIRM;
        if (status == Status.OPEN && !youFinished) return ListTab.ACTIVE;
        if (status == Status.ENDED) {
            Instant last = lastResult != null && (endedAt == null || lastResult.isAfter(endedAt)) ? lastResult : endedAt;
            if (last != null && !last.plus(pastAfter).isAfter(now)) return ListTab.PAST;
        }
        return ListTab.DRAFTED;
    }

    /**
     * Whether deleting keeps the Gauntlet, archived: once any result is recorded (results count on the ladder, and a
     * draft counts in stats only with one: YGO-96, Theo 2026-12-04). One with no results is deleted outright, even after
     * its drafting has ended (until YGO-96 that kept it too), so a test Gauntlet nobody played can be removed.
     */
    static boolean keptOnDelete(Status status, boolean hasResults) {
        return hasResults;
    }

    @Transactional(readOnly = true)
    public GauntletView view(String gauntletId, CurrentUser user) {
        Row g = requireReadable(gauntletId, user);
        return view(g, user);
    }

    private GauntletView view(Row g, CurrentUser user) {
        List<PlayerView> players = jdbc.sql("""
                        select p.id, u.id as user_id, u.display_name, u.avatar_passcode, p.finished_at, p.deck_name,
                               coalesce(u.system_key like 'gauntlet-bot%', false) as bot,
                               (select count(*) from gauntlet_offer f where f.player_id = p.id and f.chosen_card_id is not null) as picks
                        from gauntlet_player p join app_user u on u.id = p.user_id
                        where p.gauntlet_id = :g order by p.joined_at, p.id""")
                .param("g", g.id)
                .query((rs, n) -> new PlayerView(ids.encode(PublicIdType.GAUNTLET_PLAYER, rs.getLong("id")),
                        rs.getString("display_name"), (Long) rs.getObject("avatar_passcode"), rs.getInt("picks"),
                        rs.getTimestamp("finished_at") != null, rs.getLong("user_id") == user.userId(),
                        ids.encode(PublicIdType.USER, rs.getLong("user_id")),
                        deckName(rs.getString("deck_name"), rs.getString("display_name"), rs.getLong("id")), rs.getString("deck_name") != null,
                        instant(rs, "finished_at"), rs.getBoolean("bot")))
                .list();
        PlayerView you = players.stream().filter(PlayerView::you).findFirst().orElse(null);
        boolean hasResults = hasResults(g.id);
        return new GauntletView(ids.encode(PublicIdType.GAUNTLET, g.id), g.name, g.ownerName, g.ownerId == user.userId(),
                g.status, g.format, g.settings, picksVisible(g), g.status == Status.OPEN && g.archivedAt == null ? g.joinCode : null,
                players, you, g.createdAt, g.endedAt, hasResults, keptOnDelete(g.status, hasResults), g.archivedAt);
    }

    /** A player's deck so far: always your own; someone else's when picks are public or it has ended. */
    @Transactional(readOnly = true)
    public DeckView deck(String gauntletId, String playerId, CurrentUser user) {
        Row g = requireReadable(gauntletId, user);
        long pid = ids.decode(PublicIdType.GAUNTLET_PLAYER, playerId).orElseThrow(GauntletService::notFound);
        record Owner(long userId, String name, boolean finished, String deckName) {}
        Owner p = jdbc.sql("""
                        select p.user_id, u.display_name, p.finished_at, p.deck_name from gauntlet_player p join app_user u on u.id = p.user_id
                        where p.id = :p and p.gauntlet_id = :g""")
                .param("p", pid).param("g", g.id)
                .query((rs, n) -> new Owner(rs.getLong("user_id"), rs.getString("display_name"), rs.getTimestamp("finished_at") != null,
                        rs.getString("deck_name")))
                .optional().orElseThrow(GauntletService::notFound);
        boolean own = p.userId() == user.userId();
        if (!own && !picksVisible(g)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Picks are private until the drafting ends");
        }
        return buildDeck(g, pid, playerId, p.name(), p.finished(), deckName(p.deckName(), p.name(), pid));
    }

    /**
     * A player's deck score as the deck page shows it now (YGO-76: stored with each match), whatever the picks'
     * visibility: the score is shown with results, the cards aren't.
     */
    Double deckScore(Row g, long playerId) {
        boolean finished = jdbc.sql("select finished_at is not null from gauntlet_player where id = :p and gauntlet_id = :g")
                .param("p", playerId).param("g", g.id).query(Boolean.class).single();
        return buildDeck(g, playerId, ids.encode(PublicIdType.GAUNTLET_PLAYER, playerId), "", finished, "").score();
    }

    /** A deck's score now, by ids (YGO-77: stats, for decks finished before scores were stored); null for no rated cards. */
    public Double deckScore(long gauntletId, long playerId) {
        return load(gauntletId).map(g -> deckScore(g, playerId)).orElse(null);
    }

    private DeckView buildDeck(Row g, long pid, String playerId, String playerName, boolean finished, String deckName) {
        record PickRow(int pickNumber, long cardId, String bundle) {}
        List<PickRow> picks = jdbc.sql("""
                        select pick_number, chosen_card_id, chosen_bundle from gauntlet_offer
                        where player_id = :p and chosen_card_id is not null order by pick_number""")
                .param("p", pid).query((rs, n) -> new PickRow(rs.getInt(1), rs.getLong(2), rs.getString(3))).list();
        Map<Long, CatalogCard> cards = cards(picks.stream().map(PickRow::cardId).distinct().toList());
        Map<String, Integer> bundleTiers = new HashMap<>();
        // Unlocked tiers (YGO-54): as taken during the draft; from the whole deck once it's done.
        Map<Long, RuleCard> rules = ruleCards(g).stream().collect(Collectors.toMap(RuleCard::cardId, r -> r, (a, b) -> a));
        List<HeldRow> held = rules.isEmpty() ? List.of() : heldRows(pid);
        boolean rescored = finished || g.status == Status.ENDED;
        Map<Long, Integer> tributes = tributes(cards.values());
        List<Pick> deck = picks.stream().map(x -> {
            CatalogCard card = cards.get(x.cardId());
            Integer t = tributes.get(x.cardId());
            if (x.bundle() != null) {
                return new Pick(x.pickNumber(), card, bundleTiers.computeIfAbsent(x.bundle(), name -> bundleTier(name, picks.stream()
                        .filter(r -> name.equals(r.bundle())).map(r -> cards.get(r.cardId()).passcode()).toList())), x.bundle(), null, t);
            }
            RuleCard rule = rules.get(x.cardId());
            Unlocked u = rule == null ? null : unlocked(rule, held(held, rescored ? Integer.MAX_VALUE : x.pickNumber()));
            return u != null ? new Pick(x.pickNumber(), card, u.tier(), null, u.reason(), t)
                    : new Pick(x.pickNumber(), card, ratings.tier(card.passcode()), null, null, t);
        }).toList();
        String packageName = jdbc.sql("select package_name from gauntlet_offer where player_id = :p and package_name is not null limit 1")
                .param("p", pid).query(String.class).optional().orElse(null);
        record ExtraRow(long cardId, String bundle, int pickNumber) {}
        List<ExtraRow> extras = jdbc.sql("select card_id, bundle_name, pick_number from gauntlet_extra_card where player_id = :p order by pick_number, id")
                .param("p", pid).query((rs, n) -> new ExtraRow(rs.getLong(1), rs.getString(2), rs.getInt(3))).list();
        Map<Long, CatalogCard> extraCards = cards(extras.stream().map(ExtraRow::cardId).distinct().toList());
        List<ExtraCard> extraDeck = extras.stream().map(x -> new ExtraCard(extraCards.get(x.cardId()), x.bundle(), x.pickNumber())).toList();
        return new DeckView(playerId, playerName, finished, g.settings.deckSize(), deck, average(deck.stream().map(Pick::tier).toList()),
                packageName, extraDeck, deckName);
    }

    /**
     * A deck's name (YGO-100): the player's own, or "<player> - Gauntlet <deck id>". The deck id is the player's public
     * id in this Gauntlet, so every deck's default (and its .ydk file name) is different.
     */
    private String deckName(String chosen, String playerName, long playerId) {
        return chosen != null ? chosen : playerName + " - Gauntlet " + ids.encode(PublicIdType.GAUNTLET_PLAYER, playerId);
    }

    /** Characters a deck name can't have: Windows refuses them in file names, and the name is the .ydk's file name. */
    public static final java.util.regex.Pattern NOT_IN_FILE_NAMES = java.util.regex.Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    /**
     * Names your own deck (YGO-100); blank goes back to the default. Any time while the Gauntlet isn't deleted, since it
     * only changes the label and the .ydk's file name.
     */
    @Transactional
    public void renameDeck(String gauntletId, String name, CurrentUser user) {
        Row g = require(gauntletId, user);
        Player me = player(g.id, user.userId());
        String n = name == null ? "" : name.strip();
        if (n.length() > 60) throw bad("A deck name can be at most 60 characters");
        if (NOT_IN_FILE_NAMES.matcher(n).find()) throw bad("A deck name can't contain \\ / : * ? \" < > |, since it's the file's name");
        if (n.startsWith(".")) throw bad("A deck name can't start with a dot");
        jdbc.sql("update gauntlet_player set deck_name = :n where id = :p").param("n", n.isEmpty() ? null : n).param("p", me.id()).update();
    }

    /** Tributes needed per card (YGO-69), for the cards that are Tribute Summoned; others are absent. */
    private Map<Long, Integer> tributes(Collection<CatalogCard> cards) {
        List<Long> ids = cards.stream().filter(c -> c.level() != null && c.level() >= 5).map(CatalogCard::cardId).toList();
        if (ids.isEmpty()) return Map.of();
        Map<Long, CatalogCard> byId = cards.stream().collect(Collectors.toMap(CatalogCard::cardId, c -> c, (a, b) -> a));
        Map<Long, Integer> out = new HashMap<>();
        jdbc.sql("select id, description from card where id in (:ids)").param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getString(2))).list().forEach(e -> {
                    CatalogCard c = byId.get(e.getKey());
                    Integer t = Tributes.of(c.cardType(), c.level(), e.getValue());
                    if (t != null) out.put(e.getKey(), t);
                });
        return out;
    }

    /**
     * A bundle's tier, from its rating set; a bundle since removed from the files falls back to its
     * cards' average. (A deck holding a bundle twice passes both copies' cards; the average is the same.)
     */
    private Integer bundleTier(String name, List<Long> passcodes) {
        GauntletBundles.Resolved b = bundles.byName(name);
        return b != null ? bundleRatings.tier(b.set(), name, b.passcodes()) : (int) Math.round(bundleRatings.seed(passcodes));
    }

    /** The average of the rated tiers, to one decimal; null when none are rated. */
    private static Double average(List<Integer> tiers) {
        var rated = tiers.stream().filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).summaryStatistics();
        return rated.getCount() == 0 ? null : Math.round(rated.getAverage() * 10) / 10.0;
    }

    /**
     * The deck as a Dueling Nexus / YGOPro {@code .ydk} file: one passcode per line under {@code #main},
     * and the Extra Deck under {@code #extra}. Same visibility as {@link #deck}.
     */
    @Transactional(readOnly = true)
    public String ydk(String gauntletId, String playerId, CurrentUser user) {
        DeckView deck = deck(gauntletId, playerId, user);
        StringBuilder out = new StringBuilder("#created by YGO Draft League (Gauntlet)\n#main\n");
        deck.picks().forEach(p -> out.append(p.card().passcode()).append('\n'));
        out.append("#extra\n");
        deck.extraDeck().forEach(e -> out.append(e.card().passcode()).append('\n'));
        return out.append("!side\n").toString();
    }

    // ---- Drafting -------------------------------------------------------------------------------

    /**
     * Your current offer, making it if needed (the offer is stored once made, so reloading shows
     * the same cards). Empty when your deck is complete or the Gauntlet has ended.
     */
    @Transactional
    public Optional<OfferView> offer(String gauntletId, CurrentUser user) {
        Row g = requireReadable(gauntletId, user);
        Player me = player(g.id, user.userId());
        if (g.status == Status.ENDED || g.archivedAt != null || me.finishedAt != null) return Optional.empty();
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
        return takeCard(g, me, pickNumber, cardId);
    }

    /** Takes a card from the current offer (checked by the caller); the next offer, or empty when done. */
    private Optional<OfferView> takeCard(Row g, Player me, int pickNumber, long cardId) {
        jdbc.sql("update gauntlet_offer set chosen_card_id = :c, picked_at = now() where player_id = :p and pick_number = :n")
                .param("c", cardId).param("p", me.id).param("n", pickNumber).update();
        if (pickNumber >= g.settings.deckSize()) {
            finish(g, me);
            return Optional.empty();
        }
        return Optional.of(currentOffer(g, me));
    }

    /**
     * The images the next offer will show, for each choice on the table (YGO-95), so the browser can load them while
     * the player is still choosing and the next offer appears at once. {@code full}: the cards of every possible next
     * offer (offers show full cards); {@code small}: thumbnails of the current choices (they join the deck list) and of
     * any bundle those next offers hold.
     */
    public record Upcoming(List<Long> full, List<Long> small) {}

    /**
     * Rehearses every choice: each in its own transaction that runs the real pick and is then rolled back, so the
     * answer is exactly the offer the real pick will make (offers follow from the seed and the picks so far,
     * {@link OfferGenerator}) and nothing is kept. Gives way to the player: if a real pick holds the player's row
     * lock, it stops and returns what it has. Never part of the pick itself, so it can't slow a pick down by more
     * than one rehearsal waiting on the lock.
     */
    public Upcoming upcoming(String gauntletId, CurrentUser user) {
        Set<Long> full = new LinkedHashSet<>();
        Set<Long> small = new LinkedHashSet<>();
        OfferView shown;
        try {
            shown = rehearse(gauntletId, user, () -> offer(gauntletId, user).orElse(null));
        } catch (CannotRehearse e) {
            shown = null;
        }
        if (shown == null) return new Upcoming(List.of(), List.of());
        OfferView current = shown;
        List<java.util.function.Supplier<Optional<OfferView>>> choices = new ArrayList<>();
        if (current.packages() != null) {
            for (PackageOption p : current.packages()) choices.add(() -> choosePackage(gauntletId, p.name(), user));
        } else {
            for (CatalogCard c : current.cards()) {
                small.add(c.passcode());
                choices.add(() -> pick(gauntletId, current.pickNumber(), c.cardId(), user));
            }
            if (current.bundle() != null) choices.add(() -> pickBundle(gauntletId, current.pickNumber(), current.bundle().name(), user));
        }
        for (var choice : choices) {
            Optional<OfferView> next;
            try {
                next = rehearse(gauntletId, user, choice);
            } catch (CannotRehearse e) {
                break;   // the player is picking: stop
            } catch (RuntimeException e) {
                continue;   // only a preview: a choice that can't be rehearsed just isn't preloaded
            }
            if (next == null || next.isEmpty()) continue;   // the deck would be complete, or the choice was refused
            OfferView o = next.get();
            if (o.cards() != null) o.cards().forEach(c -> full.add(c.passcode()));
            if (o.bundle() != null) o.bundle().cards().forEach(c -> small.add(c.passcode()));
            if (o.packages() != null) o.packages().forEach(p -> p.cards().forEach(c -> small.add(c.passcode())));
        }
        full.removeIf(p -> p <= 0);
        small.removeIf(p -> p <= 0);
        return new Upcoming(List.copyOf(full), List.copyOf(small));
    }

    private static final class CannotRehearse extends RuntimeException {
        CannotRehearse() { super(null, null, false, false); }
    }

    /** Runs {@code step} in a transaction that is always rolled back; null if the step refused (e.g. the offer moved on). */
    private <T> T rehearse(String gauntletId, CurrentUser user, java.util.function.Supplier<T> step) {
        return rehearsal.execute(status -> {
            status.setRollbackOnly();
            Row g = require(gauntletId, user);
            Player me = player(g.id, user.userId());
            try {
                // The real pick's lock, but without waiting: a player picking now goes first.
                jdbc.sql("select id from gauntlet_player where id = :p for update nowait").param("p", me.id).query(Long.class).single();
            } catch (DataAccessException busy) {
                throw new CannotRehearse();
            }
            try {
                return step.get();
            } catch (ResponseStatusException refused) {
                return null;
            }
        });
    }

    /**
     * Takes the bundle in the current offer (YGO-47): its card of the offer's kind fills this pick,
     * and each other Main Deck card fills the next pick numbers, so the bundle counts as one pick per
     * card. Its Extra Deck cards go to the Extra Deck, free (YGO-52). Returns the next offer, or
     * empty when that completes the deck.
     */
    @Transactional
    public Optional<OfferView> pickBundle(String gauntletId, int pickNumber, String name, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.status == Status.ENDED) throw conflict("This Gauntlet has ended");
        Player me = player(g.id, user.userId());
        if (me.finishedAt != null) throw conflict("Your deck is already complete");
        lockPlayer(me.id);
        OfferView current = currentOffer(g, me);
        if (current.packages() != null) throw conflict("Choose a package first");
        if (current.pickNumber() != pickNumber) throw conflict("That offer has already been picked from; reload");
        if (current.bundle() == null || !current.bundle().name().equals(name)) throw bad("That bundle isn't in the offer");
        return takeBundle(g, me, pickNumber, name);
    }

    /** Takes the current offer's bundle {@code name} (checked by the caller); the next offer, or empty when done. */
    private Optional<OfferView> takeBundle(Row g, Player me, int pickNumber, String name) {
        OfferView current = currentOffer(g, me);
        addExtraDeck(me.id, current.bundle().extraDeck(), name, pickNumber);
        List<Long> cardIds = current.bundle().cards().stream().map(CatalogCard::cardId).toList();
        Map<Long, CardKind> kinds = kinds(cardIds);
        int lead = OfferGenerator.leadCard(cardIds.stream().map(kinds::get).toList(), current.kind());
        jdbc.sql("""
                        update gauntlet_offer set chosen_card_id = :c, chosen_bundle = :b, picked_at = now()
                        where player_id = :p and pick_number = :n""")
                .param("c", cardIds.get(lead)).param("b", name).param("p", me.id).param("n", pickNumber).update();
        int n = pickNumber;
        for (int i = 0; i < cardIds.size(); i++) {
            if (i == lead) continue;
            long id = cardIds.get(i);
            jdbc.sql("""
                            insert into gauntlet_offer (player_id, pick_number, kind, card_ids, chosen_card_id, picked_at, chosen_bundle, bundle_part)
                            values (:p, :n, :k, :c, :id, now(), :b, true)""")
                    .param("p", me.id).param("n", ++n).param("k", kinds.get(id).name())
                    .param("c", new Long[] {id}).param("id", id).param("b", name).update();
        }
        if (n >= g.settings.deckSize()) {
            finish(g, me);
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
        current.packages().stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow(() -> bad("That package isn't on offer"));
        return takePackage(g, me, name);
    }

    /** Takes the opening package {@code name} (checked by the caller); the next offer. */
    private Optional<OfferView> takePackage(Row g, Player me, String name) {
        OfferView current = currentOffer(g, me);
        PackageOption chosen = current.packages().stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow();
        Map<Long, CardKind> kinds = kinds(chosen.cards().stream().map(CatalogCard::cardId).toList());
        addExtraDeck(me.id, chosen.extraDeck(), name, 1);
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

    /** Adds a bundle's Extra Deck cards to the player's Extra Deck (YGO-52). */
    private void addExtraDeck(long playerId, List<CatalogCard> cards, String bundle, int pickNumber) {
        for (CatalogCard c : cards) {
            jdbc.sql("insert into gauntlet_extra_card (player_id, card_id, bundle_name, pick_number) values (:p, :c, :b, :n)")
                    .param("p", playerId).param("c", c.cardId()).param("b", bundle).param("n", pickNumber).update();
        }
    }

    /** The Extra Deck cards a player holds (YGO-52), one entry per copy. */
    private List<Long> extraDeckIds(long playerId) {
        return jdbc.sql("select card_id from gauntlet_extra_card where player_id = :p").param("p", playerId).query(Long.class).list();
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

    /** Renames the Gauntlet (YGO-75): its creator only, 1 to 80 characters, as when creating it. */
    @Transactional
    public void rename(String gauntletId, String name, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.ownerId != user.userId()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the Gauntlet's creator can rename it");
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 80) throw bad("A name of 1 to 80 characters is needed");
        jdbc.sql("update gauntlet set name = :n where id = :g").param("n", n).param("g", g.id).update();
    }

    /**
     * The creator deletes the Gauntlet: its players, offers and decks go with it (the tables cascade). One that has a
     * recorded match is archived instead ({@link #keptOnDelete}; YGO-76, YGO-80, YGO-96): its invite link
     * stops working and nothing more can be changed, its decks and results are kept for stats and ratings, and its own
     * players still find it, read-only, under Past.
     */
    @Transactional
    public void delete(String gauntletId, CurrentUser user) {
        Row g = require(gauntletId, user);
        if (g.ownerId != user.userId()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the Gauntlet's creator can delete it");
        if (keptOnDelete(g.status, hasResults(g.id))) {
            jdbc.sql("update gauntlet set archived_at = now() where id = :g").param("g", g.id).update();
        } else {
            // Games against the bot (YGO-212) don't keep a Gauntlet: they go with it.
            jdbc.sql("delete from gauntlet_match_report where match_id in (select id from gauntlet_match where gauntlet_id = :g)")
                    .param("g", g.id).update();
            jdbc.sql("delete from gauntlet_match where gauntlet_id = :g").param("g", g.id).update();
            jdbc.sql("delete from gauntlet where id = :g").param("g", g.id).update();
        }
    }

    /** Whether a result between players was recorded; games against the bot (YGO-212) don't count. */
    private boolean hasResults(long gauntletId) {
        return jdbc.sql("select exists (select 1 from gauntlet_match where gauntlet_id = :g and not against_bot)").param("g", gauntletId)
                .query(Boolean.class).single();
    }

    /** The last pick: the deck is done, with its score as it stands now (YGO-77), and the Gauntlet ends if everyone is done. */
    private void finish(Row g, Player me) {
        jdbc.sql("update gauntlet_player set finished_at = now() where id = :p").param("p", me.id).update();
        jdbc.sql("update gauntlet_player set final_score = :s where id = :p").param("s", deckScore(g, me.id)).param("p", me.id).update();
        endIfEveryoneFinished(g.id);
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
        record Open(int pickNumber, CardKind kind, List<Long> cardIds, String bundle, List<Long> bundleCards) {}
        var open = jdbc.sql("""
                        select pick_number, kind, card_ids, bundle_name, bundle_card_ids from gauntlet_offer
                        where player_id = :p and chosen_card_id is null order by pick_number limit 1""")
                .param("p", me.id)
                .query((rs, n) -> new Open(rs.getInt("pick_number"),
                        rs.getString("kind") == null ? null : CardKind.valueOf(rs.getString("kind")), longs(rs.getArray("card_ids")),
                        rs.getString("bundle_name"), rs.getArray("bundle_card_ids") == null ? null : longs(rs.getArray("bundle_card_ids"))))
                .optional();
        List<SynergyIndex.PastOffer> history = history(me.id);
        List<Long> drafted = history.stream().map(SynergyIndex.PastOffer::chosen).toList();
        if (open.isPresent()) {
            Open o = open.get();
            return offerView(g, me.id, o.pickNumber(), o.kind(), o.cardIds(), drafted, o.bundle(), o.bundleCards());
        }
        Map<Long, Integer> picked = new HashMap<>();
        drafted.forEach(id -> picked.merge(id, 1, Integer::sum));
        // Extra Deck cards count toward their copy limits too (they only ever come in bundles).
        List<Long> extraDeck = extraDeckIds(me.id);
        extraDeck.forEach(id -> picked.merge(id, 1, Integer::sum));
        int pickNumber = drafted.size() + 1;
        List<CardKind> packageKinds = jdbc.sql("select kind from gauntlet_offer where player_id = :p and package_name is not null order by pick_number")
                .param("p", me.id).query(String.class).list().stream().map(CardKind::valueOf).toList();
        // The kinds still to come: the schedule, less a slot per pick (bundles take later slots of their cards' kinds).
        List<OfferGenerator.Step> steps = jdbc.sql("""
                        select kind, bundle_part from gauntlet_offer where player_id = :p and chosen_card_id is not null order by pick_number""")
                .param("p", me.id)
                .query((rs, n) -> new OfferGenerator.Step(rs.getString(1) == null ? null : CardKind.valueOf(rs.getString(1)), rs.getBoolean(2)))
                .list();
        List<CardKind> remaining = OfferGenerator.remaining(OfferGenerator.schedule(g.settings, me.seed, packageKinds), steps);
        if (remaining.isEmpty()) throw conflict("Your deck is already complete");
        CardKind kind = remaining.getFirst();
        OfferGenerator.Synergy links = OfferGenerator.Synergy.NONE;
        if (g.settings.synergy() && !drafted.isEmpty()) {
            SynergyIndex index = synergy.get();
            links = new OfferGenerator.Synergy(index.due(history, g.format.tcgCutoff()), index.boosted(drafted, g.settings.synergyAttributes()), g.settings.synergyWeight());
        }
        Map<Long, Integer> limits = Map.of();   // no ban list (YGO-53): up to 3 of every card
        // Power-tier offers (YGO-49): all of the offer's cards, and its bundle (YGO-50), come from one tier group.
        GauntletSettings.TierMix mix = g.settings.tierMix();
        Integer group = mix == null ? null : OfferGenerator.chooseGroup(me.seed, pickNumber, mix.weights(),
                OfferGenerator.premiumDue(mix.premiumEvery(), mix.premiumTimes(), steps, pickNumber));
        List<HeldRow> heldRows = heldRows(me.id);
        Unlocks.Held held = held(heldRows, Integer.MAX_VALUE);
        GauntletBundles.Resolved bundle = g.settings.bundles()
                ? chooseBundle(g, me, pickNumber, remaining, limits, picked, group, extraDeck.size(), held) : null;
        List<Long> pool = mainDeckPool(g.format.tcgCutoff(), kind);
        // Cards that are dead without their partners only ever come inside packages or bundles.
        Set<Long> exclusive = new java.util.HashSet<>();
        // "Only in bundles" is the card's (YGO-51): they never come loose, even with packages and bundles off (YGO-73),
        // where they'd be dead cards; only an unlock rule lets one in.
        exclusive.addAll(bundles.exclusive());
        // Locked cards (YGO-54) don't come on their own until their unlock rule is met.
        exclusive.addAll(lockedIds());
        // A met rule lets a locked or only-in-bundles card in, or moves a card up a tier, for this player only.
        List<RuleCard> ruleCards = ruleCards(g);
        Map<Long, Unlocked> unlocked = unlocked(ruleCards, held);
        exclusive.removeAll(unlocked.keySet());
        // Cards marked undraftable on the rating page (YGO-51) never come at all (no rule unlocks them).
        exclusive.addAll(undraftableIds());
        if (!exclusive.isEmpty()) pool = pool.stream().filter(id -> !exclusive.contains(id)).toList();
        int size = g.settings.offerSize() - (bundle == null ? 0 : 1);
        Map<Long, Integer> tiers = group == null ? Map.of() : withUnlocked(poolTiers(g.format.tcgCutoff(), kind), unlocked);
        OfferGenerator.Synergy synergyLinks = links;
        java.util.function.Function<List<Long>, List<Long>> draw = candidates -> {
            if (group != null) {
                candidates = OfferGenerator.groupCandidates(me.seed, pickNumber, group, size, candidates, tiers, limits, DEFAULT_MAX_COPIES, picked);
                // A top offer draws each card by its tier's weight (YGO-56), or a tier by the old Elite / Premium /
                // Broken split (YGO-53) for Gauntlets that stored one, when the group has enough cards (a short
                // group is topped up from below, and drawn as usual).
                if (group == OfferGenerator.PREMIUM && candidates.stream().allMatch(id -> OfferGenerator.group(tiers.get(id)) == OfferGenerator.PREMIUM)) {
                    return mix.weighted()
                            ? OfferGenerator.weightedTopOffer(me.seed, pickNumber, size, candidates, tiers, mix.topWeights())
                            : OfferGenerator.premiumOffer(me.seed, pickNumber, size, candidates, tiers, mix.premiumShares());
                }
            }
            return OfferGenerator.offer(me.seed, pickNumber, size, candidates, limits, DEFAULT_MAX_COPIES, picked, synergyLinks);
        };
        // At most one unlocked card per offer (Theo, 2026-11-30).
        List<Long> cards = OfferGenerator.capUnlocked(draw, pool, unlocked.keySet());
        // A guaranteed rule (YGO-63): once met, its card comes in the next offer of its kind until it's been offered.
        Long guaranteed = guaranteedOwed(me.id, ruleCards, heldRows, pool, picked, pickNumber);
        if (guaranteed != null) cards = OfferGenerator.withGuaranteed(cards, guaranteed, unlocked.keySet(), size);
        if (cards.isEmpty() && bundle == null) throw conflict("The format has no cards left to offer");
        OfferView view = offerView(g, me.id, pickNumber, kind, cards, drafted, bundle == null ? null : bundle.name(), bundle == null ? null : bundle.cardIds());
        // As shown (YGO-77): each card's tier and the bundle's, so stats by tier stay exact after re-rating.
        jdbc.sql("""
                        insert into gauntlet_offer (player_id, pick_number, kind, card_ids, bundle_name, bundle_card_ids, card_tiers, bundle_id, bundle_tier)
                        values (:p, :n, :k, :c, :b, :bc, :t, :bid, :bt)""")
                .param("p", me.id).param("n", pickNumber).param("k", kind == null ? null : kind.name(), java.sql.Types.VARCHAR)
                .param("c", cards.toArray(Long[]::new))
                .param("b", bundle == null ? null : bundle.name(), java.sql.Types.VARCHAR)
                .param("bc", bundle == null ? null : bundle.cardIds().toArray(Long[]::new))
                .param("t", cards.stream().map(id -> view.tiers().get(id) == null ? null : view.tiers().get(id).shortValue()).toArray(Short[]::new))
                .param("bid", bundle == null ? null : bundle.id(), java.sql.Types.INTEGER)
                .param("bt", view.bundle() == null ? null : view.bundle().tier(), java.sql.Types.INTEGER)
                .update();
        return view;
    }

    /**
     * The bundle for this offer, if it gets one (about 1 in {@code bundleOdds}, {@link OfferGenerator#bundleIndex}):
     * among the bundles released by the cutoff and fitting the picks still to come. With power-tier
     * offers, only bundles whose tier is in the offer's group (no nearest match). Each bundle comes at
     * most once per deck; different bundles sharing cards can each come (Theo, 2026-11-30). A bundle
     * that would take a card past its copy limit is offered without the extra copies, and uses picks
     * only for the cards left ({@link OfferGenerator#trim}). Its Extra Deck cards are free (YGO-52),
     * but it needs a Main Deck card left to fill the offer, and isn't offered when they'd take the
     * Extra Deck past {@value OfferGenerator#EXTRA_DECK_MAX}.
     *
     * A bundle locked until the deck holds something (YGO-54) comes only once that's met.
     *
     * @param extraDeck how many Extra Deck cards the player holds
     * @param held      what the player holds, for bundles' locks
     */
    private GauntletBundles.Resolved chooseBundle(Row g, Player me, int pickNumber, List<CardKind> remaining,
                                                  Map<Long, Integer> limits, Map<Long, Integer> picked, Integer group, int extraDeck,
                                                  Unlocks.Held held) {
        Set<String> taken = new java.util.HashSet<>(jdbc.sql("select distinct chosen_bundle from gauntlet_offer where player_id = :p and chosen_bundle is not null")
                .param("p", me.id).query(String.class).list());
        List<GauntletBundles.Resolved> fitting = new ArrayList<>();
        Set<Long> undraftable = ratings.undraftable();
        for (GauntletBundles.Resolved b : bundles.all()) {
            if (b.starter() || taken.contains(b.name()) || b.latestRelease().isAfter(g.format.tcgCutoff())) continue;
            if (b.passcodes().stream().anyMatch(undraftable::contains)) continue;
            if (b.lockedUntil() != null && Unlocks.reason(b.lockedUntil(), held) == null) continue;
            if (group != null && OfferGenerator.group(bundleRatings.tier(b.set(), b.name(), b.passcodes())) != group) continue;
            List<Integer> keep = OfferGenerator.trim(b.cardIds(), limits, DEFAULT_MAX_COPIES, picked);
            if (keep.isEmpty()) continue;
            GauntletBundles.Resolved trimmed = keep.size() == b.cardIds().size() ? b : new GauntletBundles.Resolved(b.set(), b.name(), b.why(),
                    keep.stream().map(b.cardIds()::get).toList(), keep.stream().map(b.kinds()::get).toList(), b.latestRelease(), b.family(),
                    keep.stream().map(b.passcodes()::get).toList(), false, null, b.lockedUntil(), b.id());
            if (trimmed.mainKinds().isEmpty() || extraDeck + trimmed.extraDeckCount() > OfferGenerator.EXTRA_DECK_MAX) continue;
            if (OfferGenerator.bundleFits(remaining, trimmed.mainKinds())) fitting.add(trimmed);
        }
        int i = OfferGenerator.bundleIndex(me.seed, pickNumber, g.settings.bundleOdds(), fitting.size());
        if (i < 0) return null;
        // In a top offer the bundle is drawn the same way as the cards: by its tier's weight (YGO-56), or the old split (YGO-53).
        if (group != null && group == OfferGenerator.PREMIUM) {
            List<Integer> tiers = fitting.stream().map(b -> bundleRatings.tier(b.set(), b.name(), b.passcodes())).toList();
            GauntletSettings.TierMix mix = g.settings.tierMix();
            i = mix.weighted()
                    ? OfferGenerator.weightedTopPick(me.seed, pickNumber, tiers, mix.topWeights())
                    : OfferGenerator.premiumPick(me.seed, pickNumber, tiers, mix.premiumShares());
        }
        return fitting.get(i);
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
        Map<Long, CatalogCard> cards = cards(options.stream().flatMap(o -> o.cardIds().stream()).distinct().toList());
        Set<Long> extra = extraDeckCards(options.stream().flatMap(o -> o.cardIds().stream()).distinct().toList());
        List<PackageOption> views = options.stream().map(o -> {
            List<CatalogCard> list = o.cardIds().stream().filter(id -> !extra.contains(id)).map(cards::get).toList();
            List<CatalogCard> extraDeck = o.cardIds().stream().filter(extra::contains).map(cards::get).toList();
            Map<Long, Integer> tiers = new LinkedHashMap<>();
            o.cardIds().forEach(id -> { Integer t = ratings.tier(cards.get(id).passcode()); if (t != null) tiers.put(id, t); });
            return new PackageOption(o.name(), o.strategy(), o.why(), list, tiers,
                    starterTier(o.name(), average(list.stream().map(c -> ratings.tier(c.passcode())).toList())), extraDeck);
        }).toList();
        return Optional.of(new OfferView(1, g.settings.deckSize(), null, List.of(), Map.of(), Map.of(), Map.of(), views, null,
                Map.of(), Map.of(), List.of()));
    }

    /** A starter bundle's tier: its rating once it's been rated (YGO-51), else its cards' average. */
    private Double starterTier(String name, Double average) {
        GauntletBundles.Resolved b = bundles.byName(name);
        if (b == null) return average;
        BundleRatings.Rating r = bundleRatings.rating(b.set(), name, b.passcodes());
        return r.reviewed() ? Double.valueOf(r.tier()) : average;
    }

    /**
     * A package as offered and stored (gauntlet_package_offer.options). {@code id} and {@code tier} (YGO-77) are the starter
     * bundle's stable id and tier when offered; missing on options stored before.
     */
    record StoredOption(String name, String strategy, String why, List<Long> cardIds, Integer id, Integer tier) {
        StoredOption(String name, String strategy, String why, List<Long> cardIds) {
            this(name, strategy, why, cardIds, null, null);
        }
    }

    private static final int PACKAGES_OFFERED = 3;

    /**
     * Up to 3 starters for this player ({@link StarterChoice}): per player, or, with {@code starterFairness}, near the
     * tier group the Gauntlet drew from its own seed, so every player starts at about the same strength (YGO-72).
     */
    private List<StoredOption> choosePackages(Row g, long seed) {
        List<StarterChoice.Starter> eligible = eligibleStarters(g.format.tcgCutoff(), g.settings);
        if (eligible.isEmpty()) return List.of();
        List<StarterChoice.Starter> chosen = g.settings.starterFairness()
                // Every Gauntlet created since YGO-72 has a seed; the id stands in for one that somehow hasn't.
                ? StarterChoice.fair(eligible, seed, StarterChoice.anchorGroup(eligible, g.seed != null ? g.seed : g.id, g.settings.starterWeights()))
                : StarterChoice.perPlayer(eligible, seed);
        Map<String, GauntletPackages.Resolved> byName = packages.all().stream()
                .collect(Collectors.toMap(GauntletPackages.Resolved::name, Function.identity(), (a, b) -> a));
        return chosen.stream().map(c -> byName.get(c.name()))
                .map(p -> {
                    GauntletBundles.Resolved b = bundles.byName(p.name());
                    return new StoredOption(p.name(), p.strategy(), p.why(), p.cardIds(), b == null ? null : b.id(),
                            b == null ? null : bundleRatings.tier(b.set(), b.name(), b.passcodes()));
                }).toList();
    }

    /**
     * The starters that fit a Gauntlet with this cutoff and these settings, with their tiers: every card released by the
     * cutoff and draftable, kinds that fit the proportions, within the copy limits, and inside the starter tier range.
     */
    private List<StarterChoice.Starter> eligibleStarters(LocalDate cutoff, GauntletSettings settings) {
        Map<Long, Integer> limits = Map.of();   // no ban list (YGO-53): up to 3 of every card
        Set<Long> undraftable = ratings.undraftable();
        List<GauntletPackages.Resolved> fitting = packages.all().stream()
                .filter(p -> p.passcodes().stream().noneMatch(undraftable::contains))
                .filter(p -> !p.latestRelease().isAfter(cutoff))
                .filter(p -> OfferGenerator.fits(settings, p.kinds().stream().filter(java.util.Objects::nonNull).toList()))
                .filter(p -> p.cardIds().stream().collect(Collectors.groupingBy(id -> id, Collectors.counting()))
                        .entrySet().stream().allMatch(e -> e.getValue() <= limits.getOrDefault(e.getKey(), DEFAULT_MAX_COPIES)))
                .toList();
        if (fitting.isEmpty()) return List.of();
        Map<Long, CatalogCard> cards = cards(fitting.stream().flatMap(p -> p.cardIds().stream()).distinct().toList());
        List<StarterChoice.Starter> out = new ArrayList<>();
        for (var p : fitting) {
            Double tier = starterTier(p.name(), average(java.util.stream.IntStream.range(0, p.cardIds().size()).filter(i -> p.kinds().get(i) != null)
                    .mapToObj(i -> ratings.tier(cards.get(p.cardIds().get(i)).passcode())).toList()));
            out.add(new StarterChoice.Starter(p.name(), p.strategy(), tier == null ? 2.0 : tier));
        }
        return StarterChoice.inRange(out, settings.starterTierMin(), settings.starterTierMax());
    }

    /** Which of these cards are Extra Deck cards (YGO-52). */
    private Set<Long> extraDeckCards(List<Long> cardIds) {
        if (cardIds.isEmpty()) return Set.of();
        Set<Long> out = new java.util.HashSet<>();
        jdbc.sql("select id, frame_type from card where id in (:ids)").param("ids", cardIds)
                .query((rs, n) -> Map.entry(rs.getLong(1), CardKind.isExtraDeck(rs.getString(2)))).list()
                .forEach(e -> { if (e.getValue()) out.add(e.getKey()); });
        return out;
    }

    /** Each card's kind (monster, spell or trap; null for an Extra Deck card) by id. */
    private Map<Long, CardKind> kinds(List<Long> cardIds) {
        Map<Long, CardKind> out = new HashMap<>();
        jdbc.sql("select id, frame_type from card where id in (:ids)").param("ids", cardIds)
                .query((rs, n) -> Map.entry(rs.getLong(1), CardKind.ofFrame(rs.getString(2)))).list()
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    /**
     * The card a guaranteed rule (YGO-63) owes this offer, or null: its rule is met, it's in this offer's pool (so of
     * this offer's kind, released, not undraftable), the player can take another copy, and it hasn't appeared in any
     * offer since the rule was met (taking a bundle instead still counts as offered). The first such rule wins.
     */
    private Long guaranteedOwed(long playerId, List<RuleCard> rules, List<HeldRow> heldRows, List<Long> pool, Map<Long, Integer> picked,
                                int pickNumber) {
        List<RuleCard> candidates = rules.stream().filter(rc -> rc.rule().guaranteed()).toList();
        if (candidates.isEmpty()) return null;
        Set<Long> inPool = new java.util.HashSet<>(pool);
        List<SynergyIndex.PastOffer> offers = null;
        for (RuleCard rc : candidates) {
            if (!inPool.contains(rc.cardId()) || picked.getOrDefault(rc.cardId(), 0) >= DEFAULT_MAX_COPIES) continue;
            Integer from = Unlocks.metFrom(rc.rule(), p -> held(heldRows, p), pickNumber);
            if (from == null) continue;
            if (offers == null) {
                offers = jdbc.sql("select pick_number, card_ids from gauntlet_offer where player_id = :p")
                        .param("p", playerId)
                        .query((rs, n) -> new SynergyIndex.PastOffer(rs.getInt(1), longs(rs.getArray(2)), null))
                        .list();
            }
            boolean offered = offers.stream().anyMatch(o -> o.pickNumber() >= from && o.offered().contains(rc.cardId()));
            if (!offered) return rc.cardId();
        }
        return null;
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
    private OfferView offerView(Row g, long playerId, int pickNumber, CardKind kind, List<Long> cardIds, List<Long> drafted,
                                String bundleName, List<Long> bundleCards) {
        List<Long> all = new ArrayList<>(cardIds);
        if (bundleCards != null) bundleCards.stream().filter(id -> !all.contains(id)).distinct().forEach(all::add);
        Map<Long, CatalogCard> cards = cards(all);
        Map<Long, String> texts = new LinkedHashMap<>();
        if (!all.isEmpty()) {
            jdbc.sql("select id, description from card where id in (:ids)").param("ids", all)
                    .query((rs, n) -> Map.entry(rs.getLong(1), rs.getString(2))).list().forEach(e -> texts.put(e.getKey(), e.getValue()));
        }
        Map<Long, List<SynergyIndex.Chip>> chips = new LinkedHashMap<>();
        if (!drafted.isEmpty()) {
            SynergyIndex index = synergy.get();
            for (long id : cardIds) {
                List<SynergyIndex.Chip> c = index.chips(id, drafted, g.settings.synergyAttributes());
                if (!c.isEmpty()) chips.put(id, c);
            }
        }
        // Unlock rules (YGO-54): what's unlocked for this player now, and what each option would unlock.
        List<RuleCard> rules = ruleCards(g);
        Unlocks.Held held = held(rules.isEmpty() ? List.of() : heldRows(playerId), Integer.MAX_VALUE);
        Map<Long, Unlocked> unlocked = unlocked(rules, held);
        List<GauntletBundles.Resolved> lockedBundles = lockedBundles(g);
        Map<Long, Integer> tiers = new LinkedHashMap<>();
        for (long id : all) {
            Integer t = unlocked.containsKey(id) ? unlocked.get(id).tier() : ratings.tier(cards.get(id).passcode());
            if (t != null) tiers.put(id, t);
        }
        Map<Long, String> unlockedBy = new LinkedHashMap<>();
        Map<Long, List<String>> unlocks = new LinkedHashMap<>();
        for (long id : cardIds) {
            if (unlocked.containsKey(id)) unlockedBy.put(id, unlocked.get(id).reason());
            Unlocks.Held after = add(held.copy(), cards.get(id));
            List<String> u = new ArrayList<>(wouldUnlock(rules, unlocked, after, cards.get(id).name()));
            u.addAll(wouldUnlockBundles(lockedBundles, held, after, null));
            if (!u.isEmpty()) unlocks.put(id, u);
        }
        BundleOption bundle = null;
        if (bundleName != null && bundleCards != null) {
            Set<Long> extra = extraDeckCards(bundleCards);
            List<CatalogCard> list = bundleCards.stream().filter(id -> !extra.contains(id)).map(cards::get).toList();
            List<CatalogCard> extraDeck = bundleCards.stream().filter(extra::contains).map(cards::get).toList();
            GauntletBundles.Resolved def = bundles.byName(bundleName);
            Map<Long, Integer> bundleTiers = new LinkedHashMap<>();
            bundleCards.forEach(id -> { if (tiers.containsKey(id)) bundleTiers.put(id, tiers.get(id)); });
            Unlocks.Held withBundle = held.copy().bundle(bundleName);
            bundleCards.forEach(id -> add(withBundle, cards.get(id)));
            List<String> bundleUnlocks = new ArrayList<>(wouldUnlock(rules, unlocked, withBundle, null));
            bundleUnlocks.addAll(wouldUnlockBundles(lockedBundles, held, withBundle, bundleName));
            bundle = new BundleOption(bundleName, def == null ? "" : def.why(), list, bundleTiers,
                    bundleTier(bundleName, bundleCards.stream().map(id -> cards.get(id).passcode()).toList()), list.size(), extraDeck,
                    bundleUnlocks, def == null || def.lockedUntil() == null ? null : Unlocks.reason(def.lockedUntil(), held));
        }
        Map<Long, Integer> cardTiers = new LinkedHashMap<>();
        cardIds.forEach(id -> { if (tiers.containsKey(id)) cardTiers.put(id, tiers.get(id)); });
        return new OfferView(pickNumber, g.settings.deckSize(), kind, cardIds.stream().map(cards::get).toList(), texts, chips, cardTiers,
                null, bundle, unlockedBy, unlocks, lockProgress(rules, unlocked, lockedBundles, held));
    }

    // ---- Unlock rules (YGO-54) ------------------------------------------------------------------

    /** A card with an unlock rule, as it stands in a Gauntlet: its state before the rule, and its own tier. */
    private record RuleCard(long cardId, String name, Unlocks.Rule rule, Unlocks.Start start, Integer rating) {}

    /** A card unlocked for a player: its tier for them (null: unrated) and why, as players read it. */
    private record Unlocked(Integer tier, String reason) {}

    /** Something a player holds, for checking rules: a card at a pick number, and the bundle (or starter) it came in. */
    /** A card a player holds, with what unlock conditions count: Main Deck monster, Extra Deck monster, Type and kinds (YGO-62). */
    private record HeldRow(int pickNumber, String name, boolean mainMonster, String bundle, boolean extraMonster, String race, Set<String> kinds) {}

    /**
     * The rules that can apply in this Gauntlet: their cards released by the cutoff, Main Deck ones
     * (they're the ones offered loose), not undraftable. A card is locked if marked so, else only in
     * bundles if a bundle marks it and bundles or starters are on, else offered at its tier.
     */
    private List<RuleCard> ruleCards(Row g) {
        // With unlock rules off (YGO-73, Pure random), nothing unlocks, rises a tier or is guaranteed, and no chip says so.
        if (!g.settings.unlocks()) return List.of();
        Map<String, Unlocks.Rule> rules = unlockRules.all();
        if (rules.isEmpty()) return List.of();
        Set<Long> locked = ratings.locked(), undraftable = ratings.undraftable();
        Set<Long> exclusive = bundles.exclusive();
        List<RuleCard> out = new ArrayList<>();
        jdbc.sql("select id, name, passcodes[1] from card where name in (:n) and tcg_date <= :c and frame_type in " + frames(null))
                .param("n", rules.keySet()).param("c", g.format.tcgCutoff())
                .query((rs, n) -> {
                    long id = rs.getLong(1), passcode = rs.getLong(3);
                    if (undraftable.contains(passcode)) return null;
                    Unlocks.Start start = locked.contains(passcode) ? Unlocks.Start.LOCKED
                            : exclusive.contains(id) ? Unlocks.Start.BUNDLES_ONLY : Unlocks.Start.TIER;
                    return new RuleCard(id, rs.getString(2), rules.get(rs.getString(2)), start, ratings.tier(passcode));
                })
                .list().stream().filter(java.util.Objects::nonNull).forEach(out::add);
        return out;
    }

    /** Everything a player holds: picks (with the bundle or starter they came in) and Extra Deck cards. */
    private List<HeldRow> heldRows(long playerId) {
        return jdbc.sql("""
                        select o.pick_number, c.name, c.frame_type, coalesce(o.chosen_bundle, o.package_name), c.race, c.monster_tags
                        from gauntlet_offer o join card c on c.id = o.chosen_card_id where o.player_id = :p
                        union all
                        select e.pick_number, c.name, c.frame_type, e.bundle_name, c.race, c.monster_tags
                        from gauntlet_extra_card e join card c on c.id = e.card_id where e.player_id = :p""")
                .param("p", playerId)
                .query((rs, n) -> {
                    String frame = rs.getString(3);
                    java.sql.Array tags = rs.getArray(6);
                    Set<String> kinds = tags == null ? Set.of() : Set.of((String[]) tags.getArray());
                    return new HeldRow(rs.getInt(1), rs.getString(2), CardKind.ofFrame(frame) == CardKind.MONSTER, rs.getString(4),
                            CardKind.isExtraDeck(frame), rs.getString(5), kinds);
                })
                .list();
    }

    /** What a player held before pick {@code beforePick} (everything, for {@link Integer#MAX_VALUE}). */
    private Unlocks.Held held(List<HeldRow> rows, int beforePick) {
        // Custom archetypes (YGO-66): "Coin toss" counts the monsters on its list.
        Unlocks.Held held = new Unlocks.Held().archetypes(customArchetypes.members());
        for (HeldRow r : rows) {
            if (r.pickNumber() >= beforePick) continue;
            held.add(r.name(), r.mainMonster(), r.extraMonster(), r.race(), r.kinds());
            held.bundle(r.bundle());
        }
        return held;
    }

    /** The card as unlocked by what's held, or null when its rule isn't met or changes nothing. */
    private static Unlocked unlocked(RuleCard rc, Unlocks.Held held) {
        String reason = Unlocks.reason(rc.rule(), held);
        if (reason == null) return null;
        Unlocks.Effect effect = Unlocks.effect(rc.start(), rc.rating(), rc.rule().tier());
        return effect == null ? null : new Unlocked(effect.tier(), reason);
    }

    private static Map<Long, Unlocked> unlocked(List<RuleCard> rules, Unlocks.Held held) {
        Map<Long, Unlocked> out = new HashMap<>();
        for (RuleCard rc : rules) {
            Unlocked u = unlocked(rc, held);
            if (u != null) out.put(rc.cardId(), u);
        }
        return out;
    }

    /** Names of the cards that holding {@code after} would newly unlock (not {@code self}, the card being taken). */
    private static List<String> wouldUnlock(List<RuleCard> rules, Map<Long, Unlocked> now, Unlocks.Held after, String self) {
        return rules.stream().filter(rc -> !now.containsKey(rc.cardId()) && !rc.name().equals(self) && unlocked(rc, after) != null)
                .map(RuleCard::name).distinct().sorted().toList();
    }

    /**
     * Archetype rules still to meet once the player has a monster of the archetype (Theo: shown only
     * then), grouped by archetype and count: "1 more Gladiator Beast unlocks 9 support cards".
     */
    private static List<LockProgress> lockProgress(List<RuleCard> rules, Map<Long, Unlocked> now, List<GauntletBundles.Resolved> lockedBundles,
                                                   Unlocks.Held held) {
        Map<List<Object>, List<String>> waiting = new LinkedHashMap<>();
        for (GauntletBundles.Resolved b : lockedBundles) {
            Unlocks.Condition c = b.lockedUntil();
            if (c.archetype() == null || held.took(b.name()) || Unlocks.reason(c, held) != null) continue;
            int have = c.differentNames() ? held.archetypeNames(c.archetype()) : held.archetype(c.archetype());
            String label = c.differentNames() ? "different " + c.archetype() : c.archetype();
            if (have >= 1) waiting.computeIfAbsent(List.of(label, have, c.atLeast()), k -> new ArrayList<>()).add("the " + b.name() + " bundle");
        }
        for (RuleCard rc : rules) {
            Unlocks.Rule r = rc.rule();
            if (r.archetype() == null || now.containsKey(rc.cardId())) continue;
            if (Unlocks.effect(rc.start(), rc.rating(), r.tier()) == null) continue;
            // Different names (YGO-63): "1 more different Crystal Beast monster unlocks Rainbow Dragon".
            int have = r.differentNames() ? held.archetypeNames(r.archetype()) : held.archetype(r.archetype());
            if (have < 1) continue;
            String label = r.differentNames() ? "different " + r.archetype() : r.archetype();
            waiting.computeIfAbsent(List.of(label, have, r.atLeast()), k -> new ArrayList<>()).add(rc.name());
        }
        return waiting.entrySet().stream()
                .map(e -> new LockProgress((String) e.getKey().get(0), (int) e.getKey().get(1), (int) e.getKey().get(2),
                        e.getValue().stream().distinct().sorted().toList()))
                .sorted(java.util.Comparator.comparing(LockProgress::archetype).thenComparingInt(LockProgress::need))
                .toList();
    }

    /** Mid-draft bundles locked until the deck holds something (YGO-54), released by the cutoff. */
    private List<GauntletBundles.Resolved> lockedBundles(Row g) {
        if (!g.settings.bundles()) return List.of();
        return bundles.all().stream()
                .filter(b -> b.lockedUntil() != null && !b.starter() && !b.latestRelease().isAfter(g.format.tcgCutoff())).toList();
    }

    /** Locked bundles that holding {@code after} would newly unlock, as "the X bundle" (not {@code self}, the bundle being taken). */
    private static List<String> wouldUnlockBundles(List<GauntletBundles.Resolved> locked, Unlocks.Held now, Unlocks.Held after, String self) {
        return locked.stream()
                .filter(b -> !b.name().equals(self) && !now.took(b.name())
                        && Unlocks.reason(b.lockedUntil(), now) == null && Unlocks.reason(b.lockedUntil(), after) != null)
                .map(b -> "the " + b.name() + " bundle").sorted().toList();
    }

    /** The pool's tiers with this player's unlocked cards at their unlocked tier (absent: unrated). */
    private static Map<Long, Integer> withUnlocked(Map<Long, Integer> tiers, Map<Long, Unlocked> unlocked) {
        Map<Long, Integer> out = new HashMap<>(tiers);
        unlocked.forEach((id, u) -> {
            if (u.tier() == null) out.remove(id);
            else out.put(id, u.tier());
        });
        return out;
    }

    /** A Main Deck monster, from its catalog type ("Effect Monster" yes; "Fusion Monster", "XYZ Monster" no). */
    private static boolean isMainMonster(CatalogCard c) {
        String t = c.cardType() == null ? "" : c.cardType();
        return t.contains("Monster") && !t.matches(".*(Fusion|Synchro|XYZ|Xyz|Link|Token).*");
    }

    /** {@code held} with {@code c} added as unlock conditions count it: archetype, Type and kinds of monster (YGO-62). */
    private static Unlocks.Held add(Unlocks.Held held, CatalogCard c) {
        String t = c.cardType() == null ? "" : c.cardType();
        boolean extra = t.contains("Monster") && t.matches(".*(Fusion|Synchro|XYZ|Xyz|Link).*");
        Set<String> kinds = Unlocks.MonsterKinds.KINDS.stream().filter(t::contains).collect(Collectors.toSet());
        return held.add(c.name(), isMainMonster(c), extra, c.race(), kinds);
    }

    // ---- The format -----------------------------------------------------------------------------

    /** Main Deck cards released by the cutoff, of one kind (or all when {@code kind} is null), in id order. */
    private List<Long> mainDeckPool(LocalDate cutoff, CardKind kind) {
        return jdbc.sql("select id from card where tcg_date <= :c and frame_type in " + frames(kind) + " order by id")
                .param("c", cutoff).query(Long.class).list();
    }

    /** The Main Deck frame types of one kind (or all when {@code kind} is null), as an SQL list. */
    private static String frames(CardKind kind) {
        return switch (kind == null ? "ALL" : kind.name()) {
            case "MONSTER" -> "('normal', 'effect', 'ritual', 'normal_pendulum', 'effect_pendulum', 'ritual_pendulum')";
            case "SPELL" -> "('spell')";
            case "TRAP" -> "('trap')";
            default -> "('normal', 'effect', 'ritual', 'normal_pendulum', 'effect_pendulum', 'ritual_pendulum', 'spell', 'trap')";
        };
    }

    /** Catalog ids of the cards marked undraftable on the rating page: never offered (YGO-51). */
    private Set<Long> undraftableIds() {
        Set<Long> passcodes = ratings.undraftable();
        if (passcodes.isEmpty()) return Set.of();
        return new java.util.HashSet<>(jdbc.sql("select id from card where passcodes[1] in (:p)").param("p", passcodes).query(Long.class).list());
    }

    /** Catalog ids of the locked cards (YGO-54): not offered on their own until unlocked. */
    private Set<Long> lockedIds() {
        Set<Long> passcodes = ratings.locked();
        if (passcodes.isEmpty()) return Set.of();
        return new java.util.HashSet<>(jdbc.sql("select id from card where passcodes[1] in (:p)").param("p", passcodes).query(Long.class).list());
    }

    /** Value tiers ({@link CardRatings}) of the rated cards in {@link #mainDeckPool}, by card id. */
    private Map<Long, Integer> poolTiers(LocalDate cutoff, CardKind kind) {
        Map<Long, Integer> tiers = new HashMap<>();
        jdbc.sql("select id, passcodes[1] from card where tcg_date <= :c and frame_type in " + frames(kind))
                .param("c", cutoff).query((rs, n) -> Map.entry(rs.getLong(1), rs.getLong(2))).list()
                .forEach(e -> { Integer t = ratings.tier(e.getValue()); if (t != null) tiers.put(e.getKey(), t); });
        return tiers;
    }

    /**
     * A Gauntlet's format: its cutoff. There's no ban list (Theo, 2026-11-30, YGO-53): up to 3 copies of
     * any draftable card, and a card's power shows in its tier instead. Gauntlets created before still
     * have a list stored (gauntlet.ban_list_revision_id); it's no longer read, and the API's ban list
     * fields stay null.
     */
    private static Format format(LocalDate cutoff) {
        return new Format(cutoff, null, null);
    }

    /** Catalog cards by id, in the Cards page's shape (no ban status: Gauntlet has no ban list). */
    private Map<Long, CatalogCard> cards(List<Long> cardIds) {
        if (cardIds.isEmpty()) return Map.of();
        return jdbc.sql("""
                        select c.id, c.name, c.card_type, c.archetype, c.tcg_date, c.passcodes[1] as passcode, null as status,
                               c.race, c.attribute, c.level, c.rank, c.link_rating, c.atk, c.def
                        from card c where c.id in (:ids)""")
                .param("ids", cardIds)
                .query((rs, n) -> new CatalogCard(rs.getLong("id"), rs.getString("name"), rs.getString("card_type"),
                        rs.getString("archetype"), rs.getObject("tcg_date", LocalDate.class), rs.getLong("passcode"),
                        rs.getString("status"), rs.getString("race"), rs.getString("attribute"), (Integer) rs.getObject("level"),
                        (Integer) rs.getObject("rank"), (Integer) rs.getObject("link_rating"), (Integer) rs.getObject("atk"),
                        (Integer) rs.getObject("def")))
                .list().stream().collect(Collectors.toMap(CatalogCard::cardId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    // ---- Rows and access ------------------------------------------------------------------------

    /** {@code seed}: the Gauntlet's own, for draws shared by its players (fair starters, YGO-72); null before V42. */
    record Row(long id, long ownerId, String ownerName, String name, Format format,
               GauntletSettings settings, String joinCode, Status status, Instant createdAt, Instant endedAt, Long seed,
               Instant archivedAt) {}

    private record Player(long id, long seed, Instant finishedAt) {}

    /** The Gauntlet, to change: the caller plays in it and it isn't archived; 404 otherwise (as for leagues). */
    Row require(String gauntletId, CurrentUser user) {
        return load(member(gauntletId, user)).filter(g -> g.archivedAt() == null).orElseThrow(GauntletService::notFound);
    }

    /** The Gauntlet, to read: the caller plays in it, archived or not (YGO-80: its players see a deleted one read-only). */
    Row requireReadable(String gauntletId, CurrentUser user) {
        return load(member(gauntletId, user)).orElseThrow(GauntletService::notFound);
    }

    private long member(String gauntletId, CurrentUser user) {
        long id = ids.decode(PublicIdType.GAUNTLET, gauntletId).orElseThrow(GauntletService::notFound);
        if (playerId(id, user.userId()).isEmpty()) throw notFound();
        return id;
    }

    private Row byCode(String code) {
        Long id = jdbc.sql("select id from gauntlet where join_code = :c and archived_at is null").param("c", code).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This invite link isn't valid"));
        return load(id).orElseThrow();
    }

    private Optional<Row> load(long id) {
        return jdbc.sql("""
                        select g.id, g.owner_user_id, o.display_name as owner_name, g.name, g.tcg_cutoff,
                               g.settings::text as settings, g.join_code, g.status, g.created_at, g.ended_at, g.seed, g.archived_at
                        from gauntlet g join app_user o on o.id = g.owner_user_id where g.id = :id""")
                .param("id", id)
                .query((rs, n) -> {
                    return new Row(rs.getLong("id"), rs.getLong("owner_user_id"), rs.getString("owner_name"), rs.getString("name"),
                            format(rs.getObject("tcg_cutoff", LocalDate.class)), settings(rs.getString("settings")),
                            rs.getString("join_code"), Status.valueOf(rs.getString("status")), instant(rs, "created_at"),
                            instant(rs, "ended_at"), (Long) rs.getObject("seed"), instant(rs, "archived_at"));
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
