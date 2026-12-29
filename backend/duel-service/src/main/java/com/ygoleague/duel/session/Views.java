package com.ygoleague.duel.session;

import com.ygoleague.duel.api.DuelResult;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.CardRef;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.UUID;

/**
 * What a player's socket is sent: the duel as their seat may see it. Hidden information never leaves the service:
 * the {@link Board} hides it already, and a prompt naming a card the player can't see (the opponent's face-down card,
 * hand or deck) has its code blanked.
 * <p>
 * Players in the board and prompts are <b>seats</b> (0 went first); {@code seat} says which is the player's.
 */
public final class Views {

    private Views() {}

    /** What the client is told about cards and effects: names, effect texts, and the catalog's numbering. */
    public interface Texts {
        /** The catalog passcode for an engine code (the league app's images and card pages use those). */
        int catalogCode(int engineCode);

        String name(int engineCode);

        /** An effect description's text, or null. */
        String describe(long description);

        /** The card's type bits (monster, spell, trap...), or null when unknown (YGO-201: sorting a Deck search). */
        default Integer type(int engineCode) {
            return null;
        }

        static Texts of(com.ygoleague.duel.engine.DuelEngine engine) {
            return new Texts() {
                public int catalogCode(int code) {
                    return engine.catalogCode(code);
                }

                public String name(int code) {
                    return engine.name(code).orElse(null);
                }

                public String describe(long description) {
                    return engine.describe(description).orElse(null);
                }

                public Integer type(int code) {
                    return engine.card(code).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(null);
                }
            };
        }
    }

    /**
     * The {@code state} message: sent on connecting and after every change.
     *
     * <pre>{"type": "state", "duel": id, "seat": 0|1, "seq": answers so far, "status": "ACTIVE"|"FINISHED", "ruleset": "MR5",
     *  "board": {...}, "prompt": {"kind": "SelectCard", ...} or null, "waitingFor": "you"|"opponent"|null,
     *  "result": {...} or null}</pre>
     * The board's {@code me.deckCards} (YGO-305) is what's left of your Main Deck, sorted: every card, never its order.
     * An answer must echo {@code seq}, so a resent or stale answer is refused rather than applied twice.
     */
    public static ObjectNode state(JsonMapper json, Texts texts, UUID id, LiveDuel duel, int player, String status,
                                   DuelResult result) {
        return state(json, texts, id, duel, player, status, result, false);
    }

    /**
     * {@link #state}; a {@code replay}'s shows the opponent's hand, face-down cards and Extra Deck (YGO-151, Theo), as a
     * revealed duel's does live. {@code "revealed"} says when the opponent's cards are shown.
     */
    public static ObjectNode state(JsonMapper json, Texts texts, UUID id, LiveDuel duel, int player, String status,
                                   DuelResult result, boolean replay) {
        Board board = duel.view(player, replay);
        ObjectNode out = json.createObjectNode();
        out.put("type", "state");
        out.put("duel", id.toString());
        out.put("seat", duel.seatOf(player));
        out.put("player", player);   // the spec's player: whose result is whose (YGO-148: a person's opponent may be player 0)
        out.put("seq", duel.answers());
        out.put("revealed", replay || duel.revealed(player));
        // YGO-189: the rules preset (MR1..MR5, GOAT): which zones the field has (Extra Monster Zones from MR4, MR3's own
        // Pendulum Zones).
        out.put("ruleset", duel.spec().rules().ruleset().name());
        out.put("status", status);
        out.set("board", board(json, board));
        // YGO-305: what's left of your own Main Deck, sorted (a replay has it in order instead, YGO-154).
        if (!replay && out.get("board").get("me") instanceof ObjectNode me) me.set("deckCards", json.valueToTree(duel.deckContents(player)));
        boolean active = "ACTIVE".equals(status);   // a conceded duel's engine still has a prompt waiting
        out.set("prompt", active ? duel.promptFor(player).map(p -> masked(json, message(json, p), board)).orElse(null) : null);
        // What a card pick is for (YGO-121), e.g. 501 discard: the page words it in the prompt's title.
        if (out.get("prompt") instanceof ObjectNode prompt) duel.promptHintFor(player).ifPresent(h -> prompt.put("selectHint", h));
        Integer waiting = active ? duel.waitingFor().orElse(null) : null;
        if (waiting == null) out.putNull("waitingFor");
        else out.put("waitingFor", waiting == player ? "you" : "opponent");
        out.set("result", result == null ? null : json.valueToTree(result));
        label(out.get("board"), texts);
        if (out.get("prompt") != null && !out.get("prompt").isNull()) label(out.get("prompt"), texts);
        return out;
    }

    /**
     * A spectator's {@code state} (YGO-193): like a player's, from player 0's side ({@code seat} is theirs, {@code player}
     * 0), with {@code "spectator": true}, never a prompt, and only what's public on the board ({@link
     * LiveDuel#spectatorView}). {@code waitingFor} is "you" for player 0, "opponent" for player 1, as a player's would be
     * from that side. A spectator sends nothing.
     */
    public static ObjectNode spectatorState(JsonMapper json, Texts texts, UUID id, LiveDuel duel, String status, DuelResult result) {
        Board board = duel.spectatorView();
        ObjectNode out = json.createObjectNode();
        out.put("type", "state");
        out.put("duel", id.toString());
        out.put("seat", board.seat());
        out.put("player", 0);
        out.put("spectator", true);
        out.put("seq", duel.answers());
        out.put("revealed", false);
        out.put("ruleset", duel.spec().rules().ruleset().name());
        out.put("status", status);
        out.set("board", board(json, board));
        out.putNull("prompt");
        Integer waiting = "ACTIVE".equals(status) ? duel.waitingFor().orElse(null) : null;
        if (waiting == null) out.putNull("waitingFor");
        else out.put("waitingFor", waiting == 0 ? "you" : "opponent");
        out.set("result", result == null ? null : json.valueToTree(result));
        label(out.get("board"), texts);
        return out;
    }

    /**
     * Adds what a client shows to every card and effect in {@code node}: a card's {@code code} becomes its catalog
     * passcode with its {@code name} (and its {@code type}, where the card doesn't carry one: a prompt's cards, so a
     * Deck search can list monsters, Spells and Traps apart; YGO-201), a {@code description} gets its
     * {@code descriptionText}, and an option list
     * ({@code options} of SelectOption) gets {@code optionTexts}. Hidden cards (code 0) stay nameless.
     */
    static void label(JsonNode node, Texts texts) {
        if (node.isArray()) {
            for (JsonNode e : node) label(e, texts);
            return;
        }
        if (!node.isObject()) return;
        ObjectNode o = (ObjectNode) node;
        JsonNode code = o.get("code");
        if (code != null && code.isIntegralNumber() && code.intValue() != 0) {
            String name = texts.name(code.intValue());
            Integer type = o.has("type") ? null : texts.type(code.intValue());
            o.put("code", texts.catalogCode(code.intValue()));
            if (name != null) o.put("name", name);
            if (type != null) o.put("type", type);
        }
        JsonNode description = o.get("description");
        if (description != null && description.isIntegralNumber()) {
            String text = texts.describe(description.longValue());
            if (text != null) o.put("descriptionText", text);
        }
        if ("SelectOption".equals(o.path("kind").asString(""))) {
            var optionTexts = o.putArray("optionTexts");
            for (JsonNode opt : o.get("options")) {
                String text = texts.describe(opt.longValue());
                if (text == null) optionTexts.addNull();
                else optionTexts.add(text);
            }
        }
        for (Map.Entry<String, JsonNode> e : o.properties()) {
            if (!e.getValue().isValueNode()) label(e.getValue(), texts);
        }
    }

    public static ObjectNode error(JsonMapper json, String message) {
        ObjectNode out = json.createObjectNode();
        out.put("type", "error");
        out.put("message", message);
        return out;
    }

    private static ObjectNode board(JsonMapper json, Board board) {
        ObjectNode b = json.valueToTree(board);
        var recent = json.createArrayNode();
        for (Message m : board.recent()) recent.add(message(json, m));
        b.set("recent", recent);
        return b;
    }

    /** A message as JSON, with its record name as {@code kind}. */
    static ObjectNode message(JsonMapper json, Message m) {
        ObjectNode n = json.valueToTree(m);
        n.put("kind", m.getClass().getSimpleName());
        return n;
    }

    /** Blanks the code of every card in {@code node} that the board's seat can't see. */
    static JsonNode masked(JsonMapper json, ObjectNode node, Board board) {
        mask(node, board);
        return node;
    }

    private static void mask(JsonNode node, Board board) {
        if (node.isArray()) {
            for (JsonNode e : node) mask(e, board);
            return;
        }
        if (!node.isObject()) return;
        ObjectNode o = (ObjectNode) node;
        if (o.has("code") && o.has("controller") && o.has("location") && o.has("sequence")) {
            CardRef ref = new CardRef(o.get("code").intValue(), o.get("controller").intValue(), o.get("location").intValue(),
                    o.get("sequence").intValue(), o.has("position") ? o.get("position").intValue() : 0);
            if (!visible(ref, board)) o.put("code", 0);
            // YGO-291: a card in a deck says which deck, not where in it. A search listed each card's real position, which
            // told a player where their cards lay; answers go by the list's index, so nothing needs it.
            if ((ref.location() & 0x7f) == 0x01) o.put("sequence", 0);   // LOCATION_DECK
            return;
        }
        for (Map.Entry<String, JsonNode> e : o.properties()) mask(e.getValue(), board);
    }

    /**
     * Whether the board's seat may know which card {@code ref} is. The opponent's hand and Extra Deck only where the board
     * has their cards (a revealed one, YGO-151, a hand kept public, YGO-183, face-up Extra Deck cards, YGO-188); decks
     * never. Xyz materials always.
     */
    /**
     * Whether an effect has just shown the seat this card of the opponent's hand, and it hasn't moved since (YGO-224:
     * Dragged Down into the Grave shows you their hand, then has you pick one; the pick showed card backs). Read from
     * what happened since the seat last answered: the card at that place, with that code, in a confirm sent to the seat,
     * and no card moved in or out of that hand after it.
     */
    private static boolean shownJustNow(CardRef ref, Board board) {
        boolean shown = false;
        for (Message m : board.recent()) {
            if (m instanceof Message.Confirm c && c.player() == board.seat()
                    && c.cards().stream().anyMatch(r -> r.code() == ref.code() && r.controller() == ref.controller()
                            && r.location() == ref.location() && r.sequence() == ref.sequence())) shown = true;
            else if (m instanceof Message.Move v && (inHand(v.from(), ref.controller()) || inHand(v.to(), ref.controller())))
                shown = false;
        }
        return shown;
    }

    private static boolean inHand(CardRef c, int controller) {
        return c.location() == Board.LOCATION_HAND && c.controller() == controller;
    }

    static boolean visible(CardRef ref, Board board) {
        if (ref.controller() == board.seat()) return true;
        if ((ref.location() & Board.LOCATION_OVERLAY) != 0) return true;
        return switch (ref.location()) {
            case Board.LOCATION_GRAVE -> true;
            case Board.LOCATION_HAND -> board.opponent().hand().stream()
                    .anyMatch(c -> c != null && c.known() && c.sequence() == ref.sequence())
                    || shownJustNow(ref, board);
            // Their whole Extra Deck when revealed (YGO-151), else its face-up cards (YGO-188: Pendulum Monsters).
            case Board.LOCATION_EXTRA -> board.opponent().extra().stream()
                    .anyMatch(c -> c != null && c.known() && c.sequence() == ref.sequence());
            case Board.LOCATION_MZONE, Board.LOCATION_SZONE, Board.LOCATION_REMOVED -> {
                Board.Card c = board.find(ref);
                yield c != null && c.known();
            }
            default -> false;   // the opponent's hand, deck and Extra Deck
        };
    }
}
