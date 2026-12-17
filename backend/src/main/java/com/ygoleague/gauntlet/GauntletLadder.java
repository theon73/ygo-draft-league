package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.friend.Friends;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Gauntlet Elo ladder (YGO-78): {@link Elo} replayed over every confirmed result in every Gauntlet, archived ones
 * included, whatever the preset (Theo, 2026-12-03). Worked out on each read, never stored.
 */
@Service
public class GauntletLadder {

    /**
     * One row of the ladder: players with at least one game. {@code rating} is rounded; {@code userId} opens their history
     * (YGO-79); {@code friend}: the viewer's friend, for the friends-only view (YGO-81).
     */
    public record Row(int rank, String userId, String name, Long avatarPasscode, boolean you, int rating, int games, int won, int lost,
                      boolean provisional, boolean friend) {}

    /**
     * One confirmed result in a player's history (YGO-79), from their side, newest first. {@code gauntletId} and
     * {@code gauntlet} are set only for a Gauntlet the viewer plays in, archived or not (others are private);
     * {@code change} and {@code ratingAfter} are rounded.
     */
    public record HistoryEntry(Instant at, String gauntletId, String gauntlet, String opponentId, String opponent, Long opponentAvatar,
                               int won, int lost, Double deckScore, Double opponentDeckScore, int change, int ratingAfter, int opponentRatingAfter) {}

    /**
     * A player's ladder history (YGO-79): their rating now, best, and every result that moved it. {@code friend} is the
     * viewer's relation to them and whether they may ask them to be friends (YGO-81).
     */
    public record HistoryView(String userId, String name, Long avatarPasscode, boolean you, Integer rating, boolean provisional, int games,
                              int won, int lost, Integer peak, Integer rank, int start, List<HistoryEntry> entries, Friends.Status friend) {}

    public record LadderView(List<Row> rows, int start, int provisionalGames) {}

    private final JdbcClient jdbc;
    private final PublicIds ids;
    private final Friends friends;

    public GauntletLadder(JdbcClient jdbc, PublicIds ids, Friends friends) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.friends = friends;
    }

    /** Every confirmed sitting, as Elo reads it: by user, with the decks' scores when reported. */
    @Transactional(readOnly = true)
    public Elo.Ladder replay() {
        List<Elo.Sitting> sittings = jdbc.sql("""
                        select m.id, pa.user_id, pb.user_id, r.games_a, r.games_b, m.score_a::float8, m.score_b::float8, m.created_at
                        from gauntlet_match m
                        join gauntlet_match_report r on r.match_id = m.id and r.status = 'CONFIRMED'
                        join gauntlet_player pa on pa.id = m.player_a_id
                        join gauntlet_player pb on pb.id = m.player_b_id
                        where not m.against_bot""")   // YGO-212: games against the bot never count
                .query((rs, n) -> new Elo.Sitting(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4), rs.getInt(5),
                        (Double) rs.getObject(6), (Double) rs.getObject(7), rs.getTimestamp(8).toInstant()))
                .list();
        return Elo.replay(sittings);
    }

    @Transactional(readOnly = true)
    public LadderView ladder(CurrentUser user) {
        Map<Long, Elo.Rating> ratings = replay().ratings();
        record U(long id, String name, Long avatar) {}
        List<U> users = ratings.isEmpty() ? List.of() : jdbc.sql("select id, display_name, avatar_passcode from app_user where id in (:ids)")
                .param("ids", ratings.keySet()).query((rs, n) -> new U(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3))).list();
        List<U> sorted = new ArrayList<>(users);
        sorted.sort(Comparator.comparingDouble((U u) -> -ratings.get(u.id()).rating()).thenComparing(U::name, String.CASE_INSENSITIVE_ORDER));
        Set<Long> friendIds = friends.friendIds(user.userId());
        List<Row> rows = new ArrayList<>();
        int rank = 0;
        Integer previous = null;
        for (int i = 0; i < sorted.size(); i++) {
            U u = sorted.get(i);
            Elo.Rating r = ratings.get(u.id());
            int rating = (int) Math.round(r.rating());
            if (previous == null || rating != previous) rank = i + 1;   // ties share a rank
            previous = rating;
            rows.add(new Row(rank, ids.encode(PublicIdType.USER, u.id()), u.name(), u.avatar(), u.id() == user.userId(), rating, r.games(), r.won(), r.lost(), r.provisional(),
                    friendIds.contains(u.id())));
        }
        return new LadderView(rows, (int) Elo.START, Elo.PROVISIONAL_GAMES);
    }

    /** A player's history: every confirmed result they played, newest first, with the rating it left them on. */
    @Transactional(readOnly = true)
    public HistoryView history(String userPublicId, CurrentUser viewer) {
        long userId = ids.decode(PublicIdType.USER, userPublicId).orElseThrow(GauntletLadder::noSuchPlayer);
        record U(String name, Long avatar) {}
        U u = jdbc.sql("select display_name, avatar_passcode from app_user where id = :u").param("u", userId)
                .query((rs, n) -> new U(rs.getString(1), (Long) rs.getObject(2))).optional().orElseThrow(GauntletLadder::noSuchPlayer);
        Elo.Ladder ladder = replay();
        Elo.Rating r = ladder.ratings().get(userId);

        List<Elo.Sitting> mine = ladder.order().stream().filter(x -> x.userA() == userId || x.userB() == userId).toList();
        // Where each result was played, and whether the viewer may see that Gauntlet; and the opponents' names.
        record Where(long gauntletId, String name) {}
        Map<Long, Where> where = new HashMap<>();
        Set<Long> viewerIn = new HashSet<>();
        Map<Long, U> people = new HashMap<>();
        if (!mine.isEmpty()) {
            jdbc.sql("""
                            select m.id, g.id, g.name from gauntlet_match m join gauntlet g on g.id = m.gauntlet_id
                            where m.id in (:m)""")
                    .param("m", mine.stream().map(Elo.Sitting::id).toList())
                    .query((rs, n) -> Map.entry(rs.getLong(1), new Where(rs.getLong(2), rs.getString(3))))
                    .list().forEach(e -> where.put(e.getKey(), e.getValue()));
            viewerIn.addAll(jdbc.sql("select gauntlet_id from gauntlet_player where user_id = :u").param("u", viewer.userId())
                    .query(Long.class).list());
            Set<Long> opponents = new HashSet<>();
            mine.forEach(x -> opponents.add(x.userA() == userId ? x.userB() : x.userA()));
            jdbc.sql("select id, display_name, avatar_passcode from app_user where id in (:ids)").param("ids", opponents)
                    .query((rs, n) -> Map.entry(rs.getLong(1), new U(rs.getString(2), (Long) rs.getObject(3))))
                    .list().forEach(e -> people.put(e.getKey(), e.getValue()));
        }
        List<HistoryEntry> entries = new ArrayList<>();
        double peak = Elo.START;
        for (Elo.Sitting x : mine) {
            boolean a = x.userA() == userId;
            long opp = a ? x.userB() : x.userA();
            double change = ladder.changeA().get(x.id()) * (a ? 1 : -1);
            double[] after = ladder.after().get(x.id());
            double mineAfter = a ? after[0] : after[1];
            peak = Math.max(peak, mineAfter);
            Where w = where.get(x.id());
            // Archived ones too since YGO-80: their players can still open them, read-only.
            boolean visible = w != null && viewerIn.contains(w.gauntletId());
            U o = people.get(opp);
            entries.add(new HistoryEntry(x.at(), visible ? ids.encode(PublicIdType.GAUNTLET, w.gauntletId()) : null, visible ? w.name() : null,
                    ids.encode(PublicIdType.USER, opp), o == null ? "?" : o.name(), o == null ? null : o.avatar(),
                    a ? x.gamesA() : x.gamesB(), a ? x.gamesB() : x.gamesA(), a ? x.deckA() : x.deckB(), a ? x.deckB() : x.deckA(),
                    (int) Math.round(change), (int) Math.round(mineAfter), (int) Math.round(a ? after[1] : after[0])));
        }
        java.util.Collections.reverse(entries);
        Integer rank = null;
        if (r != null) {
            int rating = (int) Math.round(r.rating());
            rank = 1 + (int) ladder.ratings().values().stream().filter(o -> Math.round(o.rating()) > rating).count();
        }
        return new HistoryView(userPublicId, u.name(), u.avatar(), userId == viewer.userId(), r == null ? null : (int) Math.round(r.rating()),
                r != null && r.provisional(), r == null ? 0 : r.games(), r == null ? 0 : r.won(), r == null ? 0 : r.lost(),
                r == null ? null : (int) Math.round(peak), rank, (int) Elo.START, entries, friends.status(viewer.userId(), userId));
    }

    private static ResponseStatusException noSuchPlayer() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such player");
    }
}
