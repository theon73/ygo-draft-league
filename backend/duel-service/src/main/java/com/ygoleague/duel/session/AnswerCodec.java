package com.ygoleague.duel.session;

import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Message.*;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A human's answer, as the client sends it (JSON), checked against the prompt and encoded for the core. The checks
 * are the shape ones (indices in range, counts within min and max, allowed positions and zones), so the core is only
 * ever given well-formed answers; its own rule checks (a tribute that doesn't add up) still refuse an answer, and the
 * client is told to try again.
 * <p>
 * The JSON per prompt, all indices into the prompt's own lists:
 * <ul>
 *   <li>idle and battle commands: {@code {"action": n, "index": i}} with the core's action numbers</li>
 *   <li>yes/no and effect yes/no: {@code {"yes": true}}</li>
 *   <li>option, number: {@code {"index": i}}; chain: {@code {"index": i}} or {@code {"pass": true}}</li>
 *   <li>select card, tribute, sum: {@code {"cards": [i, ...]}} or {@code {"cancel": true}}</li>
 *   <li>select-unselect: {@code {"card": i}} (into select, then unselect) or {@code {"finish": true}}</li>
 *   <li>place: {@code {"zones": [{"player": p, "location": l, "sequence": s}, ...]}} (players are seats)</li>
 *   <li>position: {@code {"position": bit}}; counters: {@code {"take": [n, ...]}}</li>
 *   <li>sort: {@code {"order": [i, ...]}} or {@code {"default": true}}</li>
 *   <li>race, attribute: {@code {"bits": n}}; card: {@code {"code": c}}; rock-paper-scissors: {@code {"choice": 1..3}}</li>
 * </ul>
 */
public final class AnswerCodec {

    /** The answer doesn't fit the prompt; the message says why, for the client. */
    public static final class InvalidAnswer extends Exception {
        public InvalidAnswer(String message) {
            super(message);
        }
    }

    private static final int LOCATION_MZONE = 0x04, LOCATION_SZONE = 0x08;

    private AnswerCodec() {}

    public static byte[] encode(Prompt prompt, JsonNode a, Cards cards) throws InvalidAnswer {
        if (a == null || !a.isObject()) throw new InvalidAnswer("an answer is a JSON object");
        return switch (prompt) {
            case SelectIdleCmd m -> idle(m, a);
            case SelectBattleCmd m -> battle(m, a);
            case SelectEffectYesNo m -> Answers.yesNo(bool(a, "yes"));
            case SelectYesNo m -> Answers.yesNo(bool(a, "yes"));
            case SelectOption m -> Answers.index(index(a, "index", m.options().size()));
            case AnnounceNumber m -> Answers.index(index(a, "index", m.options().size()));
            case SelectChain m -> {
                if (flag(a, "pass")) {
                    if (m.forced()) throw new InvalidAnswer("this chain can't be passed");
                    yield Answers.none();
                }
                yield Answers.index(index(a, "index", m.chains().size()));
            }
            case SelectCard m -> {
                if (flag(a, "cancel")) yield cancel(m.cancelable());
                yield Answers.cards(cards(a, m.cards().size(), m.min(), m.max()));
            }
            case SelectTribute m -> {
                if (flag(a, "cancel")) yield cancel(m.cancelable());
                yield Answers.cards(cards(a, m.cards().size(), 1, m.max()));   // the core checks they add up to min
            }
            case SelectSum m -> Answers.cards(cards(a, m.cards().size(), 1, m.cards().size()));
            case SelectUnselectCard m -> {
                if (flag(a, "finish")) {
                    if (!m.finishable() && !m.cancelable()) throw new InvalidAnswer("pick a card first");
                    yield Answers.none();
                }
                yield Answers.pickOne(index(a, "card", m.select().size() + m.unselect().size()));
            }
            case SelectPlace m -> place(m, a);
            case SelectPosition m -> {
                int pos = integer(a, "position");
                if (Integer.bitCount(pos) != 1 || (m.positions() & pos) == 0) throw new InvalidAnswer("that position isn't allowed");
                yield Answers.index(pos);
            }
            case SelectCounter m -> counters(m, a);
            case SortCards m -> {
                if (flag(a, "default")) yield Answers.defaultOrder();
                List<Integer> order = list(a, "order");
                if (order.size() != m.cards().size() || !new HashSet<>(order).equals(range(m.cards().size())))
                    throw new InvalidAnswer("order must list every card once");
                byte[] out = new byte[order.size()];
                for (int i = 0; i < out.length; i++) out[i] = (byte) (int) order.get(i);
                yield out;
            }
            case AnnounceRace m -> Answers.race(bits(a, m.count(), m.available()));
            case AnnounceAttribute m -> Answers.attribute((int) bits(a, m.count(), Integer.toUnsignedLong(m.available())));
            case AnnounceCard m -> {
                // The client names cards by catalog passcode (what "declarable" search results carry).
                int code = cards.engineCode(integer(a, "code"));
                if (!cards.declarable(m.opcodes()).contains(code)) throw new InvalidAnswer("that card can't be declared");
                yield Answers.index(code);
            }
            case RockPaperScissors m -> {
                int c = integer(a, "choice");
                if (c < 1 || c > 3) throw new InvalidAnswer("choice is 1, 2 or 3");
                yield Answers.index(c);
            }
        };
    }

    // ---- commands

    private static byte[] idle(SelectIdleCmd m, JsonNode a) throws InvalidAnswer {
        int action = integer(a, "action");
        List<?>[] lists = {m.summonable(), m.specialSummonable(), m.repositionable(), m.monsterSettable(),
                m.spellSettable(), m.activatable()};
        if (action >= 0 && action < 6) return Answers.command(action, index(a, "index", lists[action].size()));
        if (action == 6 && m.canBattle()) return Answers.command(6, 0);
        if (action == 7 && m.canEnd()) return Answers.command(7, 0);
        if (action == 8 && m.canShuffle()) return Answers.command(8, 0);
        throw new InvalidAnswer("action " + action + " isn't available");
    }

    private static byte[] battle(SelectBattleCmd m, JsonNode a) throws InvalidAnswer {
        int action = integer(a, "action");
        if (action == 0) return Answers.command(0, index(a, "index", m.activatable().size()));
        if (action == 1) return Answers.command(1, index(a, "index", m.attackers().size()));
        if (action == 2 && m.canMain2()) return Answers.command(2, 0);
        if (action == 3 && m.canEnd()) return Answers.command(3, 0);
        throw new InvalidAnswer("action " + action + " isn't available");
    }

    // ---- selections

    private static byte[] cancel(boolean cancelable) throws InvalidAnswer {
        if (!cancelable) throw new InvalidAnswer("this can't be cancelled");
        return Answers.none();
    }

    private static List<Integer> cards(JsonNode a, int size, int min, int max) throws InvalidAnswer {
        List<Integer> picked = list(a, "cards");
        if (picked.size() < min || picked.size() > max)
            throw new InvalidAnswer("pick " + (min == max ? min : min + " to " + max) + " cards");
        Set<Integer> seen = new HashSet<>();
        for (int i : picked) {
            if (i < 0 || i >= size) throw new InvalidAnswer("card " + i + " isn't one of the choices");
            if (!seen.add(i)) throw new InvalidAnswer("card " + i + " is picked twice");
        }
        return picked;
    }

    private static byte[] place(SelectPlace m, JsonNode a) throws InvalidAnswer {
        JsonNode zones = a.get("zones");
        if (zones == null || !zones.isArray() || zones.size() != m.count())
            throw new InvalidAnswer("pick " + m.count() + " zone" + (m.count() == 1 ? "" : "s"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode z : zones) {
            int player = integer(z, "player"), location = integer(z, "location"), seq = integer(z, "sequence");
            if ((player != 0 && player != 1) || (location != LOCATION_MZONE && location != LOCATION_SZONE)
                    || seq < 0 || seq > (location == LOCATION_MZONE ? 6 : 7)) throw new InvalidAnswer("that isn't a zone");
            int bit = (player == m.player() ? 0 : 16) + (location == LOCATION_MZONE ? seq : 8 + seq);
            if ((m.blockedZones() & (1 << bit)) != 0) throw new InvalidAnswer("that zone can't be picked");
            if (!seen.add(bit)) throw new InvalidAnswer("a zone is picked twice");
            out.writeBytes(new byte[]{(byte) player, (byte) location, (byte) seq});
        }
        return out.toByteArray();
    }

    private static byte[] counters(SelectCounter m, JsonNode a) throws InvalidAnswer {
        List<Integer> take = list(a, "take");
        if (take.size() != m.cards().size()) throw new InvalidAnswer("say how many counters to take from each card");
        int total = 0;
        for (int i = 0; i < take.size(); i++) {
            int t = take.get(i);
            if (t < 0 || t > m.cards().get(i).counters()) throw new InvalidAnswer("card " + i + " doesn't have " + t + " counters");
            total += t;
        }
        if (total != m.count()) throw new InvalidAnswer("take " + m.count() + " counters in all");
        int[] out = take.stream().mapToInt(Integer::intValue).toArray();
        return Answers.counters(out);
    }

    private static long bits(JsonNode a, int count, long available) throws InvalidAnswer {
        JsonNode n = a.get("bits");
        if (n == null || !n.isIntegralNumber()) throw new InvalidAnswer("bits must be a number");
        long bits = n.longValue();
        if (Long.bitCount(bits) != count || (bits & ~available) != 0)
            throw new InvalidAnswer("declare " + count + " of the available ones");
        return bits;
    }

    // ---- JSON

    private static int integer(JsonNode a, String field) throws InvalidAnswer {
        JsonNode n = a.get(field);
        if (n == null || !n.isIntegralNumber() || !n.canConvertToInt()) throw new InvalidAnswer(field + " must be a whole number");
        return n.intValue();
    }

    private static int index(JsonNode a, String field, int size) throws InvalidAnswer {
        int i = integer(a, field);
        if (i < 0 || i >= size) throw new InvalidAnswer(field + " " + i + " isn't one of the choices");
        return i;
    }

    private static boolean bool(JsonNode a, String field) throws InvalidAnswer {
        JsonNode n = a.get(field);
        if (n == null || !n.isBoolean()) throw new InvalidAnswer(field + " must be true or false");
        return n.booleanValue();
    }

    private static boolean flag(JsonNode a, String field) {
        JsonNode n = a.get(field);
        return n != null && n.isBoolean() && n.booleanValue();
    }

    private static List<Integer> list(JsonNode a, String field) throws InvalidAnswer {
        JsonNode n = a.get(field);
        if (n == null || !n.isArray()) throw new InvalidAnswer(field + " must be a list");
        if (n.size() > 256) throw new InvalidAnswer(field + " is too long");
        List<Integer> out = new ArrayList<>();
        for (JsonNode e : n) {
            if (!e.isIntegralNumber() || !e.canConvertToInt()) throw new InvalidAnswer(field + " must hold whole numbers");
            out.add(e.intValue());
        }
        return out;
    }

    private static Set<Integer> range(int n) {
        Set<Integer> s = new HashSet<>();
        for (int i = 0; i < n; i++) s.add(i);
        return s;
    }
}
