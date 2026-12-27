package com.ygoleague.duel.session;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The screen's path for bot answers (YGO-266). Bots answer the core in its own bytes, so a pool check never went where a
 * player's click goes: the prompt as {@link Views} sends it, then the answer as the page sends it, through
 * {@link AnswerCodec}. Wrapping a bot, every prompt it's asked is shown as the screen shows it (masked, then labelled),
 * and its answer is said again in the page's words and encoded as a player's would be. What can't go that way is
 * counted: a prompt that fails to show, a card shown without a name, an answer the page's words can't say or that
 * encodes to something else, and the questions the screen can only ask in general words (an effect, option or yes/no
 * with no text). The counts are shared by the wrapped bots, so one check covers a whole run.
 */
public final class ScreenCheck {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** The system questions the page words itself (prompts.ts SYSTEM_QUESTIONS). */
    private static final Set<Long> WORDED = Set.of(30L, 31L);

    private final Views.Texts texts;
    private final Cards cards;
    private final AtomicLong prompts = new AtomicLong();
    /** Problems, by kind and prompt, each with one example. */
    private final ConcurrentMap<String, Example> problems = new ConcurrentHashMap<>();
    /** Questions the screen can only ask in general words, by kind and card. */
    private final ConcurrentMap<String, AtomicLong> general = new ConcurrentHashMap<>();
    /** How many of each prompt kind went through. */
    private final ConcurrentMap<String, AtomicLong> kinds = new ConcurrentHashMap<>();

    record Example(AtomicLong count, String example) {}

    public ScreenCheck(Views.Texts texts, Cards cards) {
        this.texts = texts;
        this.cards = cards;
    }

    /** {@code bot}, each of its answers checked on the screen's path. */
    public Bot wrap(Bot bot) {
        return new Bot() {
            public byte[] answer(Prompt prompt, Board board) {
                byte[] answer = bot.answer(prompt, board);
                check(prompt, board, answer);
                return answer;
            }

            public void knowDeck(List<Integer> main) {
                bot.knowDeck(main);
            }

            public void knowOpponentDeck(List<Integer> main) {
                bot.knowOpponentDeck(main);
            }
        };
    }

    void check(Prompt prompt, Board board, byte[] answer) {
        prompts.incrementAndGet();
        String kind = prompt.getClass().getSimpleName();
        kinds.computeIfAbsent(kind, k -> new AtomicLong()).incrementAndGet();
        ObjectNode shown;
        try {
            shown = Views.message(JSON, prompt);
            Views.masked(JSON, shown, board);
            Views.label(shown, texts);
        } catch (RuntimeException e) {
            problem("can't be shown", kind, prompt + ": " + e);
            return;
        }
        unnamed(shown, kind, prompt);
        generalWords(prompt, shown);
        JsonNode said;
        try {
            said = say(prompt, answer);
        } catch (RuntimeException e) {
            problem("the page's words can't say the bot's answer", kind, prompt + " answer " + Arrays.toString(answer) + ": " + e);
            return;
        }
        try {
            byte[] again = AnswerCodec.encode(prompt, said, cards);
            if (!Arrays.equals(again, answer))
                problem("encodes to another answer", kind, prompt + " answer " + Arrays.toString(answer) + " said " + said
                        + " encoded " + Arrays.toString(again));
        } catch (AnswerCodec.InvalidAnswer e) {
            problem("refused from the screen", kind, prompt + " said " + said + ": " + e.getMessage());
        }
    }

    /** A card the player can see (its code survived masking) that the page would show without a name. */
    private void unnamed(JsonNode node, String kind, Prompt prompt) {
        if (node.isArray()) {
            for (JsonNode e : node) unnamed(e, kind, prompt);
            return;
        }
        if (!node.isObject()) return;
        JsonNode code = node.get("code");
        if (code != null && code.isIntegralNumber() && code.intValue() != 0 && !node.has("name"))
            problem("a card without a name", kind, "code " + code.intValue() + " in " + prompt);
        for (Map.Entry<String, JsonNode> e : node.properties()) if (!e.getValue().isValueNode()) unnamed(e.getValue(), kind, prompt);
    }

    /** The questions the page asks without the effect's own words. */
    private void generalWords(Prompt prompt, ObjectNode shown) {
        switch (prompt) {
            case SelectIdleCmd m -> activatable(shown.get("activatable"), "an effect with no text (idle)");
            case SelectBattleCmd m -> activatable(shown.get("activatable"), "an effect with no text (battle)");
            case SelectChain m -> activatable(shown.get("chains"), "an effect with no text (chain)");
            case SelectEffectYesNo m -> {
                if (!shown.has("descriptionText")) general("a yes/no effect with no text", shown.path("card"));
            }
            case SelectYesNo m -> {
                if (!shown.has("descriptionText") && !WORDED.contains(m.description()))
                    general("a yes/no question with no text", "description " + m.description());
            }
            case SelectOption m -> {
                JsonNode t = shown.get("optionTexts");
                for (int i = 0; t != null && i < t.size(); i++)
                    if (t.get(i).isNull()) general("an option with no text", "description " + m.options().get(i));
            }
            default -> {}
        }
    }

    private void activatable(JsonNode list, String what) {
        if (list == null) return;
        Map<String, Integer> textless = new TreeMap<>();
        for (JsonNode a : list) {
            if (a.has("descriptionText")) continue;
            general(what, a.path("card"));
            JsonNode c = a.path("card");
            textless.merge(c.path("controller").asInt() + "/" + c.path("location").asInt() + "/" + c.path("sequence").asInt(), 1, Integer::sum);
        }
        // What the page numbers "Activate (1 of 2)" (YGO-265): one card, several effects, nothing to tell them apart.
        for (JsonNode a : list) {
            JsonNode c = a.path("card");
            String where = c.path("controller").asInt() + "/" + c.path("location").asInt() + "/" + c.path("sequence").asInt();
            if (textless.getOrDefault(where, 0) > 1) {
                general("one card, several effects with no text", c);
                textless.remove(where);
            }
        }
    }

    private void general(String what, JsonNode card) {
        general(what, card.path("name").asString("?") + " (" + card.path("code").asInt() + ")");
    }

    private void general(String what, String which) {
        this.general.computeIfAbsent(what + "\t" + which, k -> new AtomicLong()).incrementAndGet();
    }

    private void problem(String what, String kind, String example) {
        String e = example.length() > 500 ? example.substring(0, 500) + "..." : example;
        problems.computeIfAbsent(what + "\t" + kind, k -> new Example(new AtomicLong(), e)).count().incrementAndGet();
    }

    /** The bot's answer bytes in the words the page sends (frontend prompts.ts and PromptDialog). */
    JsonNode say(Prompt prompt, byte[] answer) {
        ByteBuffer b = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN);
        ObjectNode a = JSON.createObjectNode();
        switch (prompt) {
            case SelectIdleCmd m -> {
                int v = b.getInt();
                a.put("action", v & 0xffff);
                if ((v & 0xffff) < 6) a.put("index", v >>> 16);
            }
            case SelectBattleCmd m -> {
                int v = b.getInt();
                a.put("action", v & 0xffff);
                if ((v & 0xffff) < 2) a.put("index", v >>> 16);
            }
            case SelectEffectYesNo m -> a.put("yes", b.getInt() != 0);
            case SelectYesNo m -> a.put("yes", b.getInt() != 0);
            case SelectOption m -> a.put("index", b.getInt());
            case AnnounceNumber m -> a.put("index", b.getInt());
            case SelectChain m -> {
                int v = b.getInt();
                if (v < 0) a.put("pass", true);
                else a.put("index", v);
            }
            case SelectCard m -> cardsOrCancel(b, a);
            case SelectTribute m -> cardsOrCancel(b, a);
            case SelectSum m -> cardsOrCancel(b, a);
            case SelectUnselectCard m -> {
                int v = b.getInt();
                if (v < 0) a.put("finish", true);
                else a.put("card", b.getInt());
            }
            case SelectPlace m -> {
                ArrayNode zones = a.putArray("zones");
                while (b.remaining() >= 3)
                    zones.addObject().put("player", b.get()).put("location", b.get() & 0xff).put("sequence", b.get());
            }
            case SelectPosition m -> a.put("position", b.getInt());
            case SelectCounter m -> {
                ArrayNode take = a.putArray("take");
                while (b.remaining() >= 2) take.add(b.getShort());
            }
            case SortCards m -> {
                if (answer.length == 1 && answer[0] == -1) a.put("default", true);
                else {
                    ArrayNode order = a.putArray("order");
                    for (byte x : answer) order.add(x);
                }
            }
            case AnnounceRace m -> a.put("bits", b.getLong());
            case AnnounceAttribute m -> a.put("bits", Integer.toUnsignedLong(b.getInt()));
            case AnnounceCard m -> a.put("code", texts.catalogCode(b.getInt()));   // the page names cards by catalog passcode
            case RockPaperScissors m -> a.put("choice", b.getInt());
        }
        return a;
    }

    private static void cardsOrCancel(ByteBuffer b, ObjectNode a) {
        int first = b.getInt();
        if (first < 0) {
            a.put("cancel", true);
            return;
        }
        ArrayNode list = a.putArray("cards");
        int n = b.getInt();
        for (int i = 0; i < n; i++) list.add(b.getInt());
    }

    /** The report: what went through, then what didn't, then the general questions by card. */
    public String report() {
        StringBuilder s = new StringBuilder("## The screen's path\n\n");
        s.append(prompts.get()).append(" prompts shown and answered as the screen would: ");
        new TreeMap<>(kinds).forEach((k, v) -> s.append(k).append(' ').append(v.get()).append(", "));
        s.setLength(s.length() - 2);
        s.append(".\n\n### Problems\n\n");
        if (problems.isEmpty()) s.append("None.\n");
        new TreeMap<>(problems).forEach((k, v) -> {
            String[] f = k.split("\t");
            s.append("- **").append(f[0]).append("**, ").append(f[1]).append(": ").append(v.count().get())
                    .append("\n  - `").append(v.example().replace('\n', ' ').replace('`', '\'')).append("`\n");
        });
        s.append("\n### Asked in general words (no text from the card's script)\n\n");
        if (general.isEmpty()) s.append("None.\n");
        Map<String, Map<String, Long>> byWhat = new TreeMap<>();
        general.forEach((k, v) -> {
            String[] f = k.split("\t");
            byWhat.computeIfAbsent(f[0], x -> new TreeMap<>()).put(f[1], v.get());
        });
        byWhat.forEach((what, which) -> {
            s.append("- **").append(what).append("**: ").append(which.size()).append(" cards or descriptions, ")
                    .append(which.values().stream().mapToLong(Long::longValue).sum()).append(" times\n");
            which.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .forEach(e -> s.append("  - ").append(e.getKey()).append(": ").append(e.getValue()).append('\n'));
        });
        return s.toString();
    }
}
