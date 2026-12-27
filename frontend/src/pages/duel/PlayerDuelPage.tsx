import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import type { ExploreSummary } from "../../api/client";
import { CURRENT_MASTER_RULE, type MatchView, type PracticeCheck, type PracticeDeck, duelApi, matchApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import { EmptyState, Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import Select from "../../components/Select";
import { useApi } from "../../hooks/useApi";
import { Menu } from "../decks/DeckDialogs";
import DeckPicker from "./DeckPicker";
import { DeckLine, EngineNotes, MasterRuleField, NumberField, Violations, inRange, lastUsed, whole } from "./DuelLobby";
import { ByDay, MatchKind, canDeleteGame, isOpenMatch, openMatchState, opponentOf, timeOfDay, useDeleteGame } from "./duelLists";
import { useWorkspace } from "../../hooks/useWorkspace";
import { matchBanList, matchRules } from "./lobbyMemory";

const DEFAULT_LP = 8000;
// The backend's limits (Matches.MAX_LP and friends).
const MAX_LP = 100_000;
const MAX_HAND = 20;
const MAX_DRAW = 5;
/** The turn clock's choices, in seconds. */
const CLOCK_CHOICES = [60, 120, 180, 300, 600];

/**
 * Duels against a person (YGO-148): open a lobby with your deck and the match's rules, then share its link or invite
 * people from the lobby; below, your matches. Not tied to Gauntlets or leagues yet.
 */
export default function PlayerDuelPage() {
  const { session } = useSession();
  useWorkspace();
  const [matches, setMatches] = useState<MatchView[] | null>(null);

  const load = useCallback(() => {
    if (!session?.user) return;
    matchApi.mine(true).then(setMatches).catch(() => setMatches([]));
  }, [session?.user]);
  useEffect(load, [load]);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Player Duel</h1>
        <p>Sign in to duel.</p>
      </div>
    );
  }

  // YGO-203: the matches still open (lobbies, challenges, deciding, playing); finished ones and their replays are on
  // your profile.
  const open = matches?.filter(isOpenMatch) ?? [];
  return (
    <div className="page duels-page">
      <h1>Player Duel</h1>
      {/* YGO-202: the form on the left, your matches in a narrower column on the right (stacked on a phone). */}
      <div className="duels-columns">
        <div className="duels-main"><NewMatch /></div>
        <section className="duels-side">
          <h2>Open matches</h2>
          <div className="duels-side-list">
            {matches === null ? <Loading what="your matches" />
              : open.length === 0 ? <p className="muted">No open matches: open a lobby and send its link to your opponent.</p>
              : <ByDay items={open} when={(m) => m.createdAt} keyOf={(m) => m.code} label="Open matches"
                       render={(m) => <MatchRow key={m.code} match={m} onDeleted={(left) => {
                         // YGO-271: the delete's answer updates the row at once (a closed match leaves the open list).
                         setMatches((list) => list && (left ? list.map((x) => (x.code === m.code ? left : x)) : list.filter((x) => x.code !== m.code)));
                         load();
                       }} />} />}
          </div>
          {session?.user?.userId && (
            <p className="muted small duels-side-foot">
              Finished matches and their replays are on <Link to={`/players/${session.user.userId}?tab=replays`}>your profile</Link>.
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

function MatchRow({ match: m, onDeleted }: { match: MatchView; onDeleted: (left: MatchView | null) => void }) {
  const { remove: deleteGame, deleting } = useDeleteGame(m, onDeleted);
  const other = opponentOf(m);
  const title = other ? `vs ${other.name}` : "Open lobby";
  const state = openMatchState(m);
  return (
    <li className={`duel-list-item${deleting ? " deleting" : ""}`} aria-busy={deleting}>
      <div>
        <strong className="duel-list-name" title={title}>{title}</strong> <MatchKind m={m} />
        <span className={`duel-list-meta ${state.yours && !deleting ? "duel-list-yours" : "muted"}`}>{deleting ? "Deleting…" : state.text}</span>
      </div>
      {m.guest && m.status !== "OPEN" && m.settings.bestOf > 1 && (
        <span className="duel-outcome" title="Games won">{m.you === 1 ? `${m.guestWins}–${m.hostWins}` : `${m.hostWins}–${m.guestWins}`}</span>
      )}
      <span className="muted duel-list-date">{timeOfDay(m.createdAt)}</span>
      <div className="duel-row-actions">
        {/* The word says why it's gold (YGO-203): Play when the match waits on you, View while it waits on them. */}
        <Link to={`/duels/match/${m.code}`} className={`button sm ${state.yours ? "primary" : ""}`}>{state.yours ? "Play" : "View"}</Link>
        {/* YGO-269: a game left unfinished (say, for another lobby) holds one of your 3 unfinished duels. */}
        {canDeleteGame(m) && <Menu label="More" items={[{ label: `Delete game ${m.games.length}`, danger: true, onClick: () => void deleteGame() }]} />}
      </div>
    </li>
  );
}

/**
 * The lobby's form: your deck, and the match's rules (ban list, Life Points, starting hand, draws per turn, best of 1 or
 * 3, the turn clock, rock-paper-scissors or a coin toss). Your deck is checked against the ban list as you choose;
 * your opponent's when they join.
 */
function NewMatch() {
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const banLists = useApi<ExploreSummary>("/explore/summary").data?.banLists ?? [];
  const [deck, setDeck] = useState("");
  const [banList, setBanList] = useState<number | null>(null);
  const [lp, setLp] = useState(String(DEFAULT_LP));
  const [hand, setHand] = useState("5");
  const [draw, setDraw] = useState("1");
  const [bestOf, setBestOf] = useState(1);
  const [clock, setClock] = useState(false);
  const [clockSeconds, setClockSeconds] = useState(180);
  const [firstTurn, setFirstTurn] = useState<"RPS" | "COIN">("RPS");
  const [masterRule, setMasterRule] = useState(CURRENT_MASTER_RULE);   // YGO-189
  const [moreRules, setMoreRules] = useState(false);   // rarely changed, folded away like the bot lobby's
  const [check, setCheck] = useState<PracticeCheck | null>(null);
  const [opening, setOpening] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    // YGO-159: the deck you last duelled with (against the bot or a person) is the default. YGO-270: the last match's
    // rules come back, and its ban list too when that's its deck.
    Promise.all([
      duelApi.practiceDecks(),
      duelApi.recentDecks().catch(() => [] as string[]),
      duelApi.lobbySettings().then((l) => l.player).catch(() => null),
    ]).then(([list, recent, last]) => {
      const r = matchRules(last, DEFAULT_LP, CLOCK_CHOICES);
      setLp(r.lp); setHand(r.hand); setDraw(r.draw); setBestOf(r.bestOf);
      setClock(r.clock); setClockSeconds(r.clockSeconds); setFirstTurn(r.firstTurn); setMasterRule(r.masterRule);
      setDecks(list);
      const chosen = lastUsed(list, recent);
      if (chosen) {
        setDeck(chosen.id);
        const kept = matchBanList(last, chosen.id);
        setBanList(kept === undefined ? chosen.banListId : kept);
      }
    }).catch(() => setDecks([]));
  }, []);

  // Your deck against the ban list and the engine, again when either changes.
  useEffect(() => {
    setCheck(null);
    if (!deck) return;
    let cancelled = false;
    duelApi.checkPractice(deck, null, null, banList).then((c) => { if (!cancelled) setCheck(c); }).catch(() => {});
    return () => { cancelled = true; };
  }, [deck, banList]);

  if (decks === null) return <section className="panel duel-lobby"><h2>New match</h2><Loading what="your decks" /></section>;
  if (decks.length === 0) {
    return (
      <section className="panel duel-lobby">
        <EmptyState title="You need a deck to duel">
          Build one in <Link to="/decks">Decks</Link>, or draft one in a <Link to="/gauntlets">Gauntlet</Link>.
        </EmptyState>
      </section>
    );
  }

  const mine = decks.find((d) => d.id === deck);
  const numbers = { lp: whole(lp), hand: whole(hand), draw: whole(draw) };
  const invalid = {
    lp: !inRange(numbers.lp, 1, MAX_LP),
    hand: !inRange(numbers.hand, 0, MAX_HAND),
    draw: !inRange(numbers.draw, 0, MAX_DRAW),
  };
  const legal = banList == null || (check !== null && check.deck.length === 0);
  const unplayable = (check?.deckCards?.unplayable.length ?? 0) > 0;
  const canOpen = !!mine && mine.cards > 0 && !opening && check !== null && legal && !unplayable
    && !Object.values(invalid).some(Boolean);

  async function open() {
    setOpening(true);
    setError(null);
    try {
      const m = await matchApi.create(deck, {
        banList, startingLp: numbers.lp, startingHand: numbers.hand, drawPerTurn: numbers.draw, bestOf,
        turnSeconds: clock ? clockSeconds : null, firstTurn, masterRule,
      });
      navigate(`/duels/match/${m.code}`);
    } catch (e) {
      setError((e as Error).message);
      setOpening(false);
    }
  }

  return (
    <section className="panel duel-lobby">
      <h2>New match</h2>
      <p className="muted small">Open a lobby, then invite someone or send them its link. They join with a deck of their own.</p>

      <div className="lobby-decks">
        <div className="lobby-side">
          <h3>Your deck</h3>
          <DeckPicker label="Your deck" decks={decks} value={deck || null}
            onChange={(id) => { const d = decks.find((x) => x.id === id); if (d) { setDeck(d.id); setBanList(d.banListId); } }} />
          {mine && <DeckLine deck={mine} />}
          {check && <Violations list={check.deck} whose="Your deck" />}
          {check?.deckCards && <EngineNotes notes={check.deckCards} pools={check.testedPools} whose="Your deck" />}
        </div>
      </div>

      <h3>Rules</h3>
      <div className="form-grid lobby-rules">
        <label>
          Ban list
          <Select value={banList == null ? "" : String(banList)} onChange={(v) => setBanList(v === "" ? null : Number(v))} options={[
            { value: "", label: "No ban list" },
            ...banLists.map((b) => ({ value: String(b.id), label: b.name })),
          ]} />
        </label>
        <label>
          Match
          <Select value={String(bestOf)} onChange={(v) => setBestOf(Number(v))} options={[
            { value: "1", label: "Best of 1" },
            { value: "3", label: "Best of 3", hint: "the loser of each game chooses who goes first in the next" },
          ]} />
        </label>
        <label>
          Who goes first
          <Select value={firstTurn} onChange={(v) => setFirstTurn(v as "RPS" | "COIN")} options={[
            { value: "RPS", label: "Rock-paper-scissors", hint: "the winner chooses first or second" },
            { value: "COIN", label: "Coin toss", hint: "you call it; the winner chooses first or second" },
          ]} />
        </label>
        <div className="lobby-clock">
          <span className="lobby-clock-label">
            Turn clock
            <InfoTip>Each of you has this long to decide in every turn, counted only while the duel waits for you. Running out loses the duel.</InfoTip>
          </span>
          <label className="check">
            <input type="checkbox" checked={clock} onChange={(e) => setClock(e.target.checked)} />
            On
          </label>
          {clock && (
            <Select className="compact" ariaLabel="Time per turn" value={String(clockSeconds)}
              onChange={(v) => setClockSeconds(Number(v))}
              options={CLOCK_CHOICES.map((s) => ({ value: String(s), label: `${s / 60} min per turn` }))} />
          )}
        </div>
      </div>
      {/* YGO-189: the rarely changed rules, folded away as in the bot lobby (YGO-159); open while a number is out of range. */}
      <details className="lobby-more" open={moreRules || Object.values(invalid).some(Boolean)}
               onToggle={(e) => setMoreRules(e.currentTarget.open)}>
        <summary>
          More rules:{" "}
          <span className="muted small">
            {lp} LP · {hand}-card hand · {draw} drawn per turn
            {masterRule !== CURRENT_MASTER_RULE && ` · Master Rule ${masterRule}`}
          </span>
        </summary>
        <div className="form-grid lobby-rules">
          <NumberField label="Life Points" value={lp} onChange={setLp} invalid={invalid.lp} min={1} max={MAX_LP} step={100} />
          <NumberField label="Starting hand" value={hand} onChange={setHand} invalid={invalid.hand} min={0} max={MAX_HAND} />
          <NumberField label="Cards drawn per turn" value={draw} onChange={setDraw} invalid={invalid.draw} min={0} max={MAX_DRAW} />
          <MasterRuleField value={masterRule} onChange={setMasterRule} />
        </div>
      </details>

      <div className="lobby-start">
        <button type="button" className="primary" disabled={!canOpen} onClick={() => void open()}>
          {opening ? "Opening…" : "Open the lobby"}
        </button>
        {check === null && mine && <span className="muted small">Checking your deck…</span>}
        {check !== null && !legal && <span className="bad small">Your deck must keep to the ban list.</span>}
        {unplayable && <span className="bad small">The duel engine can't play every card in your deck yet.</span>}
      </div>
      {error && <p className="bad small" role="alert">{error}</p>}
    </section>
  );
}
