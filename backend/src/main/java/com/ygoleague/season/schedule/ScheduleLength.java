package com.ygoleague.season.schedule;

import com.ygoleague.competition.RoundRobinSchedule;
import com.ygoleague.competition.RoundRobinSchedule.Pairing;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Lengthens or shortens a drawn round-robin when a commissioner changes how many times each pair meets
 * mid-league (YGO-180). The schedule's draw (its recorded player order) stays: the same order gives the
 * same rounds, and a longer round-robin's first rounds are the shorter one's ({@link RoundRobinSchedule}),
 * so added cycles are appended after the last week and removed ones come off the end. The caller has
 * checked that the weeks it removes are untouched (not begun, no result).
 *
 * <p>Only the database: the rules service calls it, so it can't depend on the rules.
 */
@Component
public class ScheduleLength {

    private final JdbcClient jdbc;

    public ScheduleLength(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Makes the drawn schedule {@code cycles} cycles long; does nothing if the league has no schedule yet. */
    public void resize(long seasonId, int cycles) {
        Long stage = jdbc.sql("select id from stage where season_id = :s and kind = 'REGULAR'").param("s", seasonId)
                .query(Long.class).optional().orElse(null);
        if (stage == null) return;
        Long[] order = jdbc.sql("select player_order from schedule_draw where stage_id = :st order by drawn_at desc, id desc limit 1")
                .param("st", stage).query((rs, n) -> (Long[]) rs.getArray(1).getArray()).optional().orElse(null);
        if (order == null) return;
        List<List<Pairing<Long>>> rounds = RoundRobinSchedule.rounds(Arrays.asList(order), cycles);
        int last = jdbc.sql("select coalesce(max(week), 0) from season_match where stage_id = :st").param("st", stage)
                .query(Integer.class).single();
        if (rounds.size() < last) {
            jdbc.sql("delete from season_match where stage_id = :st and week > :w").param("st", stage).param("w", rounds.size()).update();
        }
        for (int r = last; r < rounds.size(); r++) {
            for (Pairing<Long> p : rounds.get(r)) {
                jdbc.sql("""
                                insert into season_match (season_id, stage_id, week, round, player_a_id, player_b_id)
                                values (:s, :st, :w, :w, :a, :b)""")
                        .param("s", seasonId).param("st", stage).param("w", r + 1).param("a", p.a())
                        .param("b", p.b(), java.sql.Types.BIGINT).update();
            }
        }
    }
}
