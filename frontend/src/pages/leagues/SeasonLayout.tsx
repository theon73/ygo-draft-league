import { createContext, useCallback, useContext, useEffect, useRef, useState } from "react";
import { Link, Navigate, NavLink, Outlet, useLocation, useMatch, useNavigate, useParams } from "react-router-dom";
import type { DraftChanged, SeasonDetail, SeasonStatus } from "../../api/client";
import { OverviewSkeleton, SeasonHeadSkeleton, opensOverview } from "./LeagueSkeletons";
import { useApi } from "../../hooks/useApi";
import { useLeague } from "./LeagueLayout";
import { seasonStatusLabel } from "./seasonStatus";
import CountBadge from "../../components/CountBadge";
import { openEventStream } from "../../hooks/eventStream";
import MessagesPanel from "./MessagesPage";
import Select from "../../components/Select";

// Everything under /leagues/:leagueId/seasons/:seasonId. Same pattern as LeagueLayout: load the
// season once, show its tabs, and give it (and reload) to every page below via useSeason().
//
// It also holds the live draft connection (YGO-17), so every season tab knows when the draft moves
// and can say "you're on the clock". The server sends a small "the draft changed" signal; pages
// refetch what they show when draftVersion goes up. Messages work the same way (YGO-35): a "one of
// your conversations changed" signal bumps messagesVersion and refreshes the unread counts.

interface SeasonContext {
  season: SeasonDetail;
  reload: () => void;
  reloadLeague: () => void;
  draftVersion: number; // goes up on every live draft event (including on (re)connecting)
  draftLive: DraftChanged | null; // the latest event, null until connected
  messagesVersion: number; // goes up when one of your conversations changes (YGO-35)
  /** Opens the messages drawer (YGO-139), on a conversation if given ("with" a member id). */
  openChat: (target?: Partial<ChatState>) => void;
}

/** What the messages drawer shows: the conversation "with" a member ("" = the list), acting "as" a seat, offer builder open. */
export interface ChatState { with: string; as: string; propose: boolean }
const NO_CHAT: ChatState = { with: "", as: "", propose: false };

const SeasonCtx = createContext<SeasonContext | null>(null);

export function useSeason(): SeasonContext {
  const ctx = useContext(SeasonCtx);
  if (!ctx) throw new Error("useSeason must be used inside a season page");
  return ctx;
}

const TAB_LABEL = {
  overview: "Overview", players: "Players", rules: "Rules", pool: "Pool", draft: "Draft", rosters: "Rosters",
  schedule: "Schedule", standings: "Standings", transactions: "Transactions",
} as const;
type Tab = keyof typeof TAB_LABEL;

// The tabs a season shows, most useful first, by its state: setup is about players, rules, pool and
// the draft; a running season about matches. The other pages still open by URL (and then show
// their tab), they're just not offered where they'd be empty.
// Every state opens on the Overview (YGO-31), which summarizes it and says what needs you.
// Messages aren't a tab since YGO-139: they're the chat bubble in the corner, on every tab.
const TABS: Record<SeasonStatus, Tab[]> = {
  SETUP: ["overview", "players", "rules", "pool", "draft"],
  DRAFTING: ["overview", "draft", "rosters", "pool", "players", "rules"],
  // Most used first; draft, players and rules are mostly history or for commissioners. The playoffs
  // are a section of the Schedule tab.
  ACTIVE: ["overview", "schedule", "rosters", "pool", "standings", "transactions", "draft", "players", "rules"],
  COMPLETE: ["overview", "schedule", "rosters", "pool", "standings", "transactions", "draft", "players", "rules"],
};

/** "Week 4 of 9" for a running season: before week 1, the weeks, then after the regular season. */
function weekLabel(s: SeasonDetail): string | null {
  if (s.status !== "ACTIVE") return null;
  if (s.playoffsStarted) return "Playoffs";
  if (s.currentWeek == null || !s.weekCount) return null;
  if (s.currentWeek === 0) return "Before week 1";
  if (s.offWeek) return `Off week · week ${s.currentWeek} next`;
  if (s.currentWeek > s.weekCount) return "Regular season over";
  return `Week ${s.currentWeek} of ${s.weekCount}`;
}

/** Your part in the season: "Commissioner", "Player", both, or following along. */
function roleLabel(s: SeasonDetail): string {
  if (s.canManage && s.youPlay) return "Commissioner · player";
  if (s.canManage) return "Commissioner";
  return s.youPlay ? "Player" : "Following";
}

/** /leagues/:id/seasons/:id opens the season on its first tab for its state. */
export function SeasonIndex() {
  const { season } = useSeason();
  return <Navigate to={TABS[season.status][0]} replace />;
}

/**
 * The league's tabs. On a phone the track is wider than the screen and scrolls sideways, so the open tab is brought
 * to its middle (YGO-247): only the track moves, never the page.
 */
function LeagueTabs({ tabs, here }: { tabs: Tab[]; here: string | undefined }) {
  const nav = useRef<HTMLElement>(null);
  useEffect(() => {
    const track = nav.current, open = track?.querySelector<HTMLElement>("a.active");
    if (!track || !open) return;
    const left = open.getBoundingClientRect().left - track.getBoundingClientRect().left + track.scrollLeft;
    track.scrollTo({ left: left - (track.clientWidth - open.offsetWidth) / 2 });
  }, [here]);
  return (
    <nav className="tabs" aria-label="League" ref={nav}>
      {tabs.map((t) => (
        <NavLink key={t} to={t}>{TAB_LABEL[t]}</NavLink>
      ))}
    </nav>
  );
}

export default function SeasonLayout() {
  const { league, reload: reloadLeague } = useLeague();
  const { seasonId = "" } = useParams();
  const navigate = useNavigate();
  const season = useApi<SeasonDetail>(`/leagues/${league.id}/seasons/${encodeURIComponent(seasonId)}`);
  const onDraftTab = useMatch("/leagues/:leagueId/seasons/:seasonId/draft") !== null;
  const location = useLocation();
  const { draftVersion, draftLive } = useLiveDraft(league.id, season.data, onDraftTab, season.reload, reloadLeague);
  const myTurn = !!draftLive && draftLive.status === "IN_PROGRESS" && !draftLive.paused && draftLive.onTheClockSeat !== null
    && season.data?.participants.find((p) => p.you)?.seat === draftLive.onTheClockSeat;
  useTitlePrefix(myTurn ? "Your pick · " : "");
  const messagesVersion = useLiveMessages(league.id, season.data, season.reload, reloadLeague);
  // The messages drawer (YGO-139): null while closed. It remembers the last conversation for reopening, and starts over
  // in another season.
  const [chat, setChat] = useState<ChatState | null>(null);
  const lastChat = useRef<ChatState>(NO_CHAT);
  const openChat = useCallback((target?: Partial<ChatState>) => {
    const next = { ...lastChat.current, propose: false, ...target };
    lastChat.current = { ...next, propose: false };
    setChat(next);
  }, []);
  const updateChat = (patch: Partial<ChatState>) => setChat((c) => {
    if (!c) return c;
    const next = { ...c, ...patch };
    lastChat.current = { ...next, propose: false };
    return next;
  });
  // Closed when you switch to another season (not on the first load: …/messages links open it then).
  const loadedSeasonId = season.data?.id;
  const chatSeason = useRef(loadedSeasonId);
  useEffect(() => {
    if (!loadedSeasonId) return;
    if (chatSeason.current && chatSeason.current !== loadedSeasonId) { setChat(null); lastChat.current = NO_CHAT; }
    chatSeason.current = loadedSeasonId;
  }, [loadedSeasonId]);

  if (season.status === 404) {
    return <p className="bad">Not found. <Link to={`/leagues/${league.id}`}>Back to {league.name}</Link></p>;
  }
  if (season.error) return <p className="bad">Couldn't load the league ({season.error})</p>;
  if (!season.data) {
    // The league's outline until the season comes (YGO-278); its status, if the league already says, picks Overview's.
    const status = league.seasons.find((x) => x.id === seasonId)?.status ?? null;
    return <><SeasonHeadSkeleton />{opensOverview(location.pathname) && <OverviewSkeleton status={status} manages={league.myRole === "OWNER"} />}</>;
  }

  const s = season.data;
  // The tab being viewed, e.g. "rosters" for …/rosters/free-agents; added to the row if the state hides it.
  const here = location.pathname.split(`/seasons/${s.id}/`)[1]?.split("/")[0] as Tab | undefined;
  // (…/playoffs only redirects to the Schedule tab, so it needs no tab of its own.)
  const tabs = TABS[s.status];
  const shown = here && here in TAB_LABEL && !tabs.includes(here) ? [...tabs, here] : tabs;
  return (
    <>
      {/* The league's name is the page's title (LeagueLayout); the season's own name stays out of sight (YGO-140). */}
      <div className="season-head">
        <span className={`pill status-${s.status}`}>{seasonStatusLabel[s.status]}</span>
        {weekLabel(s) && <span className="pill">{weekLabel(s)}</span>}
        <span className="pill role">{roleLabel(s)}</span>
        {/* Only old leagues have more than one season (YGO-140): a small switcher keeps the older ones in reach. */}
        {league.seasons.length > 1 && (
          <label className="season-switch">
            Season
            <Select className="sm" value={s.id} onChange={(v) => navigate(`/leagues/${league.id}/seasons/${v}`)}
                    options={league.seasons.map((x) => ({
                      value: x.id, label: x.name,
                      hint: [x.id === league.currentSeasonId ? "current" : "", x.unread ? `${x.unread} unread` : ""].filter(Boolean).join(" · ") || undefined,
                    }))} />
          </label>
        )}
      </div>
      {/* The setup wizard keeps its own steps in view instead of the tabs (YGO-32). */}
      {here !== ("setup" as string) && <LeagueTabs tabs={shown} here={here} />}
      {myTurn && !onDraftTab && (
        <div className="callout">
          <span className="grow"><strong>You're on the clock.</strong> It's your pick in the draft.</span>
          <Link className="button primary sm" to="draft">Go to the draft</Link>
        </div>
      )}
      <SeasonCtx.Provider value={{ season: s, reload: season.reload, reloadLeague, draftVersion, draftLive, messagesVersion, openChat }}>
        <Outlet />
        {/* Messages (YGO-139): a bubble in the corner of every season page for whoever has conversations or approves trades. */}
        {(s.youPlay || s.canManage) && !chat && (
          <button className={`chat-bubble${s.unreadMessages ? " unread" : ""}`} onClick={() => openChat()}
                  aria-label={s.unreadMessages ? `Messages, ${s.unreadMessages} unread` : "Messages"} title="Messages">
            <ChatIcon />
            <span className="chat-bubble-label">Messages</span>
            <CountBadge count={s.unreadMessages} />
          </button>
        )}
        {chat && <ChatDrawer chat={chat} onChange={updateChat} onClose={() => setChat(null)} />}
      </SeasonCtx.Provider>
    </>
  );
}

/** The messages drawer: on the right over the page (the whole screen on a phone); Escape or × closes it. */
function ChatDrawer({ chat, onChange, onClose }: { chat: ChatState; onChange: (patch: Partial<ChatState>) => void; onClose: () => void }) {
  const close = useRef(onClose);
  close.current = onClose;
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape" && !document.querySelector("dialog[open]")) close.current(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);
  return (
    <aside className="chat-drawer" aria-label="Messages">
      <header className="chat-drawer-head">
        <ChatIcon />
        <h3>Messages</h3>
        <button className="ghost sm" onClick={onClose} aria-label="Close messages">✕</button>
      </header>
      <div className="chat-drawer-body">
        <MessagesPanel chat={chat} onChange={onChange} />
      </div>
    </aside>
  );
}

function ChatIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M21 12a8 8 0 0 1-11.8 7L4 20l1.1-4.4A8 8 0 1 1 21 12Z" />
    </svg>
  );
}

// Listens to the season's draft events while there's something to follow: during the draft from
// any tab, and on the Draft tab during setup (to see it start). EventSource is the browser's
// built-in SSE client: it sends the session cookie; openEventStream keeps it reconnected, and the
// server answers every (re)connect with the current state, so nothing is missed.
function useLiveDraft(leagueId: string, season: SeasonDetail | null, onDraftTab: boolean,
                      reloadSeason: () => void, reloadLeague: () => void) {
  const [draftVersion, setDraftVersion] = useState(0);
  const [draftLive, setDraftLive] = useState<DraftChanged | null>(null);
  const seasonId = season?.id;
  const listen = !!season && (season.status === "DRAFTING" || (season.status === "SETUP" && onDraftTab));
  // Kept in refs so the connection isn't reopened when these functions change identity.
  const reloads = useRef({ reloadSeason, reloadLeague });
  reloads.current = { reloadSeason, reloadLeague };

  useEffect(() => {
    if (!listen || !seasonId) return;
    let lastStatus: DraftChanged["status"] | null = null;
    setDraftLive(null); // nothing known about this season's draft until its first event
    return openEventStream(`/api/leagues/${leagueId}/seasons/${seasonId}/draft/events`, { draft: (e) => {
      const change = JSON.parse(e.data) as DraftChanged;
      // Started or completed: the season's status changed too, so refresh the header and league.
      if (lastStatus !== null && change.status !== lastStatus) {
        reloads.current.reloadSeason();
        reloads.current.reloadLeague();
      }
      lastStatus = change.status;
      setDraftLive(change);
      setDraftVersion((v) => v + 1);
    } });
  }, [listen, leagueId, seasonId]);

  return { draftVersion, draftLive: listen ? draftLive : null };
}

// Listens for changes to your conversations (YGO-35) while you play in the season or commission it
// (commissioners act for placeholders and approve trades). Each event is a bare signal: refresh the
// unread counts (season header, league switcher) and bump the version the Messages page refetches
// on. The server sends one on every (re)connect; the first is skipped since the page just loaded,
// but one after a reconnect catches up on anything missed while disconnected.
function useLiveMessages(leagueId: string, season: SeasonDetail | null, reloadSeason: () => void, reloadLeague: () => void) {
  const [version, setVersion] = useState(0);
  const seasonId = season?.id;
  const listen = !!season && (season.youPlay || season.canManage);
  const reloads = useRef({ reloadSeason, reloadLeague });
  reloads.current = { reloadSeason, reloadLeague };

  useEffect(() => {
    if (!listen || !seasonId) return;
    let first = true;
    return openEventStream(`/api/leagues/${leagueId}/seasons/${seasonId}/trades/events`, { messages: () => {
      if (first) { first = false; return; }
      reloads.current.reloadSeason();
      reloads.current.reloadLeague();
      setVersion((v) => v + 1);
    } });
  }, [listen, leagueId, seasonId]);

  return version;
}

// Puts a prefix in front of the page title (e.g. "Your pick · "), so a background browser tab shows it.
function useTitlePrefix(prefix: string) {
  useEffect(() => {
    if (!prefix) return;
    const original = document.title;
    document.title = prefix + original;
    return () => { document.title = original; };
  }, [prefix]);
}
