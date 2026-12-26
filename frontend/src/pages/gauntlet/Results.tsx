import { type ReactNode, useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { matchApi } from "../../api/duel";
import { apiDelete, apiGet, apiPost, apiPut, type GauntletMatch, type GauntletPlayerRef, type GauntletRating, type GauntletResults } from "../../api/client";
import { useConfirm, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import { RATING_INFO } from "./ratingInfo";
import PlayerAvatar from "../../components/PlayerAvatar";
import PlayerLink from "../../components/PlayerLink";
import Select from "../../components/Select";

// Gauntlet results (YGO-76). Any two players whose decks are done record the games they play, a sitting at a time (YGO-78:
// any number of games, no best-of); one reports, the other confirms with one press (from the callout at the top of the
// Gauntlet page, the Results list, or Home), and a report nobody answers confirms itself after 3 days. The creator can
// correct or remove any result. Each confirmed result moves both players' ladder ratings (YGO-78), shown beside it.
// YGO-149: games are played in the app instead. "Duel" challenges another player, and each game is recorded by itself
// as it ends; reporting by hand stays, tucked away, for games played elsewhere (Dueling Nexus, another sim).
// YGO-212: a Gauntlet can have bots. You duel them from here (a practice duel against its deck); its games are listed
// but never count for standings, the ladder or card stats.

/** The Results section's data, refetched every 20 s while the tab is visible (no live push yet). */
export function useGauntletResults(gauntletId: string, enabled: boolean) {
  const [data, setData] = useState<GauntletResults | null>(null);
  const [error, setError] = useState<string | null>(null);
  const reload = useCallback(() => {
    apiGet<GauntletResults>(`/gauntlets/${gauntletId}/results`).then((r) => { setData(r); setError(null); }).catch((e: Error) => setError(e.message));
  }, [gauntletId]);
  useEffect(() => {
    if (!enabled) return;
    reload();
    const timer = window.setInterval(() => { if (document.visibilityState === "visible") reload(); }, 20_000);
    return () => window.clearInterval(timer);
  }, [enabled, reload]);
  return { data, error, reload, set: setData };
}

/** "Bob 2–1 you" / "You 2–1 Bob" / "Alice 2–1 Bob": the score from the viewer's side when they played. */
export function scoreLine(m: GauntletMatch): string {
  const name = (p: GauntletPlayerRef) => (p.you ? "you" : p.name);
  if (m.b.you) return `You ${m.gamesB}–${m.gamesA} ${m.a.name}`;
  const a = name(m.a);
  return `${a.charAt(0).toUpperCase() + a.slice(1)} ${m.gamesA}–${m.gamesB} ${m.b.name}`;
}

/** A ladder rating, with a ? while it's provisional. */
export function RatingTag({ rating, provisionalGames = 10 }: { rating?: GauntletRating | null; provisionalGames?: number }) {
  if (!rating) return null;
  return (
    <span className={`rating-tag${rating.provisional ? " provisional" : ""}`}
          title={rating.provisional ? `Ladder rating, provisional until ${provisionalGames} games (${rating.games} so far)` : `Ladder rating, ${rating.games} games`}>
      {rating.rating}{rating.provisional && <span className="rating-q">?</span>}
    </span>
  );
}

/** "+12" / "−12". */
function signed(n: number): string {
  return n > 0 ? `+${n}` : n < 0 ? `−${-n}` : "±0";
}

function when(iso: string): string {
  return new Date(iso).toLocaleString(undefined, { weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });
}

type Results = ReturnType<typeof useGauntletResults>;

/** Results waiting for you, at the top of the Gauntlet page: one press to confirm. */
export function WaitingForYou({ gauntletId, results, onDispute }: { gauntletId: string; results: Results; onDispute: (matchId: string) => void }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const waiting = results.data?.matches.filter((m) => m.canConfirm) ?? [];
  if (waiting.length === 0) return null;
  const confirm = async (m: GauntletMatch) => {
    setBusy(true);
    try {
      results.set(await apiPost<GauntletResults>(`/gauntlets/${gauntletId}/matches/${m.id}/confirm`));
      toast("Result confirmed.", "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };
  return (
    <ul className="results-waiting">
      {waiting.map((m) => (
        <li key={m.id} className="panel invite-callout">
          <div>
            <strong>{m.reportedBy} reported a result: {scoreLine(m)}</strong>
            <p className="muted small">Confirm it if it's right. If nobody answers, it counts from {when(m.autoConfirmAt!)}.</p>
          </div>
          <div className="row-actions">
            <button className="primary" disabled={busy} onClick={() => void confirm(m)}>Confirm</button>
            <button className="ghost" disabled={busy} onClick={() => onDispute(m.id)}>Dispute</button>
          </div>
        </li>
      ))}
    </ul>
  );
}

/** Which match is being edited, and how: reporting it again, disputing it, or the creator correcting it. */
type Editing = { matchId: string; mode: "report" | "correct" | "dispute" } | null;

export function ResultsSection({ gauntletId, results, editing, setEditing }: {
  gauntletId: string; results: Results; editing: Editing; setEditing: (e: Editing) => void;
}) {
  const r = results.data;
  const toast = useToast();
  const confirmDialog = useConfirm();
  const [busy, setBusy] = useState(false);

  if (results.error && !r) return <p className="bad small">Couldn't load the results ({results.error})</p>;
  if (!r) return null;

  /** Runs a change; the response is the section as it now stands. */
  const act = async (call: () => Promise<GauntletResults | void>, done?: string) => {
    setBusy(true);
    try {
      const next = await call();
      if (next) results.set(next);
      else results.reload();
      setEditing(null);
      if (done) toast(done, "good");
      return true;
    } catch (e) {
      toast((e as Error).message, "bad");
      return false;
    } finally {
      setBusy(false);
    }
  };
  const base = `/gauntlets/${gauntletId}/matches`;
  const remove = async (m: GauntletMatch) => {
    if (!(await confirmDialog({ title: "Remove this match?", message: <>{scoreLine(m)} won't count any more. Its history is kept.</>, confirmLabel: "Remove match", danger: true }))) return;
    await act(() => apiDelete(`${base}/${m.id}`), "Match removed.");
  };
  // Games against the bot (YGO-212) aren't in the standings, so they don't show the table either.
  const showStandings = r.matches.some((m) => m.status === "CONFIRMED" && !m.againstBot);

  return (
    <section className="panel gauntlet-results" id="results">
      <h2>
        Results
        <InfoTip label="How results work">
          Duel another player here: each game counts as soon as it ends, as many as you like. Leaving a game or forfeiting
          a match counts as a loss. Every game counts for the ladder rating (on the Stats page): beating a stronger player,
          or winning with a weaker deck, gains more.
        </InfoTip>
      </h2>

      {(r.bots?.length ?? 0) > 0 && <BotPanel gauntletId={gauntletId} bots={r.bots!} cant={r.cantDuelBot ?? null} />}

      {r.cantReport ? <p className="muted small">{r.cantReport}</p> : (
        <>
          <DuelPanel gauntletId={gauntletId} opponents={r.opponents} />
          <ReportElsewhere>
            <RecordForm maxGames={r.maxGames} opponents={r.opponents} busy={busy}
                        onRecord={(opponentId, yourGames, theirGames) => act(() => apiPost<GauntletResults>(base, { opponentId, yourGames, theirGames }), "Result recorded. Your opponent confirms it.")} />
          </ReportElsewhere>
        </>
      )}

      {showStandings && (
        <div className="table-scroll">
          <table className="standings results-standings">
            <thead>
              <tr><th>#</th><th>Player</th><th>Won<InfoTip label="About Won and Lost">Games won and lost in this Gauntlet, in confirmed results.</InfoTip></th><th>Lost</th>
                <th>Rating<InfoTip label="About Rating">{RATING_INFO}</InfoTip></th></tr>
            </thead>
            <tbody>
              {r.standings.map((s, i) => (
                <tr key={s.player.playerId} className={s.player.you ? "mine" : undefined}>
                  <td>{i + 1}</td>
                  <td className="standings-player">
                    <PlayerAvatar name={s.player.name} passcode={s.player.avatarPasscode} size="sm" />
                    <PlayerLink userId={s.player.userId} name={s.player.name} />{s.player.you && <span className="badge you">you</span>}
                  </td>
                  <td><strong>{s.gamesWon}</strong></td><td>{s.gamesLost}</td><td><RatingTag rating={s.rating} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {r.matches.length > 0 && (
        <ul className="match-list">
          {r.matches.map((m) => (
            <li key={m.id} className={m.canConfirm ? "waiting" : undefined}>
              <div className="match-line">
                <span className="match-score">{scoreLine(m)}</span>
                <MatchStatus m={m} />
                {m.againstBot && <span className="muted small" title="Games against the bot don't count for standings, the ladder rating or card stats">not counted</span>}
                {m.walkover && <span className="muted small" title="Won without being played out: not in card stats">walkover</span>}
                {m.replay && <Link to={`/duels/${m.replay}/replay`} className="small">Replay</Link>}
                {m.changeA !== null && (
                  <span className="small rating-change" title="How much it moved each player's ladder rating">
                    {m.b.you ? `you ${signed(-m.changeA)}, ${m.a.name} ${signed(m.changeA)}`
                      : `${m.a.you ? "you" : m.a.name} ${signed(m.changeA)}, ${m.b.name} ${signed(-m.changeA)}`}
                  </span>
                )}
                {(m.scoreA !== null || m.scoreB !== null) && (
                  <span className="muted small" title="Each deck's score when the match was reported">
                    {/* In the score line's order: yours first when you played. */}
                    decks {(m.b.you ? m.scoreB : m.scoreA)?.toFixed(1) ?? "–"} v {(m.b.you ? m.scoreA : m.scoreB)?.toFixed(1) ?? "–"}
                  </span>
                )}
              </div>
              {m.status === "DISPUTED" && m.disputeNote && <p className="small dispute-note">“{m.disputeNote}”</p>}
              {editing?.matchId === m.id ? (
                editing.mode === "dispute" ? (
                  <DisputeForm busy={busy} onCancel={() => setEditing(null)}
                               onSend={(note) => act(() => apiPost<GauntletResults>(`${base}/${m.id}/dispute`, { note }), "Disputed. Report it again together, or ask the creator.")} />
                ) : (
                  <ScoreEditor m={m} mode={editing.mode} busy={busy} onCancel={() => setEditing(null)}
                               onSave={(x, y) => editing.mode === "correct"
                                 ? act(() => apiPut<GauntletResults>(`${base}/${m.id}`, { gamesA: x, gamesB: y }), "Result corrected.")
                                 : act(() => apiPost<GauntletResults>(`${base}/${m.id}/report`, { yourGames: x, theirGames: y }), "Reported again. Your opponent confirms it.")} />
                )
              ) : (m.canConfirm || m.canDispute || m.canWithdraw || m.canReport || m.canCorrect) && (
                <div className="row-actions">
                  {m.canConfirm && <button className="primary sm" disabled={busy} onClick={() => void act(() => apiPost<GauntletResults>(`${base}/${m.id}/confirm`), "Result confirmed.")}>Confirm</button>}
                  {m.canDispute && <button className="ghost sm" disabled={busy} onClick={() => setEditing({ matchId: m.id, mode: "dispute" })}>Dispute</button>}
                  {m.canReport && <button className="ghost sm" disabled={busy} onClick={() => setEditing({ matchId: m.id, mode: "report" })}>{m.status === "DISPUTED" ? "Report again" : "Change"}</button>}
                  {m.canWithdraw && <button className="ghost sm" disabled={busy} onClick={() => void act(() => apiPost<GauntletResults>(`${base}/${m.id}/withdraw`), "Report withdrawn.")}>Withdraw</button>}
                  {m.canCorrect && <button className="ghost sm" disabled={busy} onClick={() => setEditing({ matchId: m.id, mode: "correct" })}>{m.status === "DISPUTED" ? "Settle" : "Correct"}</button>}
                  {m.canCorrect && <button className="ghost sm danger-text" disabled={busy} onClick={() => void remove(m)}>Remove</button>}
                </div>
              )}
            </li>
          ))}
        </ul>
      )}

      {r.notPlayed.length > 0 && (
        <p className="muted small not-played">
          Not played yet: {r.notPlayed.map(([x, y]) => `${x.you ? "you" : x.name} v ${y.you ? "you" : y.name}`).join(", ")}
        </p>
      )}
    </section>
  );
}

function MatchStatus({ m }: { m: GauntletMatch }) {
  const waitingOn = m.a.name === m.reportedBy ? m.b : m.a;
  switch (m.status) {
    case "PENDING":
      return <span className="badge status-open" title={m.autoConfirmAt ? `Counts from ${when(m.autoConfirmAt)} if nobody answers` : undefined}>
        {waitingOn.you ? "Waiting for you" : `Waiting for ${waitingOn.name}`}
      </span>;
    case "DISPUTED":
      return <span className="badge bad">Disputed{m.disputedBy ? ` by ${m.disputedBy}` : ""}</span>;
    default:
      if (m.inApp && !m.byOwner) return <span className="badge good" title="Played in the app: it counted as it ended">Played here</span>;
      return <span className="badge good">{m.byOwner ? "Set by the creator" : m.autoConfirmed ? "Confirmed (no answer)" : "Confirmed"}</span>;
  }
}

/**
 * Challenge another player whose deck is done (YGO-149): a Duel button each. Best of 1 unless "Match format" asks for a
 * best of 3. The challenge opens its match page, where you wait for them to accept.
 */
function DuelPanel({ gauntletId, opponents }: { gauntletId: string; opponents: GauntletPlayerRef[] }) {
  const navigate = useNavigate();
  const toast = useToast();
  const [bestOf3, setBestOf3] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const duel = async (o: GauntletPlayerRef) => {
    setBusy(o.playerId);
    try {
      const m = await matchApi.challenge(gauntletId, o.playerId, { bestOf: bestOf3 ? 3 : 1 });
      // They'd challenged you first (YGO-260): you land in their challenge, under its rules.
      if (m.you === 1) toast(`${m.host.name} challenged you first: here's their challenge`, "good");
      navigate(`/duels/match/${m.code}`);
    } catch (e) {
      toast((e as Error).message, "bad");
      setBusy(null);
    }
  };
  return (
    <div className="gauntlet-duel">
      <div className="gauntlet-duel-head">
        <strong className="small">Duel</strong>
        <label className="check small">
          <input type="checkbox" checked={bestOf3} onChange={(e) => setBestOf3(e.target.checked)} />
          Match format: best of 3
        </label>
      </div>
      <ul className="gauntlet-duel-list">
        {opponents.map((o) => (
          <li key={o.playerId}>
            <PlayerAvatar name={o.name} passcode={o.avatarPasscode} size="sm" />
            <span className="gauntlet-duel-name">{o.name}</span>
            <button type="button" className="sm" disabled={busy !== null} onClick={() => void duel(o)}>
              {busy === o.playerId ? "Challenging…" : "Duel"}
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * Duel one of the Gauntlet's bots (YGO-212): a practice duel, your deck against its, that records itself in the list as it
 * ends. It plays at once: no challenge to accept.
 */
function BotPanel({ gauntletId, bots, cant }: { gauntletId: string; bots: GauntletPlayerRef[]; cant: string | null }) {
  const navigate = useNavigate();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  const [hardBot, setHardBot] = useState(false);   // YGO-263
  const duel = async (bot: GauntletPlayerRef) => {
    setBusy(bot.playerId);
    try {
      const { id } = await apiPost<{ id: string }>(`/gauntlets/${gauntletId}/bot-duel`, { botId: bot.playerId, hardBot });
      navigate(`/duels/${id}`);
    } catch (e) {
      toast((e as Error).message, "bad");
      setBusy(null);
    }
  };
  return (
    <div className="gauntlet-duel">
      <div className="gauntlet-duel-head">
        <strong className="small">Practice</strong>
        <InfoTip label="Bots">
          Each bot drafted its deck as it joined. Games against bots are listed below but don't count for standings, the
          ladder rating or card stats. Add more bots from the Players list.
        </InfoTip>
        <label className="check small" title="It plays its options out before choosing: its turns can take several seconds.">
          <input type="checkbox" checked={hardBot} onChange={(e) => setHardBot(e.target.checked)} />
          Hard bot
        </label>
        <InfoTip label="Hard bot">
          The hard bot plays each of its options out a few times before choosing, so it thinks for several seconds on its
          turns. It knows your decklist, as every bot does, but never your hand or the order of your deck.
        </InfoTip>
      </div>
      <ul className="gauntlet-duel-list">
        {bots.map((b) => (
          <li key={b.playerId}>
            <PlayerAvatar name={b.name} passcode={b.avatarPasscode} size="sm" />
            <span className="gauntlet-duel-name">{b.name}</span>
            <button type="button" className="sm" disabled={busy !== null || cant !== null} title={cant ?? undefined} onClick={() => void duel(b)}>
              {busy === b.playerId ? "Starting…" : "Duel"}
            </button>
          </li>
        ))}
      </ul>
      {cant && <p className="muted small">{cant}</p>}
    </div>
  );
}

/** Reporting by hand, for games played outside the app: closed until asked for. */
function ReportElsewhere({ children }: { children: ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <p className="report-elsewhere-toggle">
        {/* A plain button (ux-guidelines: other actions), not ghost: it should read as a button, yet not as required. */}
        <button type="button" className="sm" aria-expanded={open} onClick={() => setOpen(!open)}>
          {open ? "Hide the report form" : "Report a result from elsewhere"}
        </button>
        <InfoTip label="Games played outside the app">
          For games played somewhere else, such as Dueling Nexus or another duel sim. Choose your opponent and how many games
          each of you won; they confirm it (or dispute it), and if nobody answers it counts after 3 days. Games played here
          count by themselves.
        </InfoTip>
      </p>
      {open && children}
    </>
  );
}

/** Whether a sitting's score works (as the backend checks it): 1 to maxGames games in all. */
function scoreProblem(x: number, y: number, maxGames: number): string | null {
  if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || y < 0) return "Enter the games each of you won";
  if (x + y === 0) return "Enter the games each of you won";
  if (x + y > maxGames) return `Record at most ${maxGames} games at a time`;
  return null;
}

function outcome(x: number, y: number): string {
  return `You won ${x} of ${x + y === 1 ? "1 game" : `${x + y} games`}`;
}

/** A small number box for games won. */
function GamesInput({ value, onChange, maxGames, label }: { value: number; onChange: (n: number) => void; maxGames: number; label: string }) {
  return <input type="number" className="games-input" min={0} max={maxGames} value={Number.isNaN(value) ? "" : value} aria-label={label}
                onChange={(e) => onChange(e.target.value === "" ? NaN : Number(e.target.value))} />;
}

function RecordForm({ maxGames, opponents, busy, onRecord }: {
  maxGames: number; opponents: GauntletPlayerRef[]; busy: boolean; onRecord: (opponentId: string, yours: number, theirs: number) => Promise<boolean>;
}) {
  const [opponent, setOpponent] = useState(opponents.length === 1 ? opponents[0].playerId : "");
  const [yours, setYours] = useState(1);
  const [theirs, setTheirs] = useState(0);
  useEffect(() => { if (opponents.length === 1) setOpponent(opponents[0].playerId); }, [opponents]);
  const problem = scoreProblem(yours, theirs, maxGames);
  const name = opponents.find((o) => o.playerId === opponent)?.name;
  return (
    <form className="record-form" onSubmit={(e) => {
      e.preventDefault();
      if (opponent && !problem) void onRecord(opponent, yours, theirs).then((ok) => { if (ok) { setYours(1); setTheirs(0); } });
    }}>
      <strong className="small">Record games</strong>
      <label>
        <span className="muted small">Against</span>
        <Select value={opponent} onChange={setOpponent} placeholder="Choose…"
                options={opponents.map((o) => ({ value: String(o.playerId), label: o.name }))} />
      </label>
      <label>
        <span className="muted small">You won</span>
        <GamesInput value={yours} onChange={setYours} maxGames={maxGames} label="Games you won" />
      </label>
      <label>
        <span className="muted small">{name ? `${name} won` : "They won"}</span>
        <GamesInput value={theirs} onChange={setTheirs} maxGames={maxGames} label="Games they won" />
      </label>
      <button className="primary" disabled={busy || !opponent || !!problem}>Record result</button>
      <span className={`small ${problem ? "bad" : "muted"}`}>{problem ?? (opponent ? outcome(yours, theirs) : "")}</span>
    </form>
  );
}

/** Reporting a match again (scores from your side) or, for the creator, correcting it (scores by player A and B). */
function ScoreEditor({ m, mode, busy, onSave, onCancel }: {
  m: GauntletMatch; mode: "report" | "correct"; busy: boolean; onSave: (x: number, y: number) => void; onCancel: () => void;
}) {
  // From your side when reporting: you first. The creator edits A then B.
  const youAreB = mode === "report" && m.b.you;
  const [x, setX] = useState(youAreB ? m.gamesB : m.gamesA);
  const [y, setY] = useState(youAreB ? m.gamesA : m.gamesB);
  const first = mode === "report" ? "You" : m.a.name;
  const second = mode === "report" ? (youAreB ? m.a.name : m.b.name) : m.b.name;
  const problem = scoreProblem(x, y, 20);
  return (
    <form className="record-form inline" onSubmit={(e) => { e.preventDefault(); if (!problem) onSave(x, y); }}>
      <label><span className="muted small">{first} won</span>
        <GamesInput value={x} onChange={setX} maxGames={20} label={`Games ${first} won`} />
      </label>
      <label><span className="muted small">{second} won</span>
        <GamesInput value={y} onChange={setY} maxGames={20} label={`Games ${second} won`} />
      </label>
      <button className="primary sm" disabled={busy || !!problem}>{mode === "correct" ? "Save as final" : "Report"}</button>
      <button type="button" className="ghost sm" onClick={onCancel}>Cancel</button>
      {problem && <span className="small bad">{problem}</span>}
    </form>
  );
}

function DisputeForm({ busy, onSend, onCancel }: { busy: boolean; onSend: (note: string) => void; onCancel: () => void }) {
  const [note, setNote] = useState("");
  return (
    <form className="record-form inline" onSubmit={(e) => { e.preventDefault(); onSend(note); }}>
      <input value={note} maxLength={500} autoFocus placeholder="What's wrong? (optional)" aria-label="Why you dispute it" onChange={(e) => setNote(e.target.value)} />
      <button className="sm danger" disabled={busy}>Dispute</button>
      <button type="button" className="ghost sm" onClick={onCancel}>Cancel</button>
    </form>
  );
}
