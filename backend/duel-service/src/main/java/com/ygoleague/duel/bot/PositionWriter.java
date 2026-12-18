package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * Training data for the learned bot's model (YGO-232, Phase 1; design doc "One generation"): positions from duels, each
 * described from one seat ({@link BoardFeatures}) and labelled with how the duel ended for that seat.
 * <p>
 * A position is a decision the learned bot will search: the seat's own Main Phase, no chain going, two or more
 * options. About one in {@code sample} is kept, chosen by the duel's seed, so one long duel doesn't crowd the data and a
 * run writes the same rows every time.
 * <p>
 * <b>Files.</b> {@code <out>.f32}: rows of little-endian 32-bit floats, {@code duel, player, turn, label, group, deck,
 * opponent-deck, values-score} then the description ({@code group}: {@link #GROUPS}; {@code deck}: the row player's bot
 * deck, an index into the header's {@code decks}, or -1; {@code values-score}: the search spike's judge of the board,
 * {@link BoardFeatures#valuesScore}, the bar the model must beat); {@code <out>.json}: the column names, the row width and count. In Python:
 * {@code np.fromfile("x.f32", "<f4").reshape(-1, width)}. The label is 1 for a win, 0 for a loss, 0.5 for a draw;
 * duels stopped unfinished (a loop) write nothing. Hold out whole duels (the {@code duel} column), never single rows.
 */
public final class PositionWriter implements AutoCloseable {

    static final List<String> LEADING = List.of("duel", "player", "turn", "label", "group", "deck", "opponent-deck",
            "values-score");

    /**
     * What kind of duel a row comes from (YGO-233: gate G1 is judged on random decks and on bot decks apart): its
     * {@code group} column indexes this list.
     */
    public static final List<String> GROUPS = List.of("other", "random-pool", "gauntlet", "bot-deck", "people");

    private final Path out;
    private final OutputStream rows;
    private final int sample;
    private final List<String> decks;
    private long written, duels;

    /**
     * @param out    the files' path without extension
     * @param sample keep about one position in this many (1: all)
     */
    public PositionWriter(Path out, int sample) {
        this(out, sample, List.of());
    }

    /** {@link #PositionWriter(Path, int)}, naming the bot decks the {@code deck} columns index. */
    public PositionWriter(Path out, int sample, List<String> decks) {
        this.out = out;
        this.sample = Math.max(1, sample);
        this.decks = List.copyOf(decks);
        try {
            if (out.getParent() != null) Files.createDirectories(out.getParent());
            rows = new BufferedOutputStream(Files.newOutputStream(Path.of(out + ".f32")), 1 << 20);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The columns of each row, in order. */
    public static List<String> columns() {
        List<String> c = new ArrayList<>(LEADING);
        c.addAll(BoardFeatures.names());
        return c;
    }

    /** A recorder for duel {@code index} of a run: pass it to {@link BotDuel#play}, then {@link #write} its outcome. */
    public Duel duel(int index, DuelSpec spec, Cards cards) {
        return duel(index, spec, cards, 0, new int[]{-1, -1});
    }

    /** {@link #duel(int, DuelSpec, Cards)} of a kind ({@link #GROUPS}), with each player's bot deck (-1: none). */
    public Duel duel(int index, DuelSpec spec, Cards cards, int group, int[] decks) {
        return new Duel(index, spec, cards, sample, group, decks);
    }

    /** One duel's positions, kept until it ends. */
    public static final class Duel implements BotDuel.Recorder {
        private final int index;
        private final BoardFeatures[] seats = new BoardFeatures[2];
        private final SplittableRandom pick;
        private final int sample;
        private final List<float[]> kept = new ArrayList<>();
        private final List<int[]> keys = new ArrayList<>();
        private final int group;
        private final int[] decks;

        Duel(int index, DuelSpec spec, Cards cards, int sample, int group, int[] decks) {
            this.index = index;
            this.sample = sample;
            this.group = group;
            this.decks = decks.clone();
            this.pick = new SplittableRandom(spec.seed() * 1_000_003L + index);
            for (int p = 0; p < 2; p++) seats[p] = BoardFeatures.forSeat(spec, p, CardTags.shipped(), cards);
        }

        @Override
        public void asked(int player, Prompt prompt, Board board) {
            seats[player].see(board);
            if (!searched(prompt, board)) return;
            if (pick.nextInt(sample) != 0) return;
            kept.add(seats[player].describe(board));
            keys.add(new int[]{player, board.turn(), seats[player].valuesScore(board)});
        }

        /** A decision the learned bot will search (design doc, v1): its own Main Phase, no chain, two or more options. */
        static boolean searched(Prompt prompt, Board board) {
            return prompt instanceof SelectIdleCmd m && board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2)
                    && board.chain().isEmpty() && SearchBot.options(m).size() >= 2;
        }

        int positions() {
            return kept.size();
        }
    }

    /** Writes a finished duel's positions with their labels from {@code outcome}; an unfinished duel writes none. */
    public void write(Duel d, BotDuel.Outcome outcome) {
        write(d, outcome.finished(), outcome.winner());
    }

    /**
     * Writes a duel's positions: {@code winner} the spec's player who won, -1 for a draw; an unfinished duel writes
     * none.
     */
    public synchronized void write(Duel d, boolean finished, int winner) {
        duels++;
        if (!finished) return;
        try {
            for (int i = 0; i < d.kept.size(); i++) {
                int player = d.keys.get(i)[0];
                float label = winner < 0 ? 0.5f : winner == player ? 1f : 0f;
                float[] f = d.kept.get(i);
                ByteBuffer b = ByteBuffer.allocate(4 * (LEADING.size() + f.length)).order(ByteOrder.LITTLE_ENDIAN);
                b.putFloat(d.index).putFloat(player).putFloat(d.keys.get(i)[1]).putFloat(label).putFloat(d.group)
                        .putFloat(d.decks[player]).putFloat(d.decks[1 - player]).putFloat(d.keys.get(i)[2]);
                for (float x : f) b.putFloat(x);
                rows.write(b.array());
                written++;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized long written() {
        return written;
    }

    /** Finishes the rows file and writes the header beside it. */
    @Override
    public synchronized void close() {
        try {
            rows.close();
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("format", "rows of little-endian float32: np.fromfile(path, '<f4').reshape(-1, width)");
            header.put("rows", written);
            header.put("duels", duels);
            header.put("width", columns().size());
            header.put("sample", sample);
            header.put("label", "1 win, 0 loss, 0.5 draw, for the row's player");
            header.put("groups", GROUPS);
            header.put("decks", decks);
            header.put("columns", columns());
            Files.writeString(Path.of(out + ".json"), JsonMapper.builder().build().writerWithDefaultPrettyPrinter()
                    .writeValueAsString(header));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
