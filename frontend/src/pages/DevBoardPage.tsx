import { useEffect, useState } from "react";
import { apiGet } from "../api/client";
import { useSession } from "../auth/session";

// The local sprint board (YGO-142): only under the backend's dev profile (the endpoint doesn't exist elsewhere, and
// the page says so). Done and awaiting merge come from git; ideas, next and in progress from docs/board.yaml.
// Epics (YGO-191) group the work into initiatives: "By epic" shows each one's open work as under way, ready to
// start, or waiting on something unfinished, so it's clear what can be picked up now.

type Status = "IDEA" | "NEXT" | "DOING" | "REVIEW" | "DONE";

interface Item {
  id: string;
  title: string | null;
  status: Status;
  notes: string | null;
  links: string[];
  branch: string | null;
  date: string | null;
  epic: string | null;
  needs: string[];
  /** The needs not done yet: empty means ready. */
  waitingOn: string[];
}

type When = "NOW" | "SOON" | "LATER";
interface Epic { id: string; title: string | null; goal: string | null; when: When; built: string[] }

interface Board { items: Item[]; epics: Epic[]; currentBranch: string | null; warning: string | null }

const WHEN_LABEL: Record<When, string> = { NOW: "Now", SOON: "Soon", LATER: "Later" };
const WHEN_ORDER: When[] = ["NOW", "SOON", "LATER"];
const STATUS_LABEL: Record<Status, string> = {
  IDEA: "idea", NEXT: "next", DOING: "in progress", REVIEW: "awaiting merge", DONE: "done",
};

type View = "epics" | "status";
const VIEW_KEY = "devBoard.view";

// Left to right as work flows (Theo, YGO-191): the backlog on the left, finished work on the right.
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
  const [view, setView] = useState<View>(() => (localStorage.getItem(VIEW_KEY) === "status" ? "status" : "epics"));
  const choose = (v: View) => { setView(v); localStorage.setItem(VIEW_KEY, v); };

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

  const titles = new Map(board.items.map((i) => [i.id.toUpperCase(), i.title ?? i.id]));
  const epicTitles = new Map(board.epics.map((e) => [e.id, e.title ?? e.id]));

  return (
    <div className="dev-board">
      <header className="dev-board-head">
        <h1>Board</h1>
        <span className="muted small">
          Local only. Done and awaiting merge come from git (as of the last fetch); the rest from <code>docs/board.yaml</code>.
          {board.currentBranch && <> Checked out: <code>{board.currentBranch}</code>.</>}
        </span>
        <span className="layout-toggle" role="group" aria-label="Show">
          <button type="button" className={view === "epics" ? "on" : ""} aria-pressed={view === "epics"}
                  onClick={() => choose("epics")}>By epic</button>
          <button type="button" className={view === "status" ? "on" : ""} aria-pressed={view === "status"}
                  onClick={() => choose("status")}>By status</button>
        </span>
        <button type="button" className="sm" onClick={load}>Refresh</button>
      </header>
      {board.warning && <p className="dev-board-warning">{board.warning}</p>}
      {view === "epics" ? <EpicView board={board} /> : <div className="dev-board-columns">
        {COLUMNS.map(([status, label, hint]) => {
          const items = board.items.filter((i) => i.status === status);
          const shown = status === "DONE" && !allDone ? items.slice(0, DONE_SHOWN) : items;
          return (
            <section key={status} className={`dev-board-column ${status.toLowerCase()}`} aria-label={label}>
              <h2>{label} <span className="muted">{items.length}</span></h2>
              {hint && <p className="muted small">{hint}</p>}
              {shown.map((i) => <BoardCard key={i.id} item={i} titles={titles} epics={epicTitles} />)}
              {items.length === 0 && <p className="muted small">Nothing here.</p>}
              {shown.length < items.length && (
                <button type="button" className="link sm" onClick={() => setAllDone(true)}>Show all {items.length}</button>
              )}
            </section>
          );
        })}
      </div>}
    </div>
  );
}

/** Lanes inside an epic. Ready: nothing unfinished in its way (an idea or a next ticket alike). */
const LANES: [string, string, (i: Item) => boolean][] = [
  ["Waiting", "On something unfinished", (i) => (i.status === "NEXT" || i.status === "IDEA") && i.waitingOn.length > 0],
  ["Ready", "Nothing in the way", (i) => (i.status === "NEXT" || i.status === "IDEA") && i.waitingOn.length === 0],
  ["Under way", "In progress or awaiting merge", (i) => i.status === "DOING" || i.status === "REVIEW"],
];

function EpicView({ board }: { board: Board }) {
  const titles = new Map(board.items.map((i) => [i.id.toUpperCase(), i.title ?? i.id]));
  const known = new Set(board.epics.map((e) => e.id));
  const open = board.items.filter((i) => i.status !== "DONE");
  // Epics in file order within now / soon / later; open work with no (known) epic comes last.
  const epics = WHEN_ORDER.flatMap((w) => board.epics.filter((e) => e.when === w));
  const unfiled = open.filter((i) => !i.epic || !known.has(i.epic));
  return (
    <div className="dev-board-epics">
      {epics.map((e) => (
        <EpicSection key={e.id} epic={e} items={open.filter((i) => i.epic === e.id)}
                     done={board.items.filter((i) => i.status === "DONE" && i.epic === e.id)} titles={titles} />
      ))}
      {unfiled.length > 0 && (
        <EpicSection epic={{ id: "", title: "No epic", goal: "Open work not filed under an epic yet.", when: "LATER", built: [] }}
                     items={unfiled} done={[]} titles={titles} />
      )}
    </div>
  );
}

function ticketNumber(id: string): number {
  const m = /^YGO-(\d+)$/i.exec(id);
  return m ? Number(m[1]) : -1;
}

function EpicSection({ epic, items, done, titles }: {
  epic: Epic; items: Item[]; done: Item[]; titles: Map<string, string>;
}) {
  // Newest first, like the Done column.
  const built = [...new Set([...epic.built, ...done.map((i) => i.id)])]
    .sort((a, b) => ticketNumber(b) - ticketNumber(a));
  return (
    <section className={`dev-board-epic when-${epic.when.toLowerCase()}`} aria-label={epic.title ?? epic.id}>
      <header className="dev-board-epic-head">
        <h2>{epic.title ?? epic.id}</h2>
        {epic.id && <span className={`pill${epic.when === "NOW" ? " accent" : ""}`}>{WHEN_LABEL[epic.when]}</span>}
        <span className="muted small">{items.length} open{built.length > 0 && <> · {built.length} built</>}</span>
      </header>
      {epic.goal && <p className="dev-board-epic-goal small">{epic.goal}</p>}
      <div className="dev-board-lanes">
        {LANES.map(([label, hint, test]) => {
          const lane = items.filter(test);
          return (
            <div key={label} className="dev-board-lane">
              <h3>{label} <span className="muted">{lane.length}</span></h3>
              <p className="muted small">{hint}</p>
              {lane.map((i) => <BoardCard key={i.id} item={i} titles={titles} showStatus />)}
              {lane.length === 0 && <p className="muted small">Nothing here.</p>}
            </div>
          );
        })}
        {/* Built last: an epic reads like the status view, backlog on the left, finished work on the right. */}
        <div className="dev-board-lane built">
          <h3>Built <span className="muted">{built.length}</span></h3>
          <p className="muted small">Finished tickets</p>
          {built.map((id) => (
            <p key={id} className="dev-board-built-row small">
              <code>{id}</code> <span className="muted">{titles.get(id.toUpperCase()) ?? ""}</span>
            </p>
          ))}
          {built.length === 0 && <p className="muted small">Nothing yet.</p>}
        </div>
      </div>
    </section>
  );
}

function BoardCard({ item, titles, epics, showStatus }: {
  item: Item; titles?: Map<string, string>; epics?: Map<string, string>; showStatus?: boolean;
}) {
  const ticket = /^YGO-\d+$/i.test(item.id);
  return (
    <article className="dev-board-card">
      <div className="dev-board-card-top">
        {/* A ticket shows its number; anything else is an idea not numbered yet (labelled only in Ideas). */}
        {ticket ? <strong className="dev-board-id">{item.id}</strong>
          : <span className="dev-board-id idea">{item.status === "IDEA" ? "idea" : "no ticket yet"}</span>}
        {/* The label on the left already says "idea" for an unnumbered idea. */}
        {showStatus && (ticket || item.status !== "IDEA") && <span className="muted small">{STATUS_LABEL[item.status]}</span>}
        {item.date && <span className="muted small">{new Date(item.date).toLocaleDateString()}</span>}
      </div>
      <p className="dev-board-title">{item.title ?? item.id}</p>
      {epics && item.epic && <p className="dev-board-epic-tag small muted">{epics.get(item.epic) ?? item.epic}</p>}
      {item.notes && <p className="dev-board-notes small">{item.notes}</p>}
      {item.waitingOn.length > 0 && (
        <p className="dev-board-waiting small">
          Waits on {item.waitingOn.map((n, k) => (
            <span key={n}>{k > 0 && ", "}<span title={n}>{titles?.get(n.toUpperCase()) ?? n}</span></span>
          ))}
        </p>
      )}
      {(item.branch || item.links.length > 0) && (
        <p className="dev-board-links small muted">
          {item.branch && <code>{item.branch}</code>}
          {item.links.map((l) => <code key={l}>{l}</code>)}
        </p>
      )}
    </article>
  );
}
