import { useEffect, useState } from "react";
import { deckApi, type BanListChoice, type DeckFormat, type LegalIn, type SeasonChoice, type SeasonStatus } from "../../../api/decks";
import { Loading } from "../../../components/Feedback";
import { fmtDay } from "../../explore/Explore";
import { Modal } from "../DeckDialogs";
import Select, { type SelectOption } from "../../../components/Select";

// The deck's format and checks (YGO-130): pick the format (a ban list and a release cutoff, or a league season, YGO-133),
// check against any list you can see, and see every official list the deck is legal in.

/** What the checks run against: the deck's format, no list, or one list (by id). */
export type Against = "format" | "none" | number;

/** "Test Goat List", or "House list (Frog League)" for a league's own list. */
export const listLabel = (l: Pick<BanListChoice, "name" | "league">) => (l.league ? `${l.name} (${l.league})` : l.name);

/** A drop-down of lists: official ones newest first, then each league's own. */
/** The lists as drop-down options: each league's own lists under its name, then the official ones. */
function listOptions(lists: BanListChoice[]): SelectOption[] {
  const leagues = [...new Set(lists.filter((l) => !l.official).map((l) => l.league ?? ""))];
  return [
    ...leagues.flatMap((g) => lists.filter((l) => !l.official && (l.league ?? "") === g)
      .map((l) => ({ value: String(l.id), label: l.name, group: `${g}'s lists` }))),
    ...lists.filter((l) => l.official).map((l) => ({ value: String(l.id), label: l.name, group: "Official TCG lists" })),
  ];
}

export function formatSummary(f: DeckFormat | null): string {
  if (!f) return "No format";
  if (f.unavailable) return "A league or league list you can't see any more";
  if (f.season) return f.season.name === f.season.league ? f.season.league : `${f.season.league} · ${f.season.name}`;
  const list = f.banList ? listLabel({ name: f.banList, league: f.league }) : "No ban list";
  return f.cutoff ? `${list} · cards to ${fmtDay(f.cutoff)}` : list;
}

/** What the format dialog saves: a list and cutoff, a league season, or nothing. */
export type FormatChoice =
  | { kind: "list"; banListId: number | null; tcgCutoff: string | null }
  | { kind: "season"; leagueId: string; seasonId: string }
  | { kind: "none" };

const STATUS_NOTE: Record<SeasonStatus, string> = { SETUP: "being set up", DRAFTING: "drafting", ACTIVE: "being played", COMPLETE: "finished" };

/** Which heading a league sits under: the ones you play in now first, finished ones last. */
function seasonGroup(s: SeasonChoice): string {
  if (!s.current || s.status === "COMPLETE") return "Finished";
  return s.player ? "Your leagues" : "Leagues you don't play in";
}
const GROUP_ORDER = ["Your leagues", "Leagues you don't play in", "Finished"];
const STATUS_ORDER: Record<SeasonStatus, number> = { ACTIVE: 0, DRAFTING: 1, SETUP: 2, COMPLETE: 3 };

/**
 * The leagues as drop-down options (YGO-192): grouped (yours in play first), the ones being played before those still
 * drafting or set up, then by name. Labelled by the league's name alone; an earlier season of an old multi-season
 * league adds its season's name, since there's no other way to tell them apart.
 */
function seasonOptions(seasons: SeasonChoice[]): SelectOption[] {
  return [...seasons]
    .sort((a, b) => GROUP_ORDER.indexOf(seasonGroup(a)) - GROUP_ORDER.indexOf(seasonGroup(b))
      || STATUS_ORDER[a.status] - STATUS_ORDER[b.status]
      || a.league.localeCompare(b.league, undefined, { sensitivity: "base" }))
    .map((s) => ({
      value: `${s.leagueId}/${s.seasonId}`,
      label: s.current || s.name === s.league ? s.league : `${s.league} (${s.name})`,
      hint: seasonGroup(s) === "Finished" ? (s.player ? "" : "you didn't play") : STATUS_NOTE[s.status],
      group: seasonGroup(s),
    }));
}

/**
 * Choose the deck's format: a list (optional) and a cutoff (optional; empty means the list's own date), or one of your
 * leagues' seasons (YGO-133), which brings its pool, its rules and your roster there.
 */
export function FormatDialog({ format, lists, onSave, onClose }: {
  format: DeckFormat | null;
  lists: BanListChoice[] | null;
  onSave: (choice: FormatChoice) => Promise<void>;
  onClose: () => void;
}) {
  const [kind, setKind] = useState<"list" | "season">(format?.season ? "season" : "list");
  const [listId, setListId] = useState<string>(format?.banListId ? String(format.banListId) : "");
  const [cutoff, setCutoff] = useState(format?.tcgCutoff ?? "");
  const [seasons, setSeasons] = useState<SeasonChoice[] | null>(null);
  const [seasonKey, setSeasonKey] = useState(format?.season ? `${format.season.leagueId}/${format.season.seasonId}` : "");
  useEffect(() => { deckApi.seasons().then(setSeasons, () => setSeasons([])); }, []);
  // With no season chosen yet, start on the first league in the list: one you play in, being played if there is one.
  useEffect(() => {
    if (seasonKey || !seasons) return;
    const first = seasonOptions(seasons)[0];
    const pick = seasons.find((s) => `${s.leagueId}/${s.seasonId}` === first?.value);
    if (pick) setSeasonKey(`${pick.leagueId}/${pick.seasonId}`);
  }, [seasons, seasonKey]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const chosen = lists?.find((l) => String(l.id) === listId) ?? null;
  const chosenSeason = seasons?.find((s) => `${s.leagueId}/${s.seasonId}` === seasonKey) ?? null;
  const save = async (choice: FormatChoice) => {
    setBusy(true);
    setError(null);
    try { await onSave(choice); onClose(); } catch (e) { setError((e as Error).message); setBusy(false); }
  };
  const submit = () => {
    if (kind === "season") {
      if (!chosenSeason) { setError("Choose a league"); return; }
      void save({ kind: "season", leagueId: chosenSeason.leagueId, seasonId: chosenSeason.seasonId });
    } else {
      void save({ kind: "list", banListId: listId ? Number(listId) : null, tcgCutoff: cutoff || null });
    }
  };
  return (
    <Modal title="Deck format" onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); submit(); }}>
        <p className="muted small">What the deck is built for. The checks use it, and the card search follows it.</p>
        <span className="layout-toggle format-kind" role="group" aria-label="Kind of format">
          <button type="button" className={kind === "list" ? "on" : ""} aria-pressed={kind === "list"} onClick={() => setKind("list")}>Ban list</button>
          <button type="button" className={kind === "season" ? "on" : ""} aria-pressed={kind === "season"} onClick={() => setKind("season")}>League</button>
        </span>
        {kind === "season" ? (
          !seasons ? <Loading /> : seasons.length === 0 ? (
            <p className="muted small">You aren't in a league yet.</p>
          ) : (
            <>
              <label className="field">
                <span>League</span>
                <Select value={seasonKey} onChange={setSeasonKey} autoFocus
                        options={seasonOptions(seasons)} />
              </label>
              <p className="muted small">
                The search shows the league's pool (its exceptions in, removed cards out): your roster and the free agents.
                The checks use its ban list, soft bans and league limits{chosenSeason?.player === false ? "" : ", and flag cards that aren't on your roster"}.
              </p>
              {chosenSeason && !chosenSeason.player && <p className="muted small">You don't play in this league, so there's no roster to check against.</p>}
            </>
          )
        ) : (
          <>
            {!lists ? <Loading /> : (
              <label className="field">
                <span>Ban list</span>
                <Select value={listId} onChange={setListId} autoFocus
                        options={[{ value: "", label: "None (up to 3 of any card)" }, ...listOptions(lists)]} />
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
          </>
        )}
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          {format && <button type="button" className="ghost" disabled={busy} onClick={() => void save({ kind: "none" })}>Clear the format</button>}
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={busy}>Save</button>
        </div>
      </form>
    </Modal>
  );
}

/**
 * A variant's format (YGO-222): the deck's, or a ban list of its own (its cutoff the list's date), for a version of the
 * deck under another list. The base always has the deck's format.
 */
export function VariantFormatDialog({ variant, own, deckFormat, lists, onSave, onClose }: {
  variant: string;
  own: DeckFormat | null;
  deckFormat: DeckFormat | null;
  lists: BanListChoice[] | null;
  onSave: (banListId: number | null) => Promise<void>;
  onClose: () => void;
}) {
  const [listId, setListId] = useState<string>(own?.banListId ? String(own.banListId) : "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const chosen = lists?.find((l) => String(l.id) === listId) ?? null;
  const submit = async () => {
    setBusy(true);
    setError(null);
    try { await onSave(listId ? Number(listId) : null); onClose(); } catch (e) { setError((e as Error).message); setBusy(false); }
  };
  return (
    <Modal title={`${variant}'s format`} onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
        <p className="muted small">
          A variant can be built for another ban list than the deck's: the checks and the card search on this tab follow
          it, and duels default to it.
        </p>
        {!lists ? <Loading /> : (
          <label className="field">
            <span>Ban list</span>
            <Select value={listId} onChange={setListId} autoFocus
                    options={[{ value: "", label: "The deck's format", hint: formatSummary(deckFormat) }, ...listOptions(lists)]} />
          </label>
        )}
        <p className="muted small">
          {chosen?.effectiveDate ? `Cards released in the TCG after ${fmtDay(chosen.effectiveDate)} are flagged.`
            : chosen ? "No release check." : "The variant follows the deck: change the format on the Base tab."}
        </p>
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={busy}>Save</button>
        </div>
      </form>
    </Modal>
  );
}

/** "Checked against": the deck's (or variant's) format (the default), none, or any list. A quiet drop-down (YGO-258). */
export function AgainstPicker({ value, format, lists, onChange, formatLabel = "The deck's format" }: {
  value: Against; format: DeckFormat | null; lists: BanListChoice[] | null; onChange: (a: Against) => void; formatLabel?: string;
}) {
  return (
    <label className="against">
      <span className="muted small">checked against</span>
      <Select className="sm compact" value={String(value)} ariaLabel="Check against" onChange={(v) => onChange(v === "format" || v === "none" ? v : Number(v))}
              options={[
                ...(format && !format.unavailable ? [{ value: "format", label: formatLabel, hint: formatSummary(format) }] : []),
                { value: "none", label: "No ban list" },
                ...(lists ? listOptions(lists) : []),
              ]} />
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
