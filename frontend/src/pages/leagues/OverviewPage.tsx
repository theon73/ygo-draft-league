import { useEffect, useState, type ReactNode } from "react";
import { Link, useNavigate } from "react-router-dom";
import { apiPost, apiPut } from "../../api/client";
import { useConfirm } from "../../components/Feedback";
import { SETUP_STEPS } from "./SetupWizard";
import type {
  DraftState, NeedsYouItem, Playoffs, Schedule, SeasonRules, SeasonStandings, SeasonTransaction,
} from "../../api/client";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import NeedsYou from "../../components/NeedsYou";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useApi } from "../../hooks/useApi";
import { useLeague } from "./LeagueLayout";
import { OverviewSkeleton } from "./LeagueSkeletons";
import PlayoffBracket from "./PlayoffBracket";
import { Matchups, matchLength } from "./SchedulePage";
import { DraftSummary, RecentPicks } from "./SeasonDraftPage";
import { useSeason } from "./SeasonLayout";
import { isLive, matchLink } from "./SitePlay";
import InfoTip from "../../components/InfoTip";
import type { SiteMatchRef } from "../../api/client";

// The season's Overview tab (YGO-31): where a season opens. What's waiting on you first, then
// what matters for the season's state:
//   setup     - commissioners: what's left before the draft; everyone: a preview of the season
//   drafting  - the draft at a glance and the latest picks
//   active    - this week's matches (or the playoff bracket), a standings snippet, recent pickups
//   complete  - the champion, the final standings and the bracket
// Each part links to the tab with the full picture. It reads the same endpoints as those tabs.

export default function OverviewPage() {
  const { league } = useLeague();
  const { season, draftVersion, messagesVersion } = useSeason();
  const base = `/leagues/${league.id}/seasons/${season.id}`;
  // Live: refetched as the draft moves and when one of your conversations changes (YGO-35).
  const needs = useApi<NeedsYouItem[]>(`${base}/needs-you`, `${draftVersion}-${messagesVersion}`);
  // "Finish setting up" is the setup section's own job here (Continue setup, the checklist).
  const top = needs.data && needs.data.some((i) => i.kind !== "FINISH_SETUP") ? (
    <section className="overview-section">
      <h4>Needs you</h4>
      <NeedsYou items={needs.data.filter((i) => i.kind !== "FINISH_SETUP")} />
    </section>
  ) : null;
  // Every section appears at once (YGO-278, like Home's dashboard): each view shows the outline until both Needs you
  // and its own data are in, then all of it together. Needs you failing to load only leaves it out, as before.
  const view = { top, waiting: needs.loading };

  return (
    <div className="overview">
      {season.status === "SETUP" && <SetupOverview base={base} {...view} />}
      {season.status === "DRAFTING" && <DraftingOverview base={base} {...view} />}
      {(season.status === "ACTIVE" || season.status === "COMPLETE") && <SeasonOverview base={base} {...view} />}
    </div>
  );
}

/** What each view gets from the page: Needs you, shown first, and whether it's still loading. */
interface ViewProps {
  base: string;
  top: ReactNode;
  waiting: boolean;
}

// ---- Setup ----------------------------------------------------------------------------------

/** Where each readiness item is fixed. */
const READINESS_TAB: Record<string, string> = { players: "players", rounds: "draft", pool: "pool", "enough cards": "pool", calendar: "rules" };

function SetupOverview({ base, top, waiting }: ViewProps) {
  const { season, draftVersion, reload } = useSeason();
  const navigate = useNavigate();
  const draft = useApi<DraftState>(`${base}/draft`, String(draftVersion));
  const rules = useApi<SeasonRules>(`${base}/rules`);
  if (waiting || !draft.data || !rules.data) return <OverviewSkeleton status="SETUP" manages={season.canManage} />;
  const d = draft.data;
  const r = rules.data;
  const done = d.readiness.filter((c) => c.ok).length;

  const startGuided = async () => {
    await apiPut(`${base}/setup-step`, { step: 1 });
    reload();
    navigate(`${base}/setup/1`);
  };
  const resume = season.setupStep ? SETUP_STEPS[season.setupStep - 1] : null;

  return (
    <div className="appear">
      {top}
      {season.canManage && resume && (
        <div className="callout setup-resume">
          <span className="grow"><strong>Continue setup</strong> · step {resume.n} of {SETUP_STEPS.length}: {resume.title}</span>
          <Link className="button primary sm" to={`${base}/setup/${resume.n}`}>Continue</Link>
        </div>
      )}
      {season.canManage && <SeatDraw base={base} />}
      {season.canManage && (
        <section className="overview-section">
          <div className="section-head">
            <h4>Before the draft</h4>
            <span className="muted small">{done} of {d.readiness.length} ready</span>
          </div>
          <ul className="setup-steps">
            {d.readiness.map((c) => (
              <li key={c.item} className={c.ok ? "ok" : undefined}>
                <span className="step-mark" aria-hidden="true">{c.ok ? "✓" : ""}</span>
                <span className="grow">{c.detail}</span>
                {!c.ok && READINESS_TAB[c.item] && <Link className="button sm" to={`../${READINESS_TAB[c.item]}`}>Fix</Link>}
              </li>
            ))}
          </ul>
          <p className="muted small">
            The draft is started from the <Link to="../draft">Draft</Link> tab. Everything stays editable until then.
            {!resume && <> Prefer a walkthrough? <button type="button" className="link" onClick={() => void startGuided()}>Use the guided setup</button></>}
          </p>
        </section>
      )}

      <section className="overview-section">
        <h4>What's ahead</h4>
        <div className="stat-tiles">
          <div className="stat-tile">
            <div className="stat-label">Cards</div>
            <div className="stat-value">{r.format.tcgCutoff ? `Up to ${fmtDate(r.format.tcgCutoff)}` : "Not chosen"}</div>
            <div className="stat-sub">{r.format.banList ? r.format.banList.name : "no ban list"}</div>
          </div>
          <div className="stat-tile">
            <div className="stat-label">Draft</div>
            <div className="stat-value">{d.scheduledStart ? fmtWhen(d.scheduledStart, d.timeZone) : "Not scheduled"}</div>
            <div className="stat-sub">{d.order === "SNAKE" ? "Snake" : "Linear"}{d.roundCount ? ` · ${d.roundCount} rounds` : ""}</div>
          </div>
          <div className="stat-tile">
            <div className="stat-label">Matches</div>
            <div className="stat-value">{r.calendar.startDate ? `From ${fmtDate(r.calendar.startDate)}` : "Dates not set"}</div>
            <div className="stat-sub">
              {r.competition.format === "ROUND_ROBIN" ? "Round-robin" : "Format not chosen"} · {matchLength(r.competition.bestOf, r.competition.playAllGames)}
              {r.weeks.length > 0 && ` · ${r.weeks.length} weeks`}
            </div>
          </div>
        </div>
        <h5>Players ({season.participants.length})</h5>
        {season.participants.length === 0 ? (
          <p className="muted">Nobody has been added yet.</p>
        ) : (
          <ul className="player-chips">
            {season.participants.map((p) => (
              <li key={p.memberId} className={p.you ? "you" : undefined}>
                <PlayerAvatar name={p.displayName} passcode={p.avatar} size="md" />
                <span>
                  {p.displayName}{p.you && <span className="badge you">you</span>}
                  {p.teamName && <span className="muted small"><br />{p.teamName}</span>}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}

/**
 * The seat draw (YGO-32): its own moment, not a wizard step. The order is drawn at random (and
 * recorded for the league to see); it can be drawn again, or adjusted by hand on the Players tab,
 * until the draft starts. (YGO-39's "reverse of the previous season's standings" went with seasons in YGO-140; a draw
 * made that way before still reads as one.)
 */
function SeatDraw({ base }: { base: string }) {
  const { season, reload } = useSeason();
  const confirm = useConfirm();
  const [error, setError] = useState<string | null>(null);
  const seated = [...season.participants].sort((a, b) => a.seat - b.seat);
  if (seated.length < 2) return null;
  const drawn = season.lastDraw;
  const reversed = drawn?.method === "REVERSE_STANDINGS";

  const draw = async () => {
    if (drawn && !(await confirm({
      title: "Draw the seats again?", message: "A new random order replaces the current one. Every draw is recorded.", confirmLabel: "Draw again",
    }))) return;
    setError(null);
    try {
      await apiPost(`${base}/seats/randomize`);
      reload();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  return (
    <section className="overview-section seat-draw">
      <div className="section-head">
        <h4>Draft order</h4>
        <span className="muted small">
          {!drawn ? "Not set yet"
            : reversed ? `Reverse of ${drawn.basedOn}'s standings, set by ${drawn.drawnBy}, ${new Date(drawn.drawnAt).toLocaleString()}`
            : `Drawn by ${drawn.drawnBy}, ${new Date(drawn.drawnAt).toLocaleString()}`}
        </span>
      </div>
      <ol className="seat-order">
        {seated.map((p) => (
          <li key={p.memberId}>
            <span className="seat-no">{p.seat}</span>
            <PlayerAvatar name={p.displayName} passcode={p.avatar} size="sm" />
            {p.displayName}
          </li>
        ))}
      </ol>
      <p className="button-row">
        <button type="button" className={drawn ? undefined : "primary"} onClick={() => void draw()}>
          {drawn && !reversed ? "Draw again" : "Draw at random"}
        </button>
        <Link className="button ghost" to="../players">Adjust by hand</Link>
      </p>
      <p className="muted small">
        A random draw is shown to the league. If something's off, draw again or move players by hand on the Players tab, until the
        draft starts.
      </p>
      {error && <p className="bad">{error}</p>}
    </section>
  );
}

/**
 * A finished league (YGO-140): there's no "next season" any more; playing again means a new league, made from scratch.
 * An old league with a newer season (from before YGO-140) links to it.
 */
function WhatsNext() {
  const { league } = useLeague();
  const { season } = useSeason();
  // league.seasons is newest first: the one just before this season in the list came after it.
  const at = league.seasons.findIndex((s) => s.id === season.id);
  const next = at > 0 ? league.seasons[at - 1] : null;
  if (next) {
    return (
      <div className="callout next-season">
        <span className="grow"><strong>This league went on</strong> in {next.name}.</span>
        <Link className="button sm primary" to={`/leagues/${league.id}/seasons/${next.id}`}>Go to {next.name}</Link>
      </div>
    );
  }
  return (
    <div className="callout next-season">
      <span className="grow"><strong>This league is over.</strong> Up for another one? A new league starts from scratch: its own
        rules, card pool and players.</span>
      <Link className="button sm" to="/leagues/new">Create a league</Link>
    </div>
  );
}

// ---- Drafting -------------------------------------------------------------------------------

function DraftingOverview({ base, top, waiting }: ViewProps) {
  const { draftVersion } = useSeason();
  const draft = useApi<DraftState>(`${base}/draft`, String(draftVersion));
  if (waiting || !draft.data) return <OverviewSkeleton status="DRAFTING" />;
  const d = draft.data;
  const c = d.onTheClock;
  const mine = !d.held && c && d.mySeat === c.seat;
  return (
    <div className="appear">
      {top}
      <section className="overview-section">
        <div className={`callout${mine ? " mine" : ""}`}>
          <span className="grow">
            {d.held ? <><strong>The draft is paused.</strong>{c && ` ${c.displayName} is up next.`}</>
              : c ? <>{mine ? <strong>You're on the clock.</strong> : <><strong>{c.displayName}</strong> is on the clock</>} · pick #{c.overallPick}, round {c.round}</>
              : "The draft is under way."}
          </span>
          <Link className={`button sm${mine ? " primary" : ""}`} to="../draft">Go to the draft</Link>
        </div>
        <DraftSummary draft={d} />
        <RecentPicks draft={d} />
      </section>
    </div>
  );
}

// ---- Active / complete ----------------------------------------------------------------------

function SeasonOverview({ base, top, waiting }: ViewProps) {
  const { league } = useLeague();
  const { season, messagesVersion } = useSeason();
  const navigate = useNavigate();
  // Looked at again every 30 seconds while the page is on screen, so "Live now" (YGO-193) stays current.
  const [tick, setTick] = useState(0);
  useEffect(() => {
    const t = setInterval(() => { if (document.visibilityState === "visible") setTick((x) => x + 1); }, LIVE_POLL_MS);
    return () => clearInterval(t);
  }, []);
  const schedule = useApi<Schedule>(`${base}/schedule`, String(tick));
  const playoffs = useApi<Playoffs>(`${base}/playoffs`, String(tick));
  const standings = useApi<SeasonStandings>(`${base}/standings`);
  const feed = useApi<SeasonTransaction[]>(`${base}/transactions`, String(messagesVersion));   // a trade can land live
  if (waiting || !schedule.data || !playoffs.data || !standings.data) return <OverviewSkeleton status={season.status} />;
  const s = schedule.data;
  const p = playoffs.data;
  const complete = season.status === "COMPLETE";

  // This week's matches (yours first); before week 1, week 1's.
  const week = s.weeks.find((w) => w.current) ?? (s.currentWeek === 0 ? s.weeks[0] : undefined);
  const thisWeek = week && { ...week, matches: [...week.matches].sort((a, b) => Number(b.mine) - Number(a.mine)) };
  const bracket = p.started && p.matches.length > 0;

  return (
    <div className="appear">
      {top}
      {p.champion && (
        <p className="panel champion overview-champion">
          <PlayerAvatar name={p.champion.name} passcode={p.champion.avatar} size="lg" />
          <span>
            <span className="eyebrow">{league.name} champion</span>
            <strong>{p.champion.you ? "You!" : p.champion.name}</strong>
            {p.champion.teamName && <span className="muted"> · {p.champion.teamName}</span>}
          </span>
        </p>
      )}
      {complete && <WhatsNext />}
      <LiveNow schedule={s} playoffs={p} />

      {bracket ? (
        <section className="overview-section">
          <div className="section-head">
            <h4>Playoffs</h4>
            <Link className="button sm" to="../schedule#playoffs">All playoff matches</Link>
          </div>
          <PlayoffBracket matches={p.matches} onOpen={() => navigate("../schedule#playoffs")} />
        </section>
      ) : !complete && thisWeek ? (
        <section className="overview-section">
          <div className="section-head">
            {/* YGO-180: in an off week there are no matches; the next week's are shown as next up. */}
            <h4>{s.currentWeek === 0 ? `First up: week ${thisWeek.week}` : s.offWeekNow ? `Off week · week ${thisWeek.week} next` : `This week · week ${thisWeek.week}`}</h4>
            <span className="muted small">{matchLength(thisWeek.bestOf, thisWeek.playAllGames)}</span>
            <Link className="button sm" to="../schedule">Full schedule</Link>
          </div>
          <Matchups week={thisWeek} where="current" selected={null} />
        </section>
      ) : !complete && s.generated && s.currentWeek > s.weeks.length ? (
        <section className="overview-section">
          <h4>The regular season is over</h4>
          <p className="muted">{p.enabled ? "The playoffs come next." : "A commissioner completes the league once every result is final."}</p>
          <Link className="button sm" to="../schedule#playoffs">{p.enabled ? "Playoffs" : "Schedule"}</Link>
        </section>
      ) : null}

      <div className="overview-grid">
        <section className="overview-section">
          <div className="section-head">
            <h4>{complete ? "Final standings" : "Standings"}</h4>
            <Link className="button sm" to="../standings">Full table</Link>
          </div>
          <StandingsSnippet standings={standings.data} />
        </section>
        <section className="overview-section">
          <div className="section-head">
            <h4>Recent pickups</h4>
            <Link className="button sm" to="../transactions">All transactions</Link>
          </div>
          <RecentPickups feed={feed.data ?? []} />
        </section>
      </div>
    </div>
  );
}

const LIVE_POLL_MS = 30_000;

/**
 * The league's matches being played on the site right now (YGO-193): one click to watch (anyone in the league; the
 * players open their own). Regular season and playoffs alike, whatever their week.
 */
function LiveNow({ schedule, playoffs }: { schedule: Schedule; playoffs: Playoffs }) {
  const live: { id: string; a: string; b: string; where: string; site: SiteMatchRef; mine: boolean }[] = [
    ...schedule.weeks.flatMap((w) => w.matches.filter((m) => isLive(m.site)).map((m) => ({
      id: m.id, a: m.a.name, b: m.b?.name ?? "?", where: `Week ${w.week}`, site: m.site!, mine: m.mine,
    }))),
    ...playoffs.matches.filter((m) => isLive(m.site)).map((m) => ({
      id: m.id, a: m.a?.name ?? "?", b: m.b?.name ?? "?", where: m.label, site: m.site!, mine: m.mine,
    })),
  ];
  if (live.length === 0) return null;
  return (
    <section className="overview-section live-now">
      <div className="section-head">
        <h4><span className="live-dot" aria-hidden="true" />Live now</h4>
        <span className="muted small">being played on the site</span>
      </div>
      <ul className="live-list">
        {live.map((g) => (
          <li key={g.id}>
            <span>
              <strong>{g.a}</strong> vs <strong>{g.b}</strong>
              <span className="muted small"> · {g.where} · {g.site.status === "DECIDING" ? "between games" : "game on"}</span>
            </span>
            <Link className="button sm primary" to={matchLink(g.site)}>{g.mine ? "Open match" : "Watch"}</Link>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** The top of the table, plus your row if it's further down. */
function StandingsSnippet({ standings }: { standings: SeasonStandings }) {
  const top = standings.rows.slice(0, 4);
  const me = standings.rows.find((r) => r.you);
  const rows = me && !top.includes(me) ? [...top, me] : top;
  if (rows.length === 0) return <p className="muted">No players yet.</p>;
  return (
    <table className="standings-snippet">
      <thead><tr><th>#</th><th>Player</th><th>W–L</th><th>+/−<InfoTip label="About +/−">Game difference: games won minus games lost.</InfoTip></th></tr></thead>
      <tbody>
        {rows.map((r, i) => (
          <tr key={r.memberId} className={`${r.you ? "mine" : ""}${me && r === me && i === rows.length - 1 && !top.includes(me) ? " gap-before" : ""}`}>
            <td>{r.rank}</td>
            <td className="standings-player">
              <PlayerAvatar name={r.name} passcode={r.avatar} size="sm" />
              <Link to={`../rosters/${r.memberId}`}>{r.name}</Link>{r.you && <span className="badge you">you</span>}
            </td>
            <td>{r.wins}–{r.losses}{standings.showDraws ? `–${r.draws}` : ""}</td>
            <td>{r.gameDiff > 0 ? `+${r.gameDiff}` : r.gameDiff}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/** The latest claims and trades as card-art tiles: the card picked up, and who took it how. */
function RecentPickups({ feed }: { feed: SeasonTransaction[] }) {
  const recent = [...feed].sort((a, b) => b.at.localeCompare(a.at)).slice(0, 6);
  if (recent.length === 0) return <p className="muted">No claims or trades yet.</p>;
  return (
    <ul className="pickups">
      {recent.map((t, i) => {
        const card = t.added[0];
        return (
          <li key={`${t.at}-${i}`}>
            {card ? (
              <CardPreview cardId={card.cardId}><CardImage passcode={card.passcode} size="small" alt="" className="pickup-art" /></CardPreview>
            ) : <span className="pickup-art card-image" />}
            <span className="pickup-text">
              <span className="pickup-name" title={card?.name}>{card?.name ?? "—"}{t.added.length > 1 && <span className="muted"> +{t.added.length - 1}</span>}</span>
              <span className="muted small">
                {t.player} · {t.kind === "FREE_AGENCY" ? "FA claim" : `trade with ${t.counterparty}`}
              </span>
            </span>
          </li>
        );
      })}
    </ul>
  );
}

function fmtDate(iso: string): string {
  return new Date(`${iso}T12:00:00`).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

function fmtWhen(instant: string, zone: string): string {
  return new Date(instant).toLocaleString(undefined, { timeZone: zone, month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });
}
