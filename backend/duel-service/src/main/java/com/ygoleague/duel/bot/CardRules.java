package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import com.ygoleague.duel.engine.Message;
import com.ygoleague.duel.engine.Message.Activatable;
import com.ygoleague.duel.engine.Message.CardRef;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.Optional;

import static com.ygoleague.duel.engine.Board.*;

/**
 * The bot's card rules (docs/bot-card-rules.md, decided with Theo; 1-8 and 20 in YGO-119, 9-19 in YGO-120): which of
 * its cards are worth using now, judged by the value model ({@link Values}) on the families the tags give ({@link
 * CardTags}). {@link
 * GenericBot} asks these for every activation it's offered: a rule says "use it" (and on what), "not now", or nothing
 * (a family the rules don't cover yet, which keeps the generic behaviour).
 */
final class CardRules {

    /**
     * What a rule says about one activation: worth {@code gain} (positive: use it), aimed at {@code target}. {@code rank}
     * orders the options worth using (the cheaper answer first, rules 15 and 16); it's the gain unless a rule says.
     */
    record Verdict(int gain, CardRef target, String why, int rank) {
        Verdict(int gain, CardRef target, String why) {
            this(gain, target, why, gain);
        }

        boolean use() {
            return gain > 0;
        }

        static Verdict no(String why) {
            return new Verdict(Integer.MIN_VALUE / 2, null, why);
        }
    }

    /** The families the rules judge. */
    enum Family { DRAW_SEARCH, REMOVAL, EQUIP, TRICK, REVIVAL, STEAL, BURN, RECOVER, ATTACK_TRAP, NEGATE, POSITION, OTHER }

    private final Values values;
    private final Cards cards;
    private final EffectStats stats;
    private final BoardBurn boardBurn;
    private final java.util.Random rng;

    CardRules(Values values, Cards cards) {
        this(values, cards, new java.util.Random(0));
    }

    CardRules(Values values, Cards cards, java.util.Random rng) {
        this.values = values;
        this.cards = cards;
        this.stats = new EffectStats(cards);
        this.boardBurn = new BoardBurn(cards);
        this.rng = rng;
        this.handTraps = new HandTraps(cards, values.tags());
    }

    private final HandTraps handTraps;

    /** The monsters that work from the hand (YGO-273). */
    HandTraps handTraps() {
        return handTraps;
    }

    /**
     * Whether the hand trap {@code code} stays in hand rather than being Normal Summoned or Set (Theo, YGO-273: "only
     * to avoid lethal"): unless the opponent's monsters would deal lethal damage past the bot's field next turn.
     */
    boolean keptInHand(int code, Board board) {
        return handTraps.is(code) && !values.lethalNextTurn(board);
    }

    /** Stats of monsters not on the field yet, with those that come from their effect worked out (YGO-164). */
    EffectStats stats() {
        return stats;
    }

    /** Whether the bot has used its Normal Summon this turn (set by the bot): a Special Summon can still feed a Tribute. */
    boolean normalSummonUsed;

    Values values() {
        return values;
    }

    // ---- which effect an activation is

    /** The tagged effect behind an activation: a Spell or Trap's activation, or a monster's effect. */
    Optional<CardTags.Effect> effectOf(Activatable a, Board board) {
        List<CardTags.Effect> effects = values.tags().effects(a.card().code());
        if (effects.isEmpty()) return Optional.empty();
        Card onBoard = board.find(a.card());
        // A monster's effect, or one of a face-up Spell's or Trap's own (Wave-Motion Cannon), rather than an activation.
        boolean monsterOnField = a.card().location() == LOCATION_MZONE
                || a.card().location() == LOCATION_SZONE && onBoard != null && onBoard.faceUp();
        // YGO-221: the activation names the card's text it uses (code << 20 | n), so a monster with two effects of one
        // timing (Castel: face-down, or back to the Deck) is judged by the one offered, not always its first.
        if (monsterOnField && a.description() >>> 20 == a.card().code()) {
            int n = (int) (a.description() & 0xfffff);
            for (CardTags.Effect e : effects) {
                String w = e.when();
                if ((w.equals("ignition") || w.startsWith("quick")) && e.desc() != null && e.desc() == n) return Optional.of(e);
            }
        }
        for (CardTags.Effect e : effects) {
            String w = e.when();
            if (monsterOnField && (w.equals("ignition") || w.startsWith("quick"))) return Optional.of(e);
            if (!monsterOnField && w.startsWith("activate")) return Optional.of(e);
        }
        return Optional.empty();
    }

    /**
     * For a card with several activations (Solemn Judgment on a summon or on a chain link, Bottomless Trap Hole on a
     * Normal or Special Summon), the one that fits what the bot is answering: a chain link of the opponent's, else a
     * summon. Otherwise its first, as {@link #effectOf(Activatable, Board)}.
     */
    Optional<CardTags.Effect> effectNow(Activatable a, Board board) {
        boolean theirLink = !board.chain().isEmpty() && board.chain().getLast().player() != board.seat();
        if (theirLink) {
            for (CardTags.Effect e : values.tags().effects(a.card().code()))
                if (e.when().startsWith("activate") && e.when().contains("chaining")) return Optional.of(e);
        }
        Message.Summoning last = null;
        for (Message m : board.recent()) if (m instanceof Message.Summoning s) last = s;
        if (last != null && last.card().controller() != board.seat()) {
            String kind = switch (last.type()) {
                case Message.MSG_SPSUMMONING -> "spsummon";
                case Message.MSG_FLIPSUMMONING -> "flipsummon";
                default -> "summon";
            };
            for (CardTags.Effect e : values.tags().effects(a.card().code()))
                if (e.when().equals("activate:" + kind) || e.when().equals("activate:" + kind + "ing")) return Optional.of(e);
        }
        return effectOf(a, board);
    }

    Family family(Activatable a, Board board) {
        // YGO-217: judged card by card (CardPowerRules, through the coverage rules), not by the burn or draw rules.
        if (CardPowerRules.TABLE.containsKey(a.card().code())) return Family.OTHER;
        Optional<CardTags.Card> card = values.tags().card(a.card().code());
        if (card.map(c -> c.equip() != null).orElse(false)) {
            boolean steals = card.get().effects().stream().anyMatch(e -> "equip".equals(e.when()) && e.does("control"));
            return steals ? Family.STEAL : Family.EQUIP;
        }
        if (isEquipTrap(card)) return Family.EQUIP;   // Metalmorph, Brutal Potion (YGO-141)
        Optional<CardTags.Effect> e = effectOf(a, board);
        if (e.isEmpty()) return Family.OTHER;
        return family(e.get(), card.map(CardTags.Card::kind).orElse(""));
    }

    /**
     * A Trap that equips itself as a plain stat boost (Metalmorph, Brutal Potion, Blast with Chain, D - Chain; YGO-141:
     * Metalmorph went on Theo's monster): judged by the equip rules (5 and 6) like an Equip Spell, so a boost goes on the
     * bot's own monster, in its own turn. Equips that summon (Premature Burial) or take a card are left to their rules.
     */
    static boolean isEquipTrap(Optional<CardTags.Card> card) {
        if (card.isEmpty() || card.get().equip() != null) return false;
        List<CardTags.Effect> effects = card.get().effects();
        boolean equipsItself = effects.stream().anyMatch(e -> e.when().startsWith("activate") && e.does("equip")
                && !e.does("specialsummon") && !e.does("destroy") && !e.does("tograve") && !e.does("position"));
        boolean boosts = effects.stream().anyMatch(e -> "equip".equals(e.when()) && e.atk() != null);
        return equipsItself && boosts;
    }

    /** The family of one effect (YGO-120 adds rules 9-18's), for a card of {@code kind} (spell, trap, effect...). */
    static Family family(CardTags.Effect x, String kind) {
        if (x.does("tribute-theirs") && "opp".equals(x.side())) return Family.STEAL;   // Soul Exchange (YGO-126)
        if (x.does("negate") && (x.when().contains("summoning") || x.when().contains("chaining"))) return Family.NEGATE;
        if (x.does("negate-attack") || x.when().equals("activate:attack") && !x.removes()) return Family.ATTACK_TRAP;
        if (x.removes() && !"own".equals(x.side())) return Family.REMOVAL;
        // YGO-277: an Xyz taking the opponent's monster as material (Number 101, Cyber Dragon Infinity): gone for good,
        // like a banish, and no "when destroyed" effect of theirs follows.
        if (x.does("attach") && "opp".equals(x.side())) return Family.REMOVAL;
        if (x.does("control") && !x.does("position")) return Family.STEAL;
        if (x.does("specialsummon") && x.zone() != null && x.zone().contains("grave")) return Family.REVIVAL;
        if (x.does("position") && !x.does("specialsummon") && !"own".equals(x.side()) && ("target".equals(x.scope())
                || "all".equals(x.scope()) && x.hasFilter("facedown"))) return Family.POSITION;   // else generic (Magical Hats)
        if (x.does("stat") && x.untilEndOfTurn()) return Family.TRICK;
        if ((x.does("draw") || x.does("search")) && !x.removes()) return Family.DRAW_SEARCH;
        if ("trap".equals(kind) && x.when().startsWith("activate") && (x.does("battle-protect") || x.does("cannot-attack")))
            return Family.ATTACK_TRAP;   // Waboku, Threatening Roar
        if (x.does("damage") && x.amount("damage", "opp") != null) return Family.BURN;
        if (x.does("recover") && x.amount("recover", "own") != null) return Family.RECOVER;
        return Family.OTHER;
    }

    // ---- Curse of Darkness (rule 13's LP costs, YGO-167)

    static final int CURSE_OF_DARKNESS = 84970821;

    /**
     * What activating {@code a} costs the bot under a face-up Curse of Darkness (either side's): 1000 for a Spell Card
     * activated from the hand or from a Set card, 0 otherwise (a face-up Spell's effect isn't an activation of the card).
     */
    int curseCost(Activatable a, Board board) {
        boolean cursed = java.util.stream.Stream.concat(board.me().fieldSpells(), board.opponent().fieldSpells())
                .anyMatch(c -> c.faceUp() && c.code() == CURSE_OF_DARKNESS);
        if (!cursed) return 0;
        boolean spell = cards.card(a.card().code()).map(d -> (d.type() & TYPE_SPELL) != 0).orElse(false);
        Card c = board.find(a.card());
        boolean activation = a.card().location() == LOCATION_HAND || c != null && !c.faceUp();
        return spell && activation ? 1000 : 0;
    }

    /**
     * A verdict with Curse of Darkness's 1000 counted as a cost, one to one (rule 13; Theo, YGO-167): never into lethal
     * range, and only when what the card gains is worth more. A draw or search is worth a card per card; a verdict that
     * isn't in value units (null {@code family}: the coverage rules, the fallback) can't show it's worth 1000. Found by
     * the branch-point test: Magical Blast fired for 200-400 cost the bot 1000 a time.
     */
    Verdict underCurse(Activatable a, Family family, Verdict v, Board board) {
        int curse = curseCost(a, board);
        if (curse == 0 || !v.use()) return v;
        if (board.myLp() <= curse) return Verdict.no("Curse of Darkness's 1000 would be lethal");
        int gain = family == null ? 0 : v.gain();
        if (family == Family.DRAW_SEARCH) gain = effectOf(a, board).map(e -> draws(e) * Values.CARD).orElse(0);
        if (gain <= curse) return Verdict.no("not worth Curse of Darkness's 1000");
        return new Verdict(gain - curse, v.target(), v.why() + ", less Curse of Darkness's 1000", v.rank());
    }

    /** The cards a draw or search effect brings the bot (an unknown draw count as 2: Graceful Charity). */
    private static int draws(CardTags.Effect e) {
        int draws = e.amounts().stream().filter(x -> "draw".equals(x.kind()) && "own".equals(x.to()))
                .mapToInt(x -> x.value() == null ? 2 : x.value()).sum();
        return e.does("search") ? Math.max(draws, 1) : draws;
    }

    // ---- rule 8: draw and search

    /**
     * Draw and search first, unless it could leave the bot unable to draw next turn (a hard rule); Upstart Goblin held
     * when the opponent's 1000 LP could save them from lethal this turn; draws that help the opponent too only when
     * the bot's hand is the smaller.
     */
    Verdict drawSearch(CardTags.Effect e, Board board) {
        int draws = draws(e);
        if (board.me().deckCount() - draws < 1) return Verdict.no("would leave no card to draw next turn");
        boolean feedsOpponent = e.amounts().stream().anyMatch(x -> "recover".equals(x.kind()) && "opp".equals(x.to()));
        if (feedsOpponent && board.myTurn() && Values.directDamage(board.me().fieldMonsters()) >= board.opponentLp()
                && board.opponent().fieldMonsters().findAny().isEmpty())
            return Verdict.no("the opponent's LP gain could save them from lethal");
        boolean drawsForThem = e.amounts().stream().anyMatch(x -> "draw".equals(x.kind()) && !"own".equals(x.to()));
        if (drawsForThem && board.me().hand().size() >= board.opponent().handCount())
            return Verdict.no("they'd draw as much or more");
        if (searchesWhatsHeld(e, board)) return Verdict.no("discards itself for a card the bot already has");
        return new Verdict(1, null, "draw or search first");
    }

    /**
     * YGO-195 (Theo, 2026-12-15): a card isn't discarded to search a card the bot already has, in hand or on its field
     * (Harpie Queen for a second Harpies' Hunting Ground, Warrior of Atlantis for a second A Legendary Ocean): the
     * branch-point test found summoning it won more (Harpie Queen: search right 58 to 17). Only fixed searches, those
     * naming their card by passcode ({@code code:} filters); one of several cards still missing is worth the search.
     */
    /**
     * The same for a monster's effect activated from the hand (Harpie Queen, Warrior of Atlantis): those aren't a rule
     * family's (an ignition effect counts on the field only), so the fallback would use them whenever offered.
     */
    boolean discardsForWhatsHeld(Activatable a, Board board) {
        if (a.card().location() != LOCATION_HAND) return false;
        return values.tags().effects(a.card().code()).stream()
                .anyMatch(e -> "ignition".equals(e.when()) && searchesWhatsHeld(e, board));
    }

    static boolean searchesWhatsHeld(CardTags.Effect e, Board board) {
        if (!e.does("search") || !e.cost().contains("discard-self")) return false;
        List<Integer> wanted = new ArrayList<>();
        for (String f : e.filter()) {
            if (!f.startsWith("code:")) continue;
            try {
                wanted.add(Integer.parseInt(f.substring(5)));
            } catch (NumberFormatException x) {
                return false;   // a name the script spells as a constant or "id": not known here
            }
        }
        if (wanted.isEmpty()) return false;
        Side me = board.me();
        java.util.Set<Integer> held = new java.util.HashSet<>();
        me.hand().forEach(c -> held.add(c.code()));
        me.fieldMonsters().filter(Card::known).forEach(c -> held.add(c.code()));
        me.fieldSpells().filter(Card::known).forEach(c -> held.add(c.code()));
        return held.containsAll(wanted);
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
        if ("hand".equals(e.zone()) && !"own".equals(e.side())) return handDisruption(e, spendsCard, board);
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
        CardRef target = theirs.size() == 1 ? theirs.getFirst().ref() : null;
        Further further = further(e, source, theirs, board);
        if (further == null) return Verdict.no("a further target is missing");
        theirs.addAll(further.theirs());
        mine.addAll(further.mine());

        if (e.noAttackAfter() && source != null && source.controller() == board.seat() && source.faceUp()
                && source.inAttack() && myMain1(board)) return insteadOfAttacking(e, source, theirs, board);
        boolean opensLethal = opensLethal(theirs, mine, board);
        int cost = cost(e, spendsCard, board);
        // Battle first, unless the removal is free (a monster's own effect with no cost: Blowback Dragon, YGO-121): then
        // it's used before attacking, since a monster it destroys frees an attacker for another target or direct damage.
        boolean free = cost == 0 && !spendsCard;
        List<Card> beatable = opensLethal || free ? List.of() : beatableInBattle(board);
        int gainFromThem = 0;
        for (Card c : theirs) {
            if (beatable.stream().anyMatch(b -> same(b, c))) continue;   // battle first (rules 2 and 3)
            gainFromThem += worthToRemove(e, c, board);
        }
        int lossFromMine = mine.stream().mapToInt(c -> ownLoss(e, c, board)).sum();
        int gain = gainFromThem - lossFromMine - cost + further.extra();
        String why = "removes " + gainFromThem + ", loses " + lossFromMine + ", costs " + cost
                + (further.extra() != 0 ? ", further targets " + further.extra() : "");
        // YGO-186: a patient bot holds removal for a bigger gain; an impatient one uses it even at a small loss.
        int bar = values.personality().removalBar();
        if (bar > 0 && gain > 0 && gain <= bar) {
            gain = 0;
            why += "; held for a bigger target (gain " + bar + " wanted)";
        } else if (bar < 0 && gain <= 0 && gain > bar) {
            gain = 1;
            why += "; used anyway (impatient)";
        }
        if (gain <= 0 && values.lethalNextTurn(board) && !stillLethalAfter(theirs, mine, board)) {
            gain = 1;   // rule 1: the bot would otherwise lose
            why = "desperation: lethal next turn otherwise";
        }
        if (gain <= 0 && opensLethal && board.myTurn() && board.phase() == MAIN1) {
            gain = 1;   // rule 2: clearing the field opens lethal direct damage
            why = "opens lethal";
        }
        return new Verdict(gain, target, why);
    }

    /**
     * What one of the bot's own cards caught by its removal costs it (YGO-231): its value, but half a card for a Spell or
     * Trap it bounces (it keeps the card, as {@link #worthToRemove} prices the opponent's), and nothing for a monster
     * the opponent's attacks are about to destroy anyway (Torrential Tribute on a summoned Dark Magician that outclasses
     * the bot's lone monster: Phase 0).
     */
    private int ownLoss(CardTags.Effect e, Card c, Board board) {
        if (e.does("bounce") && c.location() == LOCATION_SZONE) return Values.CARD / 2;
        if (doomedThisTurn(c, board)) return 0;
        return toExtraDeck(e, c) ? values.value(c) / 2 : values.value(c);
    }

    /**
     * Whether {@code e} sends {@code c}, a face-up Pendulum monster on the field (a monster or a Scale), to the Extra
     * Deck face-up instead of the Graveyard (YGO-274): destroyed or sent to the Graveyard, it can be Pendulum Summoned
     * again, so it's lost at half its value, the bot's own or the opponent's (as a Tribute, YGO-272). Banished, or back
     * to the hand or Deck, it's gone like any card.
     */
    static boolean toExtraDeck(CardTags.Effect e, Card c) {
        boolean field = c.location() == LOCATION_MZONE || c.location() == LOCATION_SZONE;
        if (!field || !c.faceUp() || (c.type() & ExtraDeckRules.TYPE_PENDULUM) == 0) return false;
        if (e.does("banish") || e.does("bounce") || e.does("todeck")) return false;
        return e.does("destroy") || e.does("tograve");
    }

    /**
     * Whether the opponent, before their Battle Phase, has a face-up Attack Position monster that destroys {@code c} in
     * battle: then {@code c} is lost this turn whatever the bot does. Not on the duel's first turn, which has no battle.
     */
    boolean doomedThisTurn(Card c, Board board) {
        if (board.myTurn() || board.turn() <= 1 || board.phase() >= BATTLE_START || c.location() != LOCATION_MZONE || !c.faceUp()) return false;
        int stat = c.inAttack() ? c.attack() : c.defense();
        return board.opponent().fieldMonsters().anyMatch(o -> o.faceUp() && o.inAttack() && o.attack() > stat
                && !punishesAttack(c));
    }

    /**
     * Hand disruption (YGO-208: The Forceful Sentry, Delinquent Duo and Confiscation found nothing to hit, the field
     * removal above never looking at the hand): each card taken from the opponent's hand is worth a card, and one the bot
     * picks after seeing the hand half a card more (it takes their best), plus {@link #DISRUPTION} for the play itself
     * (Theo, 2026-12-16: Delinquent Duo and Confiscation "should be played most of the time because of their intangible
     * disruption value"), against the cost (the card itself, LP) as any removal. An LP cost must leave the bot out of
     * lethal range (rule 13). Cards that give both players a new hand (Card Destruction) or trade a card each and draw
     * (Dragged Down into the Grave) gain the bot nothing by themselves.
     */
    Verdict handDisruption(CardTags.Effect e, boolean spendsCard, Board board) {
        int inHand = board.opponent().handCount();
        if (inHand == 0) return Verdict.no("their hand is empty");
        if (e.does("draw")) return Verdict.no("a hand trade: both players draw back what they lose");
        boolean all = "all".equals(e.scope());
        int taken = all ? inHand : Math.min(inHand, e.count() == null ? 1 : Math.max(1, e.count()));
        boolean chosen = !all && !"pick".equals(e.scope());   // the bot looks and picks (choose, target)
        if (!lpSafe(Math.max(0, e.lpCost()), List.of(), 0, board)) return Verdict.no("its LP cost would leave the bot in lethal range");
        int worth = taken * Values.CARD + (chosen ? HAND_PICK : 0) + DISRUPTION;
        int cost = cost(e, spendsCard, board);
        return new Verdict(worth - cost, null, "takes " + taken + " from their hand: worth " + worth + ", costs " + cost);
    }

    /** What picking the card to take from a hand the bot has seen adds to taking one blind: half a card (YGO-208). */
    static final int HAND_PICK = Values.CARD / 2;

    /**
     * What taking cards from the opponent's hand is worth beyond the cards (YGO-208): the plan it breaks and the hand
     * the bot gets to see. A card, so Delinquent Duo and Confiscation (even and half a card short without it, at the
     * balanced bot's price of a card for 1000 LP) are played.
     */
    static final int DISRUPTION = Values.CARD;

    /**
     * What an effect's further targets (YGO-199, {@link CardTags.Target}) take or cost: the opponent's cards it removes
     * (the most valuable left, after {@code taken}), the bot's own cards it costs (the cheapest that qualify: the bot
     * picks them), and {@code extra}: what the plain card lists don't say. A monster the bot gives away (Mystic Box)
     * counts once more, since the opponent gains it; one of theirs taken from the Graveyard is a revival denied (a
     * quarter of a card). Null when a group can't be filled (the engine wouldn't offer the card then either).
     */
    record Further(List<Card> theirs, List<Card> mine, int extra) {}

    Further further(CardTags.Effect e, Card source, List<Card> taken, Board board) {
        List<Card> theirs = new ArrayList<>(), mine = new ArrayList<>();
        int extra = 0;
        for (CardTags.Target t : e.also()) {
            CardTags.Effect g = e.on(t);
            int n = t.count() == null ? 1 : Math.max(1, t.count());
            boolean own = "own".equals(t.side());
            Side side = own ? board.me() : board.opponent();
            List<Card> options = new ArrayList<>(values.affected(g, side, source));
            String zone = t.zone() == null ? "" : t.zone();
            if (zone.contains("grave")) side.graveyard().stream().filter(c -> values.passes(g, c)).forEach(options::add);
            if (own && source != null && options.size() < n && values.passes(g, source) && source.controller() == board.seat())
                options.add(source);   // YGO-221: Diamond Dire Wolf, a Beast, may destroy itself when it's the only one
            options.removeIf(c -> taken.stream().anyMatch(x -> same(x, c)) || mine.stream().anyMatch(x -> same(x, c))
                    || theirs.stream().anyMatch(x -> same(x, c)));
            if (options.size() < n) return null;
            boolean harms = g.removes() || g.does("control");
            if (own) {
                options.sort(Comparator.comparingInt(values::value));
                if (!harms) continue;
                for (Card c : options.subList(0, n)) {
                    if (c.location() == LOCATION_GRAVE) continue;   // the bot's own Graveyard: nothing lost
                    mine.add(c);
                    if (g.does("control")) extra -= values.value(c);   // theirs now
                }
            } else {
                options.sort(Comparator.comparingInt((Card c) -> worthToRemove(g, c, board)).reversed());
                if (!harms) continue;
                for (Card c : options.subList(0, n)) {
                    if (c.location() == LOCATION_GRAVE) extra += Values.CARD / 4;
                    else theirs.add(c);
                }
            }
        }
        return new Further(theirs, mine, extra);
    }

    /** What removing one of the opponent's cards is worth: its value and threat; a bounce leaves them the card. */
    int worthToRemove(CardTags.Effect e, Card c, Board board) {
        int w = values.worth(c, board);
        if (!c.faceUp() && c.location() == LOCATION_SZONE && aboutToAttack(board)) w += values.personality().setCardBeforeAttack();
        // They keep the card (rule 3). A Spell or Trap back in hand still costs them its use this turn (a Set Trap can't
        // be activated until their next turn, a field or equip Spell must be played again): half a card (YGO-231, Phase
        // 0: Giant Trunade stayed in hand while Great Maju Garzett attacked into a Set Dimensional Prison).
        if (e.does("bounce") && !extraDeckMonster(c)) w -= c.location() == LOCATION_SZONE ? Values.CARD / 2 : Values.CARD;
        if (toExtraDeck(e, c)) w -= values.value(c) / 2;   // YGO-274: back to their Extra Deck, to be Pendulum Summoned again
        return w;
    }

    /**
     * What using the effect costs: the card if it's spent, discards, a skipped draw, Tributes, Xyz materials. {@code e}
     * null: just the card.
     */
    int cost(CardTags.Effect e, boolean spendsCard, Board board) {
        int cost = spendsCard ? Values.CARD : 0;
        if (e == null) return cost;   // YGO-207: Brainwashing Beam's steal has no tagged effect (seed 92560 crashed here)
        cost += e.discards() * Values.CARD;
        cost += materialCost(e, board);
        if (e.does("skip-draw")) cost += Values.CARD;   // Offerings to the Doomed: the bot's next draw (YGO-123)
        if (e.tributes() > 0) {
            cost += board.me().fieldMonsters().mapToInt(values::value).sorted().limit(e.tributes()).sum();
        }
        int lp = e.lpCost();
        cost += (int) Math.round((lp < 0 ? board.myLp() / 2 : lp) * values.personality().lpWeight());
        return cost;
    }

    /**
     * What the Xyz materials an effect detaches cost (YGO-221): {@link Values#MATERIAL} each, a fraction of a card (an
     * Xyz's materials are spent on its own effects and nothing else), and {@link Values#LAST_MATERIAL} more for the last
     * one of a monster that loses something without it (Utopia, Tiras). The monster is the bot's own on the field whose
     * effect it is; an Xyz not summoned yet (choosing which to make) pays only the plain price.
     */
    int materialCost(CardTags.Effect e, Board board) {
        int n = e.detaches();
        if (n == 0) return 0;
        int cost = n * Values.MATERIAL;
        Card holder = board.me().fieldMonsters().filter(c -> c.faceUp() && c.known()
                && values.tags().effects(c.code()).stream().anyMatch(x -> x == e)).findFirst().orElse(null);
        if (holder != null && holder.materials().size() <= n
                && values.tags().card(holder.code()).map(CardTags.Card::needsMaterial).orElse(false)) cost += Values.LAST_MATERIAL;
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
            int need = statToBeat(t) + 1;
            // YGO-261: a monster that brings a replacement (Pyramid Turtle) is beaten only for more than it brings.
            int guess = battleReplacement(t, board), worth = values.worth(t, board);
            int replacement = attackers.stream().filter(a -> a > guess).count() >= 2 ? 0 : guess;   // a second attacker takes it
            for (int i = 0; i < attackers.size(); i++) {
                int damage = t.faceUp() && t.inAttack() ? Math.max(0, attackers.get(i) - t.attack()) : 0;
                if (attackers.get(i) >= need && worth + damage - replacement > 0) {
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

    /**
     * Whether removing {@code removed} clears their field and the bot's attackers then deal lethal; {@code ownLost} are
     * the bot's monsters the same effect destroys, which won't be attacking (YGO-167: Demise's wipe counted the Light
     * Effigy it was about to destroy toward lethal, and fired for one Set monster).
     */
    private boolean opensLethal(List<Card> removed, List<Card> ownLost, Board board) {
        boolean clears = board.opponent().fieldMonsters().allMatch(c -> removed.stream().anyMatch(r -> same(r, c)));
        return clears && board.myTurn() && board.phase() == MAIN1 && board.turn() > 1
                && Values.directDamage(board.me().fieldMonsters().filter(c -> ownLost.stream().noneMatch(l -> same(l, c))))
                >= board.opponentLp();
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
    /**
     * The ATK an equip of the bot's would add to its own monster (Horn of the Unicorn's 700, Axe of Despair's 1000,
     * Metalmorph's 300), 0 for one that steals, lowers, stops attacks or goes on the opponent's monsters only.
     */
    int equipAtk(int code) {
        Optional<CardTags.Card> card = values.tags().card(code);
        if (card.isEmpty() || card.get().equip() == null && !isEquipTrap(card) || "opp".equals(card.get().equip())) return 0;
        int atk = 0;
        for (CardTags.Effect e : card.get().effects()) {
            if (!"equip".equals(e.when())) continue;
            if (e.does("control") || e.does("cannot-attack")) return 0;
            if (e.atk() != null) atk += e.atk();
        }
        return Math.max(0, atk);
    }

    Verdict equip(int code, Board board) {
        Optional<CardTags.Card> card = values.tags().card(code);
        if (card.isEmpty()) return Verdict.no("untagged equip");
        int atk = 0, def = 0;
        boolean cannotAttack = false, lpMorph = false, battleProof = false, pierce = false;
        for (CardTags.Effect e : card.get().effects()) {
            if (!"equip".equals(e.when())) continue;
            if (e.atk() != null) atk += e.atk();
            if (e.def() != null) def += e.def();
            if (e.does("cannot-attack")) cannotAttack = true;
            if (e.does("battle-protect")) battleProof = true;
            if (e.does("pierce")) pierce = true;
            if (LP_MORPH.equals(e.statVaries())) lpMorph = true;
        }
        if (lpMorph) {
            // Megamorph (YGO-178): double the original ATK while the bot has fewer LP, half while more, nothing at equal LP.
            if (board.myLp() == board.opponentLp()) return Verdict.no("equal LP: Megamorph changes nothing");
            boolean doubles = board.myLp() < board.opponentLp();
            return equipPlaced(m -> (doubles ? 2 * originalAttack(m) : originalAttack(m) / 2) - m.attack(), false, card.get(), board);
        }
        int counted = countedEquip(code, board);
        if (counted > 0) return equipPlaced(m -> counted, false, card.get(), board);
        if (atk == 0 && !cannotAttack) {   // YGO-209: equips that don't add ATK
            if (battleProof) return battleProofEquip(card.get(), board);
            if (pierce) return piercingEquip(card.get(), board);
            if (code == NITRO_UNIT) return nitroUnit(board);
            if (def > 0) return defenseEquip(def, card.get(), board);
            return Verdict.no("an equip the rules don't value yet");
        }
        final int fixed = atk;
        return equipPlaced(m -> fixed, cannotAttack, card.get(), board);
    }

    static final int MAGE_POWER = 83746708, UNITED_WE_STAND = 56747793;

    // ---- equips that don't add ATK (YGO-209: never played before, docs/card-power.md "Drawn but never played")

    static final int NITRO_UNIT = 23842445;

    /**
     * An equip that keeps a monster from being destroyed by battle (Mist Body, Heart of Clear Water): on the bot's most
     * valuable face-up monster that the opponent's strongest attacker would destroy next turn, in Main Phase 2 (or Main
     * Phase 1 when the bot has nothing to battle with), worth that monster less the card.
     */
    private Verdict battleProofEquip(CardTags.Card card, Board board) {
        if (!protectPhase(board)) return Verdict.no("protection waits for Main Phase 2");
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        Card best = null;
        for (Card m : board.me().fieldMonsters().filter(Card::faceUp).filter(m -> Values.passes(card.equipFilter(), m, m)).toList()) {
            int stat = m.inAttack() ? m.attack() : m.defense();
            if (stat >= theirBest) continue;   // not in danger
            if (best == null || values.value(m) > values.value(best)) best = m;
        }
        if (best == null) return Verdict.no("no monster of the bot's in danger");
        return new Verdict(values.value(best) - Values.CARD, best.ref(), "keeps it from being destroyed by their " + theirBest);
    }

    /**
     * A DEF boost (Horn of Light, Rod of Silence - Kay'est): on a Defense Position monster of the bot's it makes safe
     * from the opponent's strongest attacker, as {@link #battleProofEquip} judges protection.
     */
    private Verdict defenseEquip(int def, CardTags.Card card, Board board) {
        if (!protectPhase(board)) return Verdict.no("protection waits for Main Phase 2");
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        Card best = null;
        for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack())
                .filter(m -> Values.passes(card.equipFilter(), m, m)).toList()) {
            if (m.defense() >= theirBest || m.defense() + def < theirBest) continue;   // safe already, or still not
            if (best == null || values.value(m) > values.value(best)) best = m;
        }
        if (best == null) return Verdict.no("no Defense Position monster it makes safe");
        return new Verdict(values.value(best) - Values.CARD, best.ref(), "its DEF holds against their " + theirBest);
    }

    private boolean protectPhase(Board board) {
        return board.myTurn() && (board.phase() != MAIN1 || board.me().fieldMonsters().noneMatch(m -> m.faceUp() && m.inAttack()));
    }

    /**
     * Piercing (Fairy Meteor Crush), in Main Phase 1: on the bot's attacker that beats one of their face-up Defense
     * Position monsters, worth the damage it adds this turn (all of it when that's lethal) and half a card for the turns
     * after, less the card.
     */
    private Verdict piercingEquip(CardTags.Card card, Board board) {
        if (!myMain1(board)) return Verdict.no("piercing is for Main Phase 1");
        Verdict best = Verdict.no("no Defense Position monster to pierce");
        for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                .filter(m -> Values.passes(card.equipFilter(), m, m)).toList()) {
            for (Card t : board.opponent().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack()).toList()) {
                if (punishesAttack(t) || m.attack() <= t.defense()) continue;
                int damage = m.attack() - t.defense();
                int gain = damage >= board.opponentLp() ? Values.LETHAL : damage + Values.CARD / 2 - Values.CARD;
                if (gain > best.gain()) best = new Verdict(gain, m.ref(), "pierces for " + damage);
            }
        }
        return best;
    }

    /**
     * Nitro Unit, in Main Phase 1: on the opponent's monster the bot destroys in battle this turn, which then deals its
     * ATK to them: worth that damage (all of it when it's lethal) less the card.
     */
    private Verdict nitroUnit(Board board) {
        if (!myMain1(board)) return Verdict.no("only before the bot's attacks");
        Verdict best = Verdict.no("no monster of theirs the bot destroys in battle");
        for (Card t : beatableInBattle(board)) {
            if (!t.faceUp() || t.attack() <= 0) continue;
            int gain = t.attack() >= board.opponentLp() ? Values.LETHAL : t.attack() - Values.CARD;
            if (gain > best.gain()) best = new Verdict(gain, t.ref(), "their " + t.attack() + " back at them");
        }
        return best;
    }

    /**
     * The ATK an equip that counts the bot's field would add now (YGO-197; the tags only say "it varies"): Mage Power
     * 500 per Spell/Trap the bot controls, itself included once it's out; United We Stand 800 per face-up monster the
     * bot controls. 0 for any other equip.
     */
    static int countedEquip(int code, Board board) {
        if (code == MAGE_POWER) {
            long others = board.me().fieldSpells().filter(c -> c.faceUp() || c.code() != MAGE_POWER).count();
            return 500 * (int) (others + 1);
        }
        if (code == UNITED_WE_STAND) return 800 * (int) board.me().fieldMonsters().filter(Card::faceUp).count();
        return 0;
    }

    /** Megamorph's {@code statVaries} tag: ATK doubled or halved by the LP (YGO-178). */
    static final String LP_MORPH = "lp-double-half";

    /**
     * {@link #equip}'s placement, the ATK change on each monster given by {@code change} (the same for a plain equip,
     * from the monster's original ATK for Megamorph): the best of the bot's monsters for a boost, the opponent's for a
     * weakener or a lock.
     */
    private Verdict equipPlaced(java.util.function.ToIntFunction<Card> change, boolean cannotAttack, CardTags.Card card, Board board) {
        String who = card.equip() == null ? "any" : card.equip();
        Verdict best = Verdict.no("no placement worth it");
        boolean main1 = board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
        int baseline = values.tags().nextTurnBaseline();
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        if (!"opp".equals(who)) {
            // Strongest first, so ties keep the strongest (Theo); a weaker one only wins on a strictly better gain.
            List<Card> mine = board.me().fieldMonsters().filter(Card::faceUp)
                    .filter(m -> Values.passes(card.equipFilter(), m, m))   // YGO-200: Wattcube fits Thunder monsters only
                    .sorted(Comparator.comparingInt(Card::attack).reversed()).toList();
            for (Card m : mine) {
                int atk = change.applyAsInt(m);
                if (atk <= 0) continue;
                int gain = Integer.MIN_VALUE / 2;
                String why = "";
                if (main1 && m.inAttack()) {
                    Card newly = newlyBeats(m.attack(), m.attack() + atk, board);
                    if (newly != null) {
                        gain = values.worth(newly, board) - Values.CARD;
                        why = "wins a battle against " + newly.code();
                    }
                }
                // The extra damage its attack this turn would deal (YGO-121, Theo's Malevolent Nuzzler case): direct, or
                // through an Attack Position monster it beats anyway.
                int extraDamage = main1 && m.inAttack() && attacksThisTurn(m, m.attack(), board) ? atk : 0;
                if (gain <= 0 && extraDamage > 0 && board.opponent().fieldMonsters().findAny().isEmpty()
                        && Values.directDamage(board.me().fieldMonsters()) < board.opponentLp()
                        && Values.directDamage(board.me().fieldMonsters()) + atk >= board.opponentLp()) {
                    gain = Values.LETHAL;
                    why = "makes the attacks lethal";
                }
                if (gain <= 0) {
                    int stat = m.inAttack() ? m.attack() : m.defense();
                    int after = m.inAttack() ? m.attack() + atk : m.defense();
                    boolean wasSafe = stat > theirBest && stat > baseline;
                    boolean nowSafe = after > theirBest && after > baseline;
                    // Protecting is for Main Phase 2, unless the monster attacks first: then Main Phase 1, so the boost
                    // adds to its damage (the card is spent either way).
                    if (!wasSafe && nowSafe && (!main1 || extraDamage > 0)) {
                        gain = values.value(m) + Math.max(0, theirBest - stat) - Values.CARD
                                - (setCards(board) > 0 ? 300 : 0) + extraDamage;
                        why = extraDamage > 0 ? "protects it and adds " + extraDamage + " damage" : "protects it";
                    }
                }
                if (gain > best.gain()) best = new Verdict(gain, m.ref(), why);
            }
        }
        // A can't-attack lock waits for Main Phase 2 while the bot has a monster to battle with (Theo, 2026-12-10, from
        // the Masked Beast plan): removal, steals and battles come first, and it lands on what's still standing. With
        // nothing to battle with, the bot ends its turn from Main Phase 1, so it's placed there.
        boolean lockLater = main1 && board.me().fieldMonsters().anyMatch(m -> m.faceUp() && m.inAttack());
        // A weakener that keeps their monster from running the bot over is placed in Main Phase 2, or in Main Phase 1
        // when the bot has nothing to battle with (it then ends its turn from Main Phase 1, YGO-178).
        boolean protectNow = !main1 || board.me().fieldMonsters().noneMatch(m -> m.faceUp() && m.inAttack());
        if (!"own".equals(who)) {
            for (Card t : board.opponent().fieldMonsters().filter(Card::faceUp).filter(m -> Values.passes(card.equipFilter(), m, m)).toList()) {
                int atk = change.applyAsInt(t);
                int gain = Integer.MIN_VALUE / 2;
                String why = "";
                if (cannotAttack && lockLater && atk == 0) continue;
                if (cannotAttack && t.attack() > 0 && beatableInBattle(board).stream().noneMatch(b -> same(b, t))) {
                    gain = Math.min(t.attack(), board.myLp()) - Values.CARD;
                    why = "stops its attacks";
                } else if (atk < 0) {
                    if (main1 && board.me().fieldMonsters().anyMatch(m -> m.faceUp() && m.inAttack()
                            && m.attack() > t.attack() + atk && m.attack() <= statToBeat(t))) {
                        gain = values.worth(t, board) - Values.CARD;
                        why = "weakens it into a battle the bot wins";
                    } else if (protectNow && t.attack() > baseline && t.attack() + atk <= baseline) {
                        gain = Values.CARD;
                        why = "it no longer runs the bot over";
                    }
                }
                if (gain > best.gain()) best = new Verdict(gain, t.ref(), why);
            }
        }
        return best;
    }

    /**
     * Whether a monster of the bot's with {@code attack} ATK will attack this turn for damage: directly, or into an
     * Attack Position monster it destroys (one that doesn't punish the attack).
     */
    private boolean attacksThisTurn(Card m, int attack, Board board) {
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        if (theirs.isEmpty()) return true;
        return theirs.stream().anyMatch(t -> t.faceUp() && t.inAttack() && attack > t.attack() && !punishesAttack(t));
    }

    /** An opponent's monster an attacker newly destroys with {@code after} ATK that it couldn't with {@code before}. */
    Card newlyBeats(int before, int after, Board board) {
        Card best = null;
        for (Card t : board.opponent().fieldMonsters().toList()) {
            if (punishesAttack(t)) continue;
            int need = statToBeat(t) + 1;
            if (before < need && after >= need && (best == null || values.worth(t, board) > values.worth(best, board))) best = t;
        }
        return best;
    }

    private int statToBeat(Card t) {
        return values.statToBeat(t);
    }

    static long setCards(Board board) {
        return board.opponent().fieldSpells().filter(c -> !c.faceUp()).count();
    }

    // ---- Main Phase tricks (YGO-209)

    static final int RIRYOKU = 34016756, WILD_NATURES_RELEASE = 61166988;

    /**
     * A stat trick that's a Normal Spell (YGO-209: Riryoku, Wild Nature's Release were never played; rule 7 weighs tricks
     * when an attack is declared, where a Normal Spell can't be activated). In the bot's Main Phase 1, used when it lets
     * one of the bot's attackers destroy a monster it couldn't (worth that monster less the card, and less anything the
     * trick destroys of the bot's), or makes the attacks lethal. Quick-Play Spells and Traps wait for the battle.
     */
    Verdict mainPhaseTrick(int code, Board board) {
        if (code == SIROCCO) return sirocco(board);
        boolean normalSpell = cards.card(code).map(d -> (d.type() & TYPE_SPELL) != 0 && (d.type() & TYPE_QUICKPLAY) == 0).orElse(false);
        if (!normalSpell) return Verdict.no("a trick for the battle");
        if (!myMain1(board)) return Verdict.no("only before the bot's attacks");
        if (code == RIRYOKU) {
            RiryokuPlan p = riryokuPlan(board);
            return p == null ? Verdict.no("no battle it wins") : new Verdict(p.gain(), p.halved().ref(), p.why());
        }
        int boost = 0;
        for (CardTags.Effect e : values.tags().effects(code))
            if (e.when().startsWith("activate") && e.untilEndOfTurn() && e.atk() != null && e.atk() > 0) boost = e.atk();
        boolean wild = code == WILD_NATURES_RELEASE;
        if (boost == 0 && !wild) return Verdict.no("a trick the rules don't value in Main Phase 1");
        Verdict best = Verdict.no("no battle it wins");
        for (Card m : board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList()) {
            int add = boost;
            if (wild) {   // gains its DEF, and is destroyed at the End Phase
                boolean beast = Values.raceBit("BEAST|BEASTWARRIOR").map(b -> (m.race() & b) != 0).orElse(false);
                if (!beast || m.defense() <= 0) continue;
                add = m.defense();
            }
            int lost = wild ? values.value(m) : 0;
            Verdict v = trickOn(m, add, lost, board);
            if (v.gain() > best.gain()) best = v;
        }
        return best;
    }

    static final int SIROCCO = 75498415;

    /**
     * Blackwing - Sirocco the Dawn's Ignition effect (YGO-275: it waited for a battle it can't be used in, and never was):
     * one face-up Blackwing of the bot's gains the ATK of all its other face-up Blackwings until the end of the turn, and
     * only it can attack. In Main Phase 1, on the Blackwing whose lone attack with that ATK gains more than all the bot's
     * attacks would without it (a monster it newly destroys, or lethal damage).
     */
    Verdict sirocco(Board board) {
        if (!myMain1(board)) return Verdict.no("only before the bot's attacks");
        List<Card> wings = board.me().fieldMonsters().filter(c -> c.faceUp() && c.known()
                && values.tags().card(c.code()).map(t -> t.sets().contains("SET_BLACKWING")).orElse(false)).toList();
        if (wings.size() < 2) return Verdict.no("no other Blackwing to add");
        int total = wings.stream().mapToInt(Card::attack).sum();
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        int without = values.battleGain(myAttackers(board), theirs, board, this::punishesAttack);
        Verdict best = Verdict.no("all its attackers gain more");
        for (Card m : wings) {
            if (!m.inAttack()) continue;
            int with = values.battleGain(List.of(total), theirs, board, this::punishesAttack);
            int gain = with - without;
            if (gain > best.gain()) best = new Verdict(gain, m.ref(), "its lone attack with " + total + " ATK gains " + gain + " more");
        }
        return best;
    }

    /** {@link #mainPhaseTrick}'s worth of {@code add} ATK on the bot's attacker {@code m}, which costs {@code lost} more. */
    private Verdict trickOn(Card m, int add, int lost, Board board) {
        boolean theirsEmpty = board.opponent().fieldMonsters().findAny().isEmpty();
        int direct = Values.directDamage(board.me().fieldMonsters());
        if (theirsEmpty && direct < board.opponentLp() && direct + add >= board.opponentLp())
            return new Verdict(Values.LETHAL, m.ref(), "makes the attacks lethal");
        Card newly = newlyBeats(m.attack(), m.attack() + add, board);
        if (newly == null) return Verdict.no("no battle it wins");
        return new Verdict(values.worth(newly, board) - Values.CARD - lost, m.ref(), "wins a battle against " + newly.code());
    }

    /** Riryoku's targets: the monster whose ATK it halves and the bot's attacker that gains it, and what that's worth. */
    record RiryokuPlan(Card halved, Card gainer, int gain, String why) {}

    /**
     * Riryoku in the bot's Main Phase 1: half of an opponent's monster's ATK moved to one of the bot's attackers, when
     * the attacker then destroys a monster it couldn't (the halved one included: in Attack Position it fights at half);
     * or, with their field empty, half of a bot's monster that won't attack moved to one that will, when that's lethal.
     * Null when no pair wins anything.
     */
    RiryokuPlan riryokuPlan(Board board) {
        if (!myMain1(board)) return null;
        List<Card> attackers = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList();
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        RiryokuPlan best = null;
        for (Card m : attackers) {
            if (theirs.isEmpty()) {
                int direct = Values.directDamage(board.me().fieldMonsters());
                for (Card s : board.me().fieldMonsters().filter(c -> c.faceUp() && !c.inAttack()).toList())
                    if (direct < board.opponentLp() && direct + s.attack() / 2 >= board.opponentLp())
                        return new RiryokuPlan(s, m, Values.LETHAL, "makes the attacks lethal");
                continue;
            }
            for (Card s : theirs) {
                if (!s.faceUp()) continue;
                int half = s.attack() / 2;
                for (Card t : theirs) {
                    if (punishesAttack(t)) continue;
                    int stat = same(t, s) && t.inAttack() ? s.attack() - half : statToBeat(t);
                    int before = statToBeat(t);
                    if (m.attack() > before || m.attack() + half <= stat) continue;
                    int gain = values.worth(t, board) - Values.CARD;
                    if (best == null || gain > best.gain())
                        best = new RiryokuPlan(s, m, gain, "wins a battle against " + t.code());
                }
            }
        }
        return best;
    }

    // ---- rule 7: battle tricks

    /**
     * A stat change until the end of the turn, in a battle now (rule 7): used only when it flips the battle's result,
     * on the bot's monster (+ATK) or the opponent's (-ATK). {@code attacker} and {@code target} are the battle's cards.
     */
    Verdict trick(CardTags.Effect e, Card attacker, Card target, Board board) {
        boolean halves = e.atk() == null && "half".equals(e.statVaries());   // Shrink (YGO-145)
        if (e.atk() == null && !halves) return Verdict.no("not in a battle");
        if (attacker != null && target == null && attacker.controller() != board.seat())
            return directTrick(e, halves, attacker, board);
        if (attacker == null || target == null) return Verdict.no("not in a battle");
        boolean mineAttacks = attacker.controller() == board.seat();
        Card mine = mineAttacks ? attacker : target, theirs = mineAttacks ? target : attacker;
        // Halving goes on the opponent's monster (its current ATK stands in for the original it halves).
        int delta = halves ? -(theirs.attack() / 2) : e.atk();
        // The card it goes on must be face-up. The bot's own face-down defender is fine when the trick goes on the
        // attacker: the bot knows its DEF (YGO-261, Theo's duels 15 and 16: Shrink stayed Set while a Set Harpie Lady 1
        // and Hunter Owl were attacked by monsters that halved would have bounced off).
        Card on = delta > 0 ? mine : theirs;
        if (!on.faceUp() || !theirs.faceUp() || !mine.faceUp() && (!mine.known() || mine.code() == 0))
            return Verdict.no("a face-down monster");
        // +ATK goes on the bot's monster, -ATK on the opponent's (the stat that fights is ATK in Attack Position).
        int[] before = battle(attacker, target, 0, 0);
        int[] after = mineAttacks
                ? battle(attacker, target, delta > 0 ? delta : 0, delta < 0 ? delta : 0)
                : battle(attacker, target, delta < 0 ? delta : 0, delta > 0 ? delta : 0);
        // before/after: {attacker destroyed, target destroyed}
        int mineIdx = mineAttacks ? 0 : 1, theirsIdx = 1 - mineIdx;
        // A face-down monster of the bot's is worth its DEF (values.value sees only "a card": it never saw it face-up).
        int mineValue = mine.faceUp() ? values.value(mine) : Math.max(Values.CARD, mine.defense());
        int swing = (before[mineIdx] - after[mineIdx]) * mineValue
                + (after[theirsIdx] - before[theirsIdx]) * values.worth(theirs, board);
        if (swing <= 0) return Verdict.no("doesn't flip the battle");
        return new Verdict(swing - Values.CARD, delta > 0 ? mine.ref() : theirs.ref(), "flips the battle");
    }

    /**
     * A -ATK trick on the opponent's monster attacking the bot directly (YGO-231, Phase 0: a Shrink stayed Set through
     * 5300 damage): worth the damage it saves less the card, at the board's price of 1000 LP a card; blocking a lethal
     * hit is worth {@link Values#LETHAL}. Short of lethal it waits while a bigger attacker of theirs is yet to attack
     * (rule 14's bait). Shrink halves the original ATK, so it saves half the printed ATK.
     */
    private Verdict directTrick(CardTags.Effect e, boolean halves, Card attacker, Board board) {
        if (!attacker.faceUp()) return Verdict.no("a face-down monster");
        int cut = halves ? originalAttack(attacker) / 2 : e.atk() < 0 ? -e.atk() : 0;
        cut = Math.min(cut, attacker.attack());
        if (cut <= 0) return Verdict.no("doesn't cut the damage");
        if (attacker.attack() >= board.myLp() && attacker.attack() - cut < board.myLp())
            return new Verdict(Values.LETHAL, attacker.ref(), "blocks a lethal attack");
        if (yetToAttack(attacker, board).stream().anyMatch(c -> c.attack() > attacker.attack()))
            return Verdict.no("waits for a bigger attacker");
        int gain = cut - Values.CARD;
        if (gain <= 0) return Verdict.no("saves " + cut + ", less than the card");
        return new Verdict(gain, attacker.ref(), "saves " + cut + " of a direct attack");
    }

    /**
     * An equip Trap ({@link #isEquipTrap}: Metalmorph, Brutal Potion...) as a battle trick (YGO-147), in a battle now on
     * either player's turn: used when its boost on the bot's monster in the battle flips the result, judged as rule 7
     * judges a trick. Its DEF boost counts for a defending monster (Metalmorph). The equip staying afterwards isn't
     * weighed, and neither is Metalmorph's extra ATK when it attacks (half the target's, too varied to count on).
     */
    Verdict equipTrick(int code, Card attacker, Card target, Board board) {
        if (attacker == null || target == null) return Verdict.no("not in a battle");
        if (!attacker.faceUp() || !target.faceUp()) return Verdict.no("a face-down monster");
        boolean mineAttacks = attacker.controller() == board.seat();
        Card mine = mineAttacks ? attacker : target, theirs = mineAttacks ? target : attacker;
        List<CardTags.Effect> effects = values.tags().effects(code);
        boolean fits = effects.stream().filter(e -> e.when().startsWith("activate") && e.does("equip"))
                .allMatch(e -> values.passes(e, mine));   // D - Chain: a Destiny HERO only
        if (!fits) return Verdict.no("can't equip that monster");
        int atk = 0, def = 0;
        for (CardTags.Effect e : effects) {
            if (!"equip".equals(e.when())) continue;
            if (e.atk() != null) atk += e.atk();
            if (e.def() != null) def += e.def();
        }
        if (atk <= 0 && def <= 0) return Verdict.no("no boost");
        int[] before = battle(attacker, target, 0, 0);
        int[] after = mineAttacks ? battle(attacker, target, atk, 0, 0) : battle(attacker, target, 0, atk, def);
        int mineIdx = mineAttacks ? 0 : 1, theirsIdx = 1 - mineIdx;
        int swing = (before[mineIdx] - after[mineIdx]) * values.value(mine)
                + (after[theirsIdx] - before[theirsIdx]) * values.worth(theirs, board);
        if (swing <= 0) return Verdict.no("doesn't flip the battle");
        return new Verdict(swing - Values.CARD, mine.ref(), "flips the battle and stays equipped");
    }

    /** Which of two battling monsters is destroyed (1) or not (0), {attacker, target}, after ATK changes. */
    private static int[] battle(Card attacker, Card target, int attackerBoost, int targetBoost) {
        return battle(attacker, target, attackerBoost, targetBoost, 0);
    }

    /** As {@link #battle(Card, Card, int, int)}, with a DEF change on the target too. */
    private static int[] battle(Card attacker, Card target, int attackerBoost, int targetBoost, int targetDefBoost) {
        int a = attacker.attack() + attackerBoost;
        if (target.inAttack()) {
            int t = target.attack() + targetBoost;
            return new int[]{a <= t ? 1 : 0, a >= t ? 1 : 0};
        }
        int d = target.defense() + targetDefBoost;
        return new int[]{0, a > d ? 1 : 0};
    }

    // ---- rule 20: setting cards while holding a wipe

    /**
     * Whether the bot holds a Spell/Trap wipe that destroys both sides' (Heavy Storm): then it Sets only the cards it
     * expects to use on the opponent's next turn (rule 20). Not Giant Trunade (YGO-162: the bot held every card): it
     * returns the bot's Set cards to its hand, so they cost nothing.
     */
    boolean holdsSpellTrapWipe(Board board) {
        // YGO-170 (Theo): only while the opponent has a Spell or Trap for it to hit. Otherwise it can't be played, and a
        // deck holding it Set nothing all duel (two Skill Drains behind a Heavy Storm).
        if (board.opponent().fieldSpells().findAny().isEmpty()) return false;
        for (Card c : board.me().hand()) {
            for (CardTags.Effect e : values.tags().effects(c.code())) {
                if (e.when().startsWith("activate") && e.removes() && !e.does("bounce") && "both".equals(e.side()) && "all".equals(e.scope())
                        && (e.hasFilter("spelltrap") || "spelltrap".equals(e.zone()))) return true;
            }
        }
        return false;
    }

    // ---- discard spares first (YGO-170)

    static final int TYPE_RITUAL = 0x80;

    /**
     * How readily a card in the bot's hand goes to a cost or a discard (Theo, 2026-12-12, from the Demise plan's
     * Trade-In and Hand Destruction): 2 a spare, a copy the bot can't use this turn or next; 1 dead on this board; 0
     * the rest (then by value). Spares: a second copy of a Continuous or Field card that doesn't stack, in hand or
     * face-up on the field (a second Skill Drain); a Tribute monster the bot's fodder can't cover once the better ones
     * are (the best one never: it may be the deck's key card). Fodder: the bot's monsters, plus one for a Level 4 or
     * lower in hand (next turn's summon). Dead: an Equip Spell with no monster of the bot's to equip. -1 a hand trap
     * (YGO-273): it goes after everything else.
     */
    int discardTier(Card c, Board board) {
        if (c.location() != LOCATION_HAND || c.controller() != board.seat()) return 0;
        if (handTraps.held(c)) return -1;   // YGO-273: a hand trap goes last
        int type = cards.card(c.code()).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(0);
        List<Card> hand = board.me().hand();
        if ((type & (TYPE_CONTINUOUS | TYPE_FIELD)) != 0 && (type & (TYPE_SPELL | TYPE_TRAP)) != 0 && !stacks(c.code())) {
            boolean onField = board.me().fieldSpells().anyMatch(x -> x.faceUp() && x.code() == c.code());
            boolean earlierInHand = hand.stream().anyMatch(x -> x.code() == c.code() && x.sequence() < c.sequence());
            if (onField || earlierInHand) return 2;
        }
        if ((type & TYPE_MONSTER) != 0 && tributesFor(c.code()) > 0) {
            List<Card> tributeMonsters = hand.stream().filter(x -> tributesFor(x.code()) > 0)
                    .sorted(Comparator.comparingInt((Card x) -> printedAttack(x)).reversed().thenComparingInt(Card::sequence)).toList();
            long fodder = board.me().fieldMonsters().count()
                    + (hand.stream().anyMatch(x -> isMonsterCard(x.code()) && tributesFor(x.code()) == 0) ? 1 : 0);
            for (int i = 0; i < tributeMonsters.size(); i++) {
                Card t = tributeMonsters.get(i);
                int need = tributesFor(t.code());
                boolean covered = fodder >= need;
                if (covered) fodder -= need;
                if (same(t, c)) return covered || i == 0 ? 0 : 2;
            }
        }
        if ((type & TYPE_EQUIP) != 0 && (type & TYPE_SPELL) != 0) {
            boolean target = board.me().fieldMonsters().findAny().isPresent()
                    || hand.stream().anyMatch(x -> isMonsterCard(x.code()));
            if (!target) return 1;
        }
        return 0;
    }

    /** Tributes a monster needs to be Normal Summoned: 1 at Level 5-6, 2 at 7+; 0 for a Ritual monster or a Level 4. */
    private int tributesFor(int code) {
        return cards.card(code).map(d -> (d.type() & TYPE_MONSTER) == 0 || (d.type() & TYPE_RITUAL) != 0 ? 0
                : d.level() >= 7 ? 2 : d.level() >= 5 ? 1 : 0).orElse(0);
    }

    private boolean isMonsterCard(int code) {
        return cards.card(code).map(d -> (d.type() & TYPE_MONSTER) != 0).orElse(false);
    }

    private int printedAttack(Card c) {
        return cards.card(c.code()).map(com.ygoleague.duel.engine.DuelEngine.CardData::attack).orElse(c.attack());
    }

    /** Copies that add up (burn, LP gain, draws, stat changes: Solemn Wishes, The A. Forces): never a spare. */
    private boolean stacks(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> e.does("damage") || e.does("recover") || e.does("draw")
                || e.does("stat") || e.does("search") || e.does("specialsummon"));
    }

    // ---- search for the missing piece (YGO-170)

    /**
     * Whether {@code code} completes a pair the bot holds half of (Theo, 2026-12-12: pairs only as the card types and
     * tags show them, no deck plan declares any): a Ritual Spell for a Ritual monster in hand, or a Ritual monster for a
     * Ritual Spell in hand (any of each: the tags don't tie a Ritual Spell to its monster); a Level 4 or lower monster
     * when a Tribute monster in hand has no fodder (no monster of the bot's on the field, none Level 4 or lower in
     * hand); a monster when an Equip Spell in hand has none of the bot's to go on.
     */
    boolean missingPiece(int code, Board board) {
        Optional<com.ygoleague.duel.engine.DuelEngine.CardData> data = cards.card(code);
        if (data.isEmpty()) return false;
        int type = data.get().type();
        boolean monster = (type & TYPE_MONSTER) != 0, ritual = (type & TYPE_RITUAL) != 0;
        List<Card> hand = board.me().hand();
        java.util.function.IntPredicate held = mask -> hand.stream().anyMatch(c -> cards.card(c.code())
                .map(d -> (d.type() & mask) == mask).orElse(false));
        if (ritual && !monster && held.test(TYPE_MONSTER | TYPE_RITUAL) && !held.test(TYPE_SPELL | TYPE_RITUAL)) return true;
        if (ritual && monster && held.test(TYPE_SPELL | TYPE_RITUAL) && !held.test(TYPE_MONSTER | TYPE_RITUAL)) return true;
        if (!monster || ritual) return false;
        boolean myMonsters = board.me().fieldMonsters().findAny().isPresent();
        boolean smallInHand = hand.stream().anyMatch(c -> isMonsterCard(c.code()) && tributesFor(c.code()) == 0
                && cards.card(c.code()).map(d -> (d.type() & TYPE_RITUAL) == 0).orElse(false));
        boolean tributeMonsterStuck = hand.stream().anyMatch(c -> tributesFor(c.code()) > 0) && !myMonsters && !smallInHand;
        if (tributeMonsterStuck && tributesFor(code) == 0) return true;
        boolean equipStuck = held.test(TYPE_SPELL | TYPE_EQUIP) && !myMonsters && hand.stream().noneMatch(c -> isMonsterCard(c.code()));
        return equipStuck;
    }

    /**
     * Whether the bot's own chain link is picking a card from its Deck for its hand: a search (Sangan, Reinforcement of
     * the Army, Sonic Bird), or Gold Sarcophagus (banished, then added two turns later).
     */
    boolean searching(Board board) {
        if (board.chain().isEmpty() || board.chain().getLast().player() != board.seat()) return false;
        List<CardTags.Effect> effects = values.tags().effects(board.chain().getLast().code());
        boolean later = effects.stream().anyMatch(x -> x.does("tohand"));
        return effects.stream().anyMatch(x -> "own".equals(x.side()) && "deck".equals(x.zone())
                && (x.does("search") || x.does("banish") && later));
    }

    // ---- Set only what you'll use (YGO-170)

    static final int COMMON_CHARITY = 40465719, TYPE_NORMAL = 0x10;

    /**
     * Whether a Trap or Quick-Play Set now could pay its cost on the opponent's turn (Theo, 2026-12-12, from the Demise
     * plan): a discard needs that many other cards in hand, an LP cost more LP than it takes, a Tribute that many
     * monsters on the bot's field. Common Charity needs a Normal monster in hand to banish (its effect, not a tagged
     * cost: without one the whole hand goes). One of a card's timings being payable is enough. Untagged costs count as
     * payable.
     */
    boolean payableWhenSet(int code, Board board) {
        int otherCards = board.me().hand().size() - 1;   // the card itself leaves the hand
        if (code == COMMON_CHARITY) return board.me().hand().stream().anyMatch(c -> c.code() != code
                && cards.card(c.code()).map(d -> (d.type() & TYPE_MONSTER) != 0 && (d.type() & TYPE_NORMAL) != 0).orElse(false));
        List<CardTags.Effect> activations = values.tags().effects(code).stream().filter(e -> e.when().startsWith("activate")).toList();
        if (activations.isEmpty()) return true;
        long monsters = board.me().fieldMonsters().count();
        for (CardTags.Effect e : activations) {
            int lp = e.lpCost();
            if (e.discards() <= otherCards && (lp <= 0 || board.myLp() > lp) && e.tributes() <= monsters) return true;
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

    // ---- shared by rules 9-19 (YGO-120)

    com.ygoleague.duel.engine.DuelEngine.CardData data(int code) {
        return cards.card(code).orElse(new com.ygoleague.duel.engine.DuelEngine.CardData(code, null, 0, 0, 0, 0, 0, 0));
    }

    private List<Integer> myAttackers(Board board) {
        return board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).toList();
    }

    private boolean myMain1(Board board) {
        return board.myTurn() && board.phase() == MAIN1 && board.turn() > 1;
    }

    /** What the bot's attacks this turn gain, with {@code extra} more attackers (rules 9, 10, 19). */
    int battleGainWith(List<Integer> extra, List<Card> without, Board board) {
        List<Integer> attackers = new ArrayList<>(myAttackers(board));
        attackers.addAll(extra);
        List<Card> theirs = board.opponent().fieldMonsters().filter(c -> without.stream().noneMatch(w -> same(w, c))).toList();
        return values.battleGain(attackers, theirs, board, this::punishesAttack);
    }

    /**
     * Rule 15's threat test, which rule 16 shares: a monster of the opponent's is worth answering when it beats one of
     * the bot's in battle, its ATK reaches the next-turn baseline, or it has a tagged threat (Demise).
     */
    boolean threatens(Card c, Board board) {
        if (!c.faceUp()) return false;
        boolean beatsOne = board.me().fieldMonsters().anyMatch(m -> c.attack() > (m.inAttack() ? m.attack() : m.defense()));
        return beatsOne || c.attack() >= values.tags().nextTurnBaseline() || values.threat(c, board) > 0;
    }

    /**
     * Rule 13's safety limit: paying {@code lp} must not leave the bot in lethal range of the opponent's field next
     * turn, judged on the board after the play ({@code gone}: their monsters it takes away; {@code added}: blockers it
     * brings).
     */
    boolean lpSafe(int lp, List<Card> gone, int added, Board board) {
        if (lp <= 0) return true;
        List<Card> attackers = board.opponent().fieldMonsters().filter(c -> gone.stream().noneMatch(g -> same(g, c))).toList();
        int blockers = (int) board.me().fieldMonsters().count() + added;
        // YGO-186: a bolder personality keeps a smaller share of that damage as its margin.
        double margin = values.personality().lethalMargin() * Values.damageNextTurn(attackers, blockers);
        return board.myLp() - lp > margin;
    }

    /** The monsters in hand that need Tributes, with their stats. */
    private List<com.ygoleague.duel.engine.DuelEngine.CardData> tributeMonstersInHand(Board board) {
        return board.me().hand().stream().map(c -> data(c.code()))
                .filter(d -> (d.type() & TYPE_MONSTER) != 0 && d.level() >= 5).toList();
    }

    /**
     * The Tribute Summon from hand that one more monster on the bot's field would enable (Theo's principle, rule 9:
     * anything that Special Summons is valued with the Tribute Summon it enables): the summoned monster's value minus
     * the bot's other monsters it Tributes; 0 when there's none, or the Tribute was possible anyway.
     */
    int tributeLine(Board board) {
        if (normalSummonUsed || !board.myTurn()) return 0;
        List<Integer> mine = board.me().fieldMonsters().map(this::tributeValue).sorted().toList();
        int best = 0;
        for (var d : tributeMonstersInHand(board)) {
            int n = d.level() >= 7 ? 2 : 1;
            if (mine.size() >= n || mine.size() + 1 < n) continue;   // possible anyway, or still not enough
            int others = mine.subList(0, n - 1).stream().mapToInt(Integer::intValue).sum();
            best = Math.max(best, Math.max(Values.CARD, stats.attack(d.code(), board.seat(), board)) - others);
        }
        return best;
    }

    /**
     * What a monster of the bot's is worth as a Tribute (rule 19): the least valuable go first: one taken from the
     * opponent is free, a token only its stats, a face-up flip monster has spent its effect. YGO-272 (Theo,
     * 2026-12-27): a Pendulum monster at half, since it goes to the Extra Deck face-up to be Pendulum Summoned again;
     * a material {@link #reserveMaterials reserved} for a Synchro or Xyz this turn is worth that monster's ATK more,
     * so it's Tributed last and a cost that takes it is priced with the summon it loses.
     */
    int tributeValue(Card c) {
        if (values.memory().borrowed(c)) return 0;
        if (soulTarget != null && c.location() == LOCATION_MZONE && c.sequence() == soulTarget.sequence()
                && c.controller() == soulTarget.controller()) return -1;   // Soul Exchange's target: Tributed first
        int v = values.value(c);
        if (c.faceUp() && isFlipMonster(c.code())) v /= 2;
        if (c.faceUp() && (c.type() & ExtraDeckRules.TYPE_PENDULUM) != 0) v /= 2;
        if (c.location() == LOCATION_MZONE && reserved.stream().anyMatch(r -> same(r, c))) v += reservedFor;
        return v;
    }

    /** The bot's monsters kept for a Synchro or Xyz it can make this turn (YGO-272), and that monster's ATK. */
    private List<Card> reserved = List.of();
    private int reservedFor;

    /**
     * Keeps {@code materials} for a Synchro or Xyz of {@code attack} the bot can make this turn (YGO-272, Theo: "this
     * turn only"): set at each of its Main Phase decisions, cleared by an empty list.
     */
    void reserveMaterials(List<Card> materials, int attack) {
        reserved = List.copyOf(materials);
        reservedFor = materials.isEmpty() ? 0 : Math.max(attack, Values.CARD);
    }

    /**
     * A flip-effect monster in rule 18's sense: its flip does something the rules value (removal, a draw or search,
     * Magician of Faith). A monster whose flip only raises its stats (Slate Warrior) is an ordinary beater.
     */
    boolean isFlipMonster(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> isFlip(e, code)
                && (family(e, "effect") == Family.REMOVAL || family(e, "effect") == Family.DRAW_SEARCH
                || family(e, "effect") == Family.STEAL || e.does("todeck") || e.does("tograve")
                || family(e, "effect") == Family.BURN && turnsFaceDown(code)));   // Stealth Bird
    }

    /**
     * A flip effect: a FLIP monster's, or the Flip Summon trigger of a monster that turns itself face-down (Golem
     * Sentry, Guardian Sphinx, Stealth Bird: YGO-145, the coverage review's group 6). Other monsters' Flip Summon
     * triggers (Senju's, which also fires on its Normal Summon) don't make them flip monsters.
     */
    private boolean isFlip(CardTags.Effect e, int code) {
        return e.when().equals("flip") || e.when().equals("trigger:flipsummon") && turnsFaceDown(code);
    }

    /**
     * What a flip monster's flip would take from the opponent's field as it stands (YGO-208): the monsters (or cards)
     * its removal hits, the most valuable first, as rule 1 counts them; 0 for a flip that removes nothing of theirs
     * (draws, searches). Used to decide whether a flip monster is worth a Tribute to Set (Hade-Hane, Nobleman-Eater Bug,
     * Guardian Sphinx).
     */
    int flipWorth(int code, Board board) {
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (!isFlip(e, code) || family(e, "effect") != Family.REMOVAL) continue;
            List<Card> options = new ArrayList<>(values.affected(e, board.opponent(), null));
            options.sort(Comparator.comparingInt((Card c) -> worthToRemove(e, c, board)).reversed());
            if (!"all".equals(e.scope())) {
                int n = e.count() == null ? 1 : Math.max(1, e.count());
                options = options.subList(0, Math.min(n, options.size()));
            }
            return options.stream().mapToInt(c -> Math.max(0, worthToRemove(e, c, board))).sum();
        }
        return 0;
    }

    /**
     * The ATK a monster's own flip gives it (Slate Warrior's 500), 0 for none: a face-down one is Flip Summoned to attack
     * by what it will have face-up (YGO-167's branch-point test: Slate Warrior left face-down against a 1900 it would
     * beat at 2400, search right 7 to 0).
     */
    int flipBoost(int code) {
        return values.tags().effects(code).stream().filter(e -> e.when().equals("flip") && e.does("stat")
                && "self".equals(e.scope()) && e.atk() != null && e.atk() > 0).mapToInt(CardTags.Effect::atk).sum();
    }

    /**
     * What a monster's effect that works only face-up would earn this turn if it were Normal Summoned rather than Set
     * (YGO-167, Theo's nuance): an effect that acts now (its summon trigger, or an ignition it can use this turn) valued
     * by the family's own rule (removal, position, steal, draw or search); continuous support that raises another of the
     * bot's face-up monsters past one of theirs. Battle and end-of-turn triggers, piercing and effects the rules don't
     * value earn nothing: those monsters are summoned or Set by their stats as before. Null: nothing.
     */
    Verdict faceUpEffect(int code, Board board) {
        Verdict best = null;
        for (CardTags.Effect e : values.tags().effects(code)) {
            Verdict v = null;
            // A condition the tags don't spell out (Armored Cybern works only equipped to a Cyber Dragon: the random-deck
            // rerun found it summoned for nothing, 6 to 0) can't be counted on.
            if (e.conditional()) continue;
            if (e.when().equals("trigger:summon") || e.when().equals("ignition")) {
                v = switch (family(e, "effect")) {
                    case REMOVAL -> removal(e, null, false, null, board);
                    case POSITION -> position(e, code, false, null, null, board);
                    case STEAL -> steal(e, false, false, board);
                    case DRAW_SEARCH -> drawSearch(e, board);
                    default -> null;
                };
            } else if (e.when().equals("continuous") && e.does("stat") && e.atk() != null && e.atk() > 0 && myMain1(board)) {
                int boost = e.atk();
                Card newly = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack())
                        .map(c -> newlyBeats(c.attack(), c.attack() + boost, board)).filter(java.util.Objects::nonNull)
                        .findFirst().orElse(null);
                if (newly != null) v = new Verdict(values.worth(newly, board), null, "its boost wins a battle");
            }
            if (v != null && v.use() && (best == null || v.gain() > best.gain())) best = v;
        }
        return best;
    }

    /** A monster that can turn itself face-down (its ignition changes its own position): YGO-145's group 6. */
    boolean turnsFaceDown(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> e.when().equals("ignition") && e.does("position")
                && "self".equals(e.scope()));
    }

    // ---- rule 9: revival

    /**
     * Revival (rule 9): the monster worth most this turn and next, from either Graveyard where the card allows. Spells
     * in Main Phase 1 when the monster wins a battle or gives a Tribute for a Tribute Summon, else in Main Phase 2 as a
     * monster that holds the field; Call of the Haunted on an attack it blocks or beats, or at the end of the
     * opponent's turn. A weak monster (it neither holds the field nor wins a battle) is held, unless it gives a Tribute.
     */
    static final int DARKBLAZE_DRAGON = 39343610;

    /**
     * The ATK a monster in a Graveyard comes back with (YGO-217): Darkblaze Dragon doubles its 1200 when Special
     * Summoned from the Graveyard, so it was revived as a 1200 and its Tribute Summon from the hand weighed instead.
     */
    int revivedAttack(Card c) {
        if (c.code() == DARKBLAZE_DRAGON && c.location() == LOCATION_GRAVE) return 2 * Math.max(0, data(c.code()).attack());
        return c.attack();
    }

    Verdict revival(CardTags.Effect e, boolean spendsCard, Card attacker, Board board) {
        if (board.me().fieldMonsters().count() >= 5) return Verdict.no("no free Monster Zone");
        List<Card> options = new ArrayList<>();
        if (!"opp".equals(e.side())) board.me().graveyard().stream().filter(Card::isMonster).forEach(options::add);
        if ("both".equals(e.side()) || "opp".equals(e.side()))
            board.opponent().graveyard().stream().filter(Card::isMonster).forEach(options::add);
        // An Extra Deck monster only when it was summoned properly, as far as the bot saw (YGO-275: Monster Reborn passed
        // over a Metalfoes Orichalc for Maxx "C").
        options.removeIf(c -> !values.passes(e, c) || extraDeckMonster(c) && !values.memory().summonedFromExtraDeck(c));
        if (options.isEmpty()) return Verdict.no("nothing to revive");
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        int baseline = values.tags().nextTurnBaseline();
        int cost = cost(e, spendsCard, board);
        boolean theirEnd = !board.myTurn() && board.phase() == END;
        int tribute = tributeLine(board);
        Verdict best = Verdict.no("no monster worth reviving");
        Further further = further(e, null, List.of(), board);   // Book of Life banishes one of theirs (YGO-199)
        if (further == null) return Verdict.no("a further target is missing");
        int also = further.theirs().stream().mapToInt(c -> worthToRemove(e, c, board)).sum()
                - further.mine().stream().mapToInt(values::value).sum() + further.extra();
        cost -= also;
        for (Card c : options) {
            int atk = revivedAttack(c), body = Math.max(Values.CARD, atk);
            boolean holds = atk > theirBest && atk >= baseline;
            int worth;
            String why;
            if (!board.myTurn()) {
                if (attacker != null) {
                    if (atk < attacker.attack()) continue;
                    worth = body + (atk > attacker.attack() ? values.worth(attacker, board) : 0);
                    why = "blocks the attacker";
                } else if (theirEnd) {
                    int battle = values.battleGain(List.of(atk), board.opponent().fieldMonsters().toList(), board, this::punishesAttack);
                    if (!holds && battle <= 0) continue;
                    worth = body + Math.max(0, battle);
                    why = "a monster for the bot's turn";
                } else continue;
            } else {
                int battle = myMain1(board) ? battleGainWith(List.of(atk), List.of(), board) - battleGainWith(List.of(), List.of(), board) : 0;
                int keep = battle > 0 ? body + battle : holds && !myMain1(board) ? body : 0;
                worth = Math.max(keep, tribute);
                why = worth == tribute && tribute > keep ? "gives a Tribute for a Tribute Summon" : battle > 0 ? "wins a battle" : "holds the field";
                if (worth <= 0) continue;
            }
            int gain = worth - cost;
            if (!lpSafe(Math.max(0, e.lpCost()), List.of(), 1, board) && worth < Values.LETHAL) continue;
            if (gain > best.gain()) best = new Verdict(gain, c.ref(), why);
        }
        return best;
    }

    // ---- rule 10: stealing

    /**
     * Stealing (rule 10). Until-end-of-turn steals (Change of Heart, Brain Control) are worth what the bot does with
     * the monster this turn: its attacks, or a Tribute for a Tribute Summon (then it never goes back); else held.
     * Snatch Steal (permanent): removal plus a monster, minus the opponent's 1000 LP a turn. Creature Swap: the
     * opponent gives their least valuable monster (the worst case for the bot), the bot its own least valuable.
     */
    Verdict steal(CardTags.Effect e, boolean permanent, boolean spendsCard, Board board) {
        if (!board.myTurn() || board.phase() != MAIN1 && board.phase() != MAIN2) return Verdict.no("steals in the bot's Main Phase");
        if (e != null && e.does("tribute-theirs")) return soulExchange(e, spendsCard, board);
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        if (theirs.isEmpty()) return Verdict.no("nothing to take");
        boolean gives = e != null && e.also().stream().anyMatch(t -> "own".equals(t.side()) && t.does("control"));
        if (gives) {   // YGO-199, Interdimensional Warp: their monster for one of the bot's, both targeted
            List<Card> mine = board.me().fieldMonsters().toList();
            if (mine.isEmpty()) return Verdict.no("nothing to give");
            Card best = theirs.stream().filter(c -> values.passes(e, c))
                    .max(Comparator.comparingInt(c -> values.worth(c, board))).orElse(null);
            if (best == null) return Verdict.no("nothing to take");
            int myLeast = mine.stream().mapToInt(this::tributeValue).min().orElse(0);
            int theirs2 = values.worth(best, board);
            return new Verdict(2 * (theirs2 - myLeast) - Values.CARD, best.ref(), "swaps " + theirs2 + " for " + myLeast);
        }
        if (e != null && "own".equals(e.side()) && "choose".equals(e.scope())) {   // Creature Swap
            List<Card> mine = board.me().fieldMonsters().toList();
            if (mine.isEmpty()) return Verdict.no("nothing to give");
            int theirLeast = theirs.stream().mapToInt(c -> values.worth(c, board)).min().orElse(0);
            int myLeast = mine.stream().mapToInt(this::tributeValue).min().orElse(0);
            return new Verdict(2 * (theirLeast - myLeast) - Values.CARD, null, "swaps " + theirLeast + " for " + myLeast);
        }
        Verdict best = Verdict.no("nothing worth taking");
        int lp = e == null ? 0 : Math.max(0, e.lpCost());
        for (Card t : theirs) {
            if (e != null && !values.passes(e, t)) continue;
            if (permanent && !t.faceUp()) continue;
            int gain;
            String why;
            if (permanent) {
                gain = 2 * values.worth(t, board) - Values.CARD - 1000;   // Snatch Steal: they gain 1000 a turn
                why = "takes it for good";
            } else {
                if (board.phase() != MAIN1) continue;
                int atk = t.faceUp() ? t.attack() : 0;
                int attack = battleGainWith(List.of(atk), List.of(t), board) - battleGainWith(List.of(), List.of(), board);
                int tribute = tributeLine(board);
                int g = Math.max(attack, tribute > 0 ? tribute + values.worth(t, board) : 0);
                if (g <= 0) continue;
                gain = g - cost(e, spendsCard, board);
                why = tribute > 0 && tribute + values.worth(t, board) >= attack ? "Tributes it for a Tribute Summon" : "attacks with it";
            }
            if (!lpSafe(lp, List.of(t), 1, board) && gain < Values.LETHAL / 2) continue;
            if (gain > best.gain()) best = new Verdict(gain, t.ref(), why);
        }
        return best;
    }

    /**
     * Soul Exchange (Theo, YGO-126: the bot played it with no monster to Tribute Summon, so it did nothing): only for a
     * Tribute Summon from the hand it makes possible, before the Normal Summon. Worth that summon (rule 9's {@link
     * #tributeLine}) plus the opponent's monster it takes, less the card and this turn's attacks (it skips the Battle
     * Phase); aimed at their most valuable monster. Its target is then a Tribute for the summon ({@link #soulTarget}).
     */
    private Verdict soulExchange(CardTags.Effect e, boolean spendsCard, Board board) {
        // Main Phase 2 too (YGO-170, the Monarchs plan's call): the Battle Phase it skips is over.
        if (board.phase() != MAIN1 && board.phase() != MAIN2) return Verdict.no("only in a Main Phase");
        int summon = tributeLine(board);
        int saved = summon > 0 ? 0 : fodderSaved(board);
        if (summon <= 0 && saved <= 0) return Verdict.no("no Tribute Summon it would make possible or cheaper");
        Card best = null;
        for (Card t : board.opponent().fieldMonsters().toList())
            if (values.passes(e, t) && (best == null || values.worth(t, board) > values.worth(best, board))) best = t;
        if (best == null) return Verdict.no("nothing of theirs to Tribute");
        // YGO-170 (rule 6, the Monarchs plan's call): some Tribute monster's summon effect must not turn on the bot once
        // their monster is gone (Zaborg or Raiza with nothing else of theirs to hit).
        Card target = best;
        List<Card> own = board.me().fieldMonsters().toList();
        boolean summonable = tributeMonstersInHand(board).stream().anyMatch(d ->
                summonEffect(d.code(), stats.attack(d.code(), board.seat(), board), own, List.of(target), board).value() >= 0);
        if (!summonable) return Verdict.no("every Tribute monster's summon effect would hit the bot's own");
        int attacks = e.does("no-battle") && board.turn() > 1 && board.phase() == MAIN1 ? battleGainWith(List.of(), List.of(), board) : 0;
        if (summon > 0) {
            int gain = summon + values.worth(best, board) - cost(e, spendsCard, board) - attacks;
            return new Verdict(gain, best.ref(), "Tributes their monster for a Tribute Summon (summon " + summon + ", no attacks " + attacks + ")");
        }
        // YGO-170 (Theo, from the Monarchs plan): the summon was possible anyway, so their monster goes in place of the
        // bot's own: they lose it and the bot keeps its fodder, for the card and the attacks skipped.
        int gain = values.worth(best, board) + saved - cost(e, spendsCard, board) - attacks;
        return new Verdict(gain, best.ref(), "Tributes their monster instead of the bot's (keeps " + saved + ", no attacks " + attacks + ")");
    }

    /**
     * The bot's own Tribute that Soul Exchange would spare (YGO-170): for a Tribute monster in hand the bot can already
     * summon, the most valuable of the monsters it would Tribute (their monster takes one place; the cheapest go
     * first). 0 when the Normal Summon is used or no such summon exists.
     */
    int fodderSaved(Board board) {
        if (normalSummonUsed || !board.myTurn()) return 0;
        List<Integer> mine = board.me().fieldMonsters().map(this::tributeValue).sorted().toList();
        int saved = 0;
        for (var d : tributeMonstersInHand(board)) {
            int n = d.level() >= 7 ? 2 : 1;
            if (mine.size() >= n) saved = Math.max(saved, Math.max(1, mine.get(n - 1)));
        }
        return saved;
    }

    /** The opponent's monster the bot may Tribute this turn (Soul Exchange's target), and on which turn. */
    CardRef soulTarget;
    int soulTurn = -1;

    /** The opponent's monster Soul Exchange made the bot's to Tribute this turn, if it's still there. */
    Optional<Card> soulTribute(Board board) {
        if (soulTarget == null || soulTurn != board.turn()) return Optional.empty();
        return board.opponent().fieldMonsters().filter(c -> c.sequence() == soulTarget.sequence()).findFirst();
    }

    // ---- rule 11: burn

    /** The damage an effect would deal to {@code to} now (opp or own), or 0 when the bot can't tell. */
    int damage(CardTags.Effect e, String to, Card source, Card attacker, Card target, Board board) {
        CardTags.Amount a = e.amount("damage", to);
        if (a == null) return 0;
        if (a.value() != null) return a.value();
        if (a.per() == null) {   // "?": a few the bot activates can be counted off the board (YGO-167)
            return source != null && "opp".equals(to) ? boardBurn.of(source.code(), board).map(BoardBurn.Burn::damage).orElse(0) : 0;
        }
        int each = a.each() == null ? 1 : a.each();
        return switch (a.per()) {
            case "opp-monster" -> each * (int) board.opponent().fieldMonsters().count();
            case "turn" -> source == null ? 0 : each * values.memory().turnsOnField(source, board);
            case "attacker-atk" -> attacker == null ? 0 : attacker.attack();
            case "target-atk" -> target == null ? 0 : target.attack();
            default -> 0;
        };
    }

    private int waveMotionTurn = -1;

    /**
     * Burn (rule 11): lethal burn always; otherwise attacks first, burn after (Main Phase 2, or a Trap at the end of
     * the opponent's turn); flat burn just played, and burn whose amount depends on the board too (YGO-169, Theo: burn is
     * a thousand cuts, a burn deck held to lethal may never get there; what Curse of Darkness costs is counted by
     * {@link #underCurse}); per-monster burn (Just Desserts) when it deals 1000 or more; effects that Tribute (Cannon
     * Soldier) when the damage beats the monster; Wave-Motion Cannon by its scale. Misfortune and Inferno Fire Blast
     * pick the monster the damage was counted from.
     */
    Verdict burn(CardTags.Effect e, Card source, boolean spendsCard, Board board) {
        if (source != null && isTributeBurn(source.code())) return tributeBurn(source.code(), spendsCard, board);
        if (source != null && source.code() == SOUL_OF_FIRE) return soulOfFire(board);
        int dmg = damage(e, "opp", source, null, null, board);
        if (dmg <= 0) return Verdict.no("no damage to deal");
        Card counted = source == null ? null : boardBurn.of(source.code(), board).map(BoardBurn.Burn::target).orElse(null);
        CardRef target = counted == null ? null : counted.ref();
        if (dmg >= board.opponentLp()) return new Verdict(Values.LETHAL, target, "lethal burn");
        CardTags.Amount a = e.amount("damage", "opp");
        if ("turn".equals(a.per())) return waveMotion(dmg, board);
        boolean later = board.myTurn() ? board.phase() == MAIN2 : board.phase() == END;
        if (!later) return Verdict.no("attacks first, burn after");
        if ("opp-monster".equals(a.per()) && dmg < 1000) return Verdict.no("deals under 1000");
        if (e.tributes() > 0) {
            int tribute = board.me().fieldMonsters().mapToInt(this::tributeValue).sorted().limit(e.tributes()).sum();
            return new Verdict(dmg - tribute, null, "damage beats the Tribute");
        }
        return new Verdict(dmg, target, "burn");
    }

    static final int CASTLE_GATE = 36931229, LINEAR_ACCELERATOR_CANNON = 64238008, SOUL_OF_FIRE = 95026693;
    static final long RACE_PYRO = 0x80;

    /**
     * Soul of Fire (YGO-217; it read as "no damage to deal"): it banishes a Pyro from the bot's Deck for half its ATK,
     * and the opponent draws a card; no attacks that turn (the engine offers it only before any). The damage is the
     * strongest Pyro its Deck still holds, from its decklist (never the order: docs/bot-card-rules.md, fair
     * information). Lethal at any time; otherwise after the attacks, when it deals more than the card they draw.
     */
    Verdict soulOfFire(Board board) {
        if (!values.memory().knowsDeck()) return Verdict.no("doesn't know its Deck's Pyros");
        int best = values.memory().deckLeft(board).keySet().stream().map(this::data)
                .filter(d -> (d.type() & TYPE_MONSTER) != 0 && (d.race() & RACE_PYRO) != 0)
                .mapToInt(d -> Math.max(0, d.attack())).max().orElse(0);
        int dmg = best / 2;
        if (dmg <= 0) return Verdict.no("no Pyro in its Deck to banish");
        if (dmg >= board.opponentLp()) return new Verdict(Values.LETHAL, null, "lethal burn");
        boolean later = board.myTurn() ? board.phase() == MAIN2 : board.phase() == END;
        if (!later) return Verdict.no("attacks first, burn after");
        return dmg > Values.CARD ? new Verdict(dmg - Values.CARD, null, dmg + " damage beats the card they draw")
                : Verdict.no(dmg + " damage isn't worth the card they draw");
    }

    /** A burn whose damage is the ATK of the monster it Tributes (YGO-209's list: the tags only say "it varies"). */
    static boolean isTributeBurn(int code) {
        return code == CASTLE_GATE || code == LINEAR_ACCELERATOR_CANNON;
    }

    /**
     * Castle Gate (a Level 5 or lower monster's original ATK) and Linear Accelerator Cannon (half any monster's), by
     * rule 11's Tribute burn (YGO-210; they read as "no damage to deal" before): lethal with any Tribute that's enough;
     * otherwise after the attacks, when the damage beats the Tribute (and the card, for the Cannon). The verdict's target
     * is the monster to Tribute, the best trade.
     */
    Verdict tributeBurn(int code, boolean spendsCard, Board board) {
        boolean gate = code == CASTLE_GATE;
        Verdict lethal = null, best = Verdict.no("no Tribute worth its damage");
        for (Card c : board.me().fieldMonsters().toList()) {
            var d = cards.card(c.code()).orElse(null);
            if (d == null || c.code() == code || gate && d.level() > 5) continue;
            int dmg = gate ? d.attack() : d.attack() / 2;
            if (dmg <= 0) continue;
            if (dmg >= board.opponentLp()) {
                if (lethal == null || tributeValue(c) < lethal.gain()) lethal = new Verdict(tributeValue(c), c.ref(), "lethal burn");
                continue;
            }
            int gain = dmg - tributeValue(c) - (spendsCard ? Values.CARD : 0);
            if (gain > 0 && gain > best.gain()) best = new Verdict(gain, c.ref(), dmg + " damage beats the Tribute");
        }
        if (lethal != null) return new Verdict(Values.LETHAL, lethal.target(), "lethal burn");   // the cheapest Tribute that's lethal
        boolean later = board.myTurn() ? board.phase() == MAIN2 : board.phase() == END;
        if (!later && best.use()) return Verdict.no("attacks first, burn after");
        return best;
    }

    /**
     * Magical Blast's "add it to your hand instead of drawing" (YGO-169, Theo): only when it would deal at least a card's
     * worth (1000, five Spellcasters) or be lethal; otherwise the bot draws. Looped for 200-400 a turn it cost every draw.
     */
    boolean takeBackInsteadOfDrawing(int code, Board board) {
        int dmg = boardBurn.of(code, board).map(BoardBurn.Burn::damage).orElse(0);
        return dmg >= Values.CARD || dmg >= board.opponentLp();
    }

    /**
     * Wave-Motion Cannon (rule 11, Theo's scale): fired when lethal or when the bot would otherwise lose; else checked
     * once a turn in Main Phase 2, with a chance that grows with the charge: 10% at 1000, 30% at 2000... 100% from
     * 6000; 20 points more when the opponent has Set cards and has used Spell/Trap removal this duel. Seeded.
     */
    private Verdict waveMotion(int dmg, Board board) {
        if (values.lethalNextTurn(board)) return new Verdict(dmg, null, "desperation");
        if (!board.myTurn() || board.phase() != MAIN2) return Verdict.no("checked in Main Phase 2");
        if (waveMotionTurn == board.turn()) return Verdict.no("checked this turn");
        waveMotionTurn = board.turn();
        double chance = Math.min(1.0, dmg / 1000 * 0.2 - 0.1);
        if (setCards(board) > 0 && values.memory().opponentRemovedSpellTraps()) chance += 0.2;
        return rng.nextDouble() < chance ? new Verdict(dmg, null, "fired at " + dmg) : Verdict.no("charging");
    }

    // ---- rule 12: LP gain

    /** LP gain (rule 12): played when the bot has nothing better to do: its Main Phase 2, or the end of their turn. */
    Verdict recover(CardTags.Effect e, Board board) {
        CardTags.Amount a = e.amount("recover", "own");
        if (a == null) return Verdict.no("no gain");
        boolean idle = board.myTurn() ? board.phase() == MAIN2 : board.phase() == END;
        if (!idle) return Verdict.no("nothing-better-to-do card");
        if (a.value() == null && a.per() != null && "opp-monster".equals(a.per())) {
            int n = (int) (board.me().fieldMonsters().count() + board.opponent().fieldMonsters().count());
            if ((a.each() == null ? 300 : a.each()) * n < 1000) return Verdict.no("heals under 1000");
        }
        return new Verdict(1, null, "LP gain");
    }

    // ---- rule 13: LP costs

    /**
     * Whether to keep paying a card's upkeep (rule 13): while its value for both sides beats the cost, and paying
     * doesn't leave the bot in lethal range. A card that stops attacks (Messenger of Peace) is worth the attacks it
     * stops against the bot minus those it stops the bot making.
     */
    boolean payUpkeep(int code, Board board) {
        int lp = 0;
        CardTags.Effect lock = null;
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (e.does("upkeep")) lp = Math.max(lp, e.lpCost());
            if (e.does("cannot-attack") && "continuous".equals(e.when())) lock = e;
        }
        if (lp <= 0) return true;
        if (board.myLp() - lp <= 0) return false;
        int worth = lock == null ? Values.CARD : lockWorth(lock, board);
        return worth >= lp && lpSafe(lp, List.of(), 0, board);
    }

    /**
     * What a lock on attacks is worth to the bot (rule 13, and the coverage review's locks, YGO-145): the attacks it
     * stops the opponent making against the bot, minus the attacks it stops the bot making this turn. The monsters it
     * stops are those passing its filter (Gravity Bind: Level 4 or higher; Messenger of Peace: 1500 ATK or more), the
     * opponent's only for a one-sided lock (side "opp"); {@code stopped} picks them instead when given (Wall of
     * Revealing Light, by the LP paid).
     */
    int lockWorth(CardTags.Effect lock, Board board) {
        return lockWorth(lock, null, board);
    }

    int lockWorth(CardTags.Effect lock, java.util.function.Predicate<Card> stopped, Board board) {
        java.util.function.Predicate<Card> stops = stopped != null ? stopped : c -> values.passes(lock, c);
        List<Card> theirs = board.opponent().fieldMonsters().toList(), mine = board.me().fieldMonsters().toList();
        List<Card> theirsFree = theirs.stream().filter(c -> !stops.test(c)).toList();
        int stopsTheirs = values.attacksCost(theirs, mine, board.myLp()) - values.attacksCost(theirsFree, mine, board.myLp());
        if ("opp".equals(lock.side())) return stopsTheirs;
        List<Card> attackers = mine.stream().filter(c -> c.faceUp() && c.inAttack()).toList();
        List<Integer> all = attackers.stream().map(Card::attack).toList();
        List<Integer> free = attackers.stream().filter(c -> !stops.test(c)).map(Card::attack).toList();
        int stopsMine = values.battleGain(all, theirs, board, this::punishesAttack)
                - values.battleGain(free, theirs, board, this::punishesAttack);
        return stopsTheirs - stopsMine;
    }

    /** Whether a monster with an attack cost (Dark Elf) should attack for {@code gain} (rule 13). */
    boolean worthAttackCost(int code, int gain, Board board) {
        int lp = values.tags().effects(code).stream().filter(e -> e.does("attack-cost")).mapToInt(CardTags.Effect::lpCost)
                .max().orElse(0);
        if (lp <= 0) return true;
        if (gain >= board.opponentLp()) return board.myLp() > lp;
        return gain > lp && lpSafe(lp, List.of(), 0, board);
    }

    // ---- rule 14: attack traps

    /** What the attack under way costs the bot: the monster it destroys and the damage; LETHAL when lethal. */
    int attackCost(Card attacker, Card target, Board board) {
        if (attacker == null) return 0;
        if (target == null) return attacker.attack() >= board.myLp() ? Values.LETHAL : attacker.attack();
        int stat = target.faceUp() ? (target.inAttack() ? target.attack() : target.defense()) : values.statToBeat(target);
        if (attacker.attack() <= stat) return 0;
        int damage = target.faceUp() && target.inAttack() ? attacker.attack() - target.attack() : 0;
        if (damage >= board.myLp()) return Values.LETHAL;
        return values.value(target) + damage;
    }

    /** The opponent's monsters that could still attack this turn, without {@code current}. */
    List<Card> yetToAttack(Card current, Board board) {
        return board.opponent().fieldMonsters().filter(c -> c.faceUp() && c.inAttack() && !values.memory().hasAttacked(c)
                && (current == null || !same(c, current))).toList();
    }

    /**
     * Single-target attack traps wait out a harmless attack (no monster lost, not lethal) while a stronger Attack
     * Position monster of theirs hasn't attacked yet (rule 14: bait).
     */
    boolean waitForBiggerAttacker(Card attacker, Card target, Board board) {
        int cost = attackCost(attacker, target, board);
        boolean harmless = cost < Values.LETHAL && (target == null || cost == 0);
        return harmless && yetToAttack(attacker, board).stream().anyMatch(c -> c.attack() > attacker.attack());
    }

    /**
     * Attack traps that don't remove the attacker (rule 14): Negate Attack on the first attack when the attacks to come
     * together would cost the bot; Waboku and Threatening Roar when the remaining attacks are lethal or cost a monster;
     * Magic Cylinder on the biggest attacker, or at once when its damage is lethal.
     */
    Verdict attackTrap(CardTags.Effect e, Card attacker, Card target, Board board) {
        if (board.myTurn()) return Verdict.no("an answer to the opponent's attacks");
        if (attacker == null && board.phase() != BATTLE_START && board.phase() != BATTLE_STEP)
            return Verdict.no("not in their Battle Phase");
        List<Card> mine = new ArrayList<>(board.me().fieldMonsters().toList());
        int now = attackCost(attacker, target, board);
        if (now > 0 && target != null) mine.removeIf(m -> same(m, target));
        int lpLeft = board.myLp() - (now >= Values.LETHAL ? board.myLp() : Math.max(0, now - (target == null ? 0 : values.value(target))));
        int later = values.attacksCost(yetToAttack(attacker, board), mine, Math.max(1, lpLeft));
        int total = Math.min(Values.LETHAL, now + later);
        if (e.does("damage")) {   // Magic Cylinder
            if (attacker == null) return Verdict.no("no attacker");
            int dmg = damage(e, "opp", null, attacker, target, board);
            if (dmg >= board.opponentLp()) return new Verdict(Values.LETHAL, attacker.ref(), "lethal back");
            if (yetToAttack(attacker, board).stream().anyMatch(c -> c.attack() > attacker.attack()))
                return Verdict.no("waits for the bigger attacker");
            return new Verdict(dmg + now - Values.CARD, attacker.ref(), "reflects " + dmg);
        }
        if (e.does("negate-attack")) return new Verdict(total - Values.CARD, attacker == null ? null : attacker.ref(), "stops the attacks to come");
        boolean losesMonster = total >= Values.LETHAL || now > 0 && target != null
                || values.attacksCost(yetToAttack(attacker, board), mine, Integer.MAX_VALUE) > 0
                && yetToAttack(attacker, board).stream().anyMatch(a -> mine.stream().anyMatch(m -> a.attack() > values.statToBeat(m)));
        if (!losesMonster) return Verdict.no("the attacks cost no monster and aren't lethal");
        return new Verdict(total - Values.CARD, null, "saves the bot's monsters or LP");
    }

    // ---- rules 15-16: summon responses and negation

    /** What an opponent's chain link would do to the bot (rule 16): the cards it'd take, its damage, or one card. */
    int chainImpact(int code, Board board) {
        int worst = Values.CARD;
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (!e.when().startsWith("activate") && !e.when().equals("ignition") && !e.when().startsWith("quick")) continue;
            int impact = 0;
            if (e.removes() && ("opp".equals(e.side()) || "both".equals(e.side()))) {
                List<Card> hit = values.affected(e, board.me(), null);
                impact = "all".equals(e.scope()) ? hit.stream().mapToInt(values::value).sum()
                        : hit.stream().mapToInt(values::value).max().orElse(0);
            } else if (e.does("control")) {
                impact = 2 * board.me().fieldMonsters().mapToInt(values::value).max().orElse(0);
            } else if (e.does("damage")) {
                CardTags.Amount a = e.amount("damage", "opp");
                impact = a != null && a.value() != null ? a.value() : Values.CARD;
            } else if (e.does("draw")) {
                impact = e.amounts().stream().filter(a -> "draw".equals(a.kind()) && a.value() != null)
                        .mapToInt(CardTags.Amount::value).sum() * Values.CARD;
            } else if (e.does("specialsummon")) {
                impact = board.opponent().graveyard().stream().filter(Card::isMonster)
                        .mapToInt(c -> Math.max(Values.CARD, c.attack())).max().orElse(Values.CARD);
            }
            worst = Math.max(worst, impact);
        }
        return worst;
    }

    /**
     * Negation (rules 15-16): a summon when the monster passes the threat test, a Spell or Trap when what it would do
     * beats the cost. Solemn Judgment is a tempo card (Theo): its half of the LP isn't weighed, but it's never paid
     * into lethal range of the opponent's field, judged after the negation. The cheapest answer that works goes first:
     * Seven Tools or Magic Jammer before Solemn, a Tribute of the bot's own (Horn of Heaven) last.
     */
    Verdict negate(CardTags.Effect e, Board board) {
        int negated;
        Card summoned = null;
        CardRef target = null;
        if (e.when().contains("summoning")) {
            summoned = lastSummon(board);
            if (summoned == null) return Verdict.no("no summon to negate");
            if (!threatens(summoned, board)) return Verdict.no("not a threat");
            negated = values.worth(summoned, board);
            target = summoned.ref();
        } else {
            if (board.chain().isEmpty() || board.chain().getLast().player() == board.seat()) return Verdict.no("nothing of theirs to negate");
            negated = chainImpact(board.chain().getLast().code(), board);
        }
        int lp = e.lpCost();
        boolean solemn = lp < 0;
        int paid = solemn ? board.myLp() / 2 : lp;
        if (!lpSafe(paid, summoned == null ? List.of() : List.of(summoned), 0, board))
            return Verdict.no("paying would leave the bot in lethal range");
        int cost = Values.CARD + e.discards() * Values.CARD + (solemn ? 0 : paid);
        int tributes = 0;
        if (e.tributes() > 0) {
            tributes = board.me().fieldMonsters().mapToInt(this::tributeValue).sorted().limit(e.tributes()).sum();
            cost += tributes;
        }
        int gain = negated - cost;
        int rank = gain - (solemn ? 1500 : 0) - (e.tributes() > 0 ? 2000 : 0);
        return new Verdict(gain, target, "negates " + negated, rank);
    }

    /**
     * How much an answer to a summon is held back for later (rule 15: the cheaper answer first): one that also
     * answers other kinds of summons is worth keeping, so Trap Hole goes before Bottomless Trap Hole.
     */
    int versatility(int code) {
        return (int) values.tags().effects(code).stream().filter(e -> e.when().startsWith("activate:")).count() * 50;
    }

    // ---- rule 17: battle-position tricks

    /**
     * Battle-position tricks (rule 17). Swords of Revealing Light by the attacks it stops (played when the opponent's
     * field beats the bot's). Book of Moon: on an attacker whose attack costs the bot, on a just-summoned threat
     * (Demise flipped face-down can't wipe), or on the bot's turn on a big monster its DEF lets the bot beat. Stop
     * Defense the other way round.
     */
    Verdict position(CardTags.Effect e, int code, boolean spendsCard, Card attacker, Card attackTarget, Board board) {
        boolean locks = values.tags().effects(code).stream().anyMatch(x -> x.does("cannot-attack") && "continuous".equals(x.when()));
        int cost = spendsCard ? Values.CARD : 0;
        if (locks) {
            if (!board.myTurn()) return Verdict.no("played on the bot's turn");
            int stops = values.attacksCost(board.opponent().fieldMonsters().toList(), board.me().fieldMonsters().toList(), board.myLp());
            if (stops <= 0) return Verdict.no("the bot is ahead");
            return new Verdict(Math.min(Values.LETHAL, 2 * stops) - cost, null, "stops their attacks");
        }
        if ("all".equals(e.scope())) {   // Dark-Piercing Light: their face-down monsters face-up, before the bot's attacks
            boolean hidden = board.opponent().fieldMonsters().anyMatch(c -> !c.faceUp());
            return myMain1(board) && hidden ? new Verdict(1, null, "reveals their monsters") : Verdict.no("nothing to reveal now");
        }
        boolean toAttack = e.hasFilter("defense");   // Stop Defense; else the monster goes face-down (Book of Moon)
        if (!board.myTurn() && attacker != null && !toAttack && attacker.controller() != board.seat()) {
            int stops = attackCost(attacker, attackTarget, board);
            if (stops > 0) return new Verdict(stops - cost, attacker.ref(), "stops the attack");
        }
        Card summoned = lastSummon(board);
        if (summoned != null && !toAttack && values.threat(summoned, board) > 0)
            return new Verdict(values.threat(summoned, board) - cost, summoned.ref(), "stops its effect");
        if (!myMain1(board)) return Verdict.no("no battle to open");
        Verdict best = Verdict.no("opens no battle");
        for (Card t : board.opponent().fieldMonsters().filter(Card::faceUp).toList()) {
            int before = values.statToBeat(t);
            int after = toAttack ? (t.inAttack() ? before : t.attack()) : t.defense();
            if (toAttack == t.inAttack() || after >= before) continue;
            boolean opens = myAttackers(board).stream().anyMatch(a -> a > after && a <= before);
            if (opens && !punishesAttack(t)) {
                int gain = values.worth(t, board) - cost;
                if (gain > best.gain()) best = new Verdict(gain, t.ref(), "opens a battle");
            }
        }
        return best;
    }

    // ---- rule 18: flip-effect monsters

    /**
     * What a face-down flip monster of the bot's would do if Flip Summoned now (rule 18), aimed by the earlier rules:
     * its removal, a draw. Symmetric or unknown flips (Cyber Jar, Morphing Jar) aren't flipped on purpose.
     *
     * <p>YGO-171 (branch-point test, search right 44 to 10): a removal is also worth the battles it opens before the
     * attacks, the flipped monster attacking too (Penguin Soldier bouncing two blockers, which as a bounce counted for
     * almost nothing); a steal is a steal (Dragon Manipulator's Dragon for the turn, Invader of the Throne's swap).
     */
    Verdict flipVerdict(Card c, Board board) {
        for (CardTags.Effect e : values.tags().effects(c.code())) {
            if (!isFlip(e, c.code())) continue;
            Family f = family(e, "effect");
            if (f == Family.REMOVAL) return withOpening(removal(e, c, false, null, board), e, c, board);
            if (f == Family.DRAW_SEARCH) return new Verdict(Values.CARD, null, "draws");
            if (f == Family.BURN) return new Verdict(damage(e, "opp", c, null, null, board), null, "burns");   // Stealth Bird
            if (f == Family.STEAL) return c.code() == INVADER_OF_THE_THRONE ? swap(c, board) : steal(e, false, false, board);
            return Verdict.no("a flip the rules don't value");
        }
        return Verdict.no("not a flip monster");
    }

    static final int INVADER_OF_THE_THRONE = 3056267;

    /**
     * A flip removal's verdict plus the battles it opens this turn: the bot's attacks with the flipped monster and the
     * removed ones gone, against its attacks as they are. Only before the bot's own Battle Phase.
     */
    private Verdict withOpening(Verdict v, CardTags.Effect e, Card c, Board board) {
        if (!myMain1(board) || "all".equals(e.scope())) return v;
        List<Card> options = values.affected(e, board.opponent(), c);
        if (options.isEmpty()) return v;
        int n = e.count() == null ? 1 : Math.max(1, e.count());
        int self = c.attack() + flipBoost(c.code());
        int without = battleGainWith(List.of(), List.of(), board);
        // The best set of at most n to remove for the attacks: few monsters, so every subset.
        int best = Integer.MIN_VALUE;
        List<Card> bestGone = List.of();
        for (int mask = 1; mask < 1 << Math.min(options.size(), 10); mask++) {
            if (Integer.bitCount(mask) > n) continue;
            List<Card> gone = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) if ((mask & 1 << i) != 0) gone.add(options.get(i));
            int gain = battleGainWith(List.of(self), gone, board);
            if (gain > best) {
                best = gain;
                bestGone = gone;
            }
        }
        int opened = best - without;
        if (opened <= 0) return v;
        CardRef target = bestGone.size() == 1 ? bestGone.getFirst().ref() : v.target();
        return new Verdict(Math.max(v.gain(), 0) + opened, target, v.why() + "; opens " + opened + " in battle");
    }

    /**
     * Invader of the Throne's flip: it and one of their monsters swap sides for good. Worth twice the difference (they
     * lose what the bot gains), the best of their monsters taken.
     */
    private Verdict swap(Card c, Board board) {
        if (!board.myTurn()) return Verdict.no("swaps in the bot's Main Phase");
        int mine = Math.max(c.attack(), c.defense());
        Verdict best = Verdict.no("nothing worth swapping for");
        for (Card t : board.opponent().fieldMonsters().toList()) {
            int gain = 2 * (values.worth(t, board) - mine);
            if (gain > best.gain()) best = new Verdict(gain, t.ref(), "swaps itself for " + values.worth(t, board));
        }
        return best;
    }

    /** What a Spell in the bot's Graveyard would do if it had it back now (rule 18: Magician of Faith takes the best). */
    int spellWorth(int code, Board board) {
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (!e.when().startsWith("activate") && !"equip".equals(e.when())) continue;
            Family f = family(e, "spell");
            int w = switch (f) {
                case REMOVAL -> removal(e, null, false, null, board).gain() + Values.CARD;
                case DRAW_SEARCH -> Values.CARD * Math.max(1, e.amounts().stream().filter(a -> "draw".equals(a.kind()) && a.value() != null)
                        .mapToInt(CardTags.Amount::value).sum());
                case REVIVAL -> board.me().graveyard().stream().filter(Card::isMonster).mapToInt(Card::attack).max().orElse(0);
                case STEAL -> board.opponent().fieldMonsters().mapToInt(c -> values.worth(c, board)).max().orElse(0);
                default -> Values.CARD / 2;
            };
            return Math.max(0, w);
        }
        return values.tags().card(code).map(c -> c.equip() != null).orElse(false) ? Values.CARD : 0;
    }

    // ---- rule 19: what to Tribute

    /**
     * The turn's worth with a monster summoned (rule 19): the battles it and the bot's other monsters win this turn,
     * plus the monsters left on the bot's field, its {@code tributes} least valuable gone. Theo's case: two 1700s that
     * can't get over the opponent's 1800 are worth Tributing for a 2000 that can. {@code Integer.MIN_VALUE} when the
     * Tributes aren't there or the summon would leave the bot in lethal range (judged after the summon).
     */
    int summonLine(int attack, int tributes, Board board) {
        return summonLine(0, attack, tributes, false, board);
    }

    /**
     * {@link #summonLine(int, int, Board)} for the monster {@code code}, its summon effect counted when {@code effect}
     * (rule 23: Gilford the Lightning's wipe, a Monarch's removal): the cards it takes off the opponent's field are
     * worth what removing them is, and the battles are judged on the field left.
     */
    int summonLine(int code, int attack, int tributes, boolean effect, Board board) {
        List<Card> mine = new ArrayList<>(board.me().fieldMonsters().toList());
        Optional<Card> borrowed = soulTribute(board);   // Soul Exchange's target: a free Tribute, Tributed first
        borrowed.ifPresent(mine::add);
        if (mine.size() < tributes) return Integer.MIN_VALUE;
        mine.sort(Comparator.comparingInt(this::tributeValue));
        return summonLine(code, attack, mine, mine.subList(0, tributes), effect, board);
    }

    /**
     * The turn's worth with a monster summoned without a Tribute that's sent away at the End Phase (YGO-178, Theo:
     * Majestic Mech - Ohka, Mist Archfiend): only this turn's battles count (the damage, the monsters it destroys),
     * against the card it costs and the damage it deals the bot when it goes. Main Phase 1 only; {@code
     * Integer.MIN_VALUE} otherwise or when that damage would end the duel.
     */
    int oneTurnSummonLine(int attack, int selfDamage, Board board) {
        if (!myMain1(board) || selfDamage >= board.myLp()) return Integer.MIN_VALUE;
        List<Card> mine = board.me().fieldMonsters().toList();
        List<Integer> attackers = new ArrayList<>();
        mine.stream().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).forEach(attackers::add);
        attackers.add(attack);
        int battle = values.battleGain(attackers, board.opponent().fieldMonsters().toList(), board, this::punishesAttack);
        return battle + mine.stream().mapToInt(values::value).sum() - Values.CARD - selfDamage;
    }

    /** {@link #summonLine(int, int, int, boolean, Board)} with the Tributes chosen: the Garzetts' (YGO-157). */
    int summonLineWith(int code, int attack, List<Card> tributes, Board board) {
        List<Card> mine = new ArrayList<>(board.me().fieldMonsters().toList());
        return summonLine(code, attack, mine, tributes, false, board);
    }

    private int summonLine(int code, int attack, List<Card> mine, List<Card> tributed, boolean effect, Board board) {
        int tributes = tributed.size();
        List<Card> left = mine.stream().filter(c -> c.controller() == board.seat() && tributed.stream().noneMatch(t -> same(t, c))).toList();
        SummonEffect fx = effect ? summonEffect(code, attack, left, tributed, board) : SummonEffect.NONE;
        List<Card> theirs = board.opponent().fieldMonsters().filter(c -> fx.removed().stream().noneMatch(r -> same(r, c))
                && tributed.stream().noneMatch(r -> same(r, c))).toList();
        // YGO-237: a forced effect that turns on the bot (Zaborg with no monster of theirs) takes a monster off its
        // field before the Battle Phase: that one neither attacks nor blocks. It was counted as attacking, so Zaborg
        // was summoned for 2400 of direct damage he never dealt.
        List<Card> standing = fx.ownHit() == null ? left : left.stream().filter(c -> !same(c, fx.ownHit())).toList();
        int monstersAfter = standing.size() + (fx.hitsItself() ? 0 : 1);
        if (tributes > 0) {
            boolean lethalBefore = Values.damageNextTurn(theirs, mine.size()) >= board.myLp();
            if (!lethalBefore && Values.damageNextTurn(theirs, monstersAfter) >= board.myLp()) return Integer.MIN_VALUE;
        }
        List<Integer> attackers = new ArrayList<>();
        if (myMain1(board)) {
            standing.stream().filter(c -> c.faceUp() && c.inAttack()).map(Card::attack).forEach(attackers::add);
            if (!fx.hitsItself()) attackers.add(attack);
        }
        int battle = values.battleGain(attackers, theirs, board, this::punishesAttack);
        // Theo, 2026-12-23: a forced effect that would take a monster of the bot's own rules the summon out, unless
        // the attacks left win the duel. Held, the monster keeps its effect for a target of theirs.
        boolean takesOwnMonster = fx.hitsItself() || fx.ownHit() != null && fx.ownHit().location() == LOCATION_MZONE;
        if (takesOwnMonster && battle < Values.LETHAL) return Integer.MIN_VALUE;
        return battle + left.stream().mapToInt(values::value).sum() + Math.max(Values.CARD, attack) + fx.value();
    }

    // ---- Great Maju Garzett and Maju Garzett (YGO-157)

    static final int GARZETT = 47942531, MAJU_GARZETT = 8794435;
    /** Theo (2026-12-10): any Tribute with this much ATK or more makes Great Maju Garzett worth it (2800+). */
    static final int GARZETT_MIN_TRIBUTE = 1400;

    /** A Tribute Summon whose ATK comes from its Tributes: the monsters Tributed and the ATK it then has. */
    record TributeLine(List<Card> tributes, int attack) {}

    /** Whether a monster's ATK is set by what it Tributes (the Garzetts), so each set of Tributes is its own line. */
    static boolean atkFromTributes(int code) {
        return code == GARZETT || code == MAJU_GARZETT;
    }

    /**
     * The Tribute lines for a monster whose ATK comes from its Tributes, best first. Great Maju Garzett: double one
     * Tribute's <em>original</em> ATK (a 0-ATK token makes him 0), so only monsters with {@link #GARZETT_MIN_TRIBUTE} or
     * more. Maju Garzett: the two Tributes' original ATK combined, at least twice that (the same 2800 bar). A monster
     * with a repeatable removal effect (Snipe Hunter) only when no line is left without one and the result beats the
     * opponent's strongest face-up monster (or they have none): "not in most cases" (Theo).
     */
    List<TributeLine> tributeLines(int code, Board board) {
        // The bot's own Set monsters too: Garzett reads the Tribute's printed ATK, face-down or not (YGO-162).
        List<Card> mine = board.me().fieldMonsters().filter(c -> c.faceUp() || c.code() != 0).toList();
        List<TributeLine> lines = new ArrayList<>();
        if (code == GARZETT) {
            for (Card c : mine)
                if (originalAttack(c) >= GARZETT_MIN_TRIBUTE) lines.add(new TributeLine(List.of(c), 2 * originalAttack(c)));
        } else if (code == MAJU_GARZETT) {
            for (int i = 0; i < mine.size(); i++)
                for (int j = i + 1; j < mine.size(); j++) {
                    int attack = originalAttack(mine.get(i)) + originalAttack(mine.get(j));
                    if (attack >= 2 * GARZETT_MIN_TRIBUTE) lines.add(new TributeLine(List.of(mine.get(i), mine.get(j)), attack));
                }
        }
        lines.sort(Comparator.comparingInt(TributeLine::attack).reversed());
        List<TributeLine> plain = lines.stream().filter(l -> l.tributes().stream().noneMatch(c -> repeatableRemoval(c.code()))).toList();
        if (!plain.isEmpty()) return plain;
        int theirBest = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        return lines.stream().filter(l -> l.attack() > theirBest).toList();
    }

    /**
     * Whether a monster's Normal Summon searches the Deck (Sonic Bird, Manju, Senju): Set, it finds nothing. YGO-166's
     * branch-point test: Setting them lost far more duels than it saved.
     */
    boolean searchesOnSummon(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> e.when().equals("trigger:summon")
                && family(e, "effect") == Family.DRAW_SEARCH && e.zone() != null && e.zone().contains("deck"));
    }

    /** Great Maju Garzett's Tributes, one per line (see {@link #tributeLines}). */
    List<Card> garzettTributes(Board board) {
        return tributeLines(GARZETT, board).stream().map(l -> l.tributes().getFirst()).toList();
    }

    /** A monster's printed ATK (Garzett doubles the original, not the current). */
    int originalAttack(Card c) {
        return cards.card(c.code()).map(com.ygoleague.duel.engine.DuelEngine.CardData::attack).orElse(c.attack());
    }

    /** A monster whose own effect removes cards again and again (Snipe Hunter): too useful to Tribute. */
    boolean repeatableRemoval(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> "ignition".equals(e.when()) && e.removes() && !e.oncePerTurn());
    }

    /** The turn's worth without a summon, to compare Tribute Summons against (rule 19). */
    int noSummonLine(Board board) {
        int battle = myMain1(board) ? values.battleGain(myAttackers(board), board.opponent().fieldMonsters().toList(), board,
                this::punishesAttack) : 0;
        return battle + board.me().fieldMonsters().mapToInt(values::value).sum();
    }

    // ---- rule 23: summon effects (YGO-122)

    /**
     * What a monster's summon effect would do now: the opponent's cards it takes, and its worth. When a forced effect
     * has nothing of theirs to hit (YGO-237): the card of the bot's own it takes ({@code ownHit}), or the summoned
     * monster ({@code hitsItself}).
     */
    record SummonEffect(List<Card> removed, int value, Card ownHit, boolean hitsItself) {
        static final SummonEffect NONE = new SummonEffect(List.of(), 0);

        SummonEffect(List<Card> removed, int value) {
            this(removed, value, null, false);
        }
    }

    /**
     * A monster's effect when it's Normal or Tribute Summoned, valued by its family's rule (rule 23): removal is worth
     * the opponent's cards it takes (the best ones where the bot picks: Zaborg, Mobius; less a card each when they draw
     * for them: Kuraz), a random discard one card
     * (Thestalos), a draw or search one card each. A mandatory removal with nothing of the opponent's to hit takes the
     * bot's least valuable card it can (Zaborg must destroy a monster: one of {@code left}, the bot's monsters after the
     * Tributes, or itself at {@code attack}).
     */
    SummonEffect summonEffect(int code, int attack, List<Card> left, Board board) {
        return summonEffect(code, attack, left, List.of(), board);
    }

    /**
     * {@link #summonEffect(int, int, List, Board)} with the summon's Tributes left out of its targets (YGO-170, from the
     * Monarchs plan): after Soul Exchange their monster is a Tribute, so Zaborg can't count it, and with nothing else of
     * theirs he destroys one of the bot's.
     */
    SummonEffect summonEffect(int code, int attack, List<Card> left, List<Card> tributed, Board board) {
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (!e.when().equals("trigger:summon")) continue;
            Family f = family(e, "effect");
            if (f == Family.REMOVAL) {
                if ("hand".equals(e.zone()))
                    return new SummonEffect(List.of(), board.opponent().handCount() > 0 ? Values.CARD : 0);
                List<Card> options = new ArrayList<>(values.affected(e, board.opponent(), null));
                options.removeIf(c -> tributed.stream().anyMatch(t -> same(t, c)));
                if (!"all".equals(e.scope())) {
                    options.sort(Comparator.comparingInt((Card c) -> worthToRemove(e, c, board)).reversed());
                    int n = e.count() == null ? 1 : Math.max(1, e.count());
                    options = new ArrayList<>(options.subList(0, Math.min(n, options.size())));
                }
                if (options.isEmpty() && e.forced() && "both".equals(e.side())) {
                    Card hit = values.affected(e, board.me(), null).stream()
                            .filter(c -> c.location() != LOCATION_MZONE || left.stream().anyMatch(l -> same(l, c)))
                            .min(Comparator.comparingInt(values::value)).orElse(null);
                    String zone = e.zone() == null ? "" : e.zone();
                    boolean canHitItself = (zone.contains("monster") || zone.equals("field")) && !e.hasFilter("facedown");
                    int itself = Math.max(Values.CARD, attack);
                    if (canHitItself && (hit == null || itself < values.value(hit))) return new SummonEffect(List.of(), -itself, null, true);
                    return hit == null ? SummonEffect.NONE : new SummonEffect(List.of(), -values.value(hit), hit, false);
                }
                int worth = options.stream().mapToInt(c -> worthToRemove(e, c, board)).sum();
                if (e.does("draw")) worth -= Values.CARD * options.size();   // Kuraz: each card's controller draws 1
                return new SummonEffect(List.copyOf(options), worth);
            }
            if (f == Family.DRAW_SEARCH) {
                int n = e.amounts().stream().filter(a -> "draw".equals(a.kind()) && a.value() != null).mapToInt(CardTags.Amount::value).sum();
                return new SummonEffect(List.of(), Values.CARD * Math.max(1, n));
            }
        }
        return SummonEffect.NONE;
    }

    /**
     * The ways to Normal or Tribute Summon a monster (rule 23): its Level's (0, 1 or 2 Tributes) unless its script
     * replaces it, and the script's own ways that take more Tributes (Gilford the Lightning's 3, which alone fires its
     * effect; the Wicked Gods' 3). Ways with fewer Tributes than the Level's (Darklord Zerato's 1) have conditions the
     * tags don't follow, so they're left to the core; except a way with none at all (YGO-178: Majestic Mech - Ohka,
     * Mist Archfiend, Fusilier Dragon, Swift Gaia), whose cost the tags carry.
     */
    List<SummonWay> summonWays(int code, int level) {
        int usual = level >= 7 ? 2 : level >= 5 ? 1 : 0;
        List<CardTags.TributeSummon> own = values.tags().card(code).map(CardTags.Card::tributeSummons).orElse(List.of());
        boolean effectNeedsWay = own.stream().anyMatch(CardTags.TributeSummon::effect);
        List<SummonWay> ways = new ArrayList<>();
        if (own.stream().noneMatch(CardTags.TributeSummon::only)) ways.add(new SummonWay(usual, !effectNeedsWay, false));
        for (CardTags.TributeSummon t : own) {
            if (t.tributes() > usual || t.only()) ways.add(new SummonWay(t.tributes(), t.effect() || !effectNeedsWay, true));
            else if (t.tributes() == 0 && usual > 0)
                ways.add(new SummonWay(0, !effectNeedsWay, true, t.atk(), t.leaves(), t.selfDamage(), t.alone()));
        }
        return ways;
    }

    /**
     * One way to summon a monster: its Tributes, whether its summon effect fires, and whether it's the script's own way
     * (the core then asks which way, the script's offered under the card's own description).
     */
    record SummonWay(int tributes, boolean effect, boolean own, Integer atk, boolean leaves, int selfDamage, boolean alone) {
        SummonWay(int tributes, boolean effect, boolean own) {
            this(tributes, effect, own, null, false, 0, false);
        }
    }

    // ---- rule 24: floaters (YGO-122)

    /**
     * What a monster brings when it's destroyed or sent to the Graveyard (rule 24): a search or a draw is one card, a
     * monster Special Summoned from the deck its ATK limit (Mystic Tomato: 1500), else one card. 0 for anything else.
     */
    int floaterValue(int code) {
        for (CardTags.Effect e : values.tags().effects(code)) {
            String w = e.when();
            if (!w.equals("trigger:to-grave") && !w.startsWith("trigger:destroyed")) continue;
            if (e.does("search") && "own".equals(e.side())) return Values.CARD;
            if (e.does("draw") && e.amount("draw", "own") != null) return Values.CARD;
            if (e.does("specialsummon") && "own".equals(e.side()) && e.zone() != null && e.zone().contains("deck")) {
                for (String f : e.filter()) if (f.startsWith("atk<=")) return parseOr(f.substring(5), Values.CARD);
                return Values.CARD;
            }
        }
        return 0;
    }

    // ---- YGO-261: what the opponent's card does when the bot acts on it

    /** The ATK the bot expects of a replacement it hasn't seen the like of: a strong monster that fits the text. */
    static final int UNSEEN_REPLACEMENT = 2000;

    /**
     * What the opponent's monster {@code t} brings onto their field when the bot destroys it in battle, as the bot can
     * guess it (Theo's case, YGO-261: Pyramid Turtle, attacked for a small gain, Special Summoned Ryu Kokki from the
     * deck). Its text says what fits (a Zombie with up to 2000 DEF); the guess is the strongest ATK among the opponent's
     * cards the bot has seen that fit, but at least a strong monster that fits ({@link #UNSEEN_REPLACEMENT}, less for a
     * low Level limit), and never above the text's ATK limit (Mystic Tomato: 1500). A named card is that card's ATK.
     * 0 when it brings nothing, the bot can't tell what it is, or the zone it summons from is empty. Fair information:
     * only the card's text and cards the bot has seen.
     */
    int battleReplacement(Card t, Board board) {
        if (t.controller() == board.seat()) return 0;
        Card seen = t.known() && t.faceUp() ? t : values.memory().recall(t);
        if (seen == null || seen.code() == 0) return 0;
        Board.Side them = board.opponent();
        int best = 0;
        for (CardTags.Effect e : values.tags().effects(seen.code())) {
            String w = e.when();
            if (!w.equals("trigger:destroyed-by-battle") && !w.equals("trigger:destroyed") && !w.equals("trigger:to-grave")) continue;
            if (!e.does("specialsummon") || !"own".equals(e.side()) || e.zone() == null) continue;
            boolean fromDeck = e.zone().contains("deck") && them.deckCount() > 0;
            boolean fromHand = e.zone().contains("hand") && them.handCount() > 0;
            if (!fromDeck && !fromHand) continue;
            Integer atkLimit = null, named = null, levelLimit = null;
            for (String f : e.filter()) {
                if (f.startsWith("atk<=")) atkLimit = parseOr(f.substring(5), Values.CARD);
                if (f.startsWith("code:")) named = parseOr(f.substring(5), 0);
                if (f.startsWith("level<=")) levelLimit = parseOr(f.substring(7), 4);
            }
            int guess;
            if (named != null && named != 0) {
                guess = cards.card(named).map(d -> Math.max(0, d.attack())).orElse(Values.CARD);
            } else if (values.memory().knowsTheirDeck()) {
                // Their decklist (Theo, 2026-12-26): the strongest monster it still holds that fits. Duel 27: Pyramid
                // Turtle with Ryu Kokki in the deck is a 2400 ATK replacement, not the 2000 guess.
                guess = 0;
                for (int code : values.memory().theirDeckLeft(board).keySet()) {
                    var d = cards.card(code).orElse(null);
                    if (d == null || (d.type() & TYPE_MONSTER) == 0) continue;
                    Card c = new Card(code, t.controller(), LOCATION_DECK, 0, POS_FACEUP_ATTACK, true, d.type(), d.level(),
                            d.attribute(), d.race(), d.attack(), d.defense());
                    if (Values.passes(e.filter(), c, c)) guess = Math.max(guess, Math.max(0, d.attack()));
                }
                if (atkLimit != null) guess = Math.min(guess, atkLimit);
            } else {
                guess = levelLimit == null ? UNSEEN_REPLACEMENT : Math.min(UNSEEN_REPLACEMENT, 450 * levelLimit);
                List<Card> theirs = new ArrayList<>(them.graveyard());
                theirs.addAll(them.banished());
                them.fieldMonsters().filter(c -> c.known() && c.faceUp()).forEach(theirs::add);
                for (Card c : theirs) {
                    if (c.known() && c.isMonster() && Values.passes(e.filter(), c, c)) guess = Math.max(guess, Math.max(0, c.attack()));
                }
                if (atkLimit != null) guess = Math.min(guess, atkLimit);
            }
            best = Math.max(best, guess);
        }
        return best;
    }

    /**
     * Whether the opponent's {@code c} would negate and destroy an effect that targets it, and can pay for it now
     * (YGO-261: Owen's Superancient Deepsea King Coelacanth, which Tributes another monster to do it, kept eating the
     * bot's targeted cards). Cards that only might (an Archfiend's die) count when the odds are half or better. A card
     * destroyed when targeted (Spirit Reaper) is no reason to look elsewhere.
     */
    /**
     * The damage the bot takes for attacking {@code t} with {@code attack} ATK, from {@code t}'s own effect (YGO-261,
     * people's duels: Mobius and Giga Gagagigo attacked Reflect Bounder for 2400 and 2650 back; Giga Gagagigo destroyed a
     * Defense Position Zoma the Spirit for 2450). A burn tied to the battle with no fixed amount (Reflect Bounder in face-up
     * Attack Position, Zoma) costs the attacker's ATK; a fixed one (Giant Germ) its amount.
     */
    int attackBurn(Card t, int attack, Board board) {
        if (t.controller() == board.seat()) return 0;
        Card seen = t.known() && t.faceUp() ? t : values.memory().recall(t);
        if (seen == null || seen.code() == 0) return 0;
        int worst = 0;
        for (CardTags.Effect e : values.tags().effects(seen.code())) {
            String w = e.when();
            boolean whenAttacked = w.equals("trigger:battle_confirm") && t.faceUp() && t.inAttack();
            boolean whenDestroyed = w.equals("trigger:destroyed-by-battle") || w.equals("trigger:leaves-field");
            if (!(whenAttacked || whenDestroyed || w.equals("trigger:battled")) || !e.does("damage")) continue;
            for (CardTags.Amount a : e.amounts()) {
                if (!"opp".equals(a.to())) continue;
                worst = Math.max(worst, a.value() != null && a.per() == null ? a.value() : attack);
            }
        }
        return worst;
    }

    /**
     * What it costs the bot to destroy {@code t} in battle with its monster in zone {@code from}: the replacement it
     * brings ({@link #battleReplacement}), or nothing when another of the bot's Attack Position monsters beats the
     * replacement (YGO-261: Mystic Tomato is attacked when a second attacker takes what it brings, at most 1500 ATK).
     * The bot doesn't track which monsters have attacked, so one that already has still counts.
     */
    int replacementCost(Card t, int from, Board board) {
        int guess = battleReplacement(t, board);
        if (guess == 0) return 0;
        boolean answered = board.me().fieldMonsters().anyMatch(m -> m.sequence() != from && m.faceUp() && m.inAttack() && m.attack() > guess);
        return answered ? 0 : guess;
    }

    /**
     * Whether the opponent's monster can't be destroyed in battle (Spirit Reaper), as far as the bot can see: attacking
     * it in Defense Position gains nothing (YGO-261: with Pyramid Turtle ruled out, the bot turned to Zach's Spirit
     * Reaper instead).
     */
    boolean battleProof(Card t) {
        Card seen = t.known() && t.faceUp() ? t : values.memory().recall(t);
        if (seen == null || seen.code() == 0) return false;
        return values.tags().effects(seen.code()).stream().anyMatch(e -> "continuous".equals(e.when()) && e.does("battle-protect")
                && e.filter().isEmpty());
    }

    boolean refusesTargeting(Card c, Board board) {
        return c.controller() != board.seat() && values.refusesTargeting(c, board.opponent());
    }

    private static int parseOr(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ---- rule 25: Card Trooper and Cyber Valley (YGO-122)

    /** The deck size from which Card Trooper always mills 3 (Theo: fewer only when the deck runs low). */
    static final int MILL_FREELY = 10;

    /**
     * The ATK a monster gains per card it mills from the deck as the cost of its own effect (Card Trooper: 500, up to
     * 3), or 0 for a monster without one.
     */
    int millBoost(int code) {
        List<CardTags.Effect> effects = values.tags().effects(code);
        boolean mills = effects.stream().anyMatch(e -> e.when().equals("ignition") && e.does("stat") && e.cost().contains("mill"));
        if (!mills) return 0;
        for (CardTags.Effect e : effects) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("ct\\*(\\d+)").matcher(e.statVaries() == null ? "" : e.statVaries());
            if (m.find()) return Integer.parseInt(m.group(1));
        }
        return 500;
    }

    /**
     * How many cards Card Trooper mills now (rule 25): 3 every turn while the deck has {@link #MILL_FREELY} or more;
     * below that, only in Main Phase 1 and just enough for {@code attack} to beat one of the opponent's monsters (else
     * 0); never into an empty deck (rule 8).
     */
    int millCount(int attack, int boost, Board board) {
        int deck = board.me().deckCount();
        if (deck >= MILL_FREELY) return 3;
        if (!myMain1(board)) return 0;
        for (int n = 1; n <= 3 && deck - n >= 1; n++) {
            int atk = attack + n * boost;
            if (board.opponent().fieldMonsters().anyMatch(t -> !punishesAttack(t) && atk > statToBeat(t))) return n;
        }
        return 0;
    }

    /** Cyber Valley (Theo, rule 25): a wall only. Its other effects are never used. */
    static final int CYBER_VALLEY = 3657444;

    /** A monster that ends an attack on itself (Cyber Valley): summoned face-up as a wall (rule 25). */
    /**
     * YGO-226: a monster that burns the opponent when it's destroyed in battle (Giant Germ): it's there to be attacked.
     * Not the floaters that attack too (Mystic Tomato, UFO Turtle), nor an effect on the monster that destroyed it
     * (Slate Warrior).
     */
    boolean battleFloater(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> e.when().equals("trigger:destroyed-by-battle") && e.does("damage"));
    }

    boolean isWall(int code) {
        return values.tags().effects(code).stream().anyMatch(e -> e.when().equals("trigger:battletarget"));
    }

    /**
     * The decided card rule that forbids activating {@code a} in the bot's Main Phase now, or null for none (YGO-234,
     * YGO-263): a searching bot drops such an option before trying it, whatever its playouts say. Theo's decided "never"
     * calls whose payoff a search can't see, or that gain nothing. Reads the board and the tags only.
     */
    String hardRule(Activatable a, Board board) {
        if (neverUsed(a)) return "rule 25: Cyber Valley's effect only answers an attack";
        if (isStandingTrap(a.card().code())) return "YGO-123: a standing Trap goes on during the opponent's turn";
        if (redundantCopy(a, board)) return "YGO-141: a second copy of a Continuous card adds nothing";
        if (discardsForWhatsHeld(a, board)) return "YGO-195: would discard to search a card already held";
        if (waitsForBattle(a, board)) return "rule 7: a battle trick waits for a battle";
        return null;
    }

    /**
     * A battle trick (rule 7: a stat change until the end of the turn) that can wait for a battle: a Quick-Play Spell or
     * a Trap (Shrink), not a Normal Spell (Riryoku has its Main Phase 1 rule). The rules use these only mid-battle,
     * where they flip a result; out of one they gain nothing (YGO-264, Theo: Khuf's duel of 2026-12-26, the hard bot
     * Shrank a face-up Defense Position Marshmallon in Main Phase 2, and Shrink had gone on defenders before).
     */
    boolean waitsForBattle(Activatable a, Board board) {
        if (family(a, board) != Family.TRICK) return false;
        int type = data(a.card().code()).type();
        return (type & TYPE_TRAP) != 0 || (type & TYPE_SPELL) != 0 && (type & TYPE_QUICKPLAY) != 0;
    }

    /** Effects the rules never use: Cyber Valley's own (only its answer to an attack). */
    boolean neverUsed(Activatable a) {
        return a.card().code() == CYBER_VALLEY && a.card().location() == LOCATION_MZONE;
    }

    /**
     * Whether the opponent's attackers outclass the bot's board (rule 25: when a wall is worth summoning): their
     * strongest face-up attacker beats every monster of the bot's, or the bot has none and they have one.
     */
    /**
     * Why a monster that needs a Tribute isn't Set as a wall now, or null when it is (YGO-210: Labyrinth Wall and
     * Millennium Shield, 0 ATK and 3000 DEF, were never played; the summon rules weigh ATK): when the opponent's
     * attackers outclass the bot's board, its DEF holds against their strongest (or battle can't destroy it: Castle
     * Gate), and it's worth more than the Tributes ({@code cost}, the cheapest).
     */
    String tributeWall(com.ygoleague.duel.engine.DuelEngine.CardData d, int cost, Board board) {
        if (!outclassed(board)) return "a Tribute wall is Set only when their attackers outclass the bot";
        int threat = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        int holds = wallHolds(d, board);
        if (holds <= threat && d.defense() <= threat) return "its DEF doesn't hold against their " + threat;
        if (Math.max(holds, Values.CARD) <= cost) return "not worth its Tributes";
        return null;
    }

    /**
     * What a wall holds back: its DEF, or for a monster battle can't destroy, their strongest attacker, against what its
     * filter allows (YGO-217: Satellite Cannon, 0 DEF, Level 7 or lower, was "not worth its Tributes").
     */
    int wallHolds(com.ygoleague.duel.engine.DuelEngine.CardData d, Board board) {
        Card strongest = board.opponent().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
        int threat = strongest == null ? 0 : strongest.attack();
        boolean battleProof = values.tags().effects(d.code()).stream().anyMatch(e -> e.does("battle-protect")
                && "continuous".equals(e.when()) && (strongest == null || values.passes(e, strongest)));
        return battleProof ? Math.max(d.defense(), threat + 1) : d.defense();
    }

    boolean outclassed(Board board) {
        int threat = board.opponent().fieldMonsters().filter(Card::faceUp).mapToInt(Card::attack).max().orElse(0);
        boolean theyHaveOne = board.opponent().fieldMonsters().findAny().isPresent();
        if (!theyHaveOne) return false;
        return board.me().fieldMonsters().allMatch(m -> threat > (m.inAttack() ? m.attack() : m.defense()));
    }

    // ---- rule 26: effects instead of attacking (YGO-122)

    /**
     * A monster's removal that stops it attacking this turn (Black Luster Soldier - Envoy, Chaos Sorcerer), against the
     * attack (rule 26): the removal is worth the cards it takes plus the bot's other attacks on the field left; the
     * attack is the bot's attacks as they are. Both sides' attacks lose {@link Personality#setCardRisk} (0.25) per Set card of the
     * opponent's, so the safe effect can win over an attack into Set cards.
     */
    private Verdict insteadOfAttacking(CardTags.Effect e, Card source, List<Card> theirs, Board board) {
        double risk = Math.max(0, 1 - values.personality().setCardRisk() * setCards(board));
        List<Integer> all = new ArrayList<>(myAttackers(board));
        List<Integer> others = new ArrayList<>(all);
        others.remove(Integer.valueOf(source.attack()));
        List<Card> left = board.opponent().fieldMonsters().filter(c -> theirs.stream().noneMatch(t -> same(t, c))).toList();
        int removed = theirs.stream().mapToInt(c -> worthToRemove(e, c, board)).sum();
        int withEffect = removed + (int) (risk * values.battleGain(others, left, board, this::punishesAttack));
        int withAttack = (int) (risk * values.battleGain(all, board.opponent().fieldMonsters().toList(), board, this::punishesAttack));
        CardRef target = theirs.size() == 1 ? theirs.getFirst().ref() : null;
        return new Verdict(withEffect - withAttack, target, "effect " + withEffect + " vs attack " + withAttack);
    }

    // ---- Traps that work during the opponent's turn (YGO-123)

    /**
     * A Trap whose activation does nothing by itself: it works on the opponent's attacks (Fairy Box, Mirror Wall, Begone,
     * Knave!) or carries an upkeep (Imperial Order). Activated at the end of the opponent's turn, as the generic play
     * did, it pays its upkeep at the bot's Standby Phase before it ever works (Theo, YGO-123).
     */
    boolean isStandingTrap(int code) {
        Optional<CardTags.Card> card = values.tags().card(code);
        if (card.isEmpty() || !"trap".equals(card.get().kind())) return false;
        List<CardTags.Effect> effects = card.get().effects();
        if (effects.stream().anyMatch(e -> e.when().startsWith("activate"))) return false;
        return effects.stream().anyMatch(e -> isBattleWork(e) || e.does("upkeep"));
    }

    private static boolean isBattleWork(CardTags.Effect e) {
        return e.when().startsWith("trigger:attack") || e.when().startsWith("trigger:battle");
    }

    /**
     * When a standing Trap goes on: on the opponent's turn, before its End Phase. One that works on attacks waits for
     * the start of their Battle Phase while they have a monster that can attack, or goes on in their Main Phase 1 when
     * their field stops Traps in the Battle Phase (Mirage Dragon).
     */
    boolean standingTrapNow(int code, Board board) {
        if (board.myTurn() || board.phase() == END) return false;
        boolean battle = values.tags().effects(code).stream().anyMatch(CardRules::isBattleWork)
                || values.tags().effects(code).stream().anyMatch(e -> e.does("upkeep")) && code == MIRROR_WALL;
        if (!battle) return true;
        boolean attackers = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
        if (!attackers) return false;
        boolean locked = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp()
                && values.tags().effects(c.code()).stream().anyMatch(e -> e.does("no-traps-in-battle")));
        return locked ? board.phase() == MAIN1 : board.phase() == BATTLE_START;
    }

    /** Mirror Wall: its upkeep is its only tagged effect, but it works on attacks. */
    static final int MIRROR_WALL = 22359980;

    // ---- second copies of a Continuous card (YGO-141)

    static final int TYPE_CONTINUOUS = 0x20000;

    /**
     * A second copy of a Continuous Spell or Trap that adds nothing (Theo: two Skill Drains in one chain paid 2000 LP for
     * one effect): the same card is face-up on the bot's field, or is one of the bot's links on the chain, and works on
     * the whole field (no targets: a second Spellbinding Circle on another monster is fine). Copies that stack (burn,
     * LP gain, draws, stat changes: Solemn Wishes, The A. Forces) aren't held. The copy waits, face-down, until the
     * first leaves the field.
     */
    boolean redundantCopy(Activatable a, Board board) {
        int code = a.card().code();
        boolean continuous = cards.card(code).map(d -> (d.type() & TYPE_CONTINUOUS) != 0).orElse(false);
        if (!continuous) return false;
        Card self = board.find(a.card());
        if (self != null && self.faceUp()) return false;   // a face-up card's own effect, not a second activation
        if (stacks(code)) return false;
        boolean onField = board.me().fieldSpells().anyMatch(c -> c.faceUp() && c.code() == code && c.targets().isEmpty()
                && (self == null || !same(c, self)));
        boolean onChain = board.chain().stream().anyMatch(l -> l.player() == board.seat() && l.code() == code
                && l.targets().isEmpty());
        return onField || onChain;
    }

    // ---- battle boosts paid in LP (YGO-141: Injection Fairy Lily)

    /**
     * A monster's own damage-calculation boost paid in LP (Injection Fairy Lily: 2000 LP for +3000 ATK): {@code atk}
     * gained, {@code lp} paid; null for any other card.
     */
    record Boost(int atk, int lp) {}

    Boost battleBoost(int code) {
        for (CardTags.Effect e : values.tags().effects(code)) {
            if (!e.when().equals("quick:damage-calc") || !"self".equals(e.scope()) || e.atk() == null || e.atk() <= 0) continue;
            if (e.lpCost() > 0) return new Boost(e.atk(), e.lpCost());
        }
        return null;
    }

    /**
     * Whether the bot can pay a monster's battle boost now (Theo, YGO-141): only while paying doesn't leave it in lethal
     * range of the opponent's field next turn (rule 13's limit). Otherwise the game is dire: no boost, and the monster is
     * judged on its own ATK (Lily goes to Defense Position).
     */
    boolean canBoost(int code, Board board) {
        Boost b = battleBoost(code);
        return b != null && board.myLp() > b.lp() && lpSafe(b.lp(), List.of(), 0, board);
    }

    /** A monster's ATK for the bot's battle plans: with its boost while the bot can pay it. */
    int battleAttack(Card c, Board board) {
        return c.attack() + (c.faceUp() && canBoost(c.code(), board) ? battleBoost(c.code()).atk() : 0)
                + (c.faceUp() && c.controller() == board.seat() ? attackingBoost(c.code(), board) : 0);
    }

    /** The same for a monster in hand (its printed ATK), for summons and their position. */
    int battleAttack(int code, int attack, Board board) {
        return attack + (canBoost(code, board) ? battleBoost(code).atk() : 0) + attackingBoost(code, board);
    }

    static final int TOPAZ_TIGER = 95600067;

    /**
     * YGO-196 (Theo, 2026-12-15): Crystal Beast Topaz Tiger gains 400 when it attacks a monster, "effectively a 2000 ATK
     * monster during your turn". Counted in the bot's own Main Phase 1 and Battle Phase, where its attacks are planned;
     * not later in the turn, so the End Phase position still sees the 1600 it defends with.
     */
    static int attackingBoost(int code, Board board) {
        if (code != TOPAZ_TIGER || !board.myTurn()) return 0;
        int p = board.phase();
        return p == MAIN1 || p >= BATTLE_START && p <= BATTLE ? 400 : 0;
    }

    /**
     * Whether a boost is worth paying to destroy {@code target} (Theo, YGO-141): its worth is at least the LP paid
     * (Green Baboon yes, a 1200 vanilla no).
     */
    boolean boostWorth(int code, Card target, Board board) {
        Boost b = battleBoost(code);
        return b != null && values.worth(target, board) >= b.lp();
    }

    /**
     * The boost during damage calculation (YGO-141): paid when the bot's monster is in the battle in Attack Position, the
     * bot can pay, and the boost turns the battle: it destroys a monster it wouldn't otherwise, worth at least the LP
     * paid; or, attacking directly, it makes the damage lethal.
     */
    boolean boostNow(Activatable a, Board board) {
        Card mine = board.find(a.card());
        Boost b = mine == null ? null : battleBoost(mine.code());
        Message.Attack last = null;
        for (Message m : board.recent()) if (m instanceof Message.Attack x) last = x;
        if (b == null || last == null || !mine.inAttack() || !canBoost(mine.code(), board)) return false;
        Card attacker = board.find(last.attacker());
        Card target = last.target() == null ? null : board.find(last.target());
        boolean attacking = attacker != null && same(attacker, mine);
        Card other = attacking ? target : attacker;
        if (attacking && other == null) return mine.attack() < board.opponentLp() && mine.attack() + b.atk() >= board.opponentLp();
        if (other == null) return false;
        int stat = attacking ? statToBeat(other) : other.attack();
        return mine.attack() <= stat && mine.attack() + b.atk() > stat && boostWorth(mine.code(), other, board);
    }

    // ---- After the Struggle (YGO-141)

    static final int AFTER_THE_STRUGGLE = 25345186;

    /**
     * After the Struggle's plan for this turn (set by the bot when it activates it): every monster that battles is
     * destroyed at the end of the Battle Phase, so only {@code struggleAttacker} (the bot's Monster Zone) attacks, into
     * {@code struggleTarget} (the opponent's).
     */
    int struggleTurn = -1, struggleAttacker = -1, struggleTarget = -1;

    /** The plan behind an After the Struggle verdict: the bot's attacker and the opponent's monster it attacks. */
    record Struggle(Card attacker, Card target) {}

    Struggle lastStruggle;

    /**
     * After the Struggle (Theo: its purpose is to destroy an opponent's stronger monster by attacking it with a weaker
     * one). In the bot's Main Phase 1, two futures compared, each through the opponent's next attacks: with the card,
     * one of the bot's Attack Position monsters attacks an opponent's monster it can't destroy in battle and both are
     * destroyed (the target's worth gained; the attacker, the card and the battle damage lost), and the bot's other
     * monsters stay home, since every monster that battles is destroyed; without it, the bot's usual attacks. A weak
     * attacker that their monster would run over next turn anyway costs little, so the trade comes out ahead.
     */
    Verdict afterTheStruggle(Board board) {
        lastStruggle = null;
        if (!board.myTurn() || board.phase() != MAIN1 || board.turn() <= 1) return Verdict.no("no battle this turn");
        if (struggleTurn == board.turn()) return Verdict.no("already played this turn");
        List<Card> attackers = board.me().fieldMonsters().filter(c -> c.faceUp() && c.inAttack()).toList();
        if (attackers.isEmpty()) return Verdict.no("no monster to attack with");
        List<Card> mine = board.me().fieldMonsters().toList();
        List<Card> theirs = board.opponent().fieldMonsters().toList();
        List<Card> beatable = beatableInBattle(board);
        List<Card> afterAttacks = theirs.stream().filter(t -> beatable.stream().noneMatch(b -> same(b, t))).toList();
        int without = values.battleGain(myAttackers(board), theirs, board, this::punishesAttack)
                - values.attacksCost(afterAttacks, mine, board.myLp());
        int best = Integer.MIN_VALUE;
        Struggle plan = null;
        for (Card t : afterAttacks) {
            if (!t.faceUp() && values.memory().recall(t) == null) continue;   // a face-down monster it knows nothing of
            int stat = statToBeat(t);
            for (Card a : attackers) {
                if (a.attack() > stat) continue;   // wins the battle anyway
                int damage = stat - a.attack();
                if (damage >= board.myLp()) continue;
                List<Card> theirsLeft = theirs.stream().filter(c -> !same(c, t)).toList();
                List<Card> mineLeft = mine.stream().filter(c -> !same(c, a)).toList();
                int with = values.worth(t, board) - values.value(a) - Values.CARD - damage
                        - values.attacksCost(theirsLeft, mineLeft, board.myLp() - damage);
                if (with > best) {
                    best = with;
                    plan = new Struggle(a, t);
                }
            }
        }
        if (plan == null) return Verdict.no("nothing it can't destroy in battle");
        int gain = best - without;
        if (gain <= 0) return Verdict.no("with " + best + " vs without " + without);
        lastStruggle = plan;
        return new Verdict(gain, null, "with " + best + " vs without " + without);
    }


    // ---- Rope of Life (YGO-162)

    static final int ROPE_OF_LIFE = 93382620;

    // ---- naming a card in the opponent's hand (YGO-184)

    static final int MIND_CRUSH = 15800838, DD_DESIGNATOR = 33423043, GREAT_PHANTOM_THIEF = 10809984,
            ARCHFIEND_OATH = 22796548;
    /** Cards that name a card in the opponent's hand: worth naming one the bot knows is there. */
    static final Set<Integer> NAMES_A_HAND_CARD = Set.of(MIND_CRUSH, DD_DESIGNATOR, GREAT_PHANTOM_THIEF);

    /**
     * Mind Crush and D.D. Designator cost the bot a random card of its own hand on a miss, so they wait for a card it
     * knows is in the opponent's hand (Theo, 2026-12-14): searched, taken back, shown or public. Null when the card
     * isn't one of them or the bot knows such a card.
     */
    Verdict blindNaming(int code) {
        if (code != MIND_CRUSH && code != DD_DESIGNATOR) return null;
        return values.memory().opponentHand().isEmpty() ? Verdict.no("no card it knows is in their hand to name") : null;
    }
    /** What Rope of Life adds to the monster it brings back. */
    static final int ROPE_BOOST = 800;

    /**
     * Rope of Life (Theo, YGO-162: it wasn't used to bring Zure back as a blocker against Great Maju Garzett's lethal
     * attack): the bot's monster just destroyed in battle comes back with 800 more ATK, for the bot's whole hand. Used
     * when it stops lethal damage this turn (the opponent's attacks still to come are lethal with the bot's field as it
     * is, and not with one more blocker), or when the monster is worth more than the hand it costs (a card each).
     */
    Verdict ropeOfLife(Board board) {
        Card back = lastDestroyedInBattle(board);
        if (back == null) return Verdict.no("nothing of the bot's destroyed in battle");
        if (board.me().fieldMonsters().count() >= 5) return Verdict.no("no free Monster Zone");
        int hand = board.me().hand().size() * Values.CARD;
        int body = Math.max(Values.CARD, stats.attack(back.code(), board.seat(), board) + ROPE_BOOST);
        if (!board.myTurn()) {
            List<Card> attackers = yetToAttack(null, board);
            int blockers = (int) board.me().fieldMonsters().count();
            boolean lethal = Values.damageNextTurn(attackers, blockers) >= board.myLp();
            if (lethal && Values.damageNextTurn(attackers, blockers + 1) < board.myLp())
                return new Verdict(Values.LETHAL - hand, null, "blocks lethal damage");
        }
        return new Verdict(body - hand, null, "brings back " + body + " for a hand of " + hand);
    }

    /** The bot's monster most recently destroyed in battle, now in its Graveyard (from the moves just seen), or null. */
    private Card lastDestroyedInBattle(Board board) {
        Card found = null;
        for (Message m : board.recent()) {
            if (!(m instanceof Message.Move mv) || (mv.reason() & Message.REASON_BATTLE) == 0) continue;
            if (mv.from().controller() != board.seat() || mv.from().location() != LOCATION_MZONE || mv.to().location() != LOCATION_GRAVE) continue;
            Card c = board.find(mv.to());
            if (c != null) found = c;
        }
        return found;
    }

    // ---- dodging (YGO-121)

    /**
     * A monster's quick effect that takes itself off the field (Winged Rhynos back to the hand, Strike Ninja banished
     * until the End Phase): a dodge.
     */
    boolean isDodge(Activatable a, Board board) {
        if (a.card().location() != LOCATION_MZONE) return false;
        return effectOf(a, board).map(e -> e.when().startsWith("quick") && "self".equals(e.scope())
                && (e.does("tohand") || e.does("bounce") || e.does("todeck") || e.does("banish"))).orElse(false);
    }

    /**
     * Whether the opponent's last chain link would take {@code mine} off the field (Theo: Winged Rhynos returns only
     * when threatened, not on any Trap): removal or a steal reaching it, or an attack trap aimed at it as the attacker.
     */
    boolean threatened(Card mine, Board board) {
        if (mine == null || board.chain().isEmpty()) return false;
        Board.Link last = board.chain().getLast();
        if (last.player() == board.seat()) return false;
        Card[] battle = lastAttack(board);
        boolean attacking = battle != null && same(battle[0], mine);
        List<CardRef> targets = lastLinkTargets(board);
        for (CardTags.Effect e : values.tags().effects(last.code())) {
            if (!e.removes() && !e.does("control")) continue;
            String scope = e.scope() == null ? "" : e.scope();
            if (scope.equals("event") || scope.equals("attacker")) {
                if (attacking && e.when().equals("activate:attack")) return true;
                continue;
            }
            if (!"opp".equals(e.side()) && !"both".equals(e.side())) continue;
            if ("target".equals(scope) && targets != null) {
                // YGO-122: the link's actual targets, not every card it could have chosen.
                if (targets.stream().anyMatch(t -> t.controller() == mine.controller() && t.location() == mine.location()
                        && t.sequence() == mine.sequence())) return true;
                continue;
            }
            if (values.affected(e, board.me(), null).stream().anyMatch(c -> same(c, mine))) return true;
        }
        return false;
    }

    // ---- last chance (YGO-170)

    static final int TYPE_EQUIP = 0x40000, TYPE_FIELD = 0x80000;

    /**
     * A Set Spell or Trap the opponent's chain link is about to destroy or take ({@link #threatened}: Mystical Space
     * Typhoon, Dust Tornado, Harpies' Hunting Ground, Heavy Storm): used now if it does anything at all, since the card
     * is lost anyway (Theo, 2026-12-12). Its own card no longer counts as a cost, and the timing rules (burn after the
     * attacks, LP gain when idle, a battle trick only mid-battle) are waived. Not a card that stays on the field
     * (Continuous, Equip, Field: Call of the Haunted's monster would go with it). Cards outside the rules' families are
     * the generic bot's, which already uses them in answer to the opponent.
     */
    Verdict lastChance(Activatable a, Family family, Board board) {
        Verdict blind = blindNaming(a.card().code());
        if (blind != null) return blind;
        int type = cards.card(a.card().code()).map(com.ygoleague.duel.engine.DuelEngine.CardData::type).orElse(0);
        if ((type & (TYPE_CONTINUOUS | TYPE_EQUIP | TYPE_FIELD)) != 0) return Verdict.no("stays on the field: it goes too");
        Optional<CardTags.Effect> effect = effectNow(a, board);
        if (effect.isEmpty()) return Verdict.no("untagged");
        CardTags.Effect e = effect.get();
        Card[] battle = lastAttack(board);
        Card attacker = battle == null ? null : battle[0], target = battle == null ? null : battle[1];
        Card summoned = lastSummon(board);
        Card event = attacker != null && attacker.controller() != board.seat() ? attacker
                : summoned != null && summoned.controller() != board.seat() ? summoned : null;
        boolean beforeTheirAttacks = !board.myTurn() && (board.phase() == DRAW || board.phase() == STANDBY || board.phase() == MAIN1);
        return switch (family) {
            case REMOVAL -> removal(e, null, false, event, board);
            case DRAW_SEARCH -> drawSearch(e, board);
            case BURN -> {
                Card source = board.find(a.card());   // board-dependent burn (Solar Ray) counts from its own card
                int dmg = damage(e, "opp", source, null, null, board);
                Card counted = source == null ? null : boardBurn.of(source.code(), board).map(BoardBurn.Burn::target).orElse(null);
                yield dmg > 0 ? new Verdict(dmg, counted == null ? null : counted.ref(), "burns before it's destroyed")
                        : Verdict.no("no damage to deal");
            }
            case RECOVER -> e.amount("recover", "own") != null ? new Verdict(1, null, "LP gain before it's destroyed")
                    : Verdict.no("no gain");
            case REVIVAL -> revival(e, false, attacker, board);
            case STEAL -> steal(e, false, false, board);
            case POSITION -> position(e, a.card().code(), false, attacker, target, board);
            case NEGATE -> refund(negate(e, board));
            case TRICK -> {
                Verdict v = trick(e, attacker, target, board);
                if (v.use() || v.gain() + Values.CARD > 0 && v.gain() > Integer.MIN_VALUE / 2) yield refund(v);
                // Rush Recklessly before their attacks: the boost lasts the turn, on the bot's biggest face-up monster.
                Card mine = board.me().fieldMonsters().filter(Card::faceUp).max(Comparator.comparingInt(Card::attack)).orElse(null);
                boolean theyCanAttack = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
                yield beforeTheirAttacks && mine != null && theyCanAttack && e.atk() != null && e.atk() > 0
                        ? new Verdict(1, mine.ref(), "boost for their attacks") : Verdict.no("nothing to boost");
            }
            case ATTACK_TRAP -> {
                Verdict v = attackTrap(e, attacker, target, board);
                if (v.gain() > Integer.MIN_VALUE / 2) yield refund(v);
                // Waboku, Threatening Roar before their Battle Phase: it covers the turn.
                boolean theyCanAttack = board.opponent().fieldMonsters().anyMatch(c -> c.faceUp() && c.inAttack());
                yield beforeTheirAttacks && theyCanAttack && (e.does("battle-protect") || e.does("cannot-attack"))
                        ? new Verdict(1, null, "covers their attacks") : Verdict.no("no attacks to cover");
            }
            default -> Verdict.no("not a rule's family");
        };
    }

    /** A verdict with the card's own cost given back (it's lost anyway). */
    private static Verdict refund(Verdict v) {
        if (v.gain() <= Integer.MIN_VALUE / 2) return v;
        return new Verdict(v.gain() + Values.CARD, v.target(), v.why() + ", the card lost anyway");
    }

    /**
     * The cards the chain's last link targets, from the core's message after its activation (YGO-122); null when the
     * bot didn't see that activation (then any card the effect could choose counts as threatened).
     */
    static List<CardRef> lastLinkTargets(Board board) {
        if (board.chain().isEmpty()) return null;
        List<CardRef> targets = null;
        for (Message m : board.recent()) {
            if (m instanceof Message.Chaining c) targets = c.link() == board.chain().size() ? new ArrayList<>() : null;
            else if (m instanceof Message.BecomeTarget t && targets != null) targets.addAll(t.cards());
        }
        return targets;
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
