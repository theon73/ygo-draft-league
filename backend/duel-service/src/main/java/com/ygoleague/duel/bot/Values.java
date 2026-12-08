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
    /** What a face-down Spell or Trap is worth when the bot is about to attack into it (rule 4: it may be Mirror Force). */
    static final int SET_CARD_BEFORE_ATTACK = 500;

    private final CardTags tags;

    Values(CardTags tags) {
        this.tags = tags;
    }

    CardTags tags() {
        return tags;
    }

    /** What a card on the field is worth as it stands, without its threat. */
    int value(Card c) {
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
     * The cards on {@code side} an effect would act on: its zone and filters applied, and for a card that picks its own
     * target, the one it would pick (rule 3: Fissure takes the lowest-ATK monster, the turn player can't choose).
     */
    List<Card> affected(CardTags.Effect e, Side side, Card source) {
        List<Card> pool = new ArrayList<>();
        String zone = e.zone() == null ? "" : e.zone();
        if (zone.contains("monster") || zone.equals("field")) side.fieldMonsters().forEach(pool::add);
        if (zone.contains("spelltrap") || zone.equals("field")) side.fieldSpells().forEach(pool::add);
        pool.removeIf(c -> source != null && c.controller() == source.controller() && c.location() == source.location()
                && c.sequence() == source.sequence());
        pool.removeIf(c -> !passes(e, c));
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

    /** Whether a card passes an effect's filters, as far as this seat can see it. */
    boolean passes(CardTags.Effect e, Card c) {
        for (String f : e.filter()) {
            boolean ok = switch (f) {
                case "faceup" -> c.faceUp();
                case "facedown" -> !c.faceUp();
                case "attack" -> c.inAttack();
                case "defense" -> !c.inAttack();
                case "facedown-defense" -> !c.faceUp() && !c.inAttack();
                case "spelltrap" -> c.location() == LOCATION_SZONE;
                case "monster" -> c.location() == LOCATION_MZONE;
                case "spell" -> c.isSpell() || !c.known();
                case "trap" -> c.isTrap() || !c.known();
                case "token" -> isToken(c);
                default -> passesValue(f, c);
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
        if (f.startsWith("race:")) return raceBit(f.substring(5)).map(b -> (c.race() & b) != 0).orElse(true);
        if (f.startsWith("attribute:")) return attributeBit(f.substring(10)).map(b -> (c.attribute() & b) != 0).orElse(true);
        return true;   // unknown filters (set codes, special states) don't rule a card out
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
        List<Integer> atk = new ArrayList<>(attackers.stream().filter(Card::faceUp).map(Card::attack).toList());
        attackers.stream().filter(c -> !c.faceUp()).forEach(c -> atk.add(CARD));   // a face-down monster: unknown, about a card
        atk.sort(Comparator.reverseOrder());
        int blockersLeft = blockers.size();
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

    // ---- races and attributes, by name (the tags write RACE_MACHINE as race:MACHINE)

    private static java.util.Optional<Long> raceBit(String name) {
        String[] races = {"WARRIOR", "SPELLCASTER", "FAIRY", "FIEND", "ZOMBIE", "MACHINE", "AQUA", "PYRO", "ROCK",
                "WINGEDBEAST", "PLANT", "INSECT", "THUNDER", "DRAGON", "BEAST", "BEASTWARRIOR", "DINOSAUR", "FISH",
                "SEASERPENT", "REPTILE", "PSYCHIC", "DIVINE", "CREATORGOD", "WYRM", "CYBERSE"};
        for (int i = 0; i < races.length; i++) if (races[i].equals(name)) return java.util.Optional.of(1L << i);
        return java.util.Optional.empty();
    }

    private static java.util.Optional<Integer> attributeBit(String name) {
        String[] attributes = {"EARTH", "WATER", "FIRE", "WIND", "LIGHT", "DARK", "DIVINE"};
        for (int i = 0; i < attributes.length; i++) if (attributes[i].equals(name)) return java.util.Optional.of(1 << i);
        return java.util.Optional.empty();
    }
}
