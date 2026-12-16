import { useCallback, useEffect, useState } from "react";
import { setDeckLibrary } from "../../api/client";
import { Link, useSearchParams } from "react-router-dom";
import { type DuelSummary, duelApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import { useConfirm, useToast } from "../../components/Feedback";
import DuelLobby, { type LobbyTab } from "./DuelLobby";
import { useWorkspace } from "../../hooks/useWorkspace";
import { shortDate } from "./MatchPage";

type Tab = "ongoing" | "finished";

const TABS: { id: Tab; label: string; empty: string }[] = [
  { id: "ongoing", label: "Ongoing", empty: "No duel in progress." },
  { id: "finished", label: "Finished", empty: "No finished duels yet." },
];

/**
 * The duel lobby (YGO-127) and your duels (YGO-112): carry on the ones in progress (YGO-114), watch finished ones again
 * (YGO-125), or delete one (YGO-113). `?deck=` preselects one of your decks in the lobby: the Gauntlet's "Duel a bot
 * with this deck" comes here with it. `?tab=gauntlet` opens the lobby's Gauntlet tab (YGO-159); without it, the lobby picks.
 */
export default function DuelsPage() {
  const { session } = useSession();
  useWorkspace();
  const [params, setParams] = useSearchParams();
  const tabParam = params.get("tab");
  const lobbyTab: LobbyTab | null = tabParam === "gauntlet" || tabParam === "decks" ? tabParam : null;
  const [duels, setDuels] = useState<DuelSummary[] | null>(null);
  const [chosenTab, setChosenTab] = useState<Tab | null>(null);

  const reload = useCallback(() => {
    duelApi.list().then(setDuels).catch(() => setDuels([]));
  }, []);

  useEffect(() => {
    if (!session?.user) return;
    reload();
  }, [session?.user, reload]);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Bot Duel</h1>
        <p>Sign in to duel.</p>
      </div>
    );
  }

  const lists: Record<Tab, DuelSummary[]> = {
    ongoing: duels?.filter((d) => d.status === "ACTIVE") ?? [],
    finished: duels?.filter((d) => d.status !== "ACTIVE") ?? [],
  };
  // Open on what's in progress, else what's finished; your own pick wins once made.
  const tab: Tab = chosenTab ?? (lists.ongoing.length > 0 ? "ongoing" : "finished");
  const shown = lists[tab];

  return (
    <div className="page duels-page">
      <h1>Bot Duel</h1>
      {/* YGO-202: from tablet width up, the form on the left and your duels in a narrower column on the right, the page
          the window's height and each column scrolling on its own; a phone stacks them. */}
      <div className="duels-columns">
        <div className="duels-main">
          <DuelLobby initialDeck={params.get("deck")} tab={lobbyTab}
                     onTab={(t) => setParams((p) => { p.set("tab", t); return p; }, { replace: true })} />
          {session?.user?.admin && (
            <div className="admin-tools small">
              <span className="pill">Admin</span>
              <Link to="/decks" onClick={() => setDeckLibrary("bots")}>Bot decks</Link>
              <span className="muted">the [Bot Decks] library: its top-level folders are the formats</span>
            </div>
          )}
        </div>
        <section className="duels-side">
          <h2>Your duels</h2>
          <nav className="tabs small" aria-label="Your duels">
            {TABS.map((t) => (
              <button key={t.id} type="button" className={t.id === tab ? "active" : ""} aria-pressed={t.id === tab}
                onClick={() => setChosenTab(t.id)}>
                {t.label}{lists[t.id].length > 0 && <span className="tab-count">{lists[t.id].length}</span>}
              </button>
            ))}
          </nav>
          <div className="duels-side-list">
            {duels === null ? <p className="muted">Loading…</p>
              : shown.length === 0 ? <p className="muted">{TABS.find((t) => t.id === tab)!.empty}</p>
              : <ul className="duel-list">{shown.map((d) => <DuelRow key={d.id} duel={d} onChange={reload} />)}</ul>}
          </div>
        </section>
      </div>
    </div>
  );
}

function DuelRow({ duel, onChange }: { duel: DuelSummary; onChange: () => void }) {
  const confirm = useConfirm();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const r = duel.result;
  const active = duel.status === "ACTIVE";
  const outcome = duel.status === "VOID" ? "Can't be resumed"
    : !r ? "In progress"
    : r.winner === null ? "Draw" : r.winner === duel.player ? "Won" : "Lost";
  const title = duel.opponent ? `vs ${duel.opponent}` : duel.purpose === "TEST" ? "Test duel" : "Duel";

  async function act(what: () => Promise<unknown>, done: string) {
    setBusy(true);
    try {
      await what();
      toast(done, "good");
      onChange();
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!(await confirm({
      title: "Delete this duel?",
      message: active
        ? <>It isn't finished: deleting it ends it, and its moves are erased. It can't be undone.</>
        : <>It's removed from your duels and its moves are erased. It can't be undone.</>,
      confirmLabel: "Delete duel", danger: true,
    }))) return;
    await act(() => duelApi.remove(duel.id), "Duel deleted");
  }

  return (
    <li className="duel-list-item">
      <div>
        <strong>{title}</strong>
      </div>
      <span className="muted duel-list-date">{shortDate(duel.createdAt)}</span>
      <span className={`duel-outcome ${outcome === "Won" ? "won" : outcome === "Lost" ? "lost" : ""}`}>{outcome}</span>
      <div className="duel-row-actions">
        {/* A duel in progress resumes; a finished one can be watched again (YGO-125). */}
        {active && <Link to={`/duels/${duel.id}`} className="button sm primary">Resume</Link>}
        {duel.status === "FINISHED" && <Link to={`/duels/${duel.id}/replay`} className="button sm">Watch replay</Link>}
        <button type="button" className="sm ghost danger-text" disabled={busy} onClick={remove}>Delete</button>
      </div>
    </li>
  );
}
