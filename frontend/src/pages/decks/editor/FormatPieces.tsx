import { useEffect, useState } from "react";
import type { BanListChoice, DeckFormat, LegalIn } from "../../../api/decks";
import { Loading } from "../../../components/Feedback";
import { fmtDay } from "../../explore/Explore";
import { Modal } from "../DeckDialogs";

// The deck's format and checks (YGO-130): pick the format (a ban list and a release cutoff), check against any list you
// can see, and see every official list the deck is legal in.

/** What the checks run against: the deck's format, no list, or one list (by id). */
export type Against = "format" | "none" | number;

/** "Test Goat List", or "House list (Frog League)" for a league's own list. */
export const listLabel = (l: Pick<BanListChoice, "name" | "league">) => (l.league ? `${l.name} (${l.league})` : l.name);

/** A drop-down of lists: official ones newest first, then each league's own. */
function ListOptions({ lists }: { lists: BanListChoice[] }) {
  const official = lists.filter((l) => l.official);
  const leagues = [...new Set(lists.filter((l) => !l.official).map((l) => l.league ?? ""))];
  return (
    <>
      {leagues.map((g) => (
        <optgroup key={g} label={`${g}'s lists`}>
          {lists.filter((l) => !l.official && (l.league ?? "") === g).map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
        </optgroup>
      ))}
      <optgroup label="Official TCG lists">
        {official.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
      </optgroup>
    </>
  );
}

export function formatSummary(f: DeckFormat | null): string {
  if (!f) return "No format";
  if (f.unavailable) return "A league list you can't see any more";
  const list = f.banList ? listLabel({ name: f.banList, league: f.league }) : "No ban list";
  return f.cutoff ? `${list} · cards to ${fmtDay(f.cutoff)}` : list;
}

/** Choose the deck's format: a list (optional) and a cutoff (optional; empty means the list's own date). */
export function FormatDialog({ format, lists, onSave, onClose }: {
  format: DeckFormat | null;
  lists: BanListChoice[] | null;
  onSave: (banListId: number | null, tcgCutoff: string | null) => Promise<void>;
  onClose: () => void;
}) {
  const [listId, setListId] = useState<string>(format?.banListId ? String(format.banListId) : "");
  const [cutoff, setCutoff] = useState(format?.tcgCutoff ?? "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const chosen = lists?.find((l) => String(l.id) === listId) ?? null;
  const save = async (id: number | null, date: string | null) => {
    setBusy(true);
    setError(null);
    try { await onSave(id, date); onClose(); } catch (e) { setError((e as Error).message); setBusy(false); }
  };
  return (
    <Modal title="Deck format" onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); void save(listId ? Number(listId) : null, cutoff || null); }}>
        <p className="muted small">What the deck is built for. The checks use it, and the card search shows only cards released by its date.</p>
        {!lists ? <Loading /> : (
          <label className="field">
            <span>Ban list</span>
            <select value={listId} onChange={(e) => setListId(e.target.value)} autoFocus>
              <option value="">None (up to 3 of any card)</option>
              <ListOptions lists={lists} />
            </select>
          </label>
        )}
        <label className="field">
          <span>Cards released by <span className="muted">(optional)</span></span>
          <input type="date" value={cutoff} onChange={(e) => setCutoff(e.target.value)} />
        </label>
        <p className="muted small">
          {cutoff ? `Cards released in the TCG after ${fmtDay(cutoff)} are flagged.`
            : chosen?.effectiveDate ? `Empty: the list's own date, ${fmtDay(chosen.effectiveDate)}.` : "Empty: no release check."}
        </p>
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          {format && <button type="button" className="ghost" disabled={busy} onClick={() => void save(null, null)}>Clear the format</button>}
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={busy}>Save</button>
        </div>
      </form>
    </Modal>
  );
}

/** "Check against": the deck's format (the default), none, or any list. */
export function AgainstPicker({ value, format, lists, onChange }: {
  value: Against; format: DeckFormat | null; lists: BanListChoice[] | null; onChange: (a: Against) => void;
}) {
  return (
    <label className="against">
      <span className="muted small">Check against</span>
      <select value={String(value)} onChange={(e) => {
        const v = e.target.value;
        onChange(v === "format" || v === "none" ? v : Number(v));
      }}>
        {format && !format.unavailable && <option value="format">The deck's format ({formatSummary(format)})</option>}
        <option value="none">No ban list</option>
        {lists && <ListOptions lists={lists} />}
      </select>
    </label>
  );
}

/** Runs of consecutive official lists the deck passes, oldest first. */
export function legalRuns(lists: LegalIn[]): LegalIn[][] {
  const runs: LegalIn[][] = [];
  let run: LegalIn[] = [];
  for (const l of lists) {
    if (l.legal) run.push(l);
    else if (run.length) { runs.push(run); run = []; }
  }
  if (run.length) runs.push(run);
  return runs;
}

/** Every official list the saved deck passes (copies, and cards released by the list's date). */
export function LegalInDialog({ load, onClose }: { load: () => Promise<LegalIn[]>; onClose: () => void }) {
  const [lists, setLists] = useState<LegalIn[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => { load().then(setLists, (e: Error) => setError(e.message)); }, [load]);
  const runs = lists ? legalRuns(lists) : [];
  const count = lists?.filter((l) => l.legal).length ?? 0;
  return (
    <Modal title="Legal in" className="legal-in" onClose={onClose}>
      <p className="muted small">
        Each official TCG list the deck keeps to: no more copies than the list allows, and every card released by the list's date.
        Deck sizes don't count here.
      </p>
      {error ? <p className="bad">{error}</p> : !lists ? <Loading /> : count === 0 ? (
        <p>Not legal under any official list.</p>
      ) : (
        <>
          <p><strong>{count}</strong> of {lists.length} lists{runs.length > 1 ? `, in ${runs.length} stretches` : ""}:</p>
          <ul className="legal-runs">
            {runs.map((r) => (
              <li key={r[0].banListId}>
                {r.length === 1 ? <>{r[0].name}</> : <>{r[0].name} <span className="muted">to</span> {r.at(-1)!.name} <span className="muted">({r.length} lists)</span></>}
              </li>
            ))}
          </ul>
        </>
      )}
      <div className="dialog-actions"><button type="button" className="primary" onClick={onClose}>Close</button></div>
    </Modal>
  );
}
