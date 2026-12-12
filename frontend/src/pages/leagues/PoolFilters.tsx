import { useEffect, useRef, useState } from "react";
import type { PoolFacets } from "../../api/client";
import ChipGroup from "../../components/ChipGroup";
import MultiSelect from "../../components/MultiSelect";
import { activeFilterCount, type MultiParam, type RangeParam } from "./poolQuery";
import Select from "../../components/Select";

// Search, sort and the browse filters. Within a filter, choices mean "any of these"; different
// filters must all match. So "Fusion, Synchro" + "Effect" = effect Fusions and effect Synchros.

const opts = (pairs: [string, string][]) => pairs.map(([value, label]) => ({ value, label }));
const KINDS = opts([["MONSTER", "Monsters"], ["SPELL", "Spells"], ["TRAP", "Traps"]]);
const DECKS = opts([["MAIN", "Main Deck"], ["EXTRA", "Extra Deck"]]);
const SUMMONS = opts([["RITUAL", "Ritual"], ["FUSION", "Fusion"], ["SYNCHRO", "Synchro"], ["XYZ", "Xyz"], ["LINK", "Link"]]);
const TEXTS = opts([["NORMAL", "Normal (no effect)"], ["EFFECT", "Effect"]]);
const ABILITIES = opts([["TUNER", "Tuner"], ["FLIP", "Flip"], ["UNION", "Union"], ["GEMINI", "Gemini"], ["SPIRIT", "Spirit"], ["TOON", "Toon"], ["PENDULUM", "Pendulum"]]);
const BAN = opts([["FORBIDDEN", "Forbidden"], ["LIMITED", "Limited"], ["SEMI_LIMITED", "Semi-Limited"], ["UNLIMITED", "Not on the list"]]);
const SORTS = opts([["", "Name"], ["RELEASE", "Release date"], ["ATK", "ATK"], ["DEF", "DEF"], ["LEVEL", "Level/Rank/Link"]]);
// The direction (YGO-144): ?dir=ASC|DESC, or missing for the sort's default (names A to Z, the rest newest or highest
// first; the backend applies the same default). What each direction means for each sort, for the toggle's label.
const ORDER_WORDS: Record<string, [asc: string, desc: string]> = {
  "": ["A to Z", "Z to A"], RELEASE: ["Oldest first", "Newest first"], ATK: ["Low to high", "High to low"],
  DEF: ["Low to high", "High to low"], LEVEL: ["Low to high", "High to low"],
};
const RANGES: { name: RangeParam; label: string }[] = [
  { name: "level", label: "Level" }, { name: "rank", label: "Rank" }, { name: "link", label: "Link rating" },
  { name: "atk", label: "ATK" }, { name: "def", label: "DEF" }, { name: "scale", label: "Pendulum scale" },
];
const plain = (values: string[]) => values.map((v) => ({ value: v, label: v }));

// showAvailable: offer "Available only" (once the draft has started and cards have owners).
// live: search as you type (a moment after the last key) instead of with a Search button; the deck editor's search (YGO-129).
// drawer: "More filters" opens as a drawer over the whole panel instead of inline, and the filters that are on show as
// removable chips under the button (the deck editor, YGO-161: inline, a long filter list crowded out the results). The
// drawer is absolutely placed, so the nearest positioned ancestor is what it covers. total: the live result count it shows.
export default function PoolFilters({ params, setOne, setSome, setList, clear, facets, hasBanList, showAvailable = false, live = false, drawer }: {
  params: URLSearchParams;
  setOne: (name: string, value: string) => void;
  setSome: (values: Record<string, string>) => void; // several at once (one URL update)
  setList: (name: MultiParam, values: string[]) => void;
  clear: () => void;
  facets: PoolFacets | null;
  hasBanList: boolean;
  showAvailable?: boolean;
  live?: boolean;
  drawer?: { total: number | null };
}) {
  const [q, setQ] = useState(params.get("q") ?? "");
  const [cardText, setCardText] = useState(params.get("cardText") ?? "");
  const applied = useRef({ q: q.trim(), cardText: cardText.trim() });
  const setSomeLatest = useRef(setSome);   // a new function every render; the timer shouldn't restart for that
  setSomeLatest.current = setSome;
  useEffect(() => {
    if (!live) return;
    const next = { q: q.trim(), cardText: cardText.trim() };
    if (next.q === applied.current.q && next.cardText === applied.current.cardText) return;
    const t = window.setTimeout(() => { applied.current = next; setSomeLatest.current(next); }, 300);
    return () => window.clearTimeout(t);
  }, [live, q, cardText]);
  // Live mode isn't remounted when the URL's search changes (that would drop focus while typing), so follow the URL when
  // something else changes it: "Clear all" in the drawer, or Back.
  const urlQ = params.get("q") ?? "", urlText = params.get("cardText") ?? "";
  useEffect(() => {
    if (!live) return;
    if (urlQ !== applied.current.q) { applied.current = { ...applied.current, q: urlQ }; setQ(urlQ); }
    if (urlText !== applied.current.cardText) { applied.current = { ...applied.current, cardText: urlText }; setCardText(urlText); }
  }, [live, urlQ, urlText]);
  const kinds = params.getAll("kind");
  const showsKind = (k: string) => kinds.length === 0 || kinds.includes(k);
  const active = activeFilterCount(params);
  const list = (name: MultiParam) => params.getAll(name);

  const clearAll = () => { setQ(""); setCardText(""); clear(); };
  // The drawer's filters: everything under "More filters" (the name, card text, sort and kinds stay out on the panel).
  const [open, setOpen] = useState(false);
  const chips = activeChips(params, setSome, setList);
  const moreOn = chips.length;
  const clearMore = () => {
    const next: Record<string, string> = {};
    for (const r of RANGES) { next[`${r.name}Min`] = ""; next[`${r.name}Max`] = ""; }
    for (const m of MORE_MULTI) next[m] = "";
    setSome(next);
  };
  // A panel that scrolls as a whole (a short window) scrolls back to its top, so the drawer covers what's on screen.
  useEffect(() => {
    if (open) document.querySelector(".editor-search")?.scrollTo({ top: 0 });
  }, [open]);

  const sort = params.get("sort") ?? "";
  const words = ORDER_WORDS[sort] ?? ORDER_WORDS[""];
  const desc = params.get("dir") ? params.get("dir") === "DESC" : sort !== "";

  const sections = (
      <div className="filter-sections">
        {showsKind("MONSTER") && (
          <section>
            <h5>Monsters</h5>
            <ChipGroup label="Deck" options={DECKS} selected={list("deck")} onChange={(v) => setList("deck", v)} />
            <ChipGroup label="Summon" options={SUMMONS} selected={list("summon")} onChange={(v) => setList("summon", v)} />
            <ChipGroup label="Card" options={TEXTS} selected={list("text")} onChange={(v) => setList("text", v)} />
            <ChipGroup label="Ability" options={ABILITIES} selected={list("ability")} onChange={(v) => setList("ability", v)} />
            <ChipGroup label="Attribute" options={plain(facets?.attributes ?? [])} selected={list("attribute")} onChange={(v) => setList("attribute", v)} />
            <MultiSelect label="Type" options={facets?.monsterTypes ?? []} selected={list("monsterType")} onChange={(v) => setList("monsterType", v)} />
            <div className="ranges">
              {RANGES.map((r) => (
                <Range key={r.name} label={r.label} min={params.get(`${r.name}Min`) ?? ""} max={params.get(`${r.name}Max`) ?? ""}
                       onChange={(end, value) => setOne(`${r.name}${end}`, value)} />
              ))}
            </div>
          </section>
        )}
        {showsKind("SPELL") && (facets?.spellTypes.length ?? 0) > 0 && (
          <section>
            <h5>Spells</h5>
            <ChipGroup label="Type" options={plain(facets!.spellTypes)} selected={list("spellType")} onChange={(v) => setList("spellType", v)} />
          </section>
        )}
        {showsKind("TRAP") && (facets?.trapTypes.length ?? 0) > 0 && (
          <section>
            <h5>Traps</h5>
            <ChipGroup label="Type" options={plain(facets!.trapTypes)} selected={list("trapType")} onChange={(v) => setList("trapType", v)} />
          </section>
        )}
        <section>
          <h5>Any card</h5>
          <MultiSelect label="Archetype" options={facets?.archetypes ?? []} selected={list("archetype")} onChange={(v) => setList("archetype", v)} />
          {hasBanList && <ChipGroup label="Ban list" options={BAN} selected={list("banStatus")} onChange={(v) => setList("banStatus", v)} />}
        </section>
        {!drawer && (active > 0 || kinds.length > 0) && <p><button type="button" onClick={clearAll}>Clear all filters</button></p>}
      </div>
  );

  return (
    <div className="pool-filters">
      <form onSubmit={(e) => { e.preventDefault(); setSome({ q: q.trim(), cardText: cardText.trim() }); }}>
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Name contains" aria-label="Name contains" />
        <input value={cardText} onChange={(e) => setCardText(e.target.value)} placeholder="Card text contains (e.g. banish)"
               aria-label="Card text contains" maxLength={100} />
        {!live && <button type="submit">Search</button>}
        <span className="sort-control">
          {/* A new sort starts in its own default direction. */}
          <Select value={sort} onChange={(v) => setSome({ sort: v, dir: "" })} ariaLabel="Sort by"
                  options={SORTS.map((o) => ({ value: o.value, label: `Sort: ${o.label}` }))} />
          <button type="button" className="sort-dir" onClick={() => setOne("dir", desc ? "ASC" : "DESC")}
                  aria-label={`${words[desc ? 1 : 0]}; switch to ${words[desc ? 0 : 1].toLowerCase()}`} title={words[desc ? 1 : 0]}>
            <span aria-hidden="true">{desc ? "↓" : "↑"}</span>
          </button>
        </span>
      </form>
      <ChipGroup label="Show" options={KINDS} selected={kinds} onChange={(v) => setList("kind", v)} />
      {showAvailable && (
        <label className="check">
          <input type="checkbox" checked={params.get("available") === "true"} onChange={(e) => setOne("available", e.target.checked ? "true" : "")} />{" "}
          Available only <span className="muted">(not drafted yet, and draftable)</span>
        </label>
      )}
      {drawer ? (
        <>
          <div className="filter-bar">
            <button type="button" className="sm filter-open" aria-expanded={open} onClick={() => setOpen(true)}>
              More filters{moreOn > 0 && <span className="filter-count">{moreOn}</span>}
            </button>
            {chips.map((c) => (
              <button key={c.key} type="button" className="filter-chip" onClick={c.remove} title={`Remove: ${c.label}`}>
                {c.label} <span aria-hidden="true">✕</span>
              </button>
            ))}
          </div>
          {open && (
            <div className="filter-drawer" role="dialog" aria-label="More filters" onKeyDown={(e) => { if (e.key === "Escape") setOpen(false); }}>
              <div className="filter-drawer-head">
                <h2>More filters</h2>
                <button type="button" className="ghost sm" onClick={() => setOpen(false)} aria-label="Close the filters">✕</button>
              </div>
              <div className="filter-drawer-body">{sections}</div>
              <div className="filter-drawer-foot">
                <span className="muted small">{drawer.total === null ? "…" : `${drawer.total.toLocaleString()} card${drawer.total === 1 ? "" : "s"}`}</span>
                <button type="button" className="ghost sm" disabled={moreOn === 0} onClick={clearMore}>Clear these</button>
                <button type="button" className="primary sm" autoFocus onClick={() => setOpen(false)}>Done</button>
              </div>
            </div>
          )}
        </>
      ) : (
        <details>
          <summary>More filters{active > 0 && ` (${active} on)`}</summary>
          {sections}
        </details>
      )}
    </div>
  );
}

// A min–max pair that applies on Enter or when the box loses focus, not on every keystroke.
function Range({ label, min, max, onChange }: { label: string; min: string; max: string; onChange: (end: "Min" | "Max", value: string) => void }) {
  return (
    <span className="range">
      {/* Keyed on the URL value, so clearing filters (or Back) resets what the box shows. */}
      {label} <NumberBox key={`min-${min}`} value={min} placeholder="min" label={`${label} minimum`} onCommit={(v) => onChange("Min", v)} />
      –<NumberBox key={`max-${max}`} value={max} placeholder="max" label={`${label} maximum`} onCommit={(v) => onChange("Max", v)} />
    </span>
  );
}

function NumberBox({ value, placeholder, label, onCommit }: { value: string; placeholder: string; label: string; onCommit: (v: string) => void }) {
  const [draft, setDraft] = useState(value);
  const commit = () => { if (draft.trim() !== value) onCommit(draft.trim()); };
  return (
    <input type="number" className="narrow-num" placeholder={placeholder} aria-label={label} value={draft}
           onChange={(e) => setDraft(e.target.value)} onBlur={commit}
           onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); commit(); } }} />
  );
}

/** The multi-choice filters under "More filters": every one but the kinds, which sit on the panel. */
const MORE_MULTI: MultiParam[] = ["deck", "summon", "text", "ability", "attribute", "monsterType", "spellType", "trapType", "archetype", "banStatus"];
const LABELS: Record<string, string> = Object.fromEntries([...DECKS, ...SUMMONS, ...TEXTS, ...ABILITIES, ...BAN].map((o) => [o.value, o.label]));
// Where a bare value wouldn't say what it filters ("Ritual" could be a summon or a spell type).
const PREFIX: Partial<Record<MultiParam, string>> = { summon: "Summon", text: "", spellType: "Spell", trapType: "Trap", monsterType: "", banStatus: "" };

/** The drawer's filters that are on, one chip per choice or range, each with a way to take it off. */
function activeChips(params: URLSearchParams, setSome: (values: Record<string, string>) => void, setList: (name: MultiParam, values: string[]) => void) {
  const chips: { key: string; label: string; remove: () => void }[] = [];
  for (const name of MORE_MULTI) {
    const values = params.getAll(name);
    for (const v of values) {
      const label = LABELS[v] ?? v;
      const prefix = PREFIX[name];
      chips.push({ key: `${name}=${v}`, label: prefix ? `${prefix}: ${label}` : label, remove: () => setList(name, values.filter((x) => x !== v)) });
    }
  }
  for (const r of RANGES) {
    const min = params.get(`${r.name}Min`), max = params.get(`${r.name}Max`);
    if (!min && !max) continue;
    const label = min && max ? `${r.label} ${min}–${max}` : min ? `${r.label} ≥ ${min}` : `${r.label} ≤ ${max}`;
    chips.push({ key: r.name, label, remove: () => setSome({ [`${r.name}Min`]: "", [`${r.name}Max`]: "" }) });   // one URL update (see usePoolParams)
  }
  return chips;
}
