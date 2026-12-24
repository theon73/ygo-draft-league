import InfoTip from "../../components/InfoTip";
import { Fragment, useEffect, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { apiPost, type Playoffs, type Schedule, type ScheduleMatch, type ScheduleWeek, type SchedulePlayer } from "../../api/client";
import { useApi } from "../../hooks/useApi";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import { useConfirm, Loading } from "../../components/Feedback";
import PlayerAvatar from "../../components/PlayerAvatar";
import { hasPlayoffsSection, PlayoffsSection } from "./PlayoffsPage";
import Select from "../../components/Select";
import { numberOptions } from "../../components/selectOptions";
import { PlayForm, SiteButton, SiteNote } from "./SitePlay";

// The Schedule tab (YGO-25): this week's matchups first, then every week. Drawn automatically when
// the draft completes; commissioners can draw again until week 1 begins. Results (YGO-26) are
// reported, confirmed, disputed and (by commissioners) entered from the match tiles.

export type Action = "report" | "confirm" | "enter" | "play";
interface Selected { matchId: string; action: Action; where: "current" | "all" }
export default function SchedulePage() {
  const { league } = useLeague();
  const { season, draftVersion } = useSeason();
  const base = `/leagues/${league.id}/seasons/${season.id}/schedule`;
  const schedule = useApi<Schedule>(base, String(draftVersion));
  const seasonBase = `/leagues/${league.id}/seasons/${season.id}`;
  // The playoffs live on this tab too (YGO-28); there's nothing to show before the season is under way.
  const playoffs = useApi<Playoffs>(season.status === "ACTIVE" || season.status === "COMPLETE" ? `${seasonBase}/playoffs` : null);
  const location = useLocation();
  const [mineOnly, setMineOnly] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<Selected | null>(null);
  // Finished weeks start collapsed on a phone, where every week stacked makes a very long page;
  // tapping a week's band toggles it. On wider screens they start open.
  const [toggled, setToggled] = useState<Set<number>>(new Set());
  const narrow = typeof window !== "undefined" && window.matchMedia("(max-width: 600px)").matches;
  const confirm = useConfirm();
  const po = playoffs.data && hasPlayoffsSection(playoffs.data) ? playoffs.data : null;
  // Arriving from the old Playoffs tab (…/schedule#playoffs): scroll there once it has loaded.
  useEffect(() => {
    if (location.hash === "#playoffs" && po) document.getElementById("playoffs")?.scrollIntoView();
  }, [location.hash, po]);

  if (schedule.error) return <p className="bad">Couldn't load the schedule ({schedule.error})</p>;
  if (!schedule.data) return <Loading />;
  const s = schedule.data;
  const zone = league.timeZone;

  const draw = async () => {
    if (s.generated && !(await confirm({ title: "Draw a new schedule?", message: "Every matchup changes.", confirmLabel: "Draw again" }))) return;
    setBusy(true);
    setError(null);
    try {
      await apiPost(`${base}/draw`);
      schedule.reload();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const current = s.weeks.find((w) => w.current) ?? null;
  const playing = s.weeks.some((w) => w.matches.some((m) => m.mine));
  const shown = s.weeks.map((w) => (mineOnly ? { ...w, matches: w.matches.filter((m) => m.mine) } : w));
  const over = s.weeks.length > 0 && s.currentWeek > s.weeks.length;
  const sameBestOf = s.weeks.length > 0 && s.weeks.every((w) => w.bestOf === s.weeks[0].bestOf && w.playAllGames === s.weeks[0].playAllGames);
  const byesHappen = s.weeks.some((w) => w.matches.some((m) => m.b === null));
  // The week whose result form is open in "All weeks": its card takes the full row, so the form has room.
  const openWeek = selected?.where === "all" ? s.weeks.find((w) => w.matches.some((m) => m.id === selected.matchId))?.week : undefined;

  // Before the playoffs start, the regular season comes first and the playoffs (seeding preview,
  // Start) follow; once they've started, or the season is over, the bracket and champion lead.
  const playoffsFirst = !!po && (po.started || po.complete);
  const playoffsBlock = po && (
    <section id="playoffs" className="stage">
      <h3 className="stage-head">{po.enabled ? "Playoffs" : "End of the league"}</h3>
      <PlayoffsSection playoffs={po} base={seasonBase} onChanged={() => { playoffs.reload(); schedule.reload(); }} />
    </section>
  );

  return (
    <>
      {playoffsFirst && playoffsBlock}
      <section className="stage">
        {po && (
          <div className="stage-head">
            <h3>Regular season</h3>
            {!playoffsFirst && po.enabled && <a href="#playoffs" className="muted">Playoffs ↓</a>}
          </div>
        )}
      {!s.generated ? (
        <p className="muted">
          {season.status === "SETUP" || season.status === "DRAFTING"
            ? "The schedule is drawn automatically when the draft completes."
            : "There's no schedule yet."}
        </p>
      ) : (
        // The format at a glance (YGO-36); who drew it, when, and whether it can still change are in the tip.
        <p className="schedule-summary">
          <span className="pill">Round-robin</span>
          <span className="pill">{s.weeks.length} week{s.weeks.length === 1 ? "" : "s"}</span>
          {sameBestOf && <span className="pill">{s.weeks[0].playAllGames ? `${s.weeks[0].bestOf} games, all played` : `Best of ${s.weeks[0].bestOf}`}</span>}
          <InfoTip>
            One round a week: everyone plays once{byesHappen ? ", or sits the week out with a bye" : ""}.{" "}
            {s.drawnBy ? `Drawn by ${s.drawnBy}` : "Drawn automatically when the draft completed"}
            {s.drawnAt && `, ${new Date(s.drawnAt).toLocaleString()}`}
            {s.draws > 1 && ` (draw ${s.draws})`}.{" "}
            {s.canGenerate ? "It can be drawn again until week 1 begins." : s.why ? `${s.why}.` : "It's fixed now."}
          </InfoTip>
          {s.canManage && s.canGenerate && (
            <button className="sm" onClick={() => void draw()} disabled={busy}>Draw again</button>
          )}
        </p>
      )}

      {s.canManage && s.canGenerate && !s.generated && (
        <p>
          <button onClick={() => void draw()} disabled={busy}>Draw the schedule</button>{" "}
          <InfoTip>A random draw of the players, recorded. It can be drawn again until week 1 begins.</InfoTip>
        </p>
      )}
      {error && <p className="bad">{error}</p>}

      {/* Once the playoffs are on, "this week" of the regular season is history (the bracket leads). */}
      {current && !over && !playoffsFirst && (
        <section className="panel this-week">
          <h5>
            {s.currentWeek === 0 ? "First up: week 1" : s.offWeekNow ? `Off week · week ${current.week} next` : `This week: week ${current.week}`}
            <span className="muted"> · {dates(current, zone)} · {matchLength(current.bestOf, current.playAllGames)}<Byes week={current} /></span>
          </h5>
          <Matchups week={current} where="current" selected={selected} onSelect={setSelected} />
          <Panel week={current} where="current" selected={selected} base={base.replace(/\/schedule$/, "")} onClose={() => setSelected(null)}
                 onDone={() => { setSelected(null); schedule.reload(); playoffs.reload(); }} />
        </section>
      )}
      {over && !playoffsFirst && <p className="muted">The regular season's weeks are over.</p>}

      {s.weeks.length > 0 && (
        <>
          <div className="pool-toolbar">
            <h5 className="schedule-all">All weeks</h5>
            {playing && (
              <label className="check-inline">
                <input type="checkbox" checked={mineOnly} onChange={(e) => setMineOnly(e.target.checked)} /> Only my matches
              </label>
            )}
          </div>
          <ol className="schedule-weeks">
            {shown.map((w) => {
              // YGO-180: off weeks sit between weeks, without a number; the one under way is marked.
              const offBefore = s.offWeeks.filter((o) => o.beforeWeek === w.week).map((o) => {
                const now = Date.now();
                const here = new Date(o.start).getTime() <= now && now < new Date(o.end).getTime();
                return (
                  <li key={`off-${o.start}`} className={`off-week${here ? " current" : now >= new Date(o.end).getTime() ? " past" : ""}`}>
                    <div className="week-band"><div className="week-head">
                      <strong>Off week</strong>
                      {here && <span className="pill accent">This week</span>}
                      <span className="muted small">no matches</span>
                    </div>
                    <div className="week-sub muted">{dates(o, zone)}</div></div>
                  </li>
                );
              });
              const done = w.week < s.currentWeek && w.matches.every((m) => !m.b || m.result?.status === "CONFIRMED");
              const collapsed = done && narrow !== toggled.has(w.week) && w.week !== openWeek;
              const toggle = () => setToggled((t) => { const n = new Set(t); if (n.has(w.week)) n.delete(w.week); else n.add(w.week); return n; });
              return (<Fragment key={w.week}>
              {offBefore}
              <li className={[w.current ? "current" : "", w.week < s.currentWeek ? "past" : "", w.week === openWeek ? "open" : ""]
                .filter(Boolean).join(" ") || undefined}>
                <div className={`week-band${done ? " toggles" : ""}`} onClick={done ? toggle : undefined}
                     role={done ? "button" : undefined} tabIndex={done ? 0 : undefined} aria-expanded={done ? !collapsed : undefined}
                     onKeyDown={done ? (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } } : undefined}>
                <div className="week-head">
                  <strong>Week {w.week}</strong>
                  {w.current && <span className="pill accent">{s.currentWeek === 0 || s.offWeekNow ? "Next up" : "This week"}</span>}
                  {done && <span className="muted small">✓ done</span>}
                  {done && <span className="week-toggle muted small">{collapsed ? "Show ▾" : "Hide ▴"}</span>}
                </div>
                <div className="week-sub muted">
                  {dates(w, zone)}{!sameBestOf && `${w.start ? " · " : ""}${matchLength(w.bestOf, w.playAllGames)}`}<Byes week={w} />
                </div>
                </div>
                {!collapsed && <div className="week-body">
                <Matchups week={w} compact where="all" selected={selected} onSelect={setSelected} />
                <Panel week={w} where="all" selected={selected} base={base.replace(/\/schedule$/, "")} onClose={() => setSelected(null)}
                       onDone={() => { setSelected(null); schedule.reload(); playoffs.reload(); }} />
                </div>}
              </li>
              </Fragment>);
            })}
          </ol>
        </>
      )}
      </section>
      {!playoffsFirst && playoffsBlock}
    </>
  );
}

// The week's matches; byes are named in the week's heading instead (see Byes). Each tile shows the
// score and where the result stands, and the actions the viewer has.
// Exported for the Overview (YGO-31), which shows this week's tiles without actions (onSelect omitted).
export function Matchups({ week, compact = false, where, selected, onSelect }: {
  week: ScheduleWeek; compact?: boolean; where: Selected["where"]; selected: Selected | null; onSelect?: (s: Selected) => void;
}) {
  const games = week.matches.filter((m) => m.b !== null);
  if (games.length === 0) return <p className="muted">{week.matches.length > 0 ? "You have a bye this week." : "No matches of yours this week."}</p>;
  return (
    <ul className={`matchups${compact ? " compact" : ""}`}>
      {games.map((m) => {
        const r = m.result;
        const counts = r && !r.forfeit;
        const isSelected = selected?.matchId === m.id && selected.where === where;
        return (
          <li key={m.id} className={`${m.mine ? "mine" : ""}${isSelected ? " selected" : ""}`}>
            <div className="matchup-line">
              <Player p={m.a} />
              <span className={`score${r?.status === "CONFIRMED" ? " final" : ""}`}>
                {counts ? `${r.gamesA} – ${r.gamesB}` : <span className="vs">vs</span>}
              </span>
              <Player p={m.b!} />
            </div>
            {r && r.games.length > 0 && <GameLinks games={r.games} />}
            <SiteNote site={m.site} player={m.mine} />
            <div className="matchup-status">
              <Status m={m} />
              {onSelect && <span className="matchup-actions">
                <SiteButton site={m.site} canPlay={m.canPlay} onPlay={() => onSelect({ matchId: m.id, action: "play", where })} />
                {m.canConfirm && <button className="primary" onClick={() => onSelect({ matchId: m.id, action: "confirm", where })}>Confirm…</button>}
                {m.canReport && !m.canConfirm && (
                  <button onClick={() => onSelect({ matchId: m.id, action: "report", where })}>{r?.status === "PENDING" ? "Change report" : "Report"}</button>
                )}
                {/* A commissioner playing in the match reports like any player; their commissioner
                    button only appears once there's a final or disputed result to correct. */}
                {m.canEnter && (!m.mine || r?.status === "CONFIRMED" || r?.status === "DISPUTED") && (
                  <button onClick={() => onSelect({ matchId: m.id, action: "enter", where })}>{r ? "Correct" : "Enter result"}</button>
                )}
              </span>}
            </div>
          </li>
        );
      })}
    </ul>
  );
}

function Status({ m }: { m: ScheduleMatch }) {
  const r = m.result;
  if (!r) return m.overdue ? <span className="badge status-open">Overdue · not reported</span> : <span className="muted">Not played yet</span>;
  if (r.forfeit) {
    const text = r.forfeit === "BOTH" ? "Both forfeit" : `${r.forfeit === "A" ? m.a.name : m.b!.name} forfeits`;
    return <span className="badge status-executed">{text}</span>;
  }
  const winner = r.gamesA > r.gamesB ? m.a.name : r.gamesB > r.gamesA ? m.b!.name : null;
  switch (r.status) {
    case "CONFIRMED":
      return <span className="badge status-executed">{winner ? `${winner} wins` : "Draw"}{r.autoConfirmed ? " · auto-confirmed" : r.byCommissioner ? " · by a commissioner" : ""}</span>;
    case "PENDING":
      return <span className="badge status-open">Reported by {r.reportedBy}, waiting for {r.reportedBy === m.a.name ? m.b!.name : m.a.name}</span>;
    case "DISPUTED":
      return <span className="badge ban-forbidden" title={r.disputeNote ?? undefined}>Disputed{r.disputeNote ? `: ${r.disputeNote}` : ""}</span>;
  }
}

// Under the tiles of the week holding the selected match: report or enter the games (and replay
// links, or a forfeit for commissioners), or confirm / dispute the opponent's report.
function Panel({ week, where, selected, base, onClose, onDone }: {
  week: ScheduleWeek; where: Selected["where"]; selected: Selected | null; base: string; onClose: () => void; onDone: () => void;
}) {
  const m = selected && selected.where === where ? week.matches.find((x) => x.id === selected.matchId) : undefined;
  if (!m || !m.b || !selected) return null;
  if (selected.action === "play") {
    return <PlayForm matchId={m.id} opponent={m.a.you ? m.b.name : m.a.name} length={matchLength(week.bestOf, week.playAllGames)} onClose={onClose} />;
  }
  return <ResultForm key={`${m.id}-${selected.action}`} match={m} bestOf={week.bestOf} playAll={week.playAllGames} action={selected.action} base={base} onClose={onClose} onDone={onDone} />;
}

/** What the form needs from a match: regular (ScheduleMatch) or play-in / playoff (BracketMatch, then `bracket`). */
export interface FormMatch { id: string; a: SchedulePlayer; b: SchedulePlayer | null; result: ScheduleMatch["result"] }

// `bracket`: a play-in or playoff match, which needs a winner (no draws, no double forfeit).
/** "best of 3", or "3 games" when every game is played (YGO-175). */
export function matchLength(bestOf: number, playAll = false): string {
  return playAll ? `${bestOf} games` : `best of ${bestOf}`;
}

export function ResultForm({ match: m, bestOf, playAll = false, action, base, onClose, onDone, bracket = false }: {
  match: FormMatch; bestOf: number; playAll?: boolean; action: Action; base: string; onClose: () => void; onDone: () => void; bracket?: boolean;
}) {
  const r = m.result;
  const majority = Math.floor(bestOf / 2) + 1;
  // Every game played (YGO-175): any split of the games, 3-0 included; otherwise nobody past the majority.
  const most = playAll ? bestOf : majority;
  const [a, setA] = useState(r && !r.forfeit ? r.gamesA : 0);
  const [b, setB] = useState(r && !r.forfeit ? r.gamesB : 0);
  const [forfeit, setForfeit] = useState<"" | "A" | "B" | "BOTH">("");
  // One row per possible game: a replay link and a note, prefilled from the current report.
  const [rows, setRows] = useState(() => Array.from({ length: bestOf }, (_, i) => {
    const g = r?.games.find((x) => x.game === i + 1);
    return { replay: g?.replay ?? "", note: g?.note ?? "" };
  }));
  const setRow = (i: number, field: "replay" | "note", value: string) =>
    setRows((x) => x.map((row, j) => (j === i ? { ...row, [field]: value } : row)));
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const send = async (path: string, body?: unknown) => {
    setBusy(true);
    setError(null);
    try {
      await apiPost(`${base}/matches/${m.id}/${path}`, body);
      onDone();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  const valid = forfeit !== "" || ((a > 0 || b > 0) && a + b <= bestOf
    && (playAll || (a <= majority && b <= majority && !(a === majority && b === majority))) && !(bracket && a === b));
  const outcome = forfeit ? "" : a === b ? `a draw (${a}–${b})` : `${a > b ? m.a.name : m.b!.name} wins ${Math.max(a, b)}–${Math.min(a, b)}`;
  const options = Array.from({ length: most + 1 }, (_, i) => i);

  if (action === "confirm" && r) {
    return (
      <div className="panel result-form">
        <p><strong>{r.reportedBy}</strong> reported <strong>{m.a.name} {r.gamesA} – {r.gamesB} {m.b!.name}</strong>. Is that right?</p>
        {r.games.length > 0 && <GameLinks games={r.games} open />}
        <p>
          <button className="primary" onClick={() => void send("confirm")} disabled={busy}>Yes, confirm</button>{" "}
          <button className="ghost" onClick={onClose} disabled={busy}>Cancel</button>
        </p>
        <p className="muted">If it's wrong, dispute it and a commissioner will settle it:</p>
        <div className="builder-send">
          <input value={note} onChange={(e) => setNote(e.target.value)} placeholder="What happened? (optional)" maxLength={500} aria-label="Dispute note" />
          <button className="danger" onClick={() => void send("dispute", { note: note || null })} disabled={busy}>Dispute</button>
        </div>
        {error && <p className="bad">{error}</p>}
      </div>
    );
  }

  return (
    <div className="panel result-form">
      <p><strong>{action === "enter" ? (r ? "Correct the result" : "Enter the result") : "Report the result"}</strong>
        <span className="muted"> · {matchLength(bestOf, playAll)}{playAll ? ", all played" : ""}</span>
        <InfoTip>Leave tied games out: enter only games someone won.{bracket ? "" : " Level games make the match a draw."}</InfoTip></p>
      {action === "enter" && (
        <div className="forfeit-choice">
          {(bracket ? (["", "A", "B"] as const) : (["", "A", "B", "BOTH"] as const)).map((f) => (
            <label key={f} className="check-inline">
              <input type="radio" name={`forfeit-${m.id}`} checked={forfeit === f} onChange={() => setForfeit(f)} />{" "}
              {f === "" ? "Games" : f === "BOTH" ? "Both forfeit" : `${f === "A" ? m.a.name : m.b!.name} forfeits`}
            </label>
          ))}
        </div>
      )}
      {forfeit === "" && (
        <>
          <div className="score-entry">
            <label>{m.a.name} <Select className="compact" value={String(a)} onChange={(v) => setA(Number(v))} ariaLabel={`Games ${m.a.name} won`} options={numberOptions(options)} /></label>
            <span className="muted">–</span>
            <label><Select className="compact" value={String(b)} onChange={(v) => setB(Number(v))} ariaLabel={`Games ${m.b!.name} won`} options={numberOptions(options)} /> {m.b!.name}</label>
          </div>
          <p className={valid || (a === 0 && b === 0) ? "muted" : "bad"}>
            {valid ? `That's ${outcome}.` : a === 0 && b === 0 ? "Pick the games each player won."
              : bracket && a === b ? "A playoff match needs a winner."
              : playAll ? `A match of ${bestOf} games has at most ${bestOf} wins between the two players.`
              : `That doesn't fit a best of ${bestOf} (first to ${majority}).`}
          </p>
          <div className="game-rows">
            <span className="muted game-rows-head">Replays and notes, per game (optional)</span>
            {rows.map((row, i) => (
              <div key={i} className="game-row">
                <span className="game-label">Game {i + 1}</span>
                <input value={row.replay} placeholder="Replay link (https://…)" aria-label={`Game ${i + 1} replay link`} maxLength={300}
                       onChange={(e) => setRow(i, "replay", e.target.value)} />
                <input value={row.note} placeholder="Note" aria-label={`Game ${i + 1} note`} maxLength={200}
                       onChange={(e) => setRow(i, "note", e.target.value)} />
              </div>
            ))}
          </div>
        </>
      )}
      <p>
        <button className="primary" onClick={() => void send(action === "enter" ? "result" : "report", action === "enter" && forfeit
          ? { forfeit } : { gamesA: a, gamesB: b, replays: rows.map((x) => x.replay), notes: rows.map((x) => x.note) })} disabled={busy || !valid}>
          {action === "enter" ? "Save result" : r?.status === "PENDING" ? "Update report" : "Report"}
        </button>{" "}
        <button className="ghost" onClick={onClose} disabled={busy}>Cancel</button>
      </p>
      {action === "report" && <p className="muted">Your opponent confirms it (or it confirms itself after the league's delay).</p>}
      {error && <p className="bad">{error}</p>}
    </div>
  );
}

// The games' replay links and notes on a match tile: a one-line summary that opens into a row per
// game ("Game 1 · ▶ Replay · note"). `open` starts it expanded (the confirm panel).
export function GameLinks({ games, open = false }: { games: { game: number; replay: string | null; note: string | null }[]; open?: boolean }) {
  const replays = games.filter((g) => g.replay).length;
  const notes = games.filter((g) => g.note).length;
  const summary = [replays > 0 && `${replays} replay${replays === 1 ? "" : "s"}`, notes > 0 && `${notes} note${notes === 1 ? "" : "s"}`]
    .filter(Boolean).join(" · ");
  return (
    <details className="game-links" open={open}>
      <summary>{summary}</summary>
      <ul>
        {games.map((g) => (
          <li key={g.game}>
            <span className="game-label">Game {g.game}</span>
            {g.replay ? (
              <a href={g.replay} target="_blank" rel="noreferrer noopener" className="replay-link">▶ Replay</a>
            ) : (
              <span className="muted replay-link">no replay</span>
            )}
            {g.note && <span className="game-note">{g.note}</span>}
          </li>
        ))}
      </ul>
    </details>
  );
}

/** " · Duelist 3 has a bye" (odd player counts: one player sits each week out). */
function Byes({ week }: { week: ScheduleWeek }) {
  const byes = week.matches.filter((m) => m.b === null);
  if (byes.length === 0) return null;
  return <> · {byes.map((m) => (m.a.you ? "you have" : `${m.a.name} has`)).join(", ")} a bye</>;
}

/**
 * A player in a matchup: avatar, then the name with the team name on a smaller line under it, so a
 * team name never makes the row wider than the name (YGO-37). Long names shorten with "…" (the full
 * text is in the tooltip) instead of wrapping the tile. Your own name is in your colour (YGO-247), which takes no
 * room from it the way a "you" tag did.
 */
export function Player({ p }: { p: SchedulePlayer }) {
  return (
    <span className={`matchup-player${p.you ? " you" : ""}`} title={p.teamName ? `${p.name} · ${p.teamName}` : undefined}>
      <PlayerAvatar name={p.name} passcode={p.avatar} size="sm" />
      <span className="who">
        <span className="who-name">
          <Link to={`../rosters/${p.memberId}`}>{p.name}</Link>
          {p.you && <span className="sr-only"> (you)</span>}
        </span>
        {p.teamName && <span className="team">{p.teamName}</span>}
      </span>
    </span>
  );
}

/** "Mon Jan 7 – Sun Jan 13", in the league's time zone (a week ends where the next begins). */
function dates(w: { start: string | null; end: string | null }, zone: string): string {
  if (!w.start || !w.end) return "";
  const fmt = (iso: string) => new Date(iso).toLocaleDateString(undefined, { timeZone: zone, weekday: "short", month: "short", day: "numeric" });
  const lastDay = new Date(new Date(w.end).getTime() - 1).toISOString();
  return `${fmt(w.start)} – ${fmt(lastDay)}`;
}
