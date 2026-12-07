package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.api.DuelSpec;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The duels and their answer logs (schema {@code duel}, V1__duels.sql). Answers are only ever appended; a whole duel
 * can be erased when its players delete it.
 */
@Repository
public class DuelStore {

    public enum Status { ACTIVE, FINISHED, VOID }

    public record Row(UUID id, DuelSpec spec, Status status, DuelResult result, int answers) {}

    private final JdbcClient db;
    private final JsonMapper json;

    public DuelStore(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional
    public void create(UUID id, DuelSpec spec, List<LiveDuel.Logged> answers) {
        db.sql("insert into duel.duel (id, spec, status) values (?, ?::jsonb, 'ACTIVE')")
                .params(id, json.writeValueAsString(spec)).update();
        append(id, answers);
    }

    public Optional<Row> find(UUID id) {
        return db.sql("select id, spec::text, status, result::text, answers from duel.duel where id = ?").param(id)
                .query((rs, n) -> new Row(rs.getObject(1, UUID.class), json.readValue(rs.getString(2), DuelSpec.class),
                        Status.valueOf(rs.getString(3)),
                        rs.getString(4) == null ? null : json.readValue(rs.getString(4), DuelResult.class), rs.getInt(5)))
                .optional();
    }

    public List<LiveDuel.Logged> answers(UUID id) {
        return db.sql("select seq, player, answer from duel.duel_answer where duel_id = ? order by seq").param(id)
                .query((rs, n) -> new LiveDuel.Logged(rs.getInt(1), rs.getInt(2), rs.getBytes(3))).list();
    }

    /**
     * Appends answers in one transaction. The primary key (duel, seq) refuses an answer logged twice, so two service
     * instances can't both write one duel.
     */
    @Transactional
    public void append(UUID id, List<LiveDuel.Logged> answers) {
        if (answers.isEmpty()) return;
        for (LiveDuel.Logged a : answers)
            db.sql("insert into duel.duel_answer (duel_id, seq, player, answer) values (?, ?, ?, ?)")
                    .params(id, a.seq(), a.player(), a.answer()).update();
        db.sql("update duel.duel set answers = ?, updated_at = now() where id = ?")
                .params(answers.getLast().seq() + 1, id).update();
    }

    public void finish(UUID id, DuelResult result) {
        db.sql("update duel.duel set status = 'FINISHED', result = ?::jsonb, updated_at = now() where id = ? and status = 'ACTIVE'")
                .params(json.writeValueAsString(result), id).update();
    }

    /** Erases a duel and its answers (YGO-113: a player deleted it). False if there was none. */
    public boolean delete(UUID id) {
        return db.sql("delete from duel.duel where id = ?").param(id).update() > 0;   // answers go with it (cascade)
    }

    /** The log can't be replayed any more; the duel can't go on. */
    public void voidDuel(UUID id) {
        db.sql("update duel.duel set status = 'VOID', updated_at = now() where id = ? and status = 'ACTIVE'").param(id).update();
    }
}
