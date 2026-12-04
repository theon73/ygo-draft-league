package com.ygoleague.gauntlet;

import com.ygoleague.auth.CurrentUser;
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

    /** One row of the ladder: players with at least one game. {@code rating} is rounded. */
    public record Row(int rank, String name, Long avatarPasscode, boolean you, int rating, int games, int won, int lost, boolean provisional) {}

    public record LadderView(List<Row> rows, int start, int provisionalGames) {}

    private final JdbcClient jdbc;

    public GauntletLadder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Every confirmed sitting, as Elo reads it: by user, with the decks' scores when reported. */
    @Transactional(readOnly = true)
    public Elo.Ladder replay() {
        List<Elo.Sitting> sittings = jdbc.sql("""
                        select m.id, pa.user_id, pb.user_id, r.games_a, r.games_b, m.score_a::float8, m.score_b::float8, m.created_at
                        from gauntlet_match m
                        join gauntlet_match_report r on r.match_id = m.id and r.status = 'CONFIRMED'
                        join gauntlet_player pa on pa.id = m.player_a_id
                        join gauntlet_player pb on pb.id = m.player_b_id""")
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
        List<Row> rows = new ArrayList<>();
        int rank = 0;
        Integer previous = null;
        for (int i = 0; i < sorted.size(); i++) {
            U u = sorted.get(i);
            Elo.Rating r = ratings.get(u.id());
            int rating = (int) Math.round(r.rating());
            if (previous == null || rating != previous) rank = i + 1;   // ties share a rank
            previous = rating;
            rows.add(new Row(rank, u.name(), u.avatar(), u.id() == user.userId(), rating, r.games(), r.won(), r.lost(), r.provisional()));
        }
        return new LadderView(rows, (int) Elo.START, Elo.PROVISIONAL_GAMES);
    }
}
