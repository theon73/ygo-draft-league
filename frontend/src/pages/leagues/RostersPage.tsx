import { useEffect, useRef, useState, type ReactNode } from "react";
import PlayerAvatar from "../../components/PlayerAvatar";
import { Link, NavLink, useNavigate } from "react-router-dom";
import type { PoolCard, Roster, RosterCard, RosterGroup, Rosters } from "../../api/client";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { useApi } from "../../hooks/useApi";
import { statusLabel } from "../explore/banStatus";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import { Loading } from "../../components/Feedback";
import Select from "../../components/Select";
import InfoTip from "../../components/InfoTip";
import { downloadFile } from "../../api/download";
import { Menu } from "../decks/DeckDialogs";

// The Rosters tab: every player's cards side by side. One player's roster (with card art) is
// RosterPage, the free agents FreeAgentsPage; all three share RosterNav at the top.

// The Extra Deck last (Theo, YGO-140): the main deck's monsters, spells and traps read together first.
export const GROUPS: { group: RosterGroup; label: string }[] = [
  { group: "MONSTER", label: "Monsters" },
  { group: "SPELL", label: "Spells" },
  { group: "TRAP", label: "Traps" },
  { group: "EXTRA", label: "Extra Deck" },
];

const COLLAPSED_KEY = "rosters.collapsed";
const readCollapsed = (): RosterGroup[] => {
  try { return JSON.parse(localStorage.getItem(COLLAPSED_KEY) ?? "[]") as RosterGroup[]; } catch { return []; }
};

/**
 * Which roster sections (Monsters, Spells, Traps, Extra Deck) are folded away (YGO-140). One choice for every roster
 * (so the Rosters tab's columns stay lined up) and every visit: it's kept in the browser's localStorage.
 */
export function useCollapsedGroups() {
  const [collapsed, setCollapsed] = useState<RosterGroup[]>(readCollapsed);
  const toggle = (g: RosterGroup) => setCollapsed((prev) => {
    const next = prev.includes(g) ? prev.filter((x) => x !== g) : [...prev, g];
    localStorage.setItem(COLLAPSED_KEY, JSON.stringify(next));
    return next;
  });
  return { isCollapsed: (g: RosterGroup) => collapsed.includes(g), toggle };
}

/** A section's heading as a button that folds it away or opens it (aria-expanded says which). */
export function GroupToggle({ label, count, open, onToggle, as: Tag = "h6" }: {
  label: string; count: ReactNode; open: boolean; onToggle: () => void; as?: "h5" | "h6";
}) {
  return (
    <Tag className="group-toggle">
      <button type="button" aria-expanded={open} onClick={onToggle}>
        <span className="group-caret" aria-hidden="true" />
        {label} <span className="muted">{count}</span>
      </button>
    </Tag>
  );
}

/** Copies a player may put in a deck: none if soft-banned, else the league's or the ban list's limit. */
export const playable = (c: PoolCard) => (c.softBanned ? 0 : c.effectiveMax);

export function countsLine(r: Roster): string {
  const c = r.counts;
  return `${c.total} card${c.total === 1 ? "" : "s"} · ${c.monsters} monsters · ${c.spells} spells · ${c.traps} traps · ${c.extra} extra`;
}

/** Fetches the rosters, refetching whenever the live draft moves (picks land on rosters as they're made). */
export function useRosters() {
  const { league } = useLeague();
  const { season, draftVersion, messagesVersion } = useSeason();
  // Refetched as the draft moves and when a conversation changes (a trade may have gone through).
  return useApi<Rosters>(`/leagues/${league.id}/seasons/${season.id}/rosters`, `${draftVersion}-${messagesVersion}`);
}

/** All rosters, a player chooser and the free agents, above every roster page. */
export function RosterNav({ rosters, current }: { rosters: Rosters | null; current?: string }) {
  const { league } = useLeague();
  const { season } = useSeason();
  const navigate = useNavigate();
  const base = `/leagues/${league.id}/seasons/${season.id}/rosters`;
  return (
    <div className="pool-toolbar">
      <nav className="tabs small" aria-label="Rosters">
        <NavLink to={base} end className={({ isActive }) => (isActive ? "active" : "")}>All rosters</NavLink>
        <NavLink to={`${base}/free-agents`} className={({ isActive }) => (isActive ? "active" : "")}>
          Free agents{rosters ? ` (${rosters.freeAgents.toLocaleString()})` : ""}
        </NavLink>
      </nav>
      <AiFiles />
      {rosters && rosters.players.length > 0 && (
        <Select ariaLabel="Show a player's roster" value={current ?? ""} placeholder="A player's roster…"
                onChange={(v) => navigate(`${base}/${v}`)}
                options={rosters.players.map((p) => ({
                  value: p.memberId, label: p.displayName + (p.you ? " (you)" : ""), hint: p.teamName ?? undefined,
                }))} />
      )}
    </div>
  );
}

/**
 * Files for AI tools outside the app (YGO-173): a brief of the league as you see it, and the whole card pool. Added to
 * a Claude project (or any assistant), they let it plan drafts, free agency and matches with you.
 */
function AiFiles() {
  const { league } = useLeague();
  const { season } = useSeason();
  const base = `/api/leagues/${league.id}/seasons/${season.id}`;
  return (
    <span className="ai-files">
      <Menu text="For AI tools" label="Download this league's files for an AI assistant" items={[
        { label: "League brief", hint: "Rules, your match this week, standings, results and every roster (Markdown)",
          onClick: () => downloadFile(`${base}/brief`) },
        { label: "Card pool", hint: "Every card with its text, copy limit and who holds it (CSV)",
          onClick: () => downloadFile(`${base}/brief/pool`) },
      ]} />
      <InfoTip label="About the AI files">
        Add both files to a Claude project (or another AI assistant) and ask it things like "help me prepare for my match
        this week" or "which free agents answer my opponent's deck?". They hold what you can see here, as of now:
        download them again for the latest.
      </InfoTip>
    </span>
  );
}

export function seasonCardPath(leagueId: string, seasonId: string, cardId: number) {
  return `/leagues/${leagueId}/seasons/${seasonId}/cards/${cardId}`;
}

export default function RostersPage() {
  const { season } = useSeason();
  const rosters = useRosters();

  if (rosters.error) return <p className="bad">Couldn't load the rosters ({rosters.error})</p>;
  if (!rosters.data) return <Loading />;
  const r = rosters.data;

  return (
    <>
      <RosterNav rosters={r} />
      {r.players.length === 0 ? (
        <p className="muted">Nobody is playing yet. Players are added on the Players tab.</p>
      ) : (
        <>
          {season.status === "SETUP" && <p className="muted">Rosters fill up as the draft is made.</p>}
          {season.status === "DRAFTING" && <p className="muted">The draft is on: rosters update with every pick.</p>}
          <RosterBoard players={r.players} />
        </>
      )}
    </>
  );
}

/**
 * Every roster side by side, in a row that scrolls sideways (YGO-37). With many players (or huge
 * rosters, as pack formats make) the row is wider than the screen, so:
 * - a strip of player chips above it jumps to a column, and lights the chips whose columns are in
 *   view: it's also the "where am I";
 * - ‹ › page through it, columns snap into place, and a fade marks the side with more.
 * The strip sticks to the top of the window while you scroll down a long roster, so getting to
 * another column never means scrolling back up (columns aren't height-capped: Theo preferred one
 * page scroll to a scroll inside each column).
 */
function RosterBoard({ players }: { players: Roster[] }) {
  const groups = useCollapsedGroups();
  const board = useRef<HTMLDivElement>(null);
  const [inView, setInView] = useState<Set<string>>(new Set());
  const [edges, setEdges] = useState({ left: false, right: false });
  const [flash, setFlash] = useState<string | null>(null);

  // Which columns are mostly visible inside the board (an IntersectionObserver rooted at the board).
  useEffect(() => {
    const root = board.current;
    if (!root) return;
    const observer = new IntersectionObserver((entries) => {
      setInView((prev) => {
        const next = new Set(prev);
        for (const e of entries) {
          const id = (e.target as HTMLElement).dataset.member!;
          if (e.intersectionRatio >= 0.6) next.add(id); else next.delete(id);
        }
        return next;
      });
    }, { root, threshold: [0, 0.6, 1] });
    root.querySelectorAll<HTMLElement>("[data-member]").forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, [players]);

  // Whether there's more to either side (for the fades and the ‹ › buttons).
  useEffect(() => {
    const root = board.current;
    if (!root) return;
    const update = () => setEdges({
      left: root.scrollLeft > 4,
      right: root.scrollLeft + root.clientWidth < root.scrollWidth - 4,
    });
    update();
    root.addEventListener("scroll", update, { passive: true });
    window.addEventListener("resize", update);
    return () => { root.removeEventListener("scroll", update); window.removeEventListener("resize", update); };
  }, [players]);

  const jumpTo = (memberId: string) => {
    const column = board.current?.querySelector<HTMLElement>(`[data-member="${memberId}"]`);
    if (!column || !board.current) return;
    board.current.scrollTo({ left: column.offsetLeft - board.current.offsetLeft, behavior: "smooth" });
    setFlash(memberId);
    window.setTimeout(() => setFlash((f) => (f === memberId ? null : f)), 1200);
  };
  const page = (dir: 1 | -1) => board.current?.scrollBy({ left: dir * board.current.clientWidth * 0.9, behavior: "smooth" });
  const scrolls = edges.left || edges.right;

  return (
    <div className="roster-board">
      {scrolls && (
        <div className="roster-strip">
          <button type="button" className="ghost strip-arrow" aria-label="Previous rosters" disabled={!edges.left} onClick={() => page(-1)}>‹</button>
          <ul>
            {players.map((p) => (
              <li key={p.memberId}>
                <button type="button" className={`roster-chip${inView.has(p.memberId) ? " in-view" : ""}${p.you ? " you" : ""}`}
                        onClick={() => jumpTo(p.memberId)} title={p.teamName ? `${p.displayName} · ${p.teamName}` : p.displayName}>
                  <PlayerAvatar name={p.displayName} passcode={p.avatar} size="xs" />
                  {p.displayName}
                </button>
              </li>
            ))}
          </ul>
          <button type="button" className="ghost strip-arrow" aria-label="More rosters" disabled={!edges.right} onClick={() => page(1)}>›</button>
        </div>
      )}
      <div className={`roster-columns-wrap${edges.left ? " more-left" : ""}${edges.right ? " more-right" : ""}`}>
        <div className="roster-columns" ref={board}>
          {players.map((p) => <RosterColumn key={p.memberId} roster={p} flash={flash === p.memberId} groups={groups} />)}
        </div>
      </div>
    </div>
  );
}

// One player's cards as a compact list, grouped by deck. Hover a name for the card.
function RosterColumn({ roster, flash, groups }: { roster: Roster; flash: boolean; groups: ReturnType<typeof useCollapsedGroups> }) {
  return (
    <section className={`roster-column${roster.you ? " mine" : ""}${flash ? " flash" : ""}`} data-member={roster.memberId}>
      <h5 className="roster-head">
        <PlayerAvatar name={roster.displayName} passcode={roster.avatar} size="md" />
        <Link to={roster.memberId}>{roster.displayName}</Link>
        {roster.you && <span className="badge you">you</span>}
      </h5>
      {roster.teamName && <p className="muted roster-team">{roster.teamName}</p>}
      <p className="muted roster-counts">{roster.counts.total} card{roster.counts.total === 1 ? "" : "s"}</p>
      {GROUPS.map(({ group, label }) => {
        const cards = roster.cards.filter((c) => c.group === group);
        if (cards.length === 0) return null;
        return (
          <div key={group}>
            <GroupToggle label={label} count={cards.length} open={!groups.isCollapsed(group)} onToggle={() => groups.toggle(group)} />
            {!groups.isCollapsed(group) && (
              <ul className="roster-list">
                {cards.map((c) => <RosterLine key={c.card.cardId} entry={c} />)}
              </ul>
            )}
          </div>
        );
      })}
    </section>
  );
}

function RosterLine({ entry }: { entry: RosterCard }) {
  const { league } = useLeague();
  const { season } = useSeason();
  const c = entry.card;
  const n = playable(c);
  return (
    <li className={n === 0 ? "unusable" : undefined}>
      <CardPreview cardId={c.cardId}>
        <span className="roster-card">
          <CardImage passcode={c.passcode} size="small" alt="" className="chip-art" />
          <Link to={seasonCardPath(league.id, season.id, c.cardId)}>{c.name}</Link>
        </span>
      </CardPreview>
      {c.softBanned ? (
        <span className="badge ban-forbidden">soft-banned</span>
      ) : c.banStatus ? (
        <span className={`badge ban-${c.banStatus.toLowerCase()}`} title={`${statusLabel[c.banStatus]}: up to ${n}`}>{n}</span>
      ) : c.maxPlayable !== null && c.maxPlayable < 3 ? (
        <span className="badge" title={`League limit: up to ${n}`}>{n}</span>
      ) : null}
    </li>
  );
}
