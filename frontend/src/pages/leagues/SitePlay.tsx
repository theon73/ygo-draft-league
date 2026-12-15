import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import type { SiteMatchRef } from "../../api/client";
import { duelApi, matchApi, type PracticeDeck } from "../../api/duel";
import { EmptyState, Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import Select from "../../components/Select";
import DeckPicker from "../duel/DeckPicker";
import { DeckLine, lastUsed } from "../duel/DuelLobby";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";

// League matches played on the site (YGO-192). A match tile offers "Play on the site" (this form: your deck, the
// clock, who goes first; the league sets the rest) or, once a match is under way, a link to it. The match page does
// the rest, and records the result in the league when the match is decided.

/** The turn clock's choices, in seconds, as in the Player Duel lobby. */
const CLOCK_CHOICES = [60, 120, 180, 300, 600];

/** The tile's button: open the match under way, or start one. */
export function SiteButton({ site, canPlay, onPlay }: { site?: SiteMatchRef | null; canPlay?: boolean; onPlay: () => void }) {
  if (!canPlay) return null;
  if (site && site.status !== "FINISHED") {
    return <Link to={`/duels/match/${site.code}`} className="button primary">Open match</Link>;
  }
  return <button type="button" onClick={onPlay}>Play on the site</button>;
}

/**
 * Under the tile's score: the match being played on the site, or the one the result came from (games and replays).
 * Anyone can watch one under way (YGO-193); its players open it instead (`player`: the match is the viewer's).
 */
export function SiteNote({ site, player = false }: { site?: SiteMatchRef | null; player?: boolean }) {
  if (!site) return null;
  const text = site.status === "OPEN" ? "Waiting to start on the site"
    : site.status === "FINISHED" ? "Played on the site" : "Being played on the site";
  // One link for everyone (YGO-193): the match page shows its players their match and anyone else the games, live.
  const label = site.status === "FINISHED" ? (player ? "games and replays" : "games")
    : player ? "open" : site.status === "OPEN" ? "watch when it starts" : "watch";
  return (
    <p className="site-note small">
      {text} · <Link to={matchLink(site)}>{label}</Link>
    </p>
  );
}

/** A site match's page (YGO-193: the one link, for players and spectators alike). */
export function matchLink(site: SiteMatchRef): string {
  return `/duels/match/${site.code}`;
}

/** A league match being played on the site right now (YGO-193): a game on, or who goes first being decided. */
export function isLive(site?: SiteMatchRef | null): site is SiteMatchRef {
  return site != null && (site.status === "PLAYING" || site.status === "DECIDING");
}

/**
 * Starting a league match on the site: your deck (it must pass the league's deck check, shown as you choose), the
 * turn clock and how the first player is decided. Your opponent is told and joins with a deck of theirs.
 */
export function PlayForm({ matchId, opponent, length, onClose }: {
  matchId: string; opponent: string; length: string; onClose: () => void;
}) {
  const { league } = useLeague();
  const { season } = useSeason();
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [deck, setDeck] = useState("");
  const [problems, setProblems] = useState<string[] | null>(null);
  const [clock, setClock] = useState(false);
  const [clockSeconds, setClockSeconds] = useState(180);
  const [firstTurn, setFirstTurn] = useState<"RPS" | "COIN">("RPS");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    // Only your editor decks: a league game is played with a deck built from your roster.
    Promise.all([duelApi.practiceDecks(), duelApi.recentDecks().catch(() => [] as string[])]).then(([list, recent]) => {
      const editor = list.filter((d) => d.source === "EDITOR");
      setDecks(editor);
      const chosen = lastUsed(editor, recent);
      if (chosen) setDeck(chosen.id);
    }).catch(() => setDecks([]));
  }, []);

  // The league's deck check, again whenever the deck changes.
  useEffect(() => {
    setProblems(null);
    if (!deck) return;
    let cancelled = false;
    matchApi.leagueCheck(league.id, season.id, matchId, deck)
      .then((p) => { if (!cancelled) setProblems(p); })
      .catch((e) => { if (!cancelled) setProblems([(e as Error).message]); });
    return () => { cancelled = true; };
  }, [league.id, season.id, matchId, deck]);

  if (decks === null) return <div className="panel result-form"><Loading what="your decks" /></div>;
  if (decks.length === 0) {
    return (
      <div className="panel result-form">
        <EmptyState title="You need a deck for this league">
          Build one from your roster in <Link to="/decks">Decks</Link>; choose this league as its format to check it as you go.
        </EmptyState>
        <p><button className="ghost" onClick={onClose}>Close</button></p>
      </div>
    );
  }
  const mine = decks.find((d) => d.id === deck);
  const start = async () => {
    setBusy(true);
    setError(null);
    try {
      const m = await matchApi.league(league.id, season.id, matchId, { deck, turnSeconds: clock ? clockSeconds : null, firstTurn });
      navigate(`/duels/match/${m.code}`);
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  return (
    <div className="panel result-form play-form">
      <p>
        Play your match against <strong>{opponent}</strong> here: {length}, under the league's rules.
        {" "}<InfoTip>
          {opponent} is told and joins with a deck of theirs. Both decks are checked against the league before every game, so a
          trade mid-match counts. Games can be played in separate sittings; when the match is decided, the result goes in the
          league, final. If a game goes wrong (a disconnect, a crash), either of you can ask to replay it.
        </InfoTip>
      </p>
      <div className="form-grid lobby-rules">
        <div className="lobby-side">
          <span className="label-text">Your deck</span>
          <DeckPicker label="Your deck" decks={decks} value={deck || null} onChange={setDeck} />
          {mine && <DeckLine deck={mine} />}
          {problems === null && mine && <p className="muted small">Checking your deck against the league…</p>}
          {problems && problems.length > 0 && (
            <div className="lobby-violations" role="alert">
              <p className="small danger-text">This deck doesn't pass the league's deck check:</p>
              <ul className="small">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
            </div>
          )}
        </div>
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
            <InfoTip>Each of you has this long to decide in every turn, counted only while the duel waits for you. Running out loses the game.</InfoTip>
          </span>
          <label className="check">
            <input type="checkbox" checked={clock} onChange={(e) => setClock(e.target.checked)} />
            On
          </label>
          {clock && (
            <Select className="compact" ariaLabel="Time per turn" value={String(clockSeconds)} onChange={(v) => setClockSeconds(Number(v))}
              options={CLOCK_CHOICES.map((s) => ({ value: String(s), label: `${s / 60} min per turn` }))} />
          )}
        </div>
      </div>
      <p>
        <button className="primary" disabled={busy || !mine || problems === null || problems.length > 0} onClick={() => void start()}>
          {busy ? "Starting…" : `Challenge ${opponent}`}
        </button>{" "}
        <button className="ghost" onClick={onClose} disabled={busy}>Cancel</button>
      </p>
      {error && <p className="bad small" role="alert">{error}</p>}
    </div>
  );
}
