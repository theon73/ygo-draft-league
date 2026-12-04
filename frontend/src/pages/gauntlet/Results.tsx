import { useCallback, useEffect, useState } from "react";
import { apiDelete, apiGet, apiPost, apiPut, type GauntletMatch, type GauntletPlayerRef, type GauntletResults } from "../../api/client";
import { useConfirm, useToast } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import PlayerAvatar from "../../components/PlayerAvatar";

// Gauntlet results (YGO-76). Any two players whose decks are done record the matches they play; one reports, the other
// confirms with one press (from the callout at the top of the Gauntlet page, the Results list, or Home), and a report
// nobody answers confirms itself after 3 days. The creator can correct or remove any result.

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
  const showStandings = r.matches.some((m) => m.status === "CONFIRMED");

  return (
    <section className="panel gauntlet-results" id="results">
      <h2>
        Results <span className="pill">Best of {r.bestOf}</span>
        <InfoTip label="How results work">
          Played a match? Record it here: choose your opponent and the games each of you won. Your opponent confirms it (or
          disputes it if it's wrong); if nobody answers, it counts after {Math.round(r.confirmHours / 24)} days. A disputed
          result doesn't count until one of you reports it again or the Gauntlet's creator settles it. You can play the same
          person more than once.
        </InfoTip>
      </h2>

      {r.cantReport ? <p className="muted small">{r.cantReport}</p>
        : <RecordForm bestOf={r.bestOf} opponents={r.opponents} busy={busy}
                      onRecord={(opponentId, yourGames, theirGames) => act(() => apiPost<GauntletResults>(base, { opponentId, yourGames, theirGames }), "Result recorded. Your opponent confirms it.")} />}

      {showStandings && (
        <div className="table-scroll">
          <table className="standings results-standings">
            <thead>
              <tr><th>#</th><th>Player</th><th title="Matches played">P</th><th title="Wins">W</th><th title="Draws">D</th><th title="Losses">L</th><th title="Games won – games lost">Games</th></tr>
            </thead>
            <tbody>
              {r.standings.map((s, i) => (
                <tr key={s.player.playerId} className={s.player.you ? "mine" : undefined}>
                  <td>{i + 1}</td>
                  <td className="standings-player">
                    <PlayerAvatar name={s.player.name} passcode={s.player.avatarPasscode} size="sm" />
                    {s.player.name}{s.player.you && <span className="badge">you</span>}
                  </td>
                  <td>{s.played}</td><td><strong>{s.wins}</strong></td><td>{s.draws}</td><td>{s.losses}</td><td>{s.gamesWon}–{s.gamesLost}</td>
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
      return <span className="badge good">{m.byOwner ? "Set by the creator" : m.autoConfirmed ? "Confirmed (no answer)" : "Confirmed"}</span>;
  }
}

/** 0 to the majority: the most games one player can win. */
function gameOptions(bestOf: number): number[] {
  return Array.from({ length: Math.floor(bestOf / 2) + 2 }, (_, i) => i);
}

/** Whether a score fits the best-of (as the backend checks it). */
function scoreProblem(x: number, y: number, bestOf: number): string | null {
  const majority = Math.floor(bestOf / 2) + 1;
  if (x === 0 && y === 0) return "Enter the games each player won";
  if (x === majority && y === majority) return `Only one player can reach ${majority}`;
  if (x + y > bestOf) return `A best of ${bestOf} has at most ${bestOf} games`;
  return null;
}

function outcome(x: number, y: number, who = "You"): string {
  return x > y ? `${who} won` : x < y ? `${who} lost` : "A draw";
}

function RecordForm({ bestOf, opponents, busy, onRecord }: {
  bestOf: number; opponents: GauntletPlayerRef[]; busy: boolean; onRecord: (opponentId: string, yours: number, theirs: number) => Promise<boolean>;
}) {
  const [opponent, setOpponent] = useState(opponents.length === 1 ? opponents[0].playerId : "");
  const majority = Math.floor(bestOf / 2) + 1;
  const [yours, setYours] = useState(bestOf === 1 ? 1 : majority);
  const [theirs, setTheirs] = useState(0);
  useEffect(() => { if (opponents.length === 1) setOpponent(opponents[0].playerId); }, [opponents]);
  const problem = scoreProblem(yours, theirs, bestOf);
  const name = opponents.find((o) => o.playerId === opponent)?.name;
  return (
    <form className="record-form" onSubmit={(e) => {
      e.preventDefault();
      if (opponent && !problem) void onRecord(opponent, yours, theirs).then((ok) => { if (ok) { setYours(bestOf === 1 ? 1 : majority); setTheirs(0); } });
    }}>
      <strong className="small">Record a match</strong>
      <label>
        <span className="muted small">Against</span>
        <select value={opponent} onChange={(e) => setOpponent(e.target.value)}>
          {opponents.length !== 1 && <option value="">Choose…</option>}
          {opponents.map((o) => <option key={o.playerId} value={o.playerId}>{o.name}</option>)}
        </select>
      </label>
      <label>
        <span className="muted small">You won</span>
        <select value={yours} onChange={(e) => setYours(Number(e.target.value))}>{gameOptions(bestOf).map((n) => <option key={n}>{n}</option>)}</select>
      </label>
      <label>
        <span className="muted small">{name ? `${name} won` : "They won"}</span>
        <select value={theirs} onChange={(e) => setTheirs(Number(e.target.value))}>{gameOptions(bestOf).map((n) => <option key={n}>{n}</option>)}</select>
      </label>
      <button className="primary" disabled={busy || !opponent || !!problem}>Record result</button>
      <span className={`small ${problem ? "bad" : "muted"}`}>{problem ?? (opponent ? `${outcome(yours, theirs)} ${yours}–${theirs}` : "")}</span>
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
  const problem = scoreProblem(x, y, m.bestOf);
  return (
    <form className="record-form inline" onSubmit={(e) => { e.preventDefault(); if (!problem) onSave(x, y); }}>
      <label><span className="muted small">{first} won</span>
        <select value={x} onChange={(e) => setX(Number(e.target.value))}>{gameOptions(m.bestOf).map((n) => <option key={n}>{n}</option>)}</select>
      </label>
      <label><span className="muted small">{second} won</span>
        <select value={y} onChange={(e) => setY(Number(e.target.value))}>{gameOptions(m.bestOf).map((n) => <option key={n}>{n}</option>)}</select>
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
