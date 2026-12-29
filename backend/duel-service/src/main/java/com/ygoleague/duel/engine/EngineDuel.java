package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.NewPhase;
import com.ygoleague.duel.engine.Message.NewTurn;
import com.ygoleague.duel.engine.Message.Prompt;
import com.ygoleague.duel.engine.Message.Retry;
import com.ygoleague.duel.engine.Message.Win;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One running duel, as the host sees it: {@link #advance()} runs the core until someone must answer, {@link #answer}
 * gives that answer, and the duel ends with a {@link Win}. Started by {@link DuelEngine#start}.
 * <p>
 * Players in messages are <b>seats</b> (0 goes first); {@link #seatOf} and {@link #playerAt} map them to the spec's
 * players. Not thread-safe: one thread at a time.
 */
public final class EngineDuel implements AutoCloseable {

    private final Duel duel;
    private final int[] playerAt;
    private Prompt prompt, lastPrompt;
    private Win result;
    private int turn, turnPlayer, phase;
    private boolean closed;
    /** By seat: the messages since that seat last answered, for {@link Board#recent()}. */
    @SuppressWarnings("unchecked")
    private final List<Message>[] recent = new List[]{new ArrayList<>(), new ArrayList<>()};
    /** The same, with every code as the core sent it, for {@link #revealedBoard} (YGO-151). */
    @SuppressWarnings("unchecked")
    private final List<Message>[] recentRevealed = new List[]{new ArrayList<>(), new ArrayList<>()};
    /**
     * What a spectator may know (YGO-193), for {@link #neutralBoard}: the messages of the turn so far, as neither seat
     * sees them privately. Nobody answers for a spectator, so the list starts again at each new turn instead.
     */
    private final List<Message> recentNeutral = new ArrayList<>();
    /**
     * Turn counts on cards on the field (Wave-Motion Cannon; YGO-123), by place: the core announces them only in
     * messages, so the host keeps them (a replay announces them again). A card leaving its place loses its count.
     */
    private final java.util.Map<String, Integer> turnCounters = new java.util.HashMap<>();
    /** Whether the decks are turned over (Convulsion of Nature), so each one's top card is face-up. */
    private boolean decksReversed;
    /** The cards each link of the current chain targets (YGO-123), by link number, from the core's target messages. */
    private final java.util.Map<Integer, List<Message.CardRef>> linkTargets = new java.util.HashMap<>();
    private int lastLink;

    /**
     * By seat: the codes of that player's ace (YGO-243), and whether they have summoned it yet. The first face-up
     * summon of one is marked in what the seats see ({@link Message.Summoning#ace}); nothing in the duel depends on it.
     */
    private final List<java.util.Set<Integer>> aces;
    private final boolean[] aceSummoned = new boolean[2];

    EngineDuel(Duel duel, int[] playerAt) {
        this(duel, playerAt, List.of(java.util.Set.of(), java.util.Set.of()));
    }

    EngineDuel(Duel duel, int[] playerAt, List<java.util.Set<Integer>> aces) {
        this.duel = duel;
        this.playerAt = playerAt.clone();
        this.aces = List.of(java.util.Set.copyOf(aces.get(0)), java.util.Set.copyOf(aces.get(1)));
    }

    /** {@code m} as the seats are told it: a player's first face-up summon of their ace is marked as that. */
    private Message told(Message m) {
        if (!(m instanceof Message.Summoning s) || s.ace()) return m;
        int seat = s.card().controller();
        if (seat < 0 || seat > 1 || aceSummoned[seat] || (s.card().position() & Board.POS_FACEUP) == 0
                || !aces.get(seat).contains(s.card().code())) return m;
        aceSummoned[seat] = true;
        return new Message.Summoning(s.type(), s.card(), true);
    }

    /**
     * Runs the duel until a player must answer or it ends, and returns what happened on the way, the prompt last.
     * Does nothing (an empty list) while a prompt waits for its answer.
     */
    public List<Message> advance() {
        if (closed) throw new IllegalStateException("the duel is closed");
        List<Message> out = new ArrayList<>();
        while (prompt == null && result == null) {
            int status = duel.process();
            for (Duel.Message raw : duel.messages()) {
                for (Message m : MessageParser.parseAll(raw.type(), raw.body())) {
                    if (m instanceof Message.Move v) cause(v).ifPresent(c -> take(c, out));
                    take(m instanceof Message.RandomPick r ? named(r) : m, out);
                }
            }
            if (status == Ocg.STATUS_END && result == null)
                throw new IllegalStateException("the core ended the duel without a winner");
            if (status == Ocg.STATUS_AWAITING && prompt == null)
                throw new IllegalStateException("the core is waiting for an answer but sent no prompt");
        }
        return out;
    }

    /**
     * A random pick with its cards' codes (YGO-255), read from where they are now: the core stops for the next answer
     * right after an Ordeal of a Traveler's pick, before the hand is shuffled.
     */
    private Message.RandomPick named(Message.RandomPick r) {
        List<Message.CardRef> named = new ArrayList<>(r.cards().size());
        for (Message.CardRef c : r.cards()) {
            List<Board.Card> at = cards(c.controller(), c.location(), true);
            Board.Card card = c.sequence() < at.size() ? at.get(c.sequence()) : null;
            named.add(card == null ? c : new Message.CardRef(card.code(), c.controller(), c.location(), c.sequence(), c.position()));
        }
        return new Message.RandomPick(r.player(), List.copyOf(named));
    }

    /** One message: kept for the seats, and what it changes in the duel's own state (the prompt, the turn, the chain). */
    private void take(Message m, List<Message> out) {
        out.add(m);
        if (!(m instanceof Prompt || m instanceof Retry || m instanceof Message.Other || m instanceof Message.SelectHint)) {
            Message seen = told(m);
            recent[0].add(Sight.of(seen, 0));   // each seat's own copy: no codes it can't see
            recent[1].add(Sight.of(seen, 1));
            recentRevealed[0].add(seen);   // what both seats see between them: the core never names a card in a deck
            recentRevealed[1].add(seen);
            if (m instanceof NewTurn) recentNeutral.clear();
            recentNeutral.add(Sight.of(seen, Sight.NEUTRAL));
        }
        switch (m) {
            case Win w -> result = w;
            case NewTurn t -> {
                turn++;
                turnPlayer = t.player();
            }
            case NewPhase p -> phase = p.phase();
            // Convulsion of Nature (YGO-183): the core turns both decks over and back with this message alone.
            case Message.Other o when o.type() == Message.MSG_REVERSE_DECK -> decksReversed = !decksReversed;
            case Message.CardHint h when h.hint() == Message.CHINT_TURN ->
                    turnCounters.put(place(h.card().controller(), h.card().location(), h.card().sequence()), (int) h.value());
            case Message.Move v -> turnCounters.remove(place(v.from().controller(), v.from().location(), v.from().sequence()));
            case Message.Chaining c -> {
                lastLink = c.link();
                chainPlaces.add(place(c.card().controller(), c.card().location(), c.card().sequence()));
            }
            case Message.BecomeTarget t when lastLink > 0 ->
                    linkTargets.computeIfAbsent(lastLink, k -> new ArrayList<>()).addAll(t.cards());
            case Message.ChainEnd e -> {
                chainPlaces.clear();
                linkTargets.clear();
                lastLink = 0;
            }
            case Message.SelectHint h -> selectHint = h;
            case Prompt p -> {
                prompt = lastPrompt = p;
                promptHint = selectHint != null && selectHint.player() == p.player() ? selectHint.message() : null;
                selectHint = null;
            }
            case Retry r -> prompt = lastPrompt;   // the core waits again without repeating the prompt
            default -> {}
        }
    }

    /**
     * The face-up card whose effect moved a card without a chain link of its own (YGO-254), e.g. Meltiel destroying a
     * card as a Counter Trap resolves. The query API has no answer (its reason card is battle's only), so this asks in Lua
     * ({@link Duel#ask}): the moved card's reason effect and that effect's card. Asked where the card landed, after the
     * core has run, so it's skipped when the card has moved on since; also skipped for a card of the chain (its badge
     * already shows it) and a card that moved itself.
     */
    private Optional<Message.Cause> cause(Message.Move v) {
        if ((v.reason() & REASON_EFFECT) == 0 || v.to().code() == 0 || (v.from().location() & ON_FIELD) == 0) return Optional.empty();
        // The moved card where it landed (the core has run since: skipped if it has moved on), its reason effect's card.
        List<String> said = duel.ask(String.format("""
                local g=Duel.GetFieldGroup(%d,%d,0)
                for c in aux.Next(g) do
                  if c:GetSequence()==%d and c:GetCode()==%d then
                    local e=c:GetReasonEffect()
                    local h=e and e:GetHandler()
                    if h and h:IsOnField() and h:IsFaceup() then
                      Debug.Message(h:GetControler().." "..h:GetLocation().." "..h:GetSequence().." "..h:GetPosition().." "..h:GetCode())
                    end
                  end
                end
                """, v.to().controller(), v.to().location() & 0x7f, v.to().sequence(), v.to().code()));
        if (said.size() != 1) return Optional.empty();
        String[] f = said.get(0).trim().split(" ");
        if (f.length != 5) return Optional.empty();
        Message.CardRef by = new Message.CardRef(Integer.parseInt(f[4]), Integer.parseInt(f[0]), Integer.parseInt(f[1]),
                Integer.parseInt(f[2]), Integer.parseInt(f[3]));
        if (chainPlaces.contains(place(by.controller(), by.location(), by.sequence()))) return Optional.empty();
        if (by.controller() == v.from().controller() && by.location() == v.from().location() && by.sequence() == v.from().sequence())
            return Optional.empty();
        return Optional.of(new Message.Cause(by));
    }

    private static final long REASON_EFFECT = 0x40;
    private static final int ON_FIELD = Ocg.LOCATION_MZONE | Ocg.LOCATION_SZONE;
    /** Where each card of the chain being built sits (from its activation), for {@link #cause}. */
    private final java.util.Set<String> chainPlaces = new java.util.HashSet<>();

    /**
     * Answers the waiting prompt ({@link Answers} encodes one) and advances. If the core refuses the answer, the
     * messages hold a {@link Retry} and the same prompt waits again.
     */
    public List<Message> answer(byte[] answer) {
        return answer(answer, false);
    }

    /**
     * {@link #answer(byte[])}; with {@code keepRecent}, what the asked seat hasn't seen yet stays in its
     * {@link Board#recent()}: for an answer given on a player's behalf (YGO-114), which they never saw the board for.
     */
    public List<Message> answer(byte[] answer, boolean keepRecent) {
        if (closed) throw new IllegalStateException("the duel is closed");
        if (prompt == null) throw new IllegalStateException("no prompt is waiting for an answer");
        duel.respond(answer);
        if (!keepRecent) {
            recent[prompt.player()].clear();
            recentRevealed[prompt.player()].clear();
        }
        prompt = null;
        return advance();
    }

    private Message.SelectHint selectHint;
    private Long promptHint;

    /** What the waiting card pick is for (a {@code HINTMSG_*} number the script gave just before it), if it said. */
    public java.util.OptionalLong promptHint() {
        return prompt == null || promptHint == null ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(promptHint);
    }

    /** The prompt waiting for an answer, if any. */
    public Optional<Prompt> prompt() {
        return Optional.ofNullable(prompt);
    }

    /** How the duel ended, once it has. */
    public Optional<Win> result() {
        return Optional.ofNullable(result);
    }

    public boolean finished() {
        return result != null;
    }

    /** Turns started so far (1 during the first turn). */
    public int turn() {
        return turn;
    }

    /** The seat (0 goes first) of the spec's player 0 or 1. */
    public int seatOf(int player) {
        return playerAt[0] == player ? 0 : 1;
    }

    /** The spec's player in a seat. */
    public int playerAt(int seat) {
        return playerAt[seat];
    }

    /** How many cards a seat has in a location (the core's {@code LOCATION_*} bits). */
    public int count(int seat, int location) {
        return duel.count(seat, location);
    }

    /**
     * The duel as {@code seat} may see it: the opponent's hand and face-down cards are hidden. Reads the duel, never
     * changes it, so asking doesn't change a replay.
     */
    public Board board(int seat) {
        Duel.Field field = duel.field();
        List<Duel.Link> links = field.chain();
        List<Board.Link> chain = new ArrayList<>();
        for (int i = 0; i < links.size(); i++) {
            Duel.Link l = links.get(i);
            chain.add(new Board.Link(l.code(), l.controller(), l.description(), linkTargets.getOrDefault(i + 1, List.of())));
        }
        return new Board(seat, turnPlayer, phase, turn, field.lp(), side(seat, seat), side(1 - seat, seat), chain, recent[seat]);
    }

    /**
     * The duel as {@code seat} would see it knowing what its opponent knows too (YGO-151, Theo's call): the opponent's
     * hand, face-down cards and Extra Deck, as the opponent sees them. Never either deck's order, which nobody knows.
     * For an admin checking a bot's plays, and for replays; a bot never gets this.
     */
    public Board revealedBoard(int seat) {
        Board hidden = board(seat);
        return new Board(seat, hidden.turnPlayer(), hidden.phase(), hidden.turn(), hidden.lp(), hidden.me(),
                side(1 - seat, 1 - seat), hidden.chain(), recentRevealed[seat]);
    }

    /**
     * The duel as a spectator sees it (YGO-193): from {@code seat}'s side of the table, but knowing only what's public,
     * as if they were neither player: both hands, face-down cards and Extra Decks hidden (but what an effect shows to
     * everyone), the events of the turn so far in {@link Board#recent()}. Reads the duel, never changes it.
     */
    public Board neutralBoard(int seat) {
        Board hidden = board(seat);
        return new Board(seat, hidden.turnPlayer(), hidden.phase(), hidden.turn(), hidden.lp(), side(seat, Sight.NEUTRAL),
                side(1 - seat, Sight.NEUTRAL), hidden.chain(), List.copyOf(recentNeutral));
    }

    /**
     * Shuffles both Main Decks {@code times} times with the core's own random numbers (YGO-234, YGO-263: a playout's own
     * future from the same position, so the cards to come differ while the board and hands stay). Only in a copy of a
     * duel, never the one people play. The core's shuffle is written to run inside an effect: run alone, it shuffles and
     * then fails to hand control back, an error that's expected here and dropped.
     */
    public void reshuffleDecks(int times) {
        if (closed) throw new IllegalStateException("the duel is closed");
        for (int i = 0; i < times; i++) {
            duel.runScript("reshuffle.lua", "Duel.ShuffleDeck(0)");
            duel.runScript("reshuffle.lua", "Duel.ShuffleDeck(1)");
        }
    }

    /**
     * Deals {@code seat} a different hand from their own Main Deck, in place (YGO-262: a playout that doesn't know the
     * opponent's hand). Each hand card trades identities with a random card of the same deck, with the core's own random
     * numbers, so the hand and deck together hold the same cards. Normal Monsters stay out of it: the core keeps a
     * card's old effects when it becomes one. Only in a copy of a duel, never the one people play. Whether the script
     * ran without an error.
     */
    public boolean redealHand(int seat) {
        return redealHand(seat, java.util.Map.of());
    }

    /**
     * {@link #redealHand(int)}, keeping the hand cards the other player knows are there (YGO-263: searched, shown):
     * {@code keep} by code, with how many copies. Only the rest are dealt anew.
     */
    public boolean redealHand(int seat, java.util.Map<Integer, Integer> keep) {
        if (closed) throw new IllegalStateException("the duel is closed");
        return duel.runScript("redeal.lua", """
                local p=%d
                local keep=%s
                local hand=Duel.GetFieldGroup(p,LOCATION_HAND,0)
                local deck=Duel.GetFieldGroup(p,LOCATION_DECK,0)
                local pool={}
                local dc=deck:GetFirst()
                while dc do
                  if not dc:IsType(TYPE_NORMAL) then table.insert(pool,dc) end
                  dc=deck:GetNext()
                end
                local hc=hand:GetFirst()
                while hc do
                  local code=hc:GetCode()
                  if keep[code] and keep[code]>0 then
                    keep[code]=keep[code]-1
                  elseif #pool>0 and not hc:IsType(TYPE_NORMAL) then
                    local i=Duel.GetRandomNumber(1,#pool)
                    if i<1 then i=1 elseif i>#pool then i=#pool end
                    local d=pool[i]
                    local a,b=hc:GetOriginalCode(),d:GetOriginalCode()
                    if a~=b then
                      hc:Recreate(b,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,true)
                      d:Recreate(a,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,true)
                    end
                    table.remove(pool,i)
                  end
                  hc=hand:GetNext()
                end
                """.formatted(seat, luaTable(keep)));
    }

    /** A Lua table literal of {@code m}: {@code {[k]=v,...}}. */
    private static String luaTable(java.util.Map<Integer, ?> m) {
        StringBuilder b = new StringBuilder("{");
        m.forEach((k, v) -> b.append('[').append((int) k).append("]=").append(v).append(','));
        return b.append('}').toString();
    }

    /**
     * {@link #redealHand} for {@code seat}'s face-down cards on the field: each Set Spell or Trap trades identities with a
     * random Spell or Trap of their Main Deck (not a Field Spell), each face-down monster with a random monster of it
     * (not a Normal Monster, as in {@link #redealHand}). YGO-262: a playout that doesn't know the opponent's Set cards.
     * Only in a copy of a duel, never the one people play. Whether the script ran without an error.
     */
    public boolean redealSetCards(int seat) {
        return redealSetCards(seat, java.util.Set.of());
    }

    /**
     * {@link #redealSetCards(int)}, keeping the face-down cards the other player was shown (YGO-263: Mind Haxorz, a Set
     * card it saw face-up before): {@code keep} holds their zones, as {@code location * 100 + sequence} (a Monster Zone
     * is {@link Board#LOCATION_MZONE}, a Spell & Trap Zone {@link Board#LOCATION_SZONE}).
     */
    public boolean redealSetCards(int seat, java.util.Set<Integer> keep) {
        if (closed) throw new IllegalStateException("the duel is closed");
        java.util.Map<Integer, Boolean> zones = new java.util.HashMap<>();
        for (int z : keep) zones.put(z, true);
        return duel.runScript("redeal-set.lua", """
                local p=%d
                local keep=%s
                local deck=Duel.GetFieldGroup(p,LOCATION_DECK,0)
                local spells,monsters={},{}
                local dc=deck:GetFirst()
                while dc do
                  if dc:IsType(TYPE_SPELL+TYPE_TRAP) and not dc:IsType(TYPE_FIELD) then table.insert(spells,dc)
                  elseif dc:IsType(TYPE_MONSTER) and not dc:IsType(TYPE_NORMAL) and not dc:IsType(TYPE_PENDULUM) then table.insert(monsters,dc) end
                  dc=deck:GetNext()
                end
                local function swap(c,pool)
                  if #pool==0 or keep[c:GetLocation()*100+c:GetSequence()] then return end
                  local i=Duel.GetRandomNumber(1,#pool)
                  if i<1 then i=1 elseif i>#pool then i=#pool end
                  local d=pool[i]
                  local a,b=c:GetOriginalCode(),d:GetOriginalCode()
                  if a~=b then
                    c:Recreate(b,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,true)
                    d:Recreate(a,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,nil,true)
                  end
                  table.remove(pool,i)
                end
                local st=Duel.GetFieldGroup(p,LOCATION_SZONE,0)
                local c=st:GetFirst()
                while c do
                  if c:IsFacedown() and c:GetSequence()<5 and not c:IsType(TYPE_FIELD) then swap(c,spells) end
                  c=st:GetNext()
                end
                local mz=Duel.GetFieldGroup(p,LOCATION_MZONE,0)
                c=mz:GetFirst()
                while c do
                  if c:IsFacedown() and not c:IsType(TYPE_NORMAL) and not c:IsType(TYPE_EXTRA) then swap(c,monsters) end
                  c=mz:GetNext()
                end
                """.formatted(seat, luaTable(zones)));
    }

    /**
     * A seat's Main Deck in order, as engine codes, bottom first: the last one is drawn next (YGO-154). Nobody sees this
     * during a duel; a finished duel's replay shows it, for "could I have won" analysis. Reads the duel, never changes it.
     */
    public List<Integer> deckOrder(int seat) {
        List<Integer> out = new ArrayList<>();
        for (Duel.Queried q : duel.query(seat, Ocg.LOCATION_DECK)) {
            if (q != null) out.add(q.code());
        }
        return out;
    }

    /**
     * A seat's Main Deck, what's left of it (YGO-305: its player can look through it): every card, sorted by code and
     * numbered in that order, so it says what is there and never where. It tells the player nothing they can't work
     * out from their decklist and the cards of theirs they see.
     */
    public List<Board.Card> deckContents(int seat) {
        List<Board.Card> deck = new ArrayList<>(cards(seat, Ocg.LOCATION_DECK, true));
        deck.removeIf(java.util.Objects::isNull);
        deck.sort(java.util.Comparator.comparingInt(Board.Card::code));
        List<Board.Card> out = new ArrayList<>(deck.size());
        for (int i = 0; i < deck.size(); i++) {
            Board.Card c = deck.get(i);
            out.add(new Board.Card(c.code(), c.controller(), c.location(), i, Board.POS_FACEDOWN_DEFENSE, true, c.type(), c.level(),
                    c.attribute(), c.race(), c.attack(), c.defense(), List.of(), null, List.of(), 0, List.of(), 0, 0, c.owner()));
        }
        return out;
    }

    private Board.Side side(int player, int viewer) {
        boolean mine = player == viewer;
        List<Board.Card> monsters = cards(player, Ocg.LOCATION_MZONE, mine);
        List<Board.Card> spells = cards(player, Ocg.LOCATION_SZONE, mine);
        List<Board.Card> hand = mine ? cards(player, Ocg.LOCATION_HAND, true) : publicHand(player);
        List<Board.Card> grave = cards(player, Ocg.LOCATION_GRAVE, true);
        List<Board.Card> banished = cards(player, Ocg.LOCATION_REMOVED, mine);
        // YGO-123: your own Extra Deck; YGO-188: of the opponent's, the face-up cards (Pendulum Monsters), public to both.
        List<Board.Card> extra = mine ? cards(player, Ocg.LOCATION_EXTRA, true)
                : cards(player, Ocg.LOCATION_EXTRA, false).stream().filter(c -> c != null && c.known()).toList();
        return new Board.Side(monsters, spells, hand, duel.count(player, Ocg.LOCATION_HAND), grave, banished,
                duel.count(player, Ocg.LOCATION_DECK), duel.count(player, Ocg.LOCATION_EXTRA), extra, deckTop(player));
    }

    /**
     * The Main Deck's top card if it is face-up (YGO-183): Convulsion of Nature turns both decks over, and a few effects
     * put one card face-up on top. Everyone sees it, as at the table; the rest of the deck stays unknown.
     */
    private Board.Card deckTop(int player) {
        List<Board.Card> deck = cards(player, Ocg.LOCATION_DECK, true);   // bottom first: the last is drawn next
        Board.Card top = deck.isEmpty() ? null : deck.getLast();
        if (top == null || !(decksReversed || (top.position() & Ocg.POS_FACEUP) != 0)) return null;
        // A turned-over deck's cards keep their face-down position in the core; the top one is face-up as players see it.
        return new Board.Card(top.code(), top.controller(), top.location(), top.sequence(), Board.POS_FACEUP_DEFENSE, true,
                top.type(), top.level(), top.attribute(), top.race(), top.attack(), top.defense(), top.counters(),
                top.equippedTo(), top.targets(), top.turnCounter());
    }

    /**
     * The opponent's hand while any of it is public (YGO-183: Mind on Air, Respect Play and the like keep a hand revealed):
     * every card in order, the public ones known and the rest unknown, so the hand shows where each one sits. Empty
     * otherwise, the usual case, when only its size is known.
     */
    private List<Board.Card> publicHand(int player) {
        List<Board.Card> hand = cards(player, Ocg.LOCATION_HAND, false);
        return hand.stream().anyMatch(c -> c != null && c.known()) ? hand : List.of();
    }

    /** A location's cards by sequence ({@code null} for an empty zone), face-down ones hidden unless {@code seeAll}. */
    private List<Board.Card> cards(int player, int location, boolean seeAll) {
        List<Duel.Queried> raw = duel.query(player, location);
        List<Board.Card> out = new ArrayList<>(raw.size());
        for (int seq = 0; seq < raw.size(); seq++) {
            Duel.Queried q = raw.get(seq);
            if (q == null) {
                out.add(null);
            } else if (seeAll || (q.position() & Ocg.POS_FACEUP) != 0) {
                int level = q.rank() > 0 ? q.rank() : q.level();
                int turns = turnCounters.getOrDefault(place(player, location, seq), 0);
                List<Board.Material> materials = q.materials().stream().map(Board.Material::new).toList();
                out.add(new Board.Card(q.code(), player, location, seq, q.position(), true, q.type(), level,
                        q.attribute(), q.race(), q.attack(), q.defense(), q.counters(), q.equippedTo(), q.targets(), turns,
                        materials, q.lscale(), q.rscale(), q.owner() < 0 ? player : q.owner()));
            } else {
                int type = location == Ocg.LOCATION_MZONE ? Board.TYPE_MONSTER : 0;
                int owner = q.owner() < 0 ? player : q.owner();   // public: a taken card is taken face-down too
                out.add(new Board.Card(0, player, location, seq, q.position(), false, type, 0, 0, 0, 0, 0, List.of(), null,
                        List.of(), 0, List.of(), 0, 0, owner));
            }
        }
        return out;
    }

    private static String place(int controller, int location, int sequence) {
        return controller + ":" + (location & 0x7f) + ":" + sequence;
    }

    /** Lua errors the core logged (a card script's bug); the duel goes on regardless. */
    public List<String> scriptErrors() {
        return List.copyOf(duel.errors);
    }

    /** Frees the core's memory for this duel. Every duel must be closed. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        duel.close();
    }
}
