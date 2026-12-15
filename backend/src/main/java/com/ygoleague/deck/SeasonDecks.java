package com.ygoleague.deck;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.banlist.BanStatus;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.deck.DeckCheck.Limit;
import com.ygoleague.deck.DeckCheck.Why;
import com.ygoleague.league.LeagueService;
import com.ygoleague.season.Season;
import com.ygoleague.season.SeasonAccess;
import com.ygoleague.season.SeasonAccess.SeasonRef;
import com.ygoleague.season.SeasonRepository;
import com.ygoleague.season.SeasonStatus;
import com.ygoleague.season.rules.SeasonRulesDocument;
import com.ygoleague.season.rules.SeasonRulesService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decks built for a league season (YGO-133, docs/deck-editor-plan.md): the season's rules as a deck sees them. A deck's
 * format can name one season, pinned (Theo, 2026-12-08: seasons have their own rules and drafts, so a deck never moves to
 * a new season on its own). Every read goes through {@link SeasonAccess#member}: a season of a league you've left is
 * as good as gone.
 */
@Service
public class SeasonDecks {

    /** A season you can build a deck for: every season of every league you're in. {@code current}: the league opens on it. */
    public record SeasonChoice(String leagueId, String league, String seasonId, String name, SeasonStatus status,
                               boolean player, boolean current) {}

    /**
     * A season's rules for deckbuilding, as the editor's search and live check use them.
     *
     * @param pool        the cards in the season's pool now (dated cards, exceptions; not removed ones)
     * @param limits      pool cards allowed other than 3 copies, and why: the season's list, a soft ban (0), or a house limit
     * @param banStatuses the season's list's statuses of pool cards, for the badges
     * @param player      whether you play in the season; if not, {@code mine} is empty and ownership isn't checked
     * @param mine        the cards you may play: your roster and the shared cards (YGO-174)
     * @param others      cards on other players' rosters, with their names
     */
    public record DeckRules(String leagueId, String league, String seasonId, String season, SeasonStatus status, String banList,
                            boolean player, List<Long> pool, Map<Long, Limit> limits, Map<Long, BanStatus> banStatuses,
                            List<Long> mine, Map<Long, String> others) {}

    private final SeasonAccess access;
    private final SeasonRulesService rules;
    private final SeasonRepository seasons;
    private final PublicIds ids;
    private final JdbcClient jdbc;
    private final com.ygoleague.league.LeagueMemberRepository members;

    public SeasonDecks(SeasonAccess access, SeasonRulesService rules, SeasonRepository seasons, PublicIds ids, JdbcClient jdbc,
                       com.ygoleague.league.LeagueMemberRepository members) {
        this.members = members;
        this.access = access;
        this.rules = rules;
        this.seasons = seasons;
        this.ids = ids;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public DeckRules rules(String leagueId, String seasonId, CurrentUser user) {
        return rulesOf(access.member(leagueId, seasonId, user));
    }

    /** The seasons of your leagues, by league name, each league's newest first. */
    @Transactional(readOnly = true)
    public List<SeasonChoice> seasons(CurrentUser user) {
        record Row(long leagueId, String league, long memberId) {}
        List<Row> leagues = jdbc.sql("""
                        select g.id, g.name, m.id from league_member m join league g on g.id = m.league_id
                        where m.user_id = :u order by lower(g.name), g.id""")
                .param("u", user.userId())
                .query((rs, n) -> new Row(rs.getLong(1), rs.getString(2), rs.getLong(3))).list();
        List<SeasonChoice> out = new java.util.ArrayList<>();
        for (Row l : leagues) {
            List<Season> all = seasons.findByLeagueIdOrderByCreatedAtDesc(l.leagueId);
            Long current = LeagueService.current(all).map(Season::getId).orElse(null);
            Set<Long> playing = Set.copyOf(jdbc.sql("select season_id from season_player where league_member_id = :m")
                    .param("m", l.memberId).query(Long.class).list());
            String leagueId = ids.encode(PublicIdType.LEAGUE, l.leagueId);
            for (Season s : all) {
                out.add(new SeasonChoice(leagueId, l.league, ids.encode(PublicIdType.SEASON, s.getId()), s.getName(), s.getStatus(),
                        playing.contains(s.getId()), s.getId().equals(current)));
            }
        }
        return out;
    }

    /** A season by its internal id, if you can see it (you're in its league); empty otherwise. */
    @Transactional(readOnly = true)
    public Optional<SeasonRef> ref(long seasonId, CurrentUser user) {
        Optional<Season> season = seasons.findById(seasonId);
        // Asked first rather than catching access's 404, which could mark the caller's transaction for rollback.
        boolean member = season.isPresent() && jdbc.sql("select exists (select 1 from league_member where league_id = :l and user_id = :u)")
                .param("l", season.get().getLeague().getId()).param("u", user.userId()).query(Boolean.class).single();
        if (!member) return Optional.empty();
        return Optional.of(access.member(ids.encode(PublicIdType.LEAGUE, season.get().getLeague().getId()),
                ids.encode(PublicIdType.SEASON, seasonId), user));
    }

    /** A season you can see by its public ids, as its internal id (404 if not). */
    @Transactional(readOnly = true)
    public long require(String leagueId, String seasonId, CurrentUser user) {
        return access.member(leagueId, seasonId, user).season().getId();
    }

    /**
     * The season the league opens on, when it's newer than {@code season}: a pinned deck's hint that a new season has
     * started (it never moves on its own). Empty when {@code season} is the current one or newer.
     */
    public Optional<Season> newer(Season season) {
        List<Season> all = seasons.findByLeagueIdOrderByCreatedAtDesc(season.getLeague().getId());
        return LeagueService.current(all)
                .filter(c -> !c.getId().equals(season.getId()) && c.getCreatedAt().isAfter(season.getCreatedAt()));
    }

    /** A season deck's defaults in the duel lobby: the season's cutoff, and its list when that's an official one. */
    public record DuelFormat(java.time.LocalDate cutoff, Long officialList) {}

    /**
     * {@link DuelFormat} for one of your season decks, if you're still in the season's league. Read for the deck's owner
     * only (the lobby lists your own decks), so a membership check stands in for {@link SeasonAccess}.
     */
    @Transactional(readOnly = true)
    public Optional<DuelFormat> duelFormat(long seasonId, long userId) {
        Optional<Season> season = seasons.findById(seasonId).filter(s -> jdbc.sql(
                        "select exists (select 1 from league_member where league_id = :l and user_id = :u)")
                .param("l", s.getLeague().getId()).param("u", userId).query(Boolean.class).single());
        return season.map(s -> {
            SeasonRulesDocument.FormatRules f = rules.latest(s).format();
            Long official = f.banListRevisionId() == null ? null : jdbc.sql("""
                            select l.id from ban_list_revision r join ban_list l on l.id = r.ban_list_id
                            where r.id = :r and l.official_key is not null""")
                    .param("r", f.banListRevisionId()).query(Long.class).optional().orElse(null);
            return new DuelFormat(f.tcgCutoff(), official);
        });
    }

    public DeckRules rulesOf(SeasonRef ref) {
        Season season = ref.season();
        long s = season.getId();
        Long revision = rules.latest(season).format().banListRevisionId();
        String banList = revision == null ? null : jdbc.sql("""
                        select l.name from ban_list_revision r join ban_list l on l.id = r.ban_list_id where r.id = :r""")
                .param("r", revision).query(String.class).optional().orElse(null);
        List<Long> pool = jdbc.sql("select card_id from pool_card where season_id = :s and removed_in_week is null order by card_id")
                .param("s", s).query(Long.class).list();

        Map<Long, Limit> limits = new HashMap<>();
        Map<Long, BanStatus> statuses = new HashMap<>();
        jdbc.sql("""
                        select p.card_id, p.soft_banned, p.max_playable, b.status
                        from pool_card p left join ban_list_entry b on b.revision_id = :rev and b.card_id = p.card_id
                        where p.season_id = :s and p.removed_in_week is null
                          and (p.soft_banned or p.max_playable is not null or b.status is not null)""")
                .param("s", s).param("rev", revision, java.sql.Types.BIGINT)
                .query((rs, n) -> {
                    long card = rs.getLong(1);
                    Integer override = (Integer) rs.getObject(3);
                    BanStatus status = rs.getString(4) == null ? null : BanStatus.valueOf(rs.getString(4));
                    if (status != null) statuses.put(card, status);
                    Limit limit = rs.getBoolean(2) ? new Limit(0, Why.SOFT_BANNED)
                            : override != null ? new Limit(override, Why.LEAGUE_LIMIT)
                            : status != null ? new Limit(status.maxCopies(), Why.valueOf(status.name()))
                            : null;
                    if (limit != null) limits.put(card, limit);
                    return card;
                })
                .list();

        Long me = jdbc.sql("select id from season_player where season_id = :s and league_member_id = :m")
                .param("s", s).param("m", ref.me().getId()).query(Long.class).optional().orElse(null);
        // Your roster, plus the shared cards (YGO-174): everyone may play those without holding them.
        List<Long> mine = me == null ? List.of() : jdbc.sql("""
                        select card_id from card_holding where season_id = :s and season_player_id = :p
                        union
                        select card_id from pool_card where season_id = :s and removed_in_week is null and shared
                        order by card_id""")
                .param("s", s).param("p", me).query(Long.class).list();
        Set<Long> mineSet = Set.copyOf(mine);
        Map<Long, String> others = new TreeMap<>();
        jdbc.sql("""
                        select h.card_id, string_agg(m.display_name, ', ' order by sp.seat) from card_holding h
                        join season_player sp on sp.id = h.season_player_id join league_member m on m.id = sp.league_member_id
                        where h.season_id = :s and h.season_player_id is distinct from :p group by h.card_id""")
                .param("s", s).param("p", me, java.sql.Types.BIGINT)
                .query((rs, n) -> {
                    if (!mineSet.contains(rs.getLong(1))) others.put(rs.getLong(1), rs.getString(2));
                    return null;
                })
                .list();
        return new DeckRules(ids.encode(PublicIdType.LEAGUE, season.getLeague().getId()), season.getLeague().getName(),
                ids.encode(PublicIdType.SEASON, s), season.getName(), season.getStatus(), banList, me != null, pool, limits,
                statuses, mine, others);
    }

    /**
     * The season's rules for {@link DeckCheck} as one of its members sees them (YGO-192: checking a player's deck for a
     * league game, whoever's turn it is to act); empty if the user isn't in the league.
     */
    @Transactional(readOnly = true)
    public Optional<DeckCheck.SeasonRules> rulesFor(long seasonId, long userId) {
        Season season = seasons.findById(seasonId).orElseThrow();
        return members.findByLeagueIdAndUserId(season.getLeague().getId(), userId)
                .map(m -> checkRules(rulesOf(new SeasonRef(m, season, false))));
    }

    /** The rules for {@link DeckCheck}: ownership only for a player in the season. */
    public static DeckCheck.SeasonRules checkRules(DeckRules r) {
        return new DeckCheck.SeasonRules(r.season(), Set.copyOf(r.pool()), r.limits(), r.player() ? Set.copyOf(r.mine()) : null,
                r.others());
    }
}
