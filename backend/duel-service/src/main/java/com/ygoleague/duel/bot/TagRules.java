package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message.Activatable;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * Card rules read from the tags alone (YGO-277), for the cards no rule judged in the March 2017 pool. The pool has no
 * Gauntlet tiers to go card by card, so each rule is a kind of effect, the same for every card of that kind
 * (docs/bot-card-rules.md, "Card rules for the 2017 fallback"). A card takes one only when every effect it activates is
 * of that kind; a card with another effect stays with the fallback.
 * <p>
 * These are my calls, made while Theo was away (2026-12-27): they're general play, not a deck's plan.
 */
final class TagRules {

    private final CardRules rules;
    private final Values values;

    TagRules(CardRules rules) {
        this.rules = rules;
        this.values = rules.values();
    }

    /** The tag rule for a card, or null when its effects aren't all of one kind these rules know. */
    CoverageRules.Cover cover(int code) {
        // A hand trap keeps its own rule (YGO-273, Theo's calls: Effect Veiler on a play worth it).
        if (rules.handTraps().is(code)) return null;
        List<CardTags.Effect> activated = values.tags().effects(code).stream().filter(TagRules::activated).toList();
        if (activated.isEmpty()) return null;
        if (activated.stream().allMatch(TagRules::protects)) return CoverageRules.Cover.PROTECT;
        if (activated.stream().allMatch(TagRules::negatesMonster)) return CoverageRules.Cover.NEGATE_MONSTER;
        if (activated.stream().allMatch(TagRules::extraAttack)) return CoverageRules.Cover.EXTRA_ATTACK;
        if (activated.stream().allMatch(TagRules::locksSpellTraps)) return CoverageRules.Cover.SPELL_TRAP_LOCK;
        return null;
    }

    CardRules.Verdict verdict(CoverageRules.Cover cover, Activatable a, Board board, boolean response) {
        return switch (cover) {
            case PROTECT -> protect(a, board, response);
            case NEGATE_MONSTER -> negateMonster(board, response);
            case EXTRA_ATTACK -> extraAttack(a, board, response);
            case SPELL_TRAP_LOCK -> spellTrapLock(a, board, response);
            default -> CardRules.Verdict.no("not a tag rule");
        };
    }

    static boolean activated(CardTags.Effect e) {
        return e.when().startsWith("activate") || e.when().equals("ignition") || e.when().startsWith("quick");
    }

    private static boolean plain(CardTags.Effect e) {
        return !e.removes() && !e.does("specialsummon") && !e.does("draw") && !e.does("search") && !e.does("control");
    }

    /** "Can't be destroyed", "unaffected" (Stardust Spark Dragon, Bujingi Hare): protection, nothing else. */
    static boolean protects(CardTags.Effect e) {
        return plain(e) && (e.does("protect") || e.does("immune") || e.does("effect-protect") || e.does("battle-protect"))
                && !e.when().equals("ignition");
    }

    /** Negating the effects of the opponent's face-up monster, targeted (Breakthrough Skill, Black Ray Lancer). */
    static boolean negatesMonster(CardTags.Effect e) {
        return plain(e) && e.does("negate-effects") && ("opp".equals(e.side()) || "both".equals(e.side()))
                && "target".equals(e.scope());
    }

    /** A second attack for one of the bot's monsters (Gray Wing, Hi-Five the Sky, Gagaga Samurai). */
    static boolean extraAttack(CardTags.Effect e) {
        return plain(e) && e.does("extra-attack");
    }

    /**
     * Neither player (or the opponent) can activate Spells and Traps, and nothing else (Sasuke Samurai #2, Anti-Magic
     * Arrows, Bujin Regalia - The Mirror). The tag reader reads what the lock stops from its script (no-spell-trap).
     */
    static boolean locksSpellTraps(CardTags.Effect e) {
        return e.does("no-spell-trap") && ("both".equals(e.side()) || "opp".equals(e.side()))
                && e.actions().stream().allMatch(x -> x.equals("no-activate") || x.equals("no-spell-trap"));
    }

    // ---- protection: when a card of the bot's is about to go

    /**
     * Only in answer to the opponent, when one of the bot's cards is about to go: their chain link destroys, banishes
     * or takes it ({@link CardRules#threatened}), or their attack destroys it. Used at once, the fallback spent it on
     * nothing. The threatened card is the target (the most valuable one), or the card itself for one that protects
     * only itself.
     */
    private CardRules.Verdict protect(Activatable a, Board board, boolean response) {
        if (!response || board.myTurn() && board.chain().isEmpty()) return CardRules.Verdict.no("kept for when a card of the bot's is about to go");
        CardTags.Effect e = rules.effectOf(a, board).orElse(null);
        Card self = board.find(a.card());
        boolean onlyItself = e != null && "self".equals(e.scope());
        Predicate<Card> fits = c -> e == null || e.filter().isEmpty() || values.passes(e, c);
        Card threatened = Stream.concat(board.me().fieldMonsters(), board.me().fieldSpells())
                .filter(c -> rules.threatened(c, board) || lostInBattle(c, board))
                .filter(c -> !onlyItself || self != null && CardRules.same(c, self))
                .filter(fits)
                .max(Comparator.comparingInt(c -> values.worth(c, board))).orElse(null);
        if (threatened == null) return CardRules.Verdict.no("none of the bot's cards is about to go");
        return new CardRules.Verdict(values.worth(threatened, board), onlyItself ? null : threatened.ref(),
                "keeps a card that was about to go");
    }

    /** The bot's monster under the opponent's attack, which the battle destroys. */
    private static boolean lostInBattle(Card mine, Board board) {
        Card[] battle = CardRules.lastAttack(board);
        if (battle == null || battle[1] == null || battle[0].controller() == board.seat() || !CardRules.same(battle[1], mine)) return false;
        int attack = battle[0].attack();
        return mine.inAttack() ? attack >= mine.attack() : mine.faceUp() && attack > mine.defense();
    }

    // ---- negating a monster: on an effect worth stopping

    /**
     * In answer to the opponent's face-up monster's effect when it's worth stopping (it removes the bot's cards, draws,
     * searches or Special Summons: {@link HandTraps#worthNegating}, Effect Veiler's rule, Theo's call in YGO-273),
     * that monster the target. Never in the bot's own Main Phase on a monster that does nothing yet.
     */
    private CardRules.Verdict negateMonster(Board board, boolean response) {
        if (!response) return CardRules.Verdict.no("kept for an effect worth stopping");
        Card c = rules.handTraps().worthNegating(board);
        if (c == null) return CardRules.Verdict.no("no effect worth stopping");
        return new CardRules.Verdict(values.worth(c, board), c.ref(), "stops an effect worth stopping");
    }

    // ---- a lock on Spells and Traps: before the bot's attacks, against set cards

    /**
     * Theo's call (2026-12-27): in the bot's own turn, before its attacks (Main Phase 1, or the start of the Battle
     * Phase for the cards that wait for it), when the opponent has a face-down Spell or Trap and the bot means to
     * attack or summon (it has a monster in Attack Position after its first turn, or a monster in hand in Main Phase 1).
     * Never while the bot still holds a Spell in hand in Main Phase 1: the lock stops its own Spells too, so those come
     * first. Never when its LP cost would leave the bot in lethal range. Used at once, the fallback paid for it with
     * nothing set to stop.
     */
    private CardRules.Verdict spellTrapLock(Activatable a, Board board, boolean response) {
        if (response || !board.myTurn() || board.phase() != MAIN1 && board.phase() != BATTLE_START)
            return CardRules.Verdict.no("in the bot's own turn, before its attacks");
        long theirSet = board.opponent().fieldSpells().filter(c -> !c.faceUp() && c.location() == LOCATION_SZONE).count();
        if (theirSet == 0) return CardRules.Verdict.no("the opponent has no face-down Spell or Trap");
        boolean attacks = board.turn() > 1 && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
        boolean summons = board.phase() == MAIN1 && board.me().hand().stream().anyMatch(Card::isMonster);
        if (!attacks && !summons) return CardRules.Verdict.no("the bot neither attacks nor summons this turn");
        Card self = board.find(a.card());
        if (board.phase() == MAIN1 && board.me().hand().stream().anyMatch(c -> c.isSpell() && (self == null || !CardRules.same(c, self))))
            return CardRules.Verdict.no("the bot's own Spells first: the lock stops them too");
        Optional<CardTags.Effect> e = rules.effectOf(a, board);
        int lp = e.map(CardTags.Effect::lpCost).orElse(0);
        if (lp != 0 && !rules.lpSafe(lp < 0 ? board.myLp() / 2 : lp, List.of(), 0, board))
            return CardRules.Verdict.no("its LP cost would leave the bot in lethal range");
        return new CardRules.Verdict((int) theirSet, null, "locks " + theirSet + " set Spell or Trap before the bot's attacks");
    }

    // ---- extra attack: when the attack wins more than it costs

    /**
     * In the bot's Main Phase 1 (not its first turn), for the attacker whose second attack gains the most in battle
     * ({@link CardRules#battleGainWith}, the same monster counted twice), when that's more than the effect costs
     * (the card itself if it's spent, a discard, LP, a Tribute, material: {@link CardRules#cost}).
     */
    private CardRules.Verdict extraAttack(Activatable a, Board board, boolean response) {
        if (response || !board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1)
            return CardRules.Verdict.no("in the bot's Main Phase 1, before its attacks");
        Optional<CardTags.Effect> e = rules.effectOf(a, board);
        if (e.isEmpty()) return CardRules.Verdict.no("untagged");
        Card self = board.find(a.card());
        boolean selfOnly = "self".equals(e.get().scope());
        boolean spends = a.card().location() == LOCATION_HAND || self != null && !self.faceUp() && a.card().location() == LOCATION_SZONE;
        List<Card> candidates = board.me().fieldMonsters()
                .filter(c -> c.faceUp() && c.inAttack())
                .filter(c -> !selfOnly || self != null && CardRules.same(c, self))
                .filter(c -> selfOnly || e.get().filter().isEmpty() || values.passes(e.get(), c)).toList();
        int now = rules.battleGainWith(List.of(), List.of(), board);
        int cost = rules.cost(e.get(), spends, board);
        CardRules.Verdict best = CardRules.Verdict.no("a second attack wins nothing worth its cost");
        for (Card c : candidates) {
            int gain = rules.battleGainWith(List.of(c.attack()), List.of(), board) - now - cost;
            if (gain > best.gain()) best = new CardRules.Verdict(gain, selfOnly ? null : c.ref(), "a second attack for a " + c.attack());
        }
        if (best.use() && e.get().lpCost() != 0 && !rules.lpSafe(e.get().lpCost() < 0 ? board.myLp() / 2 : e.get().lpCost(), List.of(), 0, board))
            return CardRules.Verdict.no("its LP cost would leave the bot in lethal range");
        return best;
    }
}
