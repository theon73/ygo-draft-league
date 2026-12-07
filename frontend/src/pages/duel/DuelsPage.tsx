import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ApiError } from "../../api/client";
import { type DuelSummary, type PracticeDeck, duelApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import { useConfirm, useToast } from "../../components/Feedback";

type Tab = "ongoing" | "finished" | "archived";

const TABS: { id: Tab; label: string; empty: string }[] = [
  { id: "ongoing", label: "Ongoing", empty: "No duel in progress." },
  { id: "finished", label: "Finished", empty: "No finished duels. Archived ones are under Archived." },
  { id: "archived", label: "Archived", empty: "Nothing archived. Archive a finished duel to tidy it away." },
];

/**
 * Duels (YGO-112): start a practice duel with one of your finished Gauntlet decks against the bot, who plays a random
 * finished Gauntlet deck from the same card pool; and your duels, to carry on (only those in progress, YGO-114), archive
 * (finished ones, YGO-113) or delete.
 */
export default function DuelsPage() {
  const { session } = useSession();
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [duels, setDuels] = useState<DuelSummary[] | null>(null);
  const [archived, setArchived] = useState<DuelSummary[] | null>(null);
  const [chosenTab, setChosenTab] = useState<Tab | null>(null);
  const [starting, setStarting] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const reload = useCallback(() => {
    duelApi.list().then(setDuels).catch(() => setDuels([]));
    duelApi.list(true).then(setArchived).catch(() => setArchived([]));
  }, []);

  useEffect(() => {
    if (!session?.user) return;
    duelApi.practiceDecks().then(setDecks).catch(() => setDecks([]));
    reload();
  }, [session?.user, reload]);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Duels</h1>
        <p>Sign in to duel.</p>
      </div>
    );
  }

  async function start(deck: string) {
    setStarting(deck);
    setError(null);
    try {
      const { id } = await duelApi.startPractice(deck);
      navigate(`/duels/${id}`);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Couldn't start the duel");
      setStarting(null);
    }
  }

  const lists: Record<Tab, DuelSummary[]> = {
    ongoing: duels?.filter((d) => d.status === "ACTIVE") ?? [],
    finished: duels?.filter((d) => d.status !== "ACTIVE") ?? [],
    archived: archived ?? [],
  };
  // Open on what's in progress, else what's finished; your own pick wins once made.
  const tab: Tab = chosenTab ?? (lists.ongoing.length > 0 ? "ongoing" : "finished");
  const shown = lists[tab];

  return (
    <div className="page duels-page">
      <h1>Duels</h1>

      <section>
        <h2>Practice</h2>
        <p className="muted">
          Pick one of your finished Gauntlet decks. The bot plays a random finished Gauntlet deck from the same card pool.
        </p>
        {error && <p className="bad" role="alert">{error}</p>}
        {decks === null ? (
          <p className="muted">Loading…</p>
        ) : decks.length === 0 ? (
          <p>You have no finished Gauntlet decks yet. <Link to="/gauntlets">Draft one in a Gauntlet</Link>, then come back.</p>
        ) : (
          <ul className="duel-list">
            {decks.map((d) => (
              <li key={d.id} className="duel-list-item">
                <div>
                  <strong>{d.name}</strong>
                  <span className="muted"> · {d.gauntlet} · cards to {formatDate(d.tcgCutoff)}</span>
                </div>
                <button type="button" className="primary" disabled={starting !== null} onClick={() => start(d.id)}>
                  {starting === d.id ? "Starting…" : "Duel the bot"}
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section>
        <h2>Your duels</h2>
        <nav className="tabs small" aria-label="Your duels">
          {TABS.map((t) => (
            <button key={t.id} type="button" className={t.id === tab ? "active" : ""} aria-pressed={t.id === tab}
              onClick={() => setChosenTab(t.id)}>
              {t.label}{lists[t.id].length > 0 && <span className="tab-count">{lists[t.id].length}</span>}
            </button>
          ))}
        </nav>
        {duels === null ? <p className="muted">Loading…</p>
          : shown.length === 0 ? <p className="muted">{TABS.find((t) => t.id === tab)!.empty}</p>
          : <ul className="duel-list">{shown.map((d) => <DuelRow key={d.id} duel={d} onChange={reload} />)}</ul>}
      </section>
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
        <span className="muted"> · {new Date(duel.createdAt).toLocaleString()}</span>
      </div>
      <span className={`duel-outcome ${outcome === "Won" ? "won" : outcome === "Lost" ? "lost" : ""}`}>{outcome}</span>
      <div className="duel-row-actions">
        {/* Only a duel in progress opens: a finished one can't be played on (replays may come later). */}
        {active && <Link to={`/duels/${duel.id}`} className="button sm primary">Resume</Link>}
        {!active && (duel.archived
          ? <button type="button" className="sm ghost" disabled={busy} onClick={() => act(() => duelApi.unarchive(duel.id), "Moved back to Finished")}>Unarchive</button>
          : <button type="button" className="sm ghost" disabled={busy} onClick={() => act(() => duelApi.archive(duel.id), "Archived")}>Archive</button>)}
        <button type="button" className="sm ghost danger-text" disabled={busy} onClick={remove}>Delete</button>
      </div>
    </li>
  );
}

function formatDate(iso: string): string {
  return new Date(`${iso}T00:00:00`).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
}
