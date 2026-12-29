import { type CSSProperties, type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { Link, Navigate, useNavigate, useParams } from "react-router-dom";
import { ApiError } from "../../api/client";
import { type Hand, type MatchDecision, type MatchPerson, type MatchView, type PracticeDeck, duelApi, matchApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import { EmptyState, Loading, useConfirm, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import PlayerAvatar from "../../components/PlayerAvatar";
import DeckPicker from "./DeckPicker";
import { DeckLine, lastUsed } from "./DuelLobby";
import { canDeleteGame, useDeleteGame } from "./duelLists";
import RpsIcon from "./RpsIcon";
import { WatchScreen } from "./DuelPage";
import { useWorkspace } from "../../hooks/useWorkspace";

/** How often an unfinished match is looked at again, for the other player's moves. */
const POLL_MS = 2000;
/** How long who-goes-first shows (the hands, the coin) before the duel opens. */
const REVEAL_MS = 2800;

const HANDS: { hand: Hand; label: string }[] = [
  { hand: "ROCK", label: "Rock" },
  { hand: "PAPER", label: "Paper" },
  { hand: "SCISSORS", label: "Scissors" },
];
const handOf = (h: Hand) => HANDS.find((x) => x.hand === h)!;

const REASON: Record<string, string> = {
  LP: "Life Points", DECK_OUT: "deck out", CARD_EFFECT: "card effect", DRAW: "draw", CONCEDED: "conceded",
  TIMEOUT: "out of time", ABANDONED: "left the duel",
};
/** How a game was lost, naming the loser where the reason is theirs: "Alice ran out of time". */
function lostBy(reason: string, loser: string): string {
  if (reason === "TIMEOUT") return `${loser} ran out of time`;
  if (reason === "CONCEDED") return `${loser} conceded`;
  if (reason === "ABANDONED") return `${loser} left the duel`;
  return REASON[reason] ?? reason;
}

/** A match's state in a few words, for lists. */
export function matchStatusLine(m: MatchView): string {
  const bestOf = m.settings.playAll ? `${m.settings.bestOf} games` : m.settings.bestOf === 1 ? "best of 1" : `best of ${m.settings.bestOf}`;
  switch (m.status) {
    case "OPEN": return m.challenge ? (m.you === 1 ? `waiting for you to accept · ${bestOf}` : `waiting for ${m.guest!.name} to accept · ${bestOf}`) : `waiting for an opponent · ${bestOf}`;
    case "DECIDING": return `deciding who goes first · ${bestOf}`;
    case "PLAYING": return `game ${m.games.length} in progress · ${bestOf}`;
    case "FINISHED": return m.expired ? `closed: ${m.gameDeletedBy != null ? "a game was deleted" : "no game in 7 days"} · ${bestOf}` : m.forfeitedBy !== null ? `forfeited · ${bestOf}` : bestOf;
    default: return m.declined ? "declined" : m.expired ? "closed: not accepted within a day" : "closed";
  }
}

/**
 * A match against a person (YGO-148), at its lobby link: the host waits here (copy the link, invite people), anyone
 * with the link can join with a deck, then both decide who goes first (rock-paper-scissors, a coin toss, or in later
 * games the last game's loser chooses) and go to the duel. It's looked at again every few seconds, so the other
 * player's moves show without a reload.
 */
export default function MatchPage() {
  const { code = "" } = useParams();
  const { session } = useSession();
  // YGO-202: the match's screens fit the window from tablet width up, like the duel itself (no footer, a slim top bar).
  useWorkspace();
  const navigate = useNavigate();
  const [match, setMatch] = useState<MatchView | null>(null);
  const [missing, setMissing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  /** Someone at an open lobby chose to watch rather than join (YGO-193). */
  const [justWatch, setJustWatch] = useState(false);

  const load = useCallback(() => {
    matchApi.get(code).then((m) => { setMatch(m); setMissing(false); }).catch((e) => {
      if (e instanceof ApiError && e.status === 404) setMissing(true);
    });
  }, [code]);

  useEffect(() => {
    if (!session?.user) return;
    load();
  }, [session?.user, load]);

  // A finished match is looked at too, so a "Play again" from the other player shows (YGO-149).
  const live = match !== null && match.status !== "CANCELLED";
  useEffect(() => {
    if (!live) return;
    const t = setInterval(() => { if (document.visibilityState === "visible") load(); }, POLL_MS);
    return () => clearInterval(t);
  }, [live, load]);

  /** Runs an action that returns the match, showing its error next to the controls. */
  const act = useCallback(async (what: () => Promise<MatchView>) => {
    setBusy(true);
    setError(null);
    try {
      setMatch(await what());
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }, []);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Player Duel</h1>
        <p>Sign in to join this duel.</p>
      </div>
    );
  }
  if (missing) {
    return (
      <div className="page">
        <p className="crumbs"><Link to="/duels/players">Player Duel</Link></p>
        <EmptyState title="No such match">The link may be wrong, or someone else has joined this lobby already.</EmptyState>
      </div>
    );
  }
  if (!match) return <div className="page"><Loading what="the match" /></div>;

  const m = match;
  // YGO-193: the match link is the one to share. Its players get their match; anyone else watches it, except at an open
  // lobby they could join, which offers joining or watching.
  if (m.you === null && (justWatch || !(m.status === "OPEN" && !m.challenge))) return <WatchMatch key={m.code} m={m} />;
  const you = m.you;
  const other = you === 0 ? m.guest : you === 1 ? m.host : null;
  const title = m.status === "OPEN"
    ? (you === 0 ? (m.challenge ? `Your challenge to ${m.guest!.name}` : "Your lobby") : `${m.host.name} challenges you`)
    : `${m.host.name} vs ${m.guest?.name}`;

  return (
    <div className="page match-page">
      {/* YGO-202: one line, as above a game being watched; the page fits the window from tablet width up. */}
      <div className="match-head">
        <MatchLine m={m} title={title}
          after={m.yourDeck && !(m.status === "DECIDING" && !m.gauntlet) && <span className="muted small">Your deck: {m.yourDeck}</span>} />
      </div>

      {m.status === "OPEN" && you === 0 && (m.challenge ? <Challenged m={m} busy={busy} act={act} /> : <Waiting m={m} busy={busy} act={act} />)}
      {m.status === "OPEN" && you === 1 && m.challenge && (m.league ? <LeagueJoin m={m} busy={busy} act={act} /> : <Accept m={m} busy={busy} act={act} />)}
      {m.status === "OPEN" && you === null && <JoinForm m={m} busy={busy} act={act} />}
      {m.status === "OPEN" && you === null && (
        <p className="muted small">
          Or <button type="button" className="link" onClick={() => setJustWatch(true)}>just watch</button>: the games show
          live once someone joins.
        </p>
      )}
      {m.status === "DECIDING" && you !== null && other && (
        <Deciding m={m} you={you} other={other} busy={busy} act={act} />
      )}
      {m.status === "PLAYING" && m.duelId && you !== null && (
        <Playing key={m.duelId} m={m} onGo={() => navigate(`/duels/${m.duelId}`)}
                 onDeleted={(left) => (left ? setMatch(left) : navigate("/duels/players"))} />
      )}
      {m.status === "FINISHED" && <Finished m={m} busy={busy} act={act} onGo={(code) => navigate(`/duels/match/${code}`)} />}
      {m.status === "CANCELLED" && (
        <p className="panel">
          {m.declined ? (you === 1 ? "You declined this challenge." : `${m.guest!.name} declined.`)
            : m.expired ? (m.guest ? "This challenge closed: it wasn't accepted within a day." : "This lobby closed: nobody joined within a day.")
            : m.challenge || m.guest ? "This challenge was withdrawn." : "This lobby was closed."}
        </p>
      )}
      {you !== null && m.status === "DECIDING" && !m.gauntlet && <DeckSwitch m={m} busy={busy} act={act} />}
      {you !== null && (m.replay || m.canReplay) && <ReplayRequest m={m} you={you} busy={busy} act={act} />}
      {error && <p className="bad" role="alert">{error}</p>}

      {m.games.length > 0 && <Games m={m} />}
    </div>
  );
}

/** An old spectator link (YGO-193, `/duels/match/<code>/watch`): the match link does it all now. */
export function WatchRedirect() {
  const { code = "" } = useParams();
  return <Navigate to={`/duels/match/${code}`} replace />;
}

/**
 * Watching a match (YGO-193): its score and rules, what's going on between games, and the game being played, live, from
 * a neutral seat (the host's side at the bottom). The last game stays on screen with its result until the next one
 * starts. The page polls the match like a player's, so a new game appears by itself.
 */
function WatchMatch({ m }: { m: MatchView }) {
  const navigate = useNavigate();
  // The game on screen: the one being played, else the last one watched (its result shows until the next starts).
  const [shown, setShown] = useState<string | null>(m.status === "PLAYING" ? m.duelId : null);
  useEffect(() => {
    if (m.status === "PLAYING" && m.duelId) setShown(m.duelId);
  }, [m.status, m.duelId]);
  // "Play again" makes a new match (a challenge from whoever asked). Asked while you watch, the page follows it after a
  // moment, so the final result can still be read; a finished match opened later links to its rematch instead.
  const rematchAtOpen = useRef(m.rematch);
  const following = m.rematch !== null && rematchAtOpen.current === null;
  useEffect(() => {
    if (!following || !m.rematch) return;
    const t = setTimeout(() => navigate(`/duels/match/${m.rematch}`), FOLLOW_REMATCH_MS);
    return () => clearTimeout(t);
  }, [following, m.rematch, navigate]);
  const guest = m.guest;
  const title = guest ? `${m.host.name} vs ${guest.name}` : `${m.host.name}'s lobby`;
  const players = guest ? [m.host.name, guest.name] : [m.host.name, "?"];
  const between = waitingLine(m, players);
  const after = m.status === "FINISHED"
    ? (m.winner === null ? "The match is over." : `${players[m.winner]} wins the match ${Math.max(m.hostWins, m.guestWins)}–${Math.min(m.hostWins, m.guestWins)}.`)
    : m.status === "CANCELLED" ? "The match was closed." : "The next game shows here when it starts.";
  const crumb = <MatchCrumb m={m} />;
  const badge = <span className="duel-badge" title="You see what both players see of each other: no hands, no Set cards">Watching</span>;
  const board = !!shown && !!guest;
  const rematch = m.rematch && (
    <>
      {following ? "They're playing again: following the rematch…" : "They played again:"}{" "}
      <Link to={`/duels/match/${m.rematch}`}>{following ? "go now" : "watch the rematch"}</Link>
    </>
  );
  return (
    <div className={`page match-page watch-page ${board ? "watch-game" : ""}`}>
      {!board && (
        <>
          <p className="crumbs">{crumb}</p>
          <div className="section-head page-head">
            <h1>{title}</h1>
            {badge}
            <span className="muted small">{matchStatusLine(m)}</span>
          </div>
          {guest && m.status !== "OPEN" && <Scoreboard m={m} />}
          <p className="muted small">{rulesLine(m)}</p>
        </>
      )}
      {!board && between && <p className="panel">{between}</p>}
      {!board && rematch && <p className="panel">{rematch}</p>}
      {shown && guest && (
        // A game on screen (YGO-202): the duel is a workspace, so the match's header joins the duel's own top line.
        <WatchScreen duelId={shown} watch={{ code: m.code, host: m.host.name, guest: guest.name, hostAvatar: m.host.avatarPasscode, guestAvatar: guest.avatarPasscode,
          hostTeam: m.host.team, guestTeam: guest.team,
          after: m.status === "PLAYING" && m.duelId !== shown ? undefined : after }} head={(
          <MatchLine m={m} badge={badge} after={<>
            {between && <span className="watch-note">{between}</span>}
            {rematch && <span className="watch-note">{rematch}</span>}
          </>} />
        )} />
      )}
      {m.games.length > 0 && <Games m={m} />}
    </div>
  );
}

/** How long a spectator's page waits before following a rematch asked for while they watch (YGO-193). */
const FOLLOW_REMATCH_MS = 4000;

/** What a spectator is waiting for between games (YGO-193), or null while a game is on. */
function waitingLine(m: MatchView, players: string[]): string | null {
  switch (m.status) {
    case "OPEN":
      return m.challenge ? `Waiting for ${players[1]} to accept. The first game shows here when it starts.`
        : `Waiting for an opponent to join. The first game shows here when it starts.`;
    case "DECIDING": {
      const d = m.decision;
      if (d?.chooser != null && d.first == null) return `${players[d.chooser]} chooses to go first or second…`;
      if (d?.method === "COIN") return `${players[0]} calls the coin toss…`;
      return "Rock-paper-scissors for who goes first…";
    }
    case "FINISHED":
      return m.gameDeletedBy != null ? `The match closed: ${players[m.gameDeletedBy]} deleted an unfinished game.`
        : m.expired ? "The match closed: no game was played in 7 days."
        : m.forfeitedBy !== null ? `${players[m.forfeitedBy]} forfeited the match.` : null;
    case "CANCELLED":
      return m.declined ? `${players[1]} declined.` : m.expired ? "This challenge closed: nobody accepted it in time." : "This match was closed.";
    default:
      return null;
  }
}

function name(p: MatchPerson, mine: boolean) {
  return mine ? `${p.name} (you)` : p.name;
}

/** Where a match comes from, as a link: its league's schedule, its Gauntlet, or Player Duel. */
function MatchCrumb({ m }: { m: MatchView }) {
  return m.league ? <Link to={scheduleLink(m)}>{m.league.league} · {m.league.where}</Link>
    : m.gauntlet ? <Link to={`/gauntlets/${m.gauntlet.id}`}>{m.gauntlet.name}</Link> : <Link to="/duels/players">Player Duel</Link>;
}

/**
 * A match's header as one line (YGO-202), for its players and above a game being watched: where it's from, the score
 * (or `title` before anyone has joined), `badge`, its state, its rules behind an info tip, then `after`.
 */
function MatchLine({ m, title, badge, after }: { m: MatchView; title?: string; badge?: ReactNode; after?: ReactNode }) {
  const guest = m.guest;
  return (
    <span className="watch-line">
      <span className="crumbs"><MatchCrumb m={m} /></span>
      {guest && m.status !== "OPEN" ? (
        <h1 className="watch-score">
          <PlayerAvatar name={m.host.name} passcode={m.host.avatarPasscode} />
          <span>{name(m.host, m.you === 0)}</span>
          <strong className="match-score-games">{m.hostWins} – {m.guestWins}</strong>
          <span>{name(guest, m.you === 1)}</span>
          <PlayerAvatar name={guest.name} passcode={guest.avatarPasscode} />
        </h1>
      ) : <h1 className="watch-score">{title}</h1>}
      {badge}
      <span className="muted small">{matchStatusLine(m)}</span>
      <InfoTip label="The match's rules">{rulesLine(m)}</InfoTip>
      {after}
    </span>
  );
}

function Scoreboard({ m }: { m: MatchView }) {
  return (
    <div className="match-score panel" aria-label="Score">
      <span className="match-score-side">
        <PlayerAvatar name={m.host.name} passcode={m.host.avatarPasscode} />
        <span>{name(m.host, m.you === 0)}</span>
      </span>
      <strong className="match-score-games">{m.hostWins} – {m.guestWins}</strong>
      <span className="match-score-side">
        <span>{name(m.guest!, m.you === 1)}</span>
        <PlayerAvatar name={m.guest!.name} passcode={m.guest!.avatarPasscode} />
      </span>
    </div>
  );
}

/** A league match's schedule (YGO-192), where its result goes. */
function scheduleLink(m: MatchView): string {
  return `/leagues/${m.league!.leagueId}/seasons/${m.league!.seasonId}/schedule`;
}

function rulesLine(m: MatchView): string {
  const s = m.settings;
  const parts = [s.playAll ? `${s.bestOf} games, all played` : s.bestOf === 1 ? "Best of 1" : `Best of ${s.bestOf}`];
  parts.push(m.league ? "decks checked against the league" : m.gauntlet ? "Gauntlet decks" : m.banListName ?? "no ban list");
  if (s.turnSeconds) parts.push(`${s.turnSeconds % 60 === 0 ? `${s.turnSeconds / 60} min` : `${s.turnSeconds} s`} per turn`);
  else parts.push("no turn clock");
  if (s.startingLp && s.startingLp !== 8000) parts.push(`${s.startingLp.toLocaleString()} LP`);
  if (s.startingHand != null && s.startingHand !== 5) parts.push(`${s.startingHand} cards to start`);
  if (s.drawPerTurn != null && s.drawPerTurn !== 1) parts.push(`${s.drawPerTurn} drawn per turn`);
  if (s.masterRule != null && s.masterRule !== 5) parts.push(`Master Rule ${s.masterRule}`);
  parts.push(s.firstTurn === "COIN" ? "coin toss" : "rock-paper-scissors");
  return parts.join(" · ");
}

type Act = (what: () => Promise<MatchView>) => Promise<void>;

/** The host's open lobby: the link to share, people to invite, and closing it. */
function Waiting({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  const toast = useToast();
  const navigate = useNavigate();
  const confirm = useConfirm();
  const [people, setPeople] = useState<MatchPerson[] | null>(null);
  const [invited, setInvited] = useState<Set<string>>(new Set());
  const link = `${location.origin}/duels/match/${m.code}`;
  useEffect(() => {
    matchApi.people().then(setPeople).catch(() => setPeople([]));
  }, []);

  async function copy() {
    try {
      await navigator.clipboard.writeText(link);
      toast("Link copied", "good");
    } catch {
      toast("Couldn't copy: select the link and copy it", "bad");
    }
  }

  async function invite(p: MatchPerson) {
    try {
      const r = await matchApi.invite(m.code, p.userId);
      if (r?.joinInstead) {   // they'd invited you already (YGO-260): their lobby is the one
        toast(`${p.name} already invited you: here's their lobby`, "good");
        navigate(`/duels/match/${r.joinInstead}`);
        return;
      }
      setInvited((s) => new Set(s).add(p.userId));
      toast(`Invited ${p.name}`, "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  }

  return (
    <section className="panel match-panel">
      <h2>Waiting for an opponent</h2>
      <p>Send this link to the person you want to duel. The first to join with a deck plays you.</p>
      <div className="match-link">
        <input readOnly value={link} aria-label="Lobby link" onFocus={(e) => e.target.select()} />
        <button type="button" className="primary" onClick={() => void copy()}>Copy the link</button>
      </div>
      <h3>Invite</h3>
      {people === null ? <Loading what="your friends" />
        : people.length === 0 ? <p className="muted small">Your friends and the people you share a Gauntlet or league with show here.</p>
        : (
          <ul className="match-people">
            {people.map((p) => (
              <li key={p.userId}>
                <PlayerAvatar name={p.name} passcode={p.avatarPasscode} />
                <span className="match-person-name">{p.name}</span>
                <button type="button" className="sm" disabled={invited.has(p.userId)} onClick={() => void invite(p)}>
                  {invited.has(p.userId) ? "Invited" : "Invite"}
                </button>
              </li>
            ))}
          </ul>
        )}
      <div className="match-actions">
        <button type="button" className="ghost" disabled={busy} onClick={async () => {
          if (await confirm({ title: "Close this lobby?", message: "Its link stops working.", confirmLabel: "Close the lobby", danger: true }))
            void act(() => matchApi.cancel(m.code));
        }}>Close the lobby</button>
      </div>
    </section>
  );
}

/** Your challenge (a Gauntlet duel, or "Play again"), waiting for the player it's for. */
function Challenged({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  const confirm = useConfirm();
  return (
    <section className="panel match-panel">
      <h2>Waiting for {m.guest!.name}</h2>
      <p>{m.guest!.name} has been told about it. This page moves on once they accept{m.league ? " with a deck of theirs" : ""}.</p>
      {m.gauntlet && <p className="muted small">Every game counts in {m.gauntlet.name}'s results as it ends.</p>}
      {m.league && <p className="muted small">When the match is decided, its result goes in {m.league.league}, final.</p>}
      <div className="match-actions">
        <button type="button" className="ghost" disabled={busy} onClick={async () => {
          if (await confirm({ title: "Withdraw your challenge?", message: `${m.guest!.name} can't accept it any more.`, confirmLabel: "Withdraw", danger: true }))
            void act(() => matchApi.cancel(m.code));
        }}>Withdraw the challenge</button>
      </div>
    </section>
  );
}

/** A challenge for you: your deck is already set (your Gauntlet deck, or your deck from the last match). */
function Accept({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  return (
    <section className="panel match-panel">
      <h2>{m.host.name} challenges you{m.gauntlet ? ` in ${m.gauntlet.name}` : ""}</h2>
      <p>You play {m.gauntlet ? "your Gauntlet deck" : "the same deck as last time"}: <strong>{m.yourDeck ?? "your deck"}</strong>.</p>
      {m.gauntlet && <p className="muted small">Every game counts in the Gauntlet's results as it ends. Leaving a game, or forfeiting the match, counts as a loss.</p>}
      <div className="match-actions">
        <button type="button" className="primary" disabled={busy} onClick={() => void act(() => matchApi.join(m.code))}>
          {busy ? "Accepting…" : "Accept"}
        </button>
        <button type="button" className="ghost" disabled={busy} onClick={() => void act(() => matchApi.decline(m.code))}>Decline</button>
      </div>
    </section>
  );
}

/**
 * Your league match, started by your opponent (YGO-192): choose a deck of yours, checked against the league as you
 * choose, and accept; or decline (you can still play it later, or report it by hand).
 */
function LeagueJoin({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  const l = m.league!;
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [deck, setDeck] = useState("");
  const [problems, setProblems] = useState<string[] | null>(null);
  useEffect(() => {
    Promise.all([duelApi.practiceDecks(), duelApi.recentDecks().catch(() => [] as string[])]).then(([list, recent]) => {
      const editor = list.filter((d) => d.source === "EDITOR");
      setDecks(editor);
      const chosen = lastUsed(editor, recent);
      if (chosen) setDeck(chosen.id);
    }).catch(() => setDecks([]));
  }, []);
  useEffect(() => {
    setProblems(null);
    if (!deck) return;
    let cancelled = false;
    matchApi.leagueCheck(l.leagueId, l.seasonId, l.matchId, deck)
      .then((p) => { if (!cancelled) setProblems(p); })
      .catch((e) => { if (!cancelled) setProblems([(e as Error).message]); });
    return () => { cancelled = true; };
  }, [l.leagueId, l.seasonId, l.matchId, deck]);
  const mine = decks?.find((d) => d.id === deck);
  return (
    <section className="panel match-panel">
      <h2>{m.host.name} wants to play your league match</h2>
      <p>Choose your deck: it must pass {l.league}'s deck check, and is checked again before every game.</p>
      {decks === null ? <Loading what="your decks" />
        : decks.length === 0 ? (
          <p className="muted">You need a deck built from your roster: make one in <Link to="/decks">Decks</Link>.</p>
        ) : (
          <>
            <DeckPicker label="Your deck" decks={decks} value={deck || null} onChange={setDeck} />
            {mine && <DeckLine deck={mine} />}
            {problems === null && mine && <p className="muted small">Checking your deck against the league…</p>}
            {problems && problems.length > 0 && (
              <div className="lobby-violations" role="alert">
                <p className="small danger-text">This deck doesn't pass the league's deck check:</p>
                <ul className="small">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
              </div>
            )}
          </>
        )}
      <div className="match-actions">
        <button type="button" className="primary" disabled={busy || !mine || problems === null || problems.length > 0}
          onClick={() => void act(() => matchApi.join(m.code, deck))}>
          {busy ? "Accepting…" : "Accept"}
        </button>
        <button type="button" className="ghost" disabled={busy} onClick={() => void act(() => matchApi.decline(m.code))}>Not now</button>
      </div>
    </section>
  );
}

/**
 * Replaying a game (YGO-192): ask to replay the game being played or the last one (a disconnect, a crash, something you
 * both agree on), or answer your opponent's request. Agreed, the game doesn't count and is played again.
 */
function ReplayRequest({ m, you, busy, act }: { m: MatchView; you: number; busy: boolean; act: Act }) {
  const confirm = useConfirm();
  const other = you === 0 ? m.guest! : m.host;
  const gameOf = (duel: string) => m.games.findIndex((g) => g.duelId === duel) + 1;
  if (m.replay && m.replay.by !== you) {
    return (
      <section className="panel match-panel replay-request" role="alert">
        <p><strong>{other.name}</strong> asks to replay game {gameOf(m.replay.duel)}. If you agree, it doesn't count
          {m.status === "PLAYING" ? ", the game stops," : ""} and you decide who goes first again.</p>
        <div className="match-actions">
          <button type="button" className="primary" disabled={busy} onClick={() => void act(() => matchApi.answerReplay(m.code, true))}>Replay it</button>
          <button type="button" className="ghost" disabled={busy} onClick={() => void act(() => matchApi.answerReplay(m.code, false))}>Keep the result</button>
        </div>
      </section>
    );
  }
  if (m.replay) {
    return <p className="muted small">You asked to replay game {gameOf(m.replay.duel)}. Waiting for {other.name} to answer.</p>;
  }
  // The game a request would be about: the one being played, else the last one that counted.
  const counted = m.games.filter((g) => !g.replayed);
  const game = m.status === "PLAYING" ? m.games.length : m.games.indexOf(counted[counted.length - 1]) + 1;
  return (
    <p className="match-replay-ask">
      <button type="button" className="ghost sm" disabled={busy} onClick={async () => {
        if (await confirm({
          title: `Ask to replay game ${game}?`,
          message: `For a game a disconnect or a crash spoiled, or one you both want to play again. If ${other.name} agrees, it doesn't count`
            + (m.status === "PLAYING" ? " and stops" : "") + (m.status === "FINISHED" && m.league ? ", the match's result is withdrawn," : "")
            + " and you play it again.",
          confirmLabel: "Ask",
        })) void act(() => matchApi.askReplay(m.code));
      }}>Ask to replay game {game}…</button>
    </p>
  );
}

/**
 * Your deck between games (YGO-192): edits to it count from the next game, since each game loads it as it is then; or
 * switch to another deck of yours (in a league match, one that passes its deck check). Your opponent isn't told.
 */
function DeckSwitch({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  const [open, setOpen] = useState(false);
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [deck, setDeck] = useState(m.yourDeckId ?? "");
  const [problems, setProblems] = useState<string[] | null>(null);
  const l = m.league;
  useEffect(() => {
    if (!open || decks) return;
    duelApi.practiceDecks().then((list) => setDecks(l ? list.filter((d) => d.source === "EDITOR") : list)).catch(() => setDecks([]));
  }, [open, decks, l]);
  useEffect(() => {
    setProblems(null);
    if (!open || !l || !deck) return;
    let cancelled = false;
    matchApi.leagueCheck(l.leagueId, l.seasonId, l.matchId, deck)
      .then((p) => { if (!cancelled) setProblems(p); })
      .catch((e) => { if (!cancelled) setProblems([(e as Error).message]); });
    return () => { cancelled = true; };
  }, [open, l, deck]);
  const mine = decks?.find((d) => d.id === deck);
  const unchanged = deck === m.yourDeckId;
  const blocked = !mine || unchanged || (l !== null && l !== undefined && (problems === null || problems.length > 0));
  return (
    <section className="match-deck-switch">
      <p className="muted small">
        Your deck: <strong>{m.yourDeck ?? "your deck"}</strong>. Edits to it count from the next game.{" "}
        {!open && <button type="button" className="link inline" onClick={() => setOpen(true)}>Change deck</button>}
      </p>
      {open && (
        <div className="panel match-panel">
          {decks === null ? <Loading what="your decks" /> : (
            <>
              <DeckPicker label="Play the next game with" decks={decks} value={deck || null} onChange={setDeck} />
              {mine && <DeckLine deck={mine} />}
              {l && !unchanged && problems === null && mine && <p className="muted small">Checking the deck against the league…</p>}
              {problems && problems.length > 0 && (
                <div className="lobby-violations" role="alert">
                  <p className="small danger-text">This deck doesn't pass the league's deck check:</p>
                  <ul className="small">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
                </div>
              )}
              <p className="muted small">{m.league ? "" : "It must fit the match's ban list. "}Your opponent isn't told.</p>
            </>
          )}
          <div className="match-actions">
            <button type="button" className="primary" disabled={busy || blocked}
              onClick={() => void act(async () => { const v = await matchApi.changeDeck(m.code, deck); setOpen(false); return v; })}>
              Use this deck
            </button>
            <button type="button" className="ghost" disabled={busy} onClick={() => { setOpen(false); setDeck(m.yourDeckId ?? ""); }}>Cancel</button>
          </div>
        </div>
      )}
    </section>
  );
}

/** Someone with the link: choose a deck and join. */
function JoinForm({ m, busy, act }: { m: MatchView; busy: boolean; act: Act }) {
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [deck, setDeck] = useState("");
  useEffect(() => {
    // The deck you last duelled with (YGO-299, as in the lobbies, YGO-159): an invite's link lands here.
    Promise.all([duelApi.practiceDecks(), duelApi.recentDecks().catch(() => [] as string[])]).then(([list, recent]) => {
      setDecks(list);
      const chosen = lastUsed(list, recent);
      if (chosen) setDeck(chosen.id);
    }).catch(() => setDecks([]));
  }, []);
  const mine = decks?.find((d) => d.id === deck);
  return (
    <section className="panel match-panel">
      <h2>Join the match</h2>
      <p>{m.host.name} wants to duel. Choose one of your decks: it's checked against the match's rules when you join.</p>
      {decks === null ? <Loading what="your decks" />
        : decks.length === 0 ? (
          <p className="muted">You need a deck to duel: build one in <Link to="/decks">Decks</Link>, or draft one in a <Link to="/gauntlets">Gauntlet</Link>.</p>
        ) : (
          <>
            <DeckPicker label="Your deck" decks={decks} value={deck || null} onChange={setDeck} />
            {mine && <DeckLine deck={mine} />}
            <div className="match-actions">
              <button type="button" className="primary" disabled={busy || !mine || mine.cards === 0}
                onClick={() => void act(() => matchApi.join(m.code, deck))}>
                {busy ? "Joining…" : "Join the match"}
              </button>
            </div>
          </>
        )}
    </section>
  );
}

/**
 * Deciding who goes first in the next game: rock-paper-scissors or the host's call of a coin, whose winner chooses to go
 * first or second; or in later games the last game's loser chooses.
 */
function Deciding({ m, you, other, busy, act }: { m: MatchView; you: number; other: MatchPerson; busy: boolean; act: Act }) {
  const confirm = useConfirm();
  const d = m.decision!;
  const game = m.games.length + 1;
  const players = [m.host, m.guest!];
  // The hands or the coin show once, then the choice: choosing while the coin still spins would spoil it.
  const revealing = useReveal(revealKey(m.code, game), d.chooser !== null && d.method !== "CHOICE");
  // A tie comes down like any other round (YGO-260: it used to go straight back to the buttons, easy to miss).
  const tie = d.method === "RPS" && d.chooser === null && d.yours === null ? d.ties[d.ties.length - 1] : undefined;
  const tieRevealing = useReveal(`${revealKey(m.code, game)}-tie-${d.ties.length}`, tie !== undefined);
  const forfeit = (
    <button type="button" className="ghost" disabled={busy} onClick={async () => {
      if (await confirm({ title: "Forfeit the match?", message: `${other.name} wins it.`, confirmLabel: "Forfeit the match", danger: true }))
        void act(() => matchApi.forfeit(m.code));
    }}>Forfeit the match</button>
  );
  /** Go first or second, under the reveal (centred, which already said who won) or with {@code why}. */
  const choose = (why?: string) => (
    <div className={why ? "match-choose" : "match-choose center"}>
      {d.chooser === you ? (
        <>
          <p>{why ? `${why}: go first or second?` : "Go first or second?"}</p>
          <div className="match-actions">
            <button type="button" className="primary" disabled={busy} onClick={() => void act(() => matchApi.choose(m.code, true))}>Go first</button>
            <button type="button" disabled={busy} onClick={() => void act(() => matchApi.choose(m.code, false))}>Go second</button>
          </div>
        </>
      ) : <p className="muted">Waiting for {other.name} to choose who goes first.</p>}
    </div>
  );

  let body;
  if (d.first !== null) {
    // Decided but not started: a coin tossed before the winner chose (this page's first version).
    body = (
      <>
        <h2>Game {game}</h2>
        <p><strong>{players[d.first].name}</strong> goes first.</p>
        <div className="match-actions">
          <button type="button" className="primary" disabled={busy} onClick={() => void act(() => matchApi.start(m.code))}>Start the game</button>
        </div>
      </>
    );
  } else if (d.method === "RPS" && d.chooser === null) {
    body = (
      <>
        <h2>Game {game}: rock-paper-scissors</h2>
        <p>The winner chooses who goes first.</p>
        {tie && tieRevealing ? (
          <>
            <Hands m={m} host={tie.host} guest={tie.guest} won={null} />
            <p className="match-reveal-result"><strong>A tie</strong>: you both played {handOf(tie.host).label.toLowerCase()}. Play again.</p>
          </>
        ) : <>
        {d.ties.map((t, i) => (
          <p key={i} className={i === d.ties.length - 1 ? "rps-tie" : "muted small"}>
            Round {i + 1} was a tie: you both played {handOf(t.host).label.toLowerCase()}. {i === d.ties.length - 1 ? "Play again." : ""}
          </p>
        ))}
        {d.yours === null ? (
          <div className="rps-buttons">
            {HANDS.map((h) => (
              <button key={h.hand} type="button" className="rps-button" disabled={busy}
                onClick={() => void act(() => matchApi.play(m.code, h.hand))}>
                <RpsIcon hand={h.hand} />{h.label}
              </button>
            ))}
            <button type="button" className="ghost" disabled={busy}
              onClick={() => void act(() => matchApi.play(m.code, HANDS[Math.floor(Math.random() * 3)].hand))}>
              Random
            </button>
          </div>
        ) : (
          <p className="rps-played">
            <RpsIcon hand={d.yours} className="rps-icon sm" />
            <span>You played <strong>{handOf(d.yours).label.toLowerCase()}</strong>.{" "}
              {d.opponentPlayed ? `${other.name} has played too.` : `Waiting for ${other.name}…`}</span>
          </p>
        )}
        {d.yours === null && <p className="muted small">{d.opponentPlayed ? `${other.name} has played.` : `${other.name} hasn't played yet.`}</p>}
        </>}
      </>
    );
  } else if (d.method === "RPS") {
    const winner = players[d.chooser!];
    body = (
      <>
        <h2>Game {game}: rock-paper-scissors</h2>
        <Hands m={m} host={d.host!} guest={d.guest!} won={d.chooser} />
        <p className="match-reveal-result"><strong>{d.chooser === you ? "You" : winner.name}</strong> won.</p>
        {!revealing && choose()}
      </>
    );
  } else if (d.method === "COIN" && d.heads === null) {
    body = you === 0 ? (
      <>
        <h2>Game {game}: coin toss</h2>
        <p>Call it: if the coin lands your way, you choose who goes first.</p>
        <div className="match-actions">
          <button type="button" className="coin-call" disabled={busy} onClick={() => void act(() => matchApi.call(m.code, true))}>
            <span className="duel-toss-item heads" aria-hidden="true">H</span>Heads
          </button>
          <button type="button" className="coin-call" disabled={busy} onClick={() => void act(() => matchApi.call(m.code, false))}>
            <span className="duel-toss-item tails" aria-hidden="true">T</span>Tails
          </button>
        </div>
      </>
    ) : (
      <>
        <h2>Game {game}: coin toss</h2>
        <p>Waiting for {other.name} to call the coin. If it lands their way, they choose who goes first; if not, you do.</p>
      </>
    );
  } else if (d.method === "COIN") {
    body = (
      <>
        <h2>Game {game}: coin toss</h2>
        <Coin m={m} d={d} you={you} />
        {!revealing && choose()}
      </>
    );
  } else {
    body = (
      <>
        <h2>Game {game}: {d.chooser === you ? "you choose" : `${other.name} chooses`}</h2>
        {d.chooser === you ? choose("You lost the last game, so you choose")
          : <p>Waiting for {other.name} to choose who goes first (they lost the last game).</p>}
      </>
    );
  }
  return (
    <section className="panel match-panel">
      {body}
      <div className="match-actions match-forfeit">{forfeit}</div>
    </section>
  );
}

/** Where a page remembers it has shown who won a game's hands or toss, so the animation plays once per browser tab. */
function revealKey(code: string, game: number) {
  return `match-reveal-${code}-${game}`;
}

function seen(key: string): boolean {
  try { return sessionStorage.getItem(key) !== null; } catch { return true; }
}

/**
 * True while a reveal (the hands, the coin) plays for the first time: {@code REVEAL_MS} from when {@code on} first
 * holds, then false for good (also on a reload).
 */
function useReveal(key: string, on: boolean): boolean {
  const [revealing, setRevealing] = useState(() => on && !seen(key));
  useEffect(() => {
    if (!on || seen(key)) { setRevealing(false); return; }
    setRevealing(true);
    const t = setTimeout(() => {
      try { sessionStorage.setItem(key, "1"); } catch { /* fine */ }
      setRevealing(false);
    }, REVEAL_MS);
    return () => clearTimeout(t);
  }, [key, on]);
  return revealing;
}

/**
 * A game is on. The first time this page sees it, the duel opens by itself: straight after showing who won the hands or
 * the toss, if this page didn't show it yet (the winner chose between two looks of the other player's page). After that,
 * a button to it.
 */
function Playing({ m, onGo, onDeleted }: { m: MatchView; onGo: () => void; onDeleted: (left: MatchView | null) => void }) {
  const deleteGame = useDeleteGame(m, onDeleted);
  const openKey = `match-open-${m.duelId}`;
  const game = m.games.length;
  const d = m.decision;
  const [opening] = useState(() => !seen(openKey));
  const [showReveal] = useState(() => opening && d !== null && d.method !== "CHOICE" && d.chooser !== null
    && !seen(revealKey(m.code, game)));
  const go = useRef(onGo);
  go.current = onGo;
  useEffect(() => {
    if (!opening) return;
    // Marked as opened only when the duel opens, so a page drawn afresh mid-reveal shows it again rather than stopping.
    const t = setTimeout(() => {
      try {
        sessionStorage.setItem(openKey, "1");
        sessionStorage.setItem(revealKey(m.code, game), "1");
      } catch { /* fine */ }
      go.current();
    }, showReveal ? REVEAL_MS + 1200 : 1200);
    return () => clearTimeout(t);
  }, [opening, showReveal, openKey, m.code, game]);
  const players = [m.host, m.guest!];
  const first = d?.first != null ? players[d.first] : null;
  const firstLine = first && (
    <p className={showReveal ? "match-reveal-result" : undefined}>
      <strong>{first.name}</strong> goes first{d && d.chooser !== null && d.method !== "CHOICE" && d.chooser !== d.first
        ? ` (${players[d.chooser].name} chose to go second)` : ""}.
    </p>
  );
  return (
    <section className="panel match-panel">
      <h2>Game {game}</h2>
      {showReveal && d?.method === "RPS" && <Hands m={m} host={d.host!} guest={d.guest!} won={d.chooser} />}
      {showReveal && d?.method === "COIN" && <Coin m={m} d={d} you={m.you} />}
      {firstLine}
      {opening ? <p className="muted">Opening the duel…</p> : (
        <div className="match-actions">
          <button type="button" className="primary" onClick={onGo}>Go to the duel</button>
        </div>
      )}
      {/* YGO-269: a casual game left unfinished (say, for another lobby) can go, for both players. */}
      {!opening && canDeleteGame(m) && (
        <p className="match-replay-ask">
          <button type="button" className="ghost sm" onClick={() => void deleteGame()}>Delete game {game}…</button>
        </p>
      )}
    </section>
  );
}

/** Both hands of a round, coming down together: the winner's lights up, or for a tie ({@code won} null) neither fades. */
function Hands({ m, host, guest, won }: { m: MatchView; host: Hand; guest: Hand; won: number | null }) {
  return (
    <div className={`rps-reveal${won === null ? " tie" : ""}`} style={{ "--reveal-ms": `${REVEAL_MS}ms` } as CSSProperties}>
      <span className={`rps-reveal-side${won === 0 ? " won" : ""}`}>
        <RpsIcon hand={host} />{m.host.name}
      </span>
      <span className="muted">vs</span>
      <span className={`rps-reveal-side${won === 1 ? " won" : ""}`}>
        <RpsIcon hand={guest} />{m.guest!.name}
      </span>
    </div>
  );
}

/** The coin, spinning before it shows its side (the duel's own coin, YGO-116), and who won the toss. */
function Coin({ m, d, you }: { m: MatchView; d: MatchDecision; you: number | null }) {
  const heads = d.heads!;
  const call = d.call ?? true;   // tossed before the host called: heads
  const hostWon = call === heads;
  const winner = hostWon ? (you === 0 ? "you" : m.host.name) : (you === 1 ? "you" : m.guest!.name);
  return (
    <div className="match-coin" style={{ "--toss-ms": `${REVEAL_MS}ms` } as CSSProperties}>
      <span className="muted small">{you === 0 ? "You" : m.host.name} called {call ? "heads" : "tails"}</span>
      <span className={`duel-toss-item ${heads ? "heads" : "tails"}`}>{heads ? "Heads" : "Tails"}</span>
      <span className="match-coin-result">{heads ? "Heads" : "Tails"}: {winner} won the toss</span>
    </div>
  );
}

/**
 * The match is over: who won, and "Play again" (YGO-149), which challenges the same opponent with the same decks and
 * rules. Once either player asked, both get a link to that match instead.
 */
function Finished({ m, busy, act, onGo }: { m: MatchView; busy: boolean; act: Act; onGo: (code: string) => void }) {
  const players = [m.host, m.guest!];
  const winner = m.winner === null ? null : players[m.winner];
  const other = m.you === 0 ? m.guest! : m.host;
  const heading = m.expired ? "Match closed" : m.winner === m.you ? "You won the match" : winner ? `${winner.name} won the match` : "Match over";
  return (
    <section className="panel match-panel">
      <h2>{heading}</h2>
      {m.forfeitedBy !== null && <p className="muted">{m.forfeitedBy === m.you ? "You" : players[m.forfeitedBy].name} forfeited.</p>}
      {m.expired && (
        <p className="muted">
          {m.gameDeletedBy != null
            ? `${m.gameDeletedBy === m.you ? "You" : players[m.gameDeletedBy].name} deleted game ${m.games.length + 1} before it finished, so the match closed with no winner.`
            : "No game was played in 7 days, so it closed with no winner."}
        </p>
      )}
      {m.gauntlet && (
        <p className="muted small">
          {m.games.length === 1 ? "The game is" : "The games are"} in <Link to={`/gauntlets/${m.gauntlet.id}`}>{m.gauntlet.name}</Link>'s results.
        </p>
      )}
      {m.league && (
        <div className="match-actions">
          <Link to={scheduleLink(m)} className="button primary">The result in {m.league.league}</Link>
        </div>
      )}
      {m.you !== null && !m.league && (
        <div className="match-actions">
          {m.rematch ? (
            <Link to={`/duels/match/${m.rematch}`} className="button primary">Go to the rematch</Link>
          ) : (
            <button type="button" className="primary" disabled={busy} onClick={() => void (async () => {
              try {
                onGo((await matchApi.rematch(m.code)).code);
              } catch (e) {
                await act(() => Promise.reject(e));
              }
            })()}>Play {other.name} again</button>
          )}
          <Link to={m.gauntlet ? `/gauntlets/${m.gauntlet.id}` : "/duels/players"} className="button">
            {m.gauntlet ? "Back to the Gauntlet" : "New match"}
          </Link>
        </div>
      )}
    </section>
  );
}

function Games({ m }: { m: MatchView }) {
  const players = [m.host, m.guest!];
  return (
    <section className="match-games">
      <h2>Games</h2>
      <ul className="duel-list">
        {m.games.map((g, i) => {
          const over = g.status === "FINISHED";
          const line = g.replayed ? (over ? `replayed: didn't count (${g.winner === null ? "draw" : `${players[g.winner].name} won`})` : "stopped and replayed")
            : g.status === "VOID" ? "couldn't go on: replayed"
            : !over ? "in progress"
            : g.winner === null ? `draw${g.reason && g.reason !== "DRAW" ? ` (${REASON[g.reason]})` : ""}`
            : `${g.winner === m.you ? "you" : players[g.winner].name} won${g.reason
              ? ` (${lostBy(g.reason, 1 - g.winner === m.you ? "you" : players[1 - g.winner].name)})` : ""}`;
          return (
            <li key={g.duelId} className="duel-list-item">
              <div><strong>Game {i + 1}</strong><span className="muted"> · {line}</span></div>
              <div className="duel-row-actions">
                {!over && g.status === "ACTIVE" && m.you !== null && <Link to={`/duels/${g.duelId}`} className="button sm primary">Go to the duel</Link>}
                {over && m.you !== null && <Link to={`/duels/${g.duelId}/replay`} className="button sm">Watch replay</Link>}
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
