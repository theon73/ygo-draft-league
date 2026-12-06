package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.NewTurn;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.Win;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One running duel, as the host sees it: {@link #advance()} runs the core until someone must answer, {@link #answer}
 * gives that answer, and the duel ends with a {@link Win}. Started by {@link DuelEngine#start}.
 * <p>
 * Players in messages are <b>seats</b> (0 goes first); {@link #seatOf} and {@link #playerAt} map them to the spec's
 * players. Not thread-safe: one thread at a time.
 */
public final class EngineDuel implements AutoCloseable {

    private final Duel duel;
    private final int[] playerAt;
    private Prompt prompt, lastPrompt;
    private Win result;
    private int turn;
    private boolean closed;

    EngineDuel(Duel duel, int[] playerAt) {
        this.duel = duel;
        this.playerAt = playerAt.clone();
    }

    /**
     * Runs the duel until a player must answer or it ends, and returns what happened on the way, the prompt last.
     * Does nothing (an empty list) while a prompt waits for its answer.
     */
    public List<Message> advance() {
        if (closed) throw new IllegalStateException("the duel is closed");
        List<Message> out = new ArrayList<>();
        while (prompt == null && result == null) {
            int status = duel.process();
            for (Duel.Message raw : duel.messages()) {
                Message m = MessageParser.parse(raw.type(), raw.body());
                out.add(m);
                switch (m) {
                    case Win w -> result = w;
                    case NewTurn t -> turn++;
                    case Prompt p -> prompt = lastPrompt = p;
                    case Retry r -> prompt = lastPrompt;   // the core waits again without repeating the prompt
                    default -> {}
                }
            }
            if (status == Ocg.STATUS_END && result == null)
                throw new IllegalStateException("the core ended the duel without a winner");
            if (status == Ocg.STATUS_AWAITING && prompt == null)
                throw new IllegalStateException("the core is waiting for an answer but sent no prompt");
        }
        return out;
    }

    /**
     * Answers the waiting prompt ({@link Answers} encodes one) and advances. If the core refuses the answer, the
     * messages hold a {@link Retry} and the same prompt waits again.
     */
    public List<Message> answer(byte[] answer) {
        if (closed) throw new IllegalStateException("the duel is closed");
        if (prompt == null) throw new IllegalStateException("no prompt is waiting for an answer");
        duel.respond(answer);
        prompt = null;
        return advance();
    }

    /** The prompt waiting for an answer, if any. */
    public Optional<Prompt> prompt() {
        return Optional.ofNullable(prompt);
    }

    /** How the duel ended, once it has. */
    public Optional<Win> result() {
        return Optional.ofNullable(result);
    }

    public boolean finished() {
        return result != null;
    }

    /** Turns started so far (1 during the first turn). */
    public int turn() {
        return turn;
    }

    /** The seat (0 goes first) of the spec's player 0 or 1. */
    public int seatOf(int player) {
        return playerAt[0] == player ? 0 : 1;
    }

    /** The spec's player in a seat. */
    public int playerAt(int seat) {
        return playerAt[seat];
    }

    /** How many cards a seat has in a location (the core's {@code LOCATION_*} bits). */
    public int count(int seat, int location) {
        return duel.count(seat, location);
    }

    /** Lua errors the core logged (a card script's bug); the duel goes on regardless. */
    public List<String> scriptErrors() {
        return List.copyOf(duel.errors);
    }

    /** Frees the core's memory for this duel. Every duel must be closed. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        duel.close();
    }
}
