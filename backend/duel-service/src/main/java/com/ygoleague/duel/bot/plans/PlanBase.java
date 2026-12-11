package com.ygoleague.duel.bot.plans;

import com.ygoleague.duel.bot.Bot;
import com.ygoleague.duel.bot.Cards;
import com.ygoleague.duel.bot.Layer;
import com.ygoleague.duel.engine.Answers;
import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.DuelEngine.CardData;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.SelectIdleCmd;
import com.ygoleague.duel.engine.Message.SelectOption;
import com.ygoleague.duel.engine.Message.SelectPosition;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.ygoleague.duel.engine.Board.LOCATION_GRAVE;
import static com.ygoleague.duel.engine.Board.LOCATION_MZONE;
import static com.ygoleague.duel.engine.Board.POS_FACEDOWN_DEFENSE;
import static com.ygoleague.duel.engine.Board.POS_FACEUP_ATTACK;
import static com.ygoleague.duel.engine.Board.POS_FACEUP_DEFENSE;

/**
 * What the game plans after Demise's share (YGO-158): the turn's bookkeeping, the prompts' command numbers, finding a
 * card in a prompt's lists, the card data, and what the duel has shown so far (the opponent's Special Summons, the
 * monsters that attacked this turn, the bot's monsters taken from the opponent). A plan answers its own prompts in
 * {@link #decide}; prompts of the other seat never reach it.
 * <p>
 * It also remembers which monster the stack below chose to summon ({@link #summoning}), read from the idle answer as it
 * passes back through the plan: the Tribute prompt that follows doesn't say what it's for.
 */
abstract class PlanBase implements Layer {

    static final int SUMMON = 0, SPECIAL_SUMMON = 1, REPOSITION = 2, SET_MONSTER = 3, SET_SPELL = 4, ACTIVATE = 5,
            TO_BATTLE = 6, END_TURN = 7;
    static final int BATTLE_ACTIVATE = 0, ATTACK = 1, TO_MAIN2 = 2, BATTLE_END = 3;
    static final int TYPE_NORMAL = 0x10, TYPE_EFFECT = 0x20, TYPE_TOKEN = 0x4000, TYPE_CONTINUOUS = 0x20000,
            TYPE_FIELD = 0x80000, TYPE_EQUIP = 0x40000;
    static final long RACE_FIEND = 0x8;
    static final int ATTRIBUTE_DARK = 0x20;
    /** A face-down monster is attacked only by something this strong (its stats are unknown; the generic bot's line). */
    static final int FACE_DOWN_ATTACK = 1500;

    final Cards cards;

    private int turn = -1;
    private final Map<String, Integer> uses = new HashMap<>();
    /** The opponent's monsters that attacked this turn, by zone. */
    private final Set<Integer> attackedThisTurn = new HashSet<>();
    /** The bot's Monster Zones holding a monster taken from the opponent (Brain Control), until it leaves. */
    final Set<Integer> borrowed = new HashSet<>();
    /** The opponent has Special Summoned this duel (Vanity's Fiend's reason to come out). */
    boolean opponentSpecialSummoned;
    /** The monster the stack chose to Normal or Tribute Summon this turn (its Tributes are picked next), or 0. */
    int summoning;
    /** The bot Normal Summoned or Set this turn (its turn's summon is used). */
    boolean normalSummoned;

    PlanBase(Cards cards) {
        this.cards = cards;
    }

    @Override
    public final Optional<byte[]> answer(Prompt prompt, Board board, Bot below) {
        if (board.turn() != turn) {
            turn = board.turn();
            uses.clear();
            attackedThisTurn.clear();
            summoning = 0;
            normalSummoned = false;
            newTurn(board);
        }
        watch(board);
        watchBoard(board);
        if (prompt.player() != board.seat()) return Optional.empty();
        Bot remembering = (p, b) -> {
            byte[] a = below.answer(p, b);
            if (p instanceof SelectIdleCmd m) remember(m, a);
            return a;
        };
        Optional<byte[]> a = decide(prompt, board, remembering);
        if (prompt instanceof SelectIdleCmd m && a.isPresent()) remember(m, a.get());
        return a;
    }

    /** The plan's answer, or empty to leave the prompt to the card rules below. */
    abstract Optional<byte[]> decide(Prompt prompt, Board board, Bot below);

    /** A new turn began (either player's). */
    void newTurn(Board board) {}

    /** Every board the bot is shown, before the plan answers (and the opponent's prompts' boards never come). */
    void watchBoard(Board board) {}

    private void watch(Board board) {
        for (Message m : board.recent()) {
            switch (m) {
                case Message.Attack a when a.attacker().controller() != board.seat() -> attackedThisTurn.add(a.attacker().sequence());
                case Message.Summoning s when s.type() == Message.MSG_SPSUMMONING && s.card().controller() != board.seat() ->
                        opponentSpecialSummoned = true;
                case Message.Summoning s when s.type() == Message.MSG_SUMMONING && s.card().controller() == board.seat() ->
                        normalSummoned = true;
                case Message.Move mv -> {
                    CardRef from = mv.from(), to = mv.to();
                    if (from.controller() == board.seat() && from.location() == LOCATION_MZONE) borrowed.remove(from.sequence());
                    if (to.controller() == board.seat() && to.location() == LOCATION_MZONE) {
                        borrowed.remove(to.sequence());
                        if (from.location() == LOCATION_MZONE && from.controller() != board.seat()) borrowed.add(to.sequence());
                    }
                }
                default -> { }
            }
        }
    }

    /** Notes the summon an idle answer makes (its Tributes come next). */
    private void remember(SelectIdleCmd m, byte[] answer) {
        int v = ByteBuffer.wrap(answer).order(ByteOrder.LITTLE_ENDIAN).getInt(), kind = v & 0xffff, index = v >>> 16;
        if (kind == SUMMON && index < m.summonable().size()) {
            summoning = m.summonable().get(index).code();
            normalSummoned = true;
        } else if (kind == SET_MONSTER) {
            normalSummoned = true;
        }
    }

    /** Whether one of the opponent's monsters has attacked this turn. */
    boolean attacked(Card c) {
        return attackedThisTurn.contains(c.sequence());
    }

    // ---- the prompts' lists

    static Integer activation(SelectIdleCmd m, int code) {
        for (int i = 0; i < m.activatable().size(); i++) {
            CardRef c = m.activatable().get(i).card();
            if (c.code() == code && c.location() != LOCATION_GRAVE) return i;
        }
        return null;
    }

    static Integer index(List<CardRef> refs, int code) {
        for (int i = 0; i < refs.size(); i++) if (refs.get(i).code() == code) return i;
        return null;
    }

    static Integer chainIndex(List<Activatable> chains, int code) {
        for (int i = 0; i < chains.size(); i++) if (chains.get(i).card().code() == code) return i;
        return null;
    }

    /** The first of {@code wanted}, in that order, among the options. */
    static Optional<byte[]> first(List<CardRef> options, List<Integer> wanted) {
        for (int code : wanted) for (int i = 0; i < options.size(); i++) if (options.get(i).code() == code) return pick(i);
        return Optional.empty();
    }

    static Optional<byte[]> pick(int i) {
        return Optional.of(Answers.cards(List.of(i)));
    }

    /** The option of a zone's card among {@code options}, or -1. */
    static int indexOf(List<CardRef> options, int controller, int location, int sequence) {
        for (int i = 0; i < options.size(); i++) {
            CardRef r = options.get(i);
            if (r.controller() == controller && r.location() == location && r.sequence() == sequence) return i;
        }
        return -1;
    }

    /** The card whose effect is asking: the top link of the chain, if it's the bot's own. */
    static Integer myChainTop(Board board) {
        if (board.chain().isEmpty()) return null;
        Board.Link top = board.chain().getLast();
        return top.player() == board.seat() ? top.code() : null;
    }

    /** The core's question which way to summon (Fusilier Dragon's no-Tribute way): the script's own way is under its code. */
    static Optional<byte[]> ownWay(SelectOption m, int code, boolean own) {
        for (int i = 0; i < m.options().size(); i++) {
            if (((m.options().get(i) >> 20) == code) == own) return Optional.of(Answers.index(i));
        }
        return Optional.empty();
    }

    static Optional<byte[]> position(SelectPosition m, boolean attack) {
        int[] order = attack ? new int[]{POS_FACEUP_ATTACK, POS_FACEUP_DEFENSE, POS_FACEDOWN_DEFENSE}
                : new int[]{POS_FACEDOWN_DEFENSE, POS_FACEUP_DEFENSE, POS_FACEUP_ATTACK};
        for (int p : order) if ((m.positions() & p) != 0) return Optional.of(Answers.index(p));
        return Optional.empty();
    }

    /** At most twice per turn per action: the core may offer the same thing again, and the plan mustn't loop. */
    boolean use(String key) {
        return uses.merge(key, 1, Integer::sum) <= 2;
    }

    // ---- the board

    static boolean has(List<Integer> hand, int code) {
        return hand.contains(code);
    }

    static long count(List<Integer> hand, int code) {
        return hand.stream().filter(c -> c == code).count();
    }

    static List<Integer> hand(Board board) {
        return board.me().hand().stream().map(Card::code).toList();
    }

    static boolean onField(Board board, int code) {
        return board.me().fieldMonsters().anyMatch(c -> c.code() == code);
    }

    static boolean faceUpSpell(Board board, int code) {
        return board.me().fieldSpells().anyMatch(c -> c.code() == code && c.faceUp());
    }

    static boolean setSpell(Board board, int code) {
        return board.me().fieldSpells().anyMatch(c -> c.code() == code && !c.faceUp());
    }

    /** The opponent's strongest face-up ATK, 0 with none. */
    static int theirBest(Board board) {
        return board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
    }

    /** Whether an attacker with {@code atk} destroys {@code t} and survives (a face-down one: only a strong attacker). */
    static boolean beats(int atk, Card t) {
        if (!t.known() || !t.faceUp() && t.code() == 0) return atk >= FACE_DOWN_ATTACK;
        return t.inAttack() ? atk > t.attack() : atk > t.defense();
    }

    /** Whether any face-up Attack Position monster of the bot's destroys {@code t} in battle. */
    static boolean beatable(Card t, Board board) {
        return board.me().fieldMonsters().anyMatch(m -> m.faceUp() && m.inAttack() && beats(m.attack(), t));
    }

    static int stat(Card c) {
        return !c.known() ? 0 : c.inAttack() ? c.attack() : c.defense();
    }

    // ---- card data

    CardData data(int code) {
        return cards.card(code).orElse(null);
    }

    int level(int code) {
        CardData d = data(code);
        return d == null ? 0 : d.level();
    }

    int attack(int code) {
        CardData d = data(code);
        return d == null ? 0 : d.attack();
    }

    int defense(int code) {
        CardData d = data(code);
        return d == null ? 0 : d.defense();
    }

    boolean monster(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0;
    }

    boolean normalMonster(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.type() & TYPE_NORMAL) != 0 && (d.type() & TYPE_EFFECT) == 0;
    }

    boolean dark(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.attribute() & ATTRIBUTE_DARK) != 0;
    }

    boolean fiend(int code) {
        CardData d = data(code);
        return d != null && (d.type() & Board.TYPE_MONSTER) != 0 && (d.race() & RACE_FIEND) != 0;
    }
}
