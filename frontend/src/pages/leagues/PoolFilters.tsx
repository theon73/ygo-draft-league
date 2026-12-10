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
export default function PoolFilters({ params, setOne, setSome, setList, clear, facets, hasBanList, showAvailable = false, live = false }: {
  params: URLSearchParams;
  setOne: (name: string, value: string) => void;
  setSome: (values: Record<string, string>) => void; // several at once (one URL update)
  setList: (name: MultiParam, values: string[]) => void;
  clear: () => void;
  facets: PoolFacets | null;
  hasBanList: boolean;
  showAvailable?: boolean;
  live?: boolean;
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
  const kinds = params.getAll("kind");
  const showsKind = (k: string) => kinds.length === 0 || kinds.includes(k);
  const active = activeFilterCount(params);
  const list = (name: MultiParam) => params.getAll(name);

  const sort = params.get("sort") ?? "";
  const words = ORDER_WORDS[sort] ?? ORDER_WORDS[""];
  const desc = params.get("dir") ? params.get("dir") === "DESC" : sort !== "";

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
      <details>
        <summary>More filters{active > 0 && ` (${active} on)`}</summary>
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
          {(active > 0 || kinds.length > 0) && <p><button type="button" onClick={() => { setQ(""); setCardText(""); clear(); }}>Clear all filters</button></p>}
        </div>
      </details>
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
