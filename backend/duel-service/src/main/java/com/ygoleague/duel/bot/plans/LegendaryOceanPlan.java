package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Narrow;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectTribute;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Theo's Legendary Ocean plan (YGO-197; docs/deck-plans/legendary-ocean.md): A Legendary Ocean first, so the Level 5
 * WATER monsters come out without Tributes; Levia-Dragon - Daedalus wipes the field unless the bot is well ahead;
 * Fenrir and Mother Grizzly are the Tributes; Mother Grizzly floats into another; Nobleman of Extermination on any Set
 * card of theirs. The rest is the card rules'.
 */
final class LegendaryOceanPlan extends PlanBase {

    static final String ID = "legendary-ocean";

    static final int OCEAN = 295517, DAEDALUS = 37721209, FENRIR = 218704, GRIZZLY = 57839750, NOBLEMAN = 17449108,
            WARRIOR_OF_ATLANTIS = 43797906, PENGUIN = 81306586;
    /** What Mother Grizzly floats into, best first (Theo: typically another Mother Grizzly). */
    static final List<Integer> GRIZZLY_FLOAT = List.of(GRIZZLY, FENRIR, PENGUIN);
    /** The Tributes, best first (Theo: Fenrir is an easy Tribute under the Ocean; Mother Grizzly is sticky fodder). */
    static final List<Integer> TRIBUTES = List.of(FENRIR, GRIZZLY);

    /** Nobleman of Extermination was activated by the plan: its target is a Set card of theirs. */
    private boolean nobleman;

    LegendaryOceanPlan(Cards cards) {
        super(cards);
    }

    @Override
    void newTurn(Board board) {
        nobleman = false;
    }

    @Override
    Optional<byte[]> decide(Prompt prompt, Board board, Bot below) {
        return switch (prompt) {
            case SelectIdleCmd m -> Optional.of(idle(m, board, below));
            case SelectCard m -> selectCard(m, board);
            case SelectTribute m -> tribute(m.cards().stream().map(Message.TributeCard::card).toList(), m.min(), board);
            default -> Optional.empty();
        };
    }

    // ---- main phase

    private byte[] idle(SelectIdleCmd m, Board board, Bot below) {
        boolean myMain = board.myTurn() && (board.phase() == MAIN1 || board.phase() == MAIN2);
        boolean oceanUp = oceanUp(board);
        // 1. The Ocean first: the Level 5s need it to come out without Tributes (Theo).
        Integer ocean = fromHand(m, OCEAN);
        if (ocean != null && myMain && !oceanUp && use("ocean")) return Answers.command(ACTIVATE, ocean);
        // 2. Daedalus wipes the field unless the bot is well ahead (Theo), then attacks into an empty board.
        Integer wipe = onField(m, DAEDALUS);
        if (wipe != null && board.phase() == MAIN1 && board.turn() > 1 && wipeWorthIt(board) && use("daedalus"))
            return Answers.command(ACTIVATE, wipe);
        // 3. Nobleman of Extermination on any Set Spell/Trap of theirs (Theo: play it liberally).
        Integer noble = fromHand(m, NOBLEMAN);
        if (noble == null) noble = activation(m, NOBLEMAN);
        if (noble != null && myMain && theirSet(board) != null && use("nobleman")) {
            nobleman = true;
            return Answers.command(ACTIVATE, noble);
        }
        // 4. Flip a Set Nightmare Penguin to bounce a card of theirs (call 1).
        Integer penguin = index(m.repositionable(), PENGUIN);
        if (penguin != null && board.phase() == MAIN1 && board.turn() > 1 && flipPenguin(m.repositionable().get(penguin), board)
                && use("penguin"))
            return Answers.command(REPOSITION, penguin);
        Predicate<Activatable> held = a -> a.card().code() == DAEDALUS && a.card().location() == LOCATION_MZONE
                || a.card().code() == OCEAN && a.card().location() == LOCATION_HAND && oceanUp;
        return Narrow.idle(m, board, below, r -> false, held);
    }

    private static Integer fromHand(SelectIdleCmd m, int code) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == code && c.location() == LOCATION_HAND) return i;
        }
        return null;
    }

    private static Integer onField(SelectIdleCmd m, int code) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == code && c.location() == LOCATION_MZONE) return i;
        }
        return null;
    }

    static boolean oceanUp(Board board) {
        return faceUpSpell(board, OCEAN);
    }

    /**
     * Daedalus's wipe: the opponent has cards on the field, and the bot isn't well ahead (Theo: "unless board state is
     * very advantageous"): its own other cards, the Ocean and Daedalus left out, don't outnumber theirs.
     */
    static boolean wipeWorthIt(Board board) {
        long theirs = board.opponent().fieldMonsters().count() + board.opponent().fieldSpells().count();
        if (theirs == 0) return false;
        long mine = board.me().fieldMonsters().filter(c -> c.code() != DAEDALUS).count()
                + board.me().fieldSpells().filter(c -> !(c.code() == OCEAN && c.faceUp())).count();
        return mine <= theirs;
    }

    private static Card theirSet(Board board) {
        return board.opponent().fieldSpells().filter(c -> !c.faceUp() && c.location() == LOCATION_SZONE).findFirst().orElse(null);
    }

    /** The Set Penguin's Flip Summon: it's face-down, and the opponent has a card to bounce. */
    private static boolean flipPenguin(CardRef r, Board board) {
        Card c = board.find(r);
        boolean target = board.opponent().fieldMonsters().findAny().isPresent() || board.opponent().fieldSpells().findAny().isPresent();
        return c != null && !c.faceUp() && target;
    }

    // ---- picks

    private Optional<byte[]> selectCard(SelectCard m, Board board) {
        List<CardRef> options = m.cards();
        if (nobleman && options.stream().anyMatch(r -> r.controller() != board.seat())) {
            nobleman = false;
            for (int i = 0; i < options.size(); i++) if (options.get(i).controller() != board.seat()) return pick(i);
        }
        Integer top = myChainTop(board);
        if (top != null && top == GRIZZLY && options.stream().allMatch(r -> r.location() == LOCATION_DECK))
            return first(options, GRIZZLY_FLOAT);
        return Optional.empty();
    }

    /** The Tributes: Fenrir, then Mother Grizzly, then the weakest (only when one of the first two is there). */
    Optional<byte[]> tribute(List<CardRef> options, int min, Board board) {
        if (options.stream().noneMatch(r -> TRIBUTES.contains(r.code()))) return Optional.empty();
        List<Integer> order = new ArrayList<>();
        for (int code : TRIBUTES)
            for (int i = 0; i < options.size(); i++) if (options.get(i).code() == code && !order.contains(i)) order.add(i);
        List<Integer> rest = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) if (!order.contains(i) && options.get(i).controller() == board.seat()) rest.add(i);
        rest.sort(Comparator.comparingInt(i -> {
            Card c = board.find(options.get(i));
            return c == null ? 0 : c.attack();
        }));
        order.addAll(rest);
        int n = Math.max(1, min);
        if (order.size() < n) return Optional.empty();
        return Optional.of(Answers.cards(order.subList(0, n)));
    }
}
