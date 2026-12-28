package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The monsters that do their work from the hand (YGO-273): Effect Veiler, Maxx "C", Droll & Lock Bird, Ghost Ogre,
 * Kuriboh, Honest. The bot keeps them in hand (no Normal Summon or Set unless the opponent's attacks next turn would
 * be lethal, never a Tribute or a discard while anything else will do) and uses each on a play worth stopping.
 *
 * <p>Read from the card's script when the engine has it: an optional quick effect or trigger with a range that
 * includes the hand, whose cost sends, discards or banishes the card itself. A monster with a trigger on its own
 * summon (Aleister the Invoker searches when summoned) is played on the field, so it isn't one. Without the script
 * (unit tests) the tags say it: a quick effect or trigger that costs "send-self" or "discard-self". The tags alone
 * missed Maxx "C" and Droll & Lock Bird, whose quick effects they don't describe.
 */
final class HandTraps {

    static final int MAXX_C = 23434538, DROLL_AND_LOCK_BIRD = 94145021, EFFECT_VEILER = 97268402;

    private static final Set<String> SELF_COSTS = Set.of("Cost.SelfToGrave", "Cost.SelfDiscard", "Cost.SelfDiscardToGrave", "Cost.SelfBanish");
    private static final Pattern LEAVES = Pattern.compile("(?:\\bc|e:GetHandler\\(\\)):(?:IsAbleToGraveAsCost|IsDiscardable|IsAbleToRemoveAsCost)\\(");
    private static final Pattern TYPE = Pattern.compile("SetType\\(([^)]*)\\)"), RANGE = Pattern.compile("SetRange\\(([^)]*)\\)"),
            CODE = Pattern.compile("SetCode\\(([^)]*)\\)"), COST = Pattern.compile("SetCost\\(([^)]*)\\)"),
            OWN_SUMMON = Pattern.compile("EVENT_(?:SUMMON|SPSUMMON|FLIP_SUMMON)_SUCCESS");

    private final Cards cards;
    private final CardTags tags;
    private final Map<Integer, Boolean> known = new HashMap<>();

    HandTraps(Cards cards, CardTags tags) {
        this.cards = cards;
        this.tags = tags;
    }

    /** Whether the monster {@code code} is a hand trap. */
    boolean is(int code) {
        if (code == 0) return false;
        return known.computeIfAbsent(code, c -> cards.script(c).map(HandTraps::readScript).orElseGet(() -> fromTags(c)));
    }

    /** Whether the bot's own card in hand is a hand trap, kept there. */
    boolean held(Board.Card c) {
        return c.location() == LOCATION_HAND && c.isMonster() && is(c.code());
    }

    /**
     * A hand trap that negates a face-up monster's effects (Effect Veiler): used chained to the activation of one worth
     * stopping ({@link #worthNegating}).
     */
    boolean negatesMonster(int code) {
        return tags.effects(code).stream().anyMatch(e -> e.when().startsWith("quick") && e.does("negate-effects")
                && "opp".equals(e.side()) && "monster".equals(e.zone()));
    }

    /**
     * The opponent's face-up monster whose effect is the chain's last link, when that effect is worth negating (Theo,
     * YGO-273: "on a play worth it"): it removes the bot's cards, draws or searches, or Special Summons. Null otherwise
     * (a stat boost, an effect from the Graveyard or the hand, nothing on the chain).
     */
    Card worthNegating(Board board) {
        if (board.chain().isEmpty()) return null;
        Board.Link last = board.chain().getLast();
        if (last.player() == board.seat()) return null;
        Card source = board.opponent().fieldMonsters()
                .filter(c -> c.faceUp() && c.code() == last.code() && (c.type() & CardKinds.TYPE_EFFECT) != 0).findFirst().orElse(null);
        if (source == null) return null;
        return effectsOf(last).stream().anyMatch(HandTraps::worthStopping) ? source : null;
    }

    /** Whether the opponent's chain link Special Summons (Maxx "C" is chained to it). */
    boolean specialSummons(Board.Link link) {
        return effectsOf(link).stream().anyMatch(e -> e.does("specialsummon"));
    }

    /**
     * The tagged effects a chain link may be: the one its description names (code << 20 | n, YGO-221), else every
     * activated one of the card's.
     */
    private List<CardTags.Effect> effectsOf(Board.Link link) {
        List<CardTags.Effect> effects = tags.effects(link.code()).stream().filter(e -> !e.when().equals("continuous")).toList();
        if (link.description() >>> 20 == link.code()) {
            int n = (int) (link.description() & 0xfffff);
            List<CardTags.Effect> named = effects.stream().filter(e -> e.desc() != null && e.desc() == n).toList();
            if (!named.isEmpty()) return named;
        }
        return effects;
    }

    private static boolean worthStopping(CardTags.Effect e) {
        if (e.removes() && !"own".equals(e.side())) return true;   // the bot's cards
        if (e.does("attach") && "opp".equals(e.side())) return true;   // YGO-277: taken as Xyz material (Number 101)
        return e.does("draw") || e.does("search") || e.does("specialsummon");
    }

    private boolean fromTags(int code) {
        return tags.effects(code).stream().anyMatch(e -> (e.when().startsWith("quick") || e.when().startsWith("trigger"))
                && (e.cost().contains("send-self") || e.cost().contains("discard-self")));
    }

    static boolean readScript(String script) {
        String[] blocks = script.split("Effect\\.CreateEffect");
        boolean hand = false;
        for (int i = 1; i < blocks.length; i++) {
            String b = blocks[i].split("\nfunction ", 2)[0];
            String type = group(TYPE, b), range = group(RANGE, b), code = group(CODE, b);
            if (type != null && type.contains("SINGLE") && type.contains("TRIGGER") && code != null && OWN_SUMMON.matcher(code).find())
                return false;   // played on the field: Aleister the Invoker
            if (type == null || range == null || !range.contains("LOCATION_HAND") || !(type.contains("QUICK_O") || type.contains("TRIGGER_O")))
                continue;
            String cost = group(COST, b);
            if (cost == null) continue;
            cost = cost.strip();
            if (SELF_COSTS.contains(cost) || cost.startsWith("s.") && LEAVES.matcher(function(script, cost)).find()) hand = true;
        }
        return hand;
    }

    private static String group(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** The body of the script's function {@code name}, up to the next function. */
    private static String function(String script, String name) {
        int at = script.indexOf("function " + name + "(");
        if (at < 0) return "";
        int next = script.indexOf("\nfunction ", at + 1);
        return script.substring(at, next < 0 ? script.length() : next);
    }
}
