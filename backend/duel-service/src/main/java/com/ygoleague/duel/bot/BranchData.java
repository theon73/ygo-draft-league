package com.ygoleague.duel.bot;

import com.ygoleague.duel.api.DuelSpec;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.DuelEngine;
import com.ygoleague.duel.engine.EngineDuel;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.power.GauntletDecks;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

import static com.ygoleague.duel.engine.Board.MAIN1;
import static com.ygoleague.duel.engine.Board.MAIN2;

/**
 * Paired-branch training data for the learned bot (YGO-234, after Phase 3's gates failed): the same decision played
 * every way, so the model can learn what a choice is worth rather than what boards like it tend to come with.
 * <p>
 * Today's bots play {@link TrainingDuels}' mix of decks. At about one searched decision in {@code sample} (the learned
 * search's own: its Main Phase, no chain, the candidates it would try, the rules' pick first), every candidate is
 * played out {@code rollouts} times to the end of the duel by today's bots, rebuilt by replaying the duel to them
 * ({@link BranchBench#playOut}'s way). Playout {@code r} shuffles both decks {@code r} times first
 * ({@link EngineDuel#reshuffleDecks}), so the cards to come differ between playouts and are the same for every
 * candidate of one playout.
 * <p>
 * Each playout writes one row: the board where the search would score that candidate (the next quiet board of the
 * seat's own turn where the rules go to battle or end the turn; for going to battle or ending the turn, the board as it
 * stands), described as the search describes it ({@link BoardFeatures#describeTry}), labelled with the playout's result.
 * A playout that never reaches such a board writes nothing.
 * <p>
 * <b>Files</b>: as {@link PositionWriter}'s, with five more leading columns: {@code position} (the decision, unique in
 * a run), {@code candidate} (0 is the rules' pick), {@code rules} (1 for the rules' pick), {@code rollout} and
 * {@code model} (today's model's chance for the row's board: what the search would have seen). Hold out whole duels.
 * <p>
 * From {@code backend/}: {@code ./gradlew :duel-service:learnBranches --args="duels=1000 out=<dir>/branches"}. Options
 * as learnData's, plus {@code sample} (10) and {@code rollouts} (4).
 */
public final class BranchData {

    static final List<String> EXTRA = List.of("position", "candidate", "rules", "rollout", "model");

    private BranchData() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = new TreeMap<>();
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + arg);
            opts.put(kv[0], kv[1]);
        }
        int duels = Integer.parseInt(opts.getOrDefault("duels", "1000"));
        int first = Integer.parseInt(opts.getOrDefault("first", "0"));
        long seed = Long.parseLong(opts.getOrDefault("seed", "101"));
        int sample = Integer.parseInt(opts.getOrDefault("sample", "10"));
        int rollouts = Integer.parseInt(opts.getOrDefault("rollouts", "4"));
        int threads = Integer.parseInt(opts.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        Path out = Path.of(opts.getOrDefault("out", "build/learned-bot/branches"));
        GauntletDecks gauntlet = GauntletDecks.read(Path.of(opts.getOrDefault("ratings",
                "../src/main/resources/gauntlet/ratings/tcg-2008-03.csv")));
        PoolDecks pool = PoolDecks.read(Path.of(opts.getOrDefault("pool", "pools/tcg-2008-03-01.tsv")));
        List<TrainingDuels.BotDeck> bots = TrainingDuels.botDecks(Path.of(opts.getOrDefault("decks", "src/spike/decks")));
        Path vendor = Path.of(System.getProperty("duel.engine.vendor"));
        DuelEngine engine = DuelEngine.load(Path.of(System.getProperty("duel.engine.library")),
                vendor.resolve("BabelCDB"), vendor.resolve("CardScripts"));
        LearnedSearch.Settings settings = LearnedSearch.defaults.with(opts);

        long start = System.currentTimeMillis();
        AtomicLong done = new AtomicLong(), positions = new AtomicLong(), playouts = new AtomicLong(), dropped = new AtomicLong();
        try (Writer writer = new Writer(out, bots.stream().map(TrainingDuels.BotDeck::name).toList(), sample, rollouts)) {
            Cards cards = Cards.of(engine);
            ExecutorService workers = Executors.newFixedThreadPool(Math.max(1, threads));
            try {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < duels; i++) {
                    int n = first + i;
                    futures.add(workers.submit(() -> {
                        TrainingDuels.Match m = TrainingDuels.match(n, seed, gauntlet, pool, bots);
                        List<List<SearchBot.Divergence>> found = Collections.synchronizedList(new ArrayList<>());
                        Bot[] seats = new Bot[2];
                        for (int p = 0; p < 2; p++) {
                            DuelSpec.Player player = m.spec().players().get(p);
                            Bot b = Bots.learned(player.plan(), player.personality(), Bots.seed(m.spec(), p), cards, settings);
                            seats[p] = b instanceof SearchBot s ? s.collect(sample, found::add) : b;
                        }
                        BotDuel.play(engine, m.spec(), seats[0], seats[1]);
                        for (List<SearchBot.Divergence> cands : found) {
                            long position = positions.getAndIncrement();
                            for (int c = 0; c < cands.size(); c++) {
                                for (int r = 0; r < rollouts; r++) {
                                    Row row = playOut(engine, cands.get(c), cands.get(c).search(), r, cards, settings);
                                    playouts.incrementAndGet();
                                    if (row == null) dropped.incrementAndGet();
                                    else writer.write(n, m, position, c, r, row);
                                }
                            }
                        }
                        long k = done.incrementAndGet();
                        if (k % 100 == 0) System.out.printf(Locale.ROOT, "%d duels, %d positions, %d playouts (%d without a board), %d rows, %.0f s%n",
                                k, positions.get(), playouts.get(), dropped.get(), writer.written(), (System.currentTimeMillis() - start) / 1000.0);
                    }));
                }
                List<Integer> stuck = TrainingDuels.waitOrLeaveStuck(futures, done, threads, first, 10 * TrainingDuels.STUCK_MILLIS);
                if (!stuck.isEmpty()) System.out.println("Left out " + stuck.size() + " duels stuck in the engine (duel numbers " + stuck + ")");
            } finally {
                workers.shutdownNow();
            }
            System.out.printf(Locale.ROOT, "%d duels, %d positions, %d playouts (%d without a board) in %.0f s: %d rows -> %s.f32 (+ .json)%n",
                    duels, positions.get(), playouts.get(), dropped.get(), (System.currentTimeMillis() - start) / 1000.0,
                    writer.written(), out);
        }
        System.exit(0);   // a duel stuck in the engine keeps its thread
    }

    /** One playout's row: the board's description, today's judge of it, and the playout's result for the seat's player. */
    record Row(int player, int turn, float label, int valuesScore, double model, float[] features) {}

    /**
     * Decision {@code d} played with {@code pick} after {@code shuffles} shuffles of both decks, then to the end by
     * today's bots; null when it never reaches a board the search would score, or doesn't finish.
     */
    static Row playOut(DuelEngine engine, SearchBot.Divergence d, byte[] pick, int shuffles, Cards cards, LearnedSearch.Settings settings) {
        DuelSpec spec = d.spec();
        int seat = d.seat();
        try (EngineDuel duel = engine.start(spec)) {
            int player = duel.playerAt(seat);
            BoardFeatures features = BoardFeatures.forSeat(spec, player, CardTags.shipped(), cards);
            Bot[] bySeat = new Bot[2], fallback = new Bot[2];
            for (int s = 0; s < 2; s++) {
                int p = duel.playerAt(s);
                bySeat[s] = Bots.create(Bots.GENERIC, spec.players().get(p).plan(), spec.players().get(p).personality(), Bots.seed(spec, p), cards);
                Bot.knowDeck(bySeat[s], spec, p);
                fallback[s] = new RandomBot(Bots.seed(spec, p) ^ 0x5DEECE66DL, cards);
            }
            List<Message> messages = duel.advance();
            for (byte[] logged : d.history()) {
                Prompt p = duel.prompt().orElseThrow();
                Board b = duel.board(p.player());
                if (p.player() == seat) features.see(b);
                if (!refused(messages)) bySeat[p.player()].answer(p, b);
                messages = duel.answer(logged);
            }
            Prompt here = duel.prompt().orElseThrow();
            Board hereBoard = duel.board(seat);
            features.see(hereBoard);
            bySeat[seat].answer(here, hereBoard);   // its bookkeeping as in the real duel
            duel.reshuffleDecks(shuffles);

            float[] described = null;
            int valuesScore = 0, turn = hereBoard.turn();
            boolean summoned = features.normalSummonUsed();
            if (LearnedSearch.stopsHere(pick)) {
                described = features.describeTry(hereBoard, summoned);
                valuesScore = features.valuesScore(hereBoard);
            }
            messages = duel.answer(pick);
            if (refused(messages)) return null;
            summoned |= LearnedSearch.normalSummon(messages, seat);
            int answers = d.history().size() + 1;
            while (!duel.finished() && duel.turn() <= BotDuel.MAX_TURNS && answers < BotDuel.MAX_ANSWERS) {
                Prompt p = duel.prompt().orElseThrow();
                Board b = duel.board(p.player());
                Bot bot = refused(messages) ? fallback[p.player()] : bySeat[p.player()];
                byte[] a = bot.answer(p, b);
                if (described == null && duel.turn() == turn && p.player() == seat && p instanceof SelectIdleCmd
                        && b.chain().isEmpty() && (b.phase() == MAIN1 || b.phase() == MAIN2) && LearnedSearch.stopsHere(a)) {
                    described = features.describeTry(b, summoned);
                    valuesScore = features.valuesScore(b);
                }
                messages = duel.answer(a);
                if (described == null && duel.turn() == turn) summoned |= LearnedSearch.normalSummon(messages, seat);
                answers++;
            }
            if (described == null || !duel.finished()) return null;
            Message.Win win = duel.result().orElseThrow();
            float label = win.draw() ? 0.5f : win.player() == seat ? 1f : 0f;
            return new Row(player, turn, label, valuesScore, LearnedSearch.model(settings.model()).chance(described), described);
        }
    }

    private static boolean refused(List<Message> messages) {
        return !messages.isEmpty() && messages.getLast() instanceof Retry;
    }

    /** The rows file and its header ({@link PositionWriter}'s format, {@link #EXTRA} after the leading columns). */
    static final class Writer implements AutoCloseable {
        private final Path out;
        private final OutputStream rows;
        private final List<String> decks;
        private final int sample, rollouts;
        private long written;

        Writer(Path out, List<String> decks, int sample, int rollouts) throws IOException {
            this.out = out;
            this.decks = decks;
            this.sample = sample;
            this.rollouts = rollouts;
            if (out.getParent() != null) Files.createDirectories(out.getParent());
            rows = new BufferedOutputStream(Files.newOutputStream(Path.of(out + ".f32")), 1 << 20);
        }

        static List<String> columns() {
            List<String> c = new ArrayList<>(PositionWriter.LEADING);
            c.addAll(EXTRA);
            c.addAll(BoardFeatures.names());
            return c;
        }

        synchronized void write(int duel, TrainingDuels.Match m, long position, int candidate, int rollout, Row r) {
            int width = columns().size();
            ByteBuffer b = ByteBuffer.allocate(4 * width).order(ByteOrder.LITTLE_ENDIAN);
            b.putFloat(duel).putFloat(r.player()).putFloat(r.turn()).putFloat(r.label()).putFloat(m.group())
                    .putFloat(m.decks()[r.player()]).putFloat(m.decks()[1 - r.player()]).putFloat(r.valuesScore())
                    .putFloat(position).putFloat(candidate).putFloat(candidate == 0 ? 1 : 0).putFloat(rollout).putFloat((float) r.model());
            for (float x : r.features()) b.putFloat(x);
            try {
                rows.write(b.array());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            written++;
        }

        synchronized long written() {
            return written;
        }

        @Override
        public synchronized void close() throws IOException {
            rows.close();
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("format", "rows of little-endian float32: np.fromfile(path, '<f4').reshape(-1, width)");
            header.put("rows", written);
            header.put("width", columns().size());
            header.put("sample", sample);
            header.put("rollouts", rollouts);
            header.put("label", "1 win, 0 loss, 0.5 draw, for the row's player, in that playout");
            header.put("groups", PositionWriter.GROUPS);
            header.put("decks", decks);
            header.put("columns", columns());
            Files.writeString(Path.of(out + ".json"), JsonMapper.builder().build().writerWithDefaultPrettyPrinter()
                    .writeValueAsString(header));
        }
    }
}
