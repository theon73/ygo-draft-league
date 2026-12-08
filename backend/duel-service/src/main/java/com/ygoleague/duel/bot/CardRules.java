package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The bot's card rules 1-8 and 20 (docs/bot-card-rules.md, decided with Theo; YGO-119): which of its cards are worth
 * using now, judged by the value model ({@link Values}) on the families the tags give ({@link CardTags}). {@link
 * GenericBot} asks these for every activation it's offered: a rule says "use it" (and on what), "not now", or nothing
 * (a family the rules don't cover yet, which keeps the generic behaviour).
 */
final class CardRules {

    /** What a rule says about one activation: worth {@code gain} (positive: use it), aimed at {@code target}. */
    record Verdict(int gain, CardRef target, String why) {
        boolean use() {
            return gain > 0;
        }

        static Verdict no(String why) {
            return new Verdict(Integer.MIN_VALUE / 2, null, why);
        }
    }

    /** The families the rules judge. */
    enum Family { DRAW_SEARCH, REMOVAL, EQUIP, TRICK, OTHER }

    private final Values values;
    private final Cards cards;

    CardRules(Values values, Cards cards) {
        this.values = values;
        this.cards = cards;
    }

    Values values() {
        return values;
    }

    // ---- which effect an activation is

    /** The tagged effect behind an activation: a Spell or Trap's activation, or a monster's effect. */
    Optional<CardTags.Effect> effectOf(Activatable a, Board board) {
        List<CardTags.Effect> effects = values.tags().effects(a.card().code());
        if (effects.isEmpty()) return Optional.empty();
        boolean monsterOnField = a.card().location() == LOCATION_MZONE;
        for (CardTags.Effect e : effects) {
            String w = e.when();
            if (monsterOnField && (w.equals("ignition") || w.startsWith("quick"))) return Optional.of(e);
            if (!monsterOnField && w.startsWith("activate")) return Optional.of(e);
        }
        return Optional.empty();
    }

    Family family(Activatable a, Board board) {
        if (values.tags().card(a.card().code()).map(c -> c.equip() != null).orElse(false)) return Family.EQUIP;
        Optional<CardTags.Effect> e = effectOf(a, board);
        if (e.isEmpty()) return Family.OTHER;
        CardTags.Effect x = e.get();
        if (x.removes() && !"own".equals(x.side())) return Family.REMOVAL;
        if (x.does("stat") && x.untilEndOfTurn()) return Family.TRICK;
        if ((x.does("draw") || x.does("search")) && !x.removes()) return Family.DRAW_SEARCH;
        return Family.OTHER;
    }

    // ---- rule 8: draw and search

    /**
     * Draw and search first, unless it could leave the bot unable to draw next turn (a hard rule); Upstart Goblin held
     * when the opponent's 1000 LP could save them from lethal this turn; draws that help the opponent too only when
     * the bot's hand is the smaller.
     */
    Verdict drawSearch(CardTags.Effect e, Board board) {
        int draws = e.amounts().stream().filter(x -> "draw".equals(x.kind()) && "own".equals(x.to()))
                .mapToInt(x -> x.value() == null ? 2 : x.value()).sum();
        if (e.does("search")) draws = Math.max(draws, 1);
        if (board.me().deckCount() - draws < 1) return Verdict.no("would leave no card to draw next turn");
        boolean feedsOpponent = e.amounts().stream().anyMatch(x -> "recover".equals(x.kind()) && "opp".equals(x.to()));
        if (feedsOpponent && board.myTurn() && Values.directDamage(board.me().fieldMonsters()) >= board.opponentLp()
                && board.opponent().fieldMonsters().findAny().isEmpty())
            return Verdict.no("the opponent's LP gain could save them from lethal");
        boolean drawsForThem = e.amounts().stream().anyMatch(x -> "draw".equals(x.kind()) && !"own".equals(x.to()));
        if (drawsForThem && board.me().hand().size() >= board.opponent().handCount())
            return Verdict.no("they'd draw as much or more");
        return new Verdict(1, null, "draw or search first");
    }

    // ---- rules 1-4: removal

    /**
     * Removal used by the bot now (rules 1-4): what the opponent loses (value and threat) beats what the bot loses (its
     * own cards a both-sides wipe takes) plus the cost (the card itself, discards, Tributes, LP). Battle first: monsters
     * the bot can destroy in battle this turn don't count (unless clearing the field opens lethal). Desperation: used
     * anyway when the bot would otherwise lose next turn. {@code event} is the card a response is about (the summoned
     * monster or the attacker), or null.
     */
    Verdict removal(CardTags.Effect e, Card source, boolean spendsCard, Card event, Board board) {
        Side opp = board.opponent(), me = board.me();
        List<Card> theirs = new ArrayList<>();
        List<Card> mine = new ArrayList<>();
        switch (e.scope() == null ? "" : e.scope()) {
            case "event", "attacker" -> {
                if (event == null || event.controller() == board.seat()) return Verdict.no("no opposing card to answer");
                if (!values.passes(e, event)) return Verdict.no("the card doesn't pass its filter");
                theirs.add(event);
            }
            case "all" -> {
                if ("opp".equals(e.side()) || "both".equals(e.side())) theirs.addAll(values.affected(e, opp, source));
                if ("both".equals(e.side())) mine.addAll(values.affected(e, me, source));
            }
            case "pick" -> {
                if ("opp".equals(e.side()) || "both".equals(e.side())) theirs.addAll(values.affected(e, opp, source));
            }
            default -> {   // target or choose: the bot picks the opponent's best
                List<Card> options = values.affected(e, opp, source);
                options.sort(Comparator.comparingInt((Card c) -> worthToRemove(e, c, board)).reversed());
                int n = e.count() == null ? 1 : Math.max(1, e.count());
                theirs.addAll(options.subList(0, Math.min(n, options.size())));
            }
        }
        if (theirs.isEmpty()) return Verdict.no("nothing of the opponent's to hit");

        boolean opensLethal = opensLethal(theirs, board);
        List<Card> beatable = opensLethal ? List.of() : beatableInBattle(board);
        int gainFromThem = 0;
        for (Card c : theirs) {
            if (beatable.stream().anyMatch(b -> same(b, c))) continue;   // battle first (rules 2 and 3)
            gainFromThem += worthToRemove(e, c, board);
        }
        int lossFromMine = mine.stream().mapToInt(values::value).sum();
        int cost = cost(e, spendsCard, board);
        int gain = gainFromThem - lossFromMine - cost;
        String why = "removes " + gainFromThem + ", loses " + lossFromMine + ", costs " + cost;
        if (gain <= 0 && values.lethalNextTurn(board) && !stillLethalAfter(theirs, mine, board)) {
            gain = 1;   // rule 1: the bot would otherwise lose
            why = "desperation: lethal next turn otherwise";
        }
        if (gain <= 0 && opensLethal && board.myTurn() && board.phase() == MAIN1) {
            gain = 1;   // rule 2: clearing the field opens lethal direct damage
            why = "opens lethal";
        }
        CardRef target = theirs.size() == 1 ? theirs.getFirst().ref() : null;
        return new Verdict(gain, target, why);
    }

    /** What removing one of the opponent's cards is worth: its value and threat; a bounce leaves them the card. */
    int worthToRemove(CardTags.Effect e, Card c, Board board) {
        int w = values.worth(c, board);
        if (!c.faceUp() && c.location() == LOCATION_SZONE && aboutToAttack(board)) w += Values.SET_CARD_BEFORE_ATTACK;
        if (e.does("bounce") && !extraDeckMonster(c)) w -= Values.CARD;   // they keep the card (rule 3)
        return w;
    }

    private int cost(CardTags.Effect e, boolean spendsCard, Board board) {
        int cost = spendsCard ? Values.CARD : 0;
        cost += e.discards() * Values.CARD;
        if (e.tributes() > 0) {
            cost += board.me().fieldMonsters().mapToInt(values::value).sorted().limit(e.tributes()).sum();
        }
        int lp = e.lpCost();
        cost += lp < 0 ? board.myLp() / 2 : lp;
        return cost;
    }

    private static boolean extraDeckMonster(Card c) {
        return c.known() && (c.type() & (0x40 | 0x2000 | 0x800000 | 0x4000000)) != 0;   // Fusion, Synchro, Xyz, Link
    }

    /** Whether it's the bot's Main Phase 1 with monsters ready to attack: Set cards it attacks into may be traps. */
    boolean aboutToAttack(Board board) {
        return board.myTurn() && board.phase() == MAIN1 && board.turn() > 1
                && board.me().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
    }

    /**
     * The opponent's monsters the bot can destroy in battle this turn (rules 2-3, "battle first"): each of its
     * Attack Position monsters (and the best monster it could still Normal Summon, {@link #summonableAttack}) beats
     * one, the weakest attacker that can, skipping monsters whose battle reactions punish the attack (Newdoria, D.D.
     * Warrior Lady). Empty outside the bot's Main Phase 1.
     */
    List<Card> beatableInBattle(Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return List.of();
        List<Integer> attackers = new ArrayList<>(board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                .map(Card::attack).sorted().toList());
        if (summonableAttack > 0) {
            attackers.add(summonableAttack);
            attackers.sort(null);
        }
        List<Card> targets = new ArrayList<>(board.opponent().fieldMonsters().toList());
        targets.sort(Comparator.comparingInt((Card c) -> values.worth(c, board)).reversed());
        List<Card> beaten = new ArrayList<>();
        for (Card t : targets) {
            if (punishesAttack(t)) continue;
            int need = !t.faceUp() ? 1500 : t.inAttack() ? t.attack() + 1 : t.defense() + 1;
            for (int i = 0; i < attackers.size(); i++) {
                if (attackers.get(i) >= need) {
                    attackers.remove(i);
                    beaten.add(t);
                    break;
                }
            }
        }
        return beaten;
    }

    /** The ATK of the best monster the bot could still Normal Summon this turn without a Tribute (set by the bot). */
    int summonableAttack;

    /** A face-up monster whose battle reaction costs its attacker (rule 2: Newdoria, D.D. Warrior Lady). */
    boolean punishesAttack(Card c) {
        if (!c.faceUp() || !c.known()) return false;
        for (CardTags.Effect e : values.tags().effects(c.code())) {
            boolean reaction = e.when().equals("trigger:destroyed-by-battle") || e.when().equals("trigger:battled");
            if (reaction && (e.removes() || e.does("banish")) && !"own".equals(e.side())) return true;
        }
        return false;
    }

    private boolean opensLethal(List<Card> removed, Board board) {
        boolean clears = board.opponent().fieldMonsters().allMatch(c -> removed.stream().anyMatch(r -> same(r, c)));
        return clears && board.myTurn() && board.phase() == MAIN1 && board.turn() > 1
                && Values.directDamage(board.me().fieldMonsters()) >= board.opponentLp();
    }

    private boolean stillLethalAfter(List<Card> theirs, List<Card> mine, Board board) {
        List<Card> attackers = board.opponent().fieldMonsters().filter(c -> theirs.stream().noneMatch(t -> same(t, c))).toList();
        List<Card> blockers = board.me().fieldMonsters().filter(c -> mine.stream().noneMatch(m -> same(m, c))).toList();
        return Values.damageNextTurn(attackers, blockers) >= board.myLp();
    }

    static boolean same(Card a, Card b) {
        return a.controller() == b.controller() && a.location() == b.location() && a.sequence() == b.sequence();
    }

    // ---- rules 5-6: equips

    /**
     * An equip valued on every legal monster, the bot's and the opponent's, the best placement taken (rules 5 and 6).
     * On the bot's monster: when it wins a battle this turn (Main Phase 1) or protects the monster (lifts it above the
     * opponent's best and the next-turn baseline), else not; the strongest compatible monster unless only a weaker
     * one would newly win a battle. On the opponent's: a weakener that lets the bot win a battle or stops one of
     * theirs running a bot monster over; a can't-attack lock worth the damage it stops.
     */
    Verdict equip(int code, Board board) {
        Optional<CardTags.Card> card = values.tags().card(code);
        if (card.isEmpty()) return Verdict.no("untagged equip");
        int atk = 0;
        boolean cannotAttack = false;
        for (CardTags.Effect e : card.get().effects()) {
            if (!"equip".equals(e.when())) continue;
            if (e.atk() != null) atk += e.atk();
            if (e.does("cannot-attack")) cannotAttack = true;
        }
        if (atk == 0 && !cannotAttack) return Verdict.no("an equip the rules don't value yet");
        String who = card.get().equip() == null ? "any" : card.get().equip();
        Verdict best = Verdict.no("no placement worth it");
        boolean main1 = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        int baseline = values.tags().nextTurnBaseline();
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        if (!"opp".equals(who) && atk > 0) {
            // Strongest first, so ties keep the strongest (Theo); a weaker one only wins on a strictly better gain.
            List<Card> mine = board.me().fieldMonsters().filter(Card::faceUp)
                    .sorted(Comparator.comparingInt(Card::attack).reversed()).toList();
            for (Card m : mine) {
                int gain = Integer.MIN_VALUE / 2;
                String why = "";
                if (main1 && m.inAttack()) {
                    Card newly = newlyBeats(m.attack(), m.attack() + atk, board);
                    if (newly != null) {
                        gain = values.worth(newly, board) - Values.CARD;
                        why = "wins a battle against " + newly.code();
                    }
                }
                if (gain <= 0 && !main1) {
                    int stat = m.inAttack() ? m.attack() : m.defense();
                    int after = m.inAttack() ? m.attack() + atk : m.defense();
                    boolean wasSafe = stat > theirBest && stat > baseline;
                    boolean nowSafe = after > theirBest && after > baseline;
                    if (!wasSafe && nowSafe) {
                        gain = values.value(m) + Math.max(0, theirBest - stat) - Values.CARD
                                - (setCards(board) > 0 ? 300 : 0);
                        why = "protects it";
                    }
                }
                if (gain > best.gain()) best = new Verdict(gain, m.ref(), why);
            }
        }
        if (!"own".equals(who)) {
            final int change = atk;
            for (Card t : board.opponent().fieldMonsters().filter(Card::faceUp).toList()) {
                int gain = Integer.MIN_VALUE / 2;
                String why = "";
                if (cannotAttack && t.attack() > 0 && beatableInBattle(board).stream().noneMatch(b -> same(b, t))) {
                    gain = Math.min(t.attack(), board.myLp()) - Values.CARD;
                    why = "stops its attacks";
                } else if (atk < 0) {
                    if (main1 && board.me().fieldMonsters().anyMatch(m -> m.faceUp() && m.inAttack()
                            && m.attack() > t.attack() + change && m.attack() <= statToBeat(t))) {
                        gain = values.worth(t, board) - Values.CARD;
                        why = "weakens it into a battle the bot wins";
                    } else if (!main1 && t.attack() > baseline && t.attack() + atk <= baseline) {
                        gain = Values.CARD;
                        why = "it no longer runs the bot over";
                    }
                }
                if (gain > best.gain()) best = new Verdict(gain, t.ref(), why);
            }
        }
        return best;
    }

    /** An opponent's monster an attacker newly destroys with {@code after} ATK that it couldn't with {@code before}. */
    private Card newlyBeats(int before, int after, Board board) {
        Card best = null;
        for (Card t : board.opponent().fieldMonsters().toList()) {
            if (punishesAttack(t)) continue;
            int need = statToBeat(t) + 1;
            if (before < need && after >= need && (best == null || values.worth(t, board) > values.worth(best, board))) best = t;
        }
        return best;
    }

    private static int statToBeat(Card t) {
        if (!t.faceUp()) return 1499;
        return t.inAttack() ? t.attack() : t.defense();
    }

    static long setCards(Board board) {
        return board.opponent().fieldSpells().filter(c -> !c.faceUp()).count();
    }

    // ---- rule 7: battle tricks

    /**
     * A stat change until the end of the turn, in a battle now (rule 7): used only when it flips the battle's result,
     * on the bot's monster (+ATK) or the opponent's (-ATK). {@code attacker} and {@code target} are the battle's cards.
     */
    Verdict trick(CardTags.Effect e, Card attacker, Card target, Board board) {
        if (e.atk() == null || attacker == null || target == null) return Verdict.no("not in a battle");
        if (!attacker.faceUp() || !target.faceUp()) return Verdict.no("a face-down monster");
        boolean mineAttacks = attacker.controller() == board.seat();
        Card mine = mineAttacks ? attacker : target, theirs = mineAttacks ? target : attacker;
        int delta = e.atk();
        // +ATK goes on the bot's monster, -ATK on the opponent's (the stat that fights is ATK in Attack Position).
        int[] before = battle(attacker, target, 0, 0);
        int[] after = mineAttacks
                ? battle(attacker, target, delta > 0 ? delta : 0, delta < 0 ? delta : 0)
                : battle(attacker, target, delta < 0 ? delta : 0, delta > 0 ? delta : 0);
        // before/after: {attacker destroyed, target destroyed}
        int mineIdx = mineAttacks ? 0 : 1, theirsIdx = 1 - mineIdx;
        int swing = (before[mineIdx] - after[mineIdx]) * values.value(mine)
                + (after[theirsIdx] - before[theirsIdx]) * values.worth(theirs, board);
        if (swing <= 0) return Verdict.no("doesn't flip the battle");
        return new Verdict(swing - Values.CARD, delta > 0 ? mine.ref() : theirs.ref(), "flips the battle");
    }

    /** Which of two battling monsters is destroyed (1) or not (0), {attacker, target}, after ATK changes. */
    private static int[] battle(Card attacker, Card target, int attackerBoost, int targetBoost) {
        int a = attacker.attack() + attackerBoost;
        if (target.inAttack()) {
            int t = target.attack() + targetBoost;
            return new int[]{a <= t ? 1 : 0, a >= t ? 1 : 0};
        }
        int d = target.defense();
        return new int[]{0, a > d ? 1 : 0};
    }

    // ---- rule 20: setting cards while holding a wipe

    /**
     * Whether the bot holds a Spell/Trap wipe that hits both sides (Heavy Storm): then it Sets only the cards it
     * expects to use on the opponent's next turn (rule 20).
     */
    boolean holdsSpellTrapWipe(Board board) {
        for (Card c : board.me().hand()) {
            for (CardTags.Effect e : values.tags().effects(c.code())) {
                if (e.when().startsWith("activate") && e.removes() && "both".equals(e.side()) && "all".equals(e.scope())
                        && (e.hasFilter("spelltrap") || "spelltrap".equals(e.zone()))) return true;
            }
        }
        return false;
    }

    /** A Trap worth Setting for the opponent's next turn: one that answers attacks or summons, when they have monsters. */
    boolean neededNextTurn(int code, Board board) {
        boolean theyHaveMonsters = board.opponent().fieldMonsters().findAny().isPresent();
        for (CardTags.Effect e : values.tags().effects(code)) {
            String w = e.when();
            if (w.equals("activate:attack") && theyHaveMonsters) return true;
            if (w.startsWith("activate:summon") || w.startsWith("activate:spsummon")) return true;
        }
        return false;
    }

    // ---- what happened

    /** The opponent's monster that just attacked, and its target (null: a direct attack), if an attack was just declared. */
    static Card[] lastAttack(Board board) {
        Message.Attack last = null;
        for (Message m : board.recent()) if (m instanceof Message.Attack a) last = a;
        if (last == null) return null;
        Card attacker = board.find(last.attacker());
        Card target = last.target() == null ? null : board.find(last.target());
        return attacker == null ? null : new Card[]{attacker, target};
    }

    /** The opponent's monster just summoned, if that's what the bot is responding to. */
    static Card lastSummon(Board board) {
        Message.Summoning last = null;
        for (Message m : board.recent()) if (m instanceof Message.Summoning s) last = s;
        if (last == null || last.card().controller() == board.seat()) return null;
        return board.find(last.card());
    }
}
