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

    /**
     * The {@code state} message: sent on connecting and after every change.
     *
     * <pre>{"type": "state", "duel": id, "seat": 0|1, "seq": answers so far, "status": "ACTIVE"|"FINISHED",
     *  "board": {...}, "prompt": {"kind": "SelectCard", ...} or null, "waitingFor": "you"|"opponent"|null,
     *  "result": {...} or null}</pre>
     * An answer must echo {@code seq}, so a resent or stale answer is refused rather than applied twice.
     */
    public static ObjectNode state(JsonMapper json, UUID id, LiveDuel duel, int player, String status, DuelResult result) {
        Board board = duel.board(player);
        ObjectNode out = json.createObjectNode();
        out.put("type", "state");
        out.put("duel", id.toString());
        out.put("seat", duel.seatOf(player));
        out.put("seq", duel.answers());
        out.put("status", status);
        out.set("board", board(json, board));
        boolean active = "ACTIVE".equals(status);   // a conceded duel's engine still has a prompt waiting
        out.set("prompt", active ? duel.promptFor(player).map(p -> masked(json, message(json, p), board)).orElse(null) : null);
        Integer waiting = active ? duel.waitingFor().orElse(null) : null;
        if (waiting == null) out.putNull("waitingFor");
        else out.put("waitingFor", waiting == player ? "you" : "opponent");
        out.set("result", result == null ? null : json.valueToTree(result));
        return out;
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
            return;
        }
        for (Map.Entry<String, JsonNode> e : o.properties()) mask(e.getValue(), board);
    }

    /** Whether the board's seat may know which card {@code ref} is. */
    static boolean visible(CardRef ref, Board board) {
        if (ref.controller() == board.seat()) return true;
        return switch (ref.location()) {
            case Board.LOCATION_GRAVE -> true;
            case Board.LOCATION_MZONE, Board.LOCATION_SZONE, Board.LOCATION_REMOVED -> {
                Board.Card c = board.find(ref);
                yield c != null && c.known();
            }
            default -> false;   // the opponent's hand, deck and Extra Deck
        };
    }
}
