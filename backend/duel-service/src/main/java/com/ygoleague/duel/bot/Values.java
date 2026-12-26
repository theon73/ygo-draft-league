package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The bot's value model (docs/bot-card-rules.md, "Value"; YGO-119), decided with Theo:
 * <ul>
 *   <li>a face-up monster is worth its stat in its position (ATK in Attack Position, DEF in Defense), and a monster
 *       card at least one card (1000); a token only its stats;</li>
 *   <li>any other card, a face-down one or a card in hand is worth one card: 1000;</li>
 *   <li>a card's <b>threat</b> is what it would take from the other player next turn if left alone, from its tagged
 *       effects, valued against the actual board;</li>
 *   <li>LP count one to one, and a lethal hit counts as losing.</li>
 * </ul>
 */
final class Values {

    /** One card: a Spell, a Trap, a hidden card, a card in hand, and the least a monster card is worth. */
    static final int CARD = 1000;
    /** An Xyz material detached as a cost (YGO-221), and the extra for the last one of a monster that needs it. */
    static final int MATERIAL = 300, LAST_MATERIAL = 500;
    // What a face-down Spell or Trap adds when the bot is about to attack into it (rule 4: it may be Mirror Force):
    // Personality#setCardBeforeAttack, 500 for the balanced bot (YGO-186).

    /** A lethal hit, counted as losing (or winning): far beyond any board. */
    static final int LETHAL = 100_000;

    private final CardTags tags;
    private final Memory memory;

    Values(CardTags tags) {
        this(tags, new Memory());
    }

    Values(CardTags tags, Memory memory) {
        this.tags = tags;
        this.memory = memory;
    }

    CardTags tags() {
        return tags;
    }

    Memory memory() {
        return memory;
    }

    /** How bold the bot plays (YGO-186); {@link Personality#BALANCED} unless its duel says otherwise. */
    private Personality personality = Personality.BALANCED;

    Personality personality() {
        return personality;
    }

    void personality(Personality p) {
        personality = p == null ? Personality.BALANCED : p;
    }

    /**
     * What a card on the field is worth as it stands, without its threat. A face-down monster the bot remembers
     * (YGO-120) is worth its DEF, like any monster in Defense Position.
     */
    int value(Card c) {
        if (!c.faceUp() && c.location() == LOCATION_MZONE) {
            Card seen = memory.recall(c);
            if (seen != null && seen.isMonster()) return isToken(seen) ? seen.defense() : Math.max(CARD, seen.defense());
        }
        if (!c.known() || !c.faceUp()) return CARD;
        if (!c.isMonster()) return CARD;
        int stat = c.inAttack() ? c.attack() : c.defense();
        return isToken(c) ? stat : Math.max(CARD, stat);
    }

    /** What a card is worth to its owner, its threat to the other player included. */
    int worth(Card c, Board board) {
        return value(c) + threat(c, board);
    }

    static boolean isToken(Card c) {
        return (c.type() & 0x4000) != 0;   // TYPE_TOKEN
    }

    /**
     * What a card of the opponent's would take from the bot next turn if left alone (rule 1, Theo's Demise example):
     * its repeatable effects (ignition, quick, Standby Phase triggers, continuous restrictions) valued against the
     * bot's board. Hidden cards have no known threat. Only cards of the board's opponent are judged.
     */
    int threat(Card c, Board board) {
        if (!c.known() || !c.faceUp() || c.controller() == board.seat()) return 0;
        int worst = 0;
        for (CardTags.Effect e : tags.effects(c.code())) {
            if (!repeatable(e)) continue;
            worst = Math.max(worst, effectThreat(e, c, board));
        }
        return worst;
    }

    /** Effects a card on the field can use again each turn: the ones that make it a lasting threat. */
    private static boolean repeatable(CardTags.Effect e) {
        String w = e.when();
        return w.equals("ignition") || w.startsWith("quick") || w.equals("trigger:standby") || w.equals("continuous");
    }

    private int effectThreat(CardTags.Effect e, Card source, Board board) {
        // Seen from the source's controller (the bot's opponent): "opp" and "both" reach the bot's cards.
        if (e.removes() || e.does("control")) {
            if (!"opp".equals(e.side()) && !"both".equals(e.side())) return 0;
            List<Card> hit = affected(e, board.me(), source);
            if (hit.isEmpty()) return 0;
            int scope = "all".equals(e.scope()) ? hit.stream().mapToInt(this::value).sum()
                    : hit.stream().mapToInt(this::value).max().orElse(0);
            return scope;
        }
        if (e.does("damage")) {
            return e.amounts().stream().filter(a -> "opp".equals(a.to()) && a.value() != null)
                    .mapToInt(CardTags.Amount::value).sum();
        }
        if (e.does("cannot-attack") && "continuous".equals(e.when()) && !"own".equals(e.side())) {
            // A lock on attacks: worth the battle damage it stops each turn.
            return board.me().fieldMonsters().filter(m -> m.faceUp() && m.inAttack()).mapToInt(Card::attack).sum();
        }
        if (e.does("stat") && "continuous".equals(e.when()) && e.atk() != null && e.atk() < 0) {
            long n = board.me().fieldMonsters().filter(Card::faceUp).count();
            return (int) (-e.atk() * n);
        }
        return 0;
    }

    /**
     * Whether {@code c}, on {@code owner}'s field, would negate and destroy an effect that targets it and can pay for
     * it now (YGO-261: Owen's Superancient Deepsea King Coelacanth Tributes another monster to do it, and kept eating
     * the bot's targeted cards). Cards that only might (an Archfiend's die) count when the odds are half or better. A
     * card destroyed when targeted (Spirit Reaper) is still a fine target.
     */
    boolean refusesTargeting(Card c, Side owner) {
        if (c.location() != LOCATION_MZONE || !c.faceUp() || !c.known()) return false;
        for (CardTags.Protection p : tags.protection(c.code())) {
            if (!"negates-targeting".equals(p.kind())) continue;
            if (p.chance() != null && p.chance() < 0.5) continue;
            if (canPay(p.cost(), c, owner)) return true;
        }
        return false;
    }

    private static boolean canPay(List<String> cost, Card source, Side owner) {
        for (String k : cost) {
            String[] kv = k.split(":", 2);
            int n = 1;
            try {
                if (kv.length == 2) n = Integer.parseInt(kv[1]);
            } catch (NumberFormatException ignored) {
                // "?Cost.SelfChangePosition" and the like: payable
            }
            if (kv[0].equals("tribute") && owner.fieldMonsters().filter(m -> m.sequence() != source.sequence()).count() < n) return false;
            if (kv[0].equals("discard") && owner.handCount() < n) return false;
        }
        return true;
    }

    /**
     * The cards on {@code side} an effect would act on: its zone and filters applied, and for a card that picks its own
     * target, the one it would pick (rule 3: Fissure takes the lowest-ATK monster, the turn player can't choose).
     */
    List<Card> affected(CardTags.Effect e, Side side, Card source) {
        List<Card> pool = new ArrayList<>();
        String zone = e.zone() == null ? "" : e.zone();
        if (zone.contains("monster") || zone.equals("field")) side.fieldMonsters().forEach(pool::add);
        if (zone.contains("spelltrap") || zone.equals("field")) side.fieldSpells().forEach(pool::add);
        else if (zone.contains("fieldzone")) side.fieldSpells().filter(c -> c.sequence() == 5).forEach(pool::add);   // YGO-200
        pool.removeIf(c -> source != null && c.controller() == source.controller() && c.location() == source.location()
                && c.sequence() == source.sequence());
        pool.removeIf(c -> !passes(e, c));
        if ("target".equals(e.scope())) pool.removeIf(c -> refusesTargeting(c, side));   // YGO-261: Coelacanth
        if ("pick".equals(e.scope()) && !pool.isEmpty()) {
            Comparator<Card> by = switch (e.pick() == null ? "" : e.pick()) {
                case "lowest-atk" -> Comparator.comparingInt(Card::attack);
                case "highest-atk" -> Comparator.comparingInt(Card::attack).reversed();
                case "highest-def" -> Comparator.comparingInt(Card::defense).reversed();
                case "lowest-def" -> Comparator.comparingInt(Card::defense);
                default -> null;
            };
            if (by == null) return pool;   // random: any of them
            return List.of(pool.stream().min(by).orElseThrow());
        }
        return pool;
    }

    /** Whether a card passes an effect's filters, as far as this seat can see it or remembers it. */
    boolean passes(CardTags.Effect e, Card c) {
        Card seen = c.known() && c.faceUp() ? c : memory.recall(c);
        return passes(e, c, seen == null ? c : seen);
    }

    /** {@link #passes(CardTags.Effect, Card)} with the card's stats as given (the tag audit, YGO-199, sees every card). */
    static boolean passes(CardTags.Effect e, Card c, Card stats) {
        return passes(e.filter(), c, stats);
    }

    /** Whether {@code c} passes every filter (an effect's, or the monsters an Equip Spell fits, YGO-200). */
    static boolean passes(List<String> filter, Card c, Card stats) {
        for (String f : filter) {
            boolean ok = switch (f) {
                case "faceup" -> c.faceUp();
                case "facedown" -> !c.faceUp();
                case "attack" -> c.inAttack();
                case "defense" -> !c.inAttack();
                case "facedown-defense" -> !c.faceUp() && !c.inAttack();
                case "spelltrap" -> c.location() == LOCATION_SZONE;
                // On the field a monster is what's in a Monster Zone (a Crystal Beast in a Spell & Trap Zone isn't);
                // in the Graveyard or banished, it's the card's kind (YGO-199: Burial from a Different Dimension).
                case "monster" -> c.location() == LOCATION_MZONE || c.location() != LOCATION_SZONE && (c.isMonster() || !c.known());
                case "normal" -> c.isMonster() && (c.type() & 0x10) != 0 || !c.known();
                case "continuous" -> (c.type() & 0x20000) != 0 || !c.known();
                case "fusion" -> (c.type() & 0x40) != 0 || !c.known();
                case "tuner" -> (c.type() & 0x1000) != 0 || !c.known();
                case "synchro" -> (c.type() & 0x2000) != 0 || !c.known();
                case "xyz" -> (c.type() & 0x800000) != 0 || !c.known();
                case "pendulum" -> (c.type() & 0x1000000) != 0 || !c.known();
                case "ritual" -> (c.type() & 0x80) != 0 || !c.known();
                case "effect" -> (c.type() & 0x20) != 0 || !c.known();
                case "has-effect" -> !c.isMonster() || (c.type() & 0x20) != 0 || !c.known();   // IsNegatable
                case "stzone" -> c.location() != LOCATION_SZONE || c.sequence() < 5;   // not the Field Zone (YGO-200)
                case "spell" -> c.isSpell() || !c.known();
                case "trap" -> c.isTrap() || !c.known();
                case "token" -> isToken(c);
                default -> passesValue(f, stats);
            };
            if (!ok) return false;
        }
        return true;
    }

    private static boolean passesValue(String f, Card c) {
        // Value filters (level<=4, atk>=1500, race:MACHINE...) need the card's stats; a hidden card might pass.
        if (!c.known()) return true;
        try {
            if (f.startsWith("level<=")) return c.level() <= Integer.parseInt(f.substring(7));
            if (f.startsWith("level>=")) return c.level() >= Integer.parseInt(f.substring(7));
            if (f.startsWith("atk<=")) return c.attack() <= Integer.parseInt(f.substring(5));
            if (f.startsWith("atk>=")) return c.attack() >= Integer.parseInt(f.substring(5));
            if (f.startsWith("def<=")) return c.defense() <= Integer.parseInt(f.substring(5));
            if (f.startsWith("def>=")) return c.defense() >= Integer.parseInt(f.substring(5));
        } catch (NumberFormatException e) {
            return true;   // a filter written as an expression: don't rule the card out
        }
        if (f.startsWith("race!:")) return raceBit(f.substring(6)).map(b -> (c.race() & b) == 0).orElse(true);
        if (f.startsWith("attribute!:")) return attributeBit(f.substring(11)).map(b -> (c.attribute() & b) == 0).orElse(true);
        if (f.startsWith("race:")) return raceBit(f.substring(5)).map(b -> (c.race() & b) != 0).orElse(true);
        if (f.startsWith("attribute:")) return attributeBit(f.substring(10)).map(b -> (c.attribute() & b) != 0).orElse(true);
        if (f.startsWith("code:")) {   // YGO-200: one card or several by code; a name the reader didn't resolve passes
            for (String code : f.substring(5).split("\\|")) {
                if (!code.matches("\\d+")) return true;
                if (Integer.parseInt(code) == c.code()) return true;
            }
            return false;
        }
        // YGO-200: archetypes, from each pool card's set codes (card_tags.py); a card outside the pools might pass
        if (f.startsWith("set:")) return CardTags.shipped().inArchetype(c.code(), f.substring(4)).orElse(true);
        return true;   // unknown filters (special states) don't rule a card out
    }

    // ---- the battle ahead

    /**
     * Whether the opponent's monsters could deal lethal battle damage to the bot next turn (rule 1, desperation): each
     * of the bot's monsters blocks one attacker (the strongest it can), the rest hit directly.
     */
    boolean lethalNextTurn(Board board) {
        return damageNextTurn(board.opponent().fieldMonsters().toList(), board.me().fieldMonsters().toList()) >= board.myLp();
    }

    /** Battle damage {@code attackers} could deal past {@code blockers} in one turn. */
    static int damageNextTurn(List<Card> attackers, List<Card> blockers) {
        return damageNextTurn(attackers, blockers.size());
    }

    /** Battle damage {@code attackers} could deal past {@code blockers} monsters in one turn. */
    static int damageNextTurn(List<Card> attackers, int blockers) {
        List<Integer> atk = new ArrayList<>(attackers.stream().filter(Card::faceUp).map(Card::attack).toList());
        attackers.stream().filter(c -> !c.faceUp()).forEach(c -> atk.add(CARD));   // a face-down monster: unknown, about a card
        atk.sort(Comparator.reverseOrder());
        int blockersLeft = blockers;
        int damage = 0;
        for (int a : atk) {
            if (blockersLeft > 0) {
                blockersLeft--;   // blocked
            } else {
                damage += a;
            }
        }
        return damage;
    }

    /** The bot's monsters' total ATK against an empty field this turn (for "a wipe that opens lethal"). */
    static int directDamage(Stream<Card> attackers) {
        return attackers.filter(c -> c.faceUp() && c.inAttack()).mapToInt(Card::attack).sum();
    }

    /**
     * What the bot's attacks would gain this turn (rules 9, 10 and 19): each attacker, strongest first, destroys the
     * opponent's most valuable monster it beats (skipping monsters whose battle reactions punish it), and once their
     * field is empty the rest attack directly. The destroyed monsters' worth plus the direct damage, or {@link #LETHAL}
     * when that damage is lethal.
     */
    int battleGain(List<Integer> attackers, List<Card> theirs, Board board, java.util.function.Predicate<Card> punishes) {
        List<Integer> atk = new ArrayList<>(attackers);
        atk.sort(Comparator.reverseOrder());
        List<Card> left = new ArrayList<>(theirs);
        int gain = 0, direct = 0;
        for (int a : atk) {
            if (left.isEmpty()) {
                direct += a;
                continue;
            }
            Card best = null;
            for (Card t : left) {
                if (punishes.test(t)) continue;
                if (a >= statToBeat(t) + 1 && (best == null || worth(t, board) > worth(best, board))) best = t;
            }
            if (best != null) {
                gain += worth(best, board);
                left.remove(best);
            }
        }
        if (direct >= board.opponentLp()) return LETHAL;
        return gain + direct;
    }

    /** The stat an attack must exceed to destroy a monster; a face-down one the bot doesn't remember: 1499. */
    int statToBeat(Card t) {
        if (!t.faceUp()) {
            Card seen = memory.recall(t);
            return seen != null && seen.isMonster() ? seen.defense() : 1499;
        }
        return t.inAttack() ? t.attack() : t.defense();
    }

    /**
     * What {@code attackers} of the opponent's would cost the bot if they all attacked (rules 14 and 17): each,
     * strongest first, destroys the bot's most valuable monster it beats, else is blocked by one it doesn't beat, else
     * hits directly. Destroyed monsters' value plus the damage; {@link #LETHAL} when the damage is lethal.
     */
    int attacksCost(List<Card> attackers, List<Card> mine, int myLp) {
        List<Card> atk = new ArrayList<>(attackers.stream().filter(c -> c.faceUp() && c.inAttack()).toList());
        atk.sort(Comparator.comparingInt(Card::attack).reversed());
        List<Card> left = new ArrayList<>(mine);
        int cost = 0, direct = 0;
        for (Card a : atk) {
            Card best = null;
            for (Card m : left) {
                int stat = m.faceUp() ? (m.inAttack() ? m.attack() : m.defense()) : statToBeat(m);
                if (a.attack() > stat && (best == null || value(m) > value(best))) best = m;
            }
            if (best != null) {
                cost += value(best);
                if (best.inAttack() && best.faceUp()) direct += a.attack() - best.attack();
                left.remove(best);
            } else if (left.isEmpty()) {
                direct += a.attack();
            }
        }
        if (direct >= myLp) return LETHAL;
        return cost + direct;
    }

    // ---- races and attributes, by name (the tags write RACE_MACHINE as race:MACHINE)

    /** A race filter's bits: one race, or several joined by {@code |} (YGO-195: Mountain's DRAGON|WINGEDBEAST|THUNDER). */
    static java.util.Optional<Long> raceBit(String name) {
        long bits = 0;
        for (String one : name.split("\\|")) {
            java.util.Optional<Long> b = oneRace(one);
            if (b.isEmpty()) return java.util.Optional.empty();
            bits |= b.get();
        }
        return java.util.Optional.of(bits);
    }

    /** An attribute filter's bits: one attribute, or several joined by {@code |}. */
    static java.util.Optional<Integer> attributeBit(String name) {
        int bits = 0;
        for (String one : name.split("\\|")) {
            java.util.Optional<Integer> b = oneAttribute(one);
            if (b.isEmpty()) return java.util.Optional.empty();
            bits |= b.get();
        }
        return java.util.Optional.of(bits);
    }

    private static java.util.Optional<Long> oneRace(String name) {
        String[] races = {"WARRIOR", "SPELLCASTER", "FAIRY", "FIEND", "ZOMBIE", "MACHINE", "AQUA", "PYRO", "ROCK",
                "WINGEDBEAST", "PLANT", "INSECT", "THUNDER", "DRAGON", "BEAST", "BEASTWARRIOR", "DINOSAUR", "FISH",
                "SEASERPENT", "REPTILE", "PSYCHIC", "DIVINE", "CREATORGOD", "WYRM", "CYBERSE"};
        for (int i = 0; i < races.length; i++) if (races[i].equals(name)) return java.util.Optional.of(1L << i);
        return java.util.Optional.empty();
    }

    private static java.util.Optional<Integer> oneAttribute(String name) {
        String[] attributes = {"EARTH", "WATER", "FIRE", "WIND", "LIGHT", "DARK", "DIVINE"};
        for (int i = 0; i < attributes.length; i++) if (attributes[i].equals(name)) return java.util.Optional.of(1 << i);
        return java.util.Optional.empty();
    }
}
