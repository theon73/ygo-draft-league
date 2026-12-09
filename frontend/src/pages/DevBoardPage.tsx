import { useEffect, useState } from "react";
import { apiGet } from "../api/client";
import { useSession } from "../auth/session";

// The local sprint board (YGO-142): only under the backend's dev profile (the endpoint doesn't exist elsewhere, and
// the page says so). Done and awaiting merge come from git; ideas, next and in progress from docs/board.yaml.

type Status = "IDEA" | "NEXT" | "DOING" | "REVIEW" | "DONE";

interface Item {
  id: string;
  title: string | null;
  status: Status;
  notes: string | null;
  links: string[];
  branch: string | null;
  date: string | null;
}

interface Board { items: Item[]; currentBranch: string | null; warning: string | null }

const COLUMNS: [Status, string, string][] = [
  ["IDEA", "Ideas", "Not planned yet"],
  ["NEXT", "Next", "Agreed, in order"],
  ["DOING", "In progress", ""],
  ["REVIEW", "Awaiting merge", "Pushed, not on main"],
  ["DONE", "Done", "Merged into main"],
];

/** How many Done cards show before "Show all". */
const DONE_SHOWN = 12;

export default function DevBoardPage() {
  const { session } = useSession();
  const [board, setBoard] = useState<Board | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [allDone, setAllDone] = useState(false);

  const load = () => {
    apiGet<Board>("/dev/board").then((b) => { setBoard(b); setError(null); })
      .catch(() => setError("The board only runs locally, with the backend's dev profile (./gradlew bootRun -Pdev)."));
  };
  useEffect(() => {
    if (session?.devLogin) load();
  }, [session?.devLogin]);

  if (session && !session.devLogin) return <p className="muted">The board only runs locally, with the dev profile.</p>;
  if (error) return <p className="muted">{error}</p>;
  if (!board) return <p className="muted">Loading the board…</p>;

  return (
    <div className="dev-board">
      <header className="dev-board-head">
        <h1>Board</h1>
        <span className="muted small">
          Local only. Done and awaiting merge come from git (as of the last fetch); the rest from <code>docs/board.yaml</code>.
          {board.currentBranch && <> Checked out: <code>{board.currentBranch}</code>.</>}
        </span>
        <button type="button" className="sm" onClick={load}>Refresh</button>
      </header>
      {board.warning && <p className="dev-board-warning">{board.warning}</p>}
      <div className="dev-board-columns">
        {COLUMNS.map(([status, label, hint]) => {
          const items = board.items.filter((i) => i.status === status);
          const shown = status === "DONE" && !allDone ? items.slice(0, DONE_SHOWN) : items;
          return (
            <section key={status} className={`dev-board-column ${status.toLowerCase()}`} aria-label={label}>
              <h2>{label} <span className="muted">{items.length}</span></h2>
              {hint && <p className="muted small">{hint}</p>}
              {shown.map((i) => <BoardCard key={i.id} item={i} />)}
              {items.length === 0 && <p className="muted small">Nothing here.</p>}
              {shown.length < items.length && (
                <button type="button" className="link sm" onClick={() => setAllDone(true)}>Show all {items.length}</button>
              )}
            </section>
          );
        })}
      </div>
    </div>
  );
}

function BoardCard({ item }: { item: Item }) {
  const ticket = /^YGO-\d+$/i.test(item.id);
  return (
    <article className="dev-board-card">
      <div className="dev-board-card-top">
        {/* A ticket shows its number; anything else is an idea not numbered yet (labelled only in Ideas). */}
        {ticket ? <strong className="dev-board-id">{item.id}</strong>
          : <span className="dev-board-id idea">{item.status === "IDEA" ? "idea" : "no ticket yet"}</span>}
        {item.date && <span className="muted small">{new Date(item.date).toLocaleDateString()}</span>}
      </div>
      <p className="dev-board-title">{item.title ?? item.id}</p>
      {item.notes && <p className="dev-board-notes small">{item.notes}</p>}
      {(item.branch || item.links.length > 0) && (
        <p className="dev-board-links small muted">
          {item.branch && <code>{item.branch}</code>}
          {item.links.map((l) => <code key={l}>{l}</code>)}
        </p>
      )}
    </article>
  );
}
