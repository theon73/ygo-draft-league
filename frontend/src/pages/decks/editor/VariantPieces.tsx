import Select from "../../../components/Select";
import { Menu } from "../DeckDialogs";
import { SECTION_TITLE, type DeckList } from "./deckState";
import { isStale, type Change } from "./variants";

// Variants in the editor (YGO-131): the switcher above the deck, and on a variant's tab the summary of its changes from the
// base, each of which can be applied to the base or dropped.

export interface VariantName { id: string; name: string }

/**
 * Which variant is on screen (YGO-131), as a drop-down rather than tabs (YGO-222: long names left the tabs a sliver of
 * scrolling row beside the toolbar). Every variant by its full name, its own ban list as a hint; "+" makes a variant
 * from the one on screen, ⋯ holds the on-screen variant's actions.
 */
export function VariantTabs({ variants, current, hintOf, readOnly = false, onPick, onNew, onRename, onDuplicate, onMove, onReplaceList, onCopyOut, onDelete }: {
  variants: VariantName[];
  current: string | null;
  hintOf?: (id: string) => string | undefined;   // a variant's own ban list, if it has one
  readOnly?: boolean;   // YGO-227: only the picker
  onPick: (id: string | null) => void;
  onNew: () => void;
  onRename: (v: VariantName) => void;
  onDuplicate: (v: VariantName) => void;
  onMove: (v: VariantName, by: -1 | 1) => void;
  onReplaceList?: (v: VariantName) => void;   // YGO-267: its cards become a pasted list's
  onCopyOut: (v: VariantName) => void;
  onDelete: (v: VariantName) => void;
}) {
  if (variants.length === 0) {
    if (readOnly) return null;
    return (
      <button type="button" className="ghost sm new-variant" onClick={onNew}
              title="A named version of this deck (vs an opponent, a side plan, a list to paste) that keeps only its changes from the base">
        + Variant
      </button>
    );
  }
  const i = variants.findIndex((v) => v.id === current);
  const v = i >= 0 ? variants[i] : null;
  return (
    <div className="variant-switcher" role="group" aria-label="Variants">
      <Select className="sm variant-select" ariaLabel="Variant on screen" value={current ?? ""} onChange={(id) => onPick(id || null)}
              options={[
                { value: "", label: "Base" },
                ...variants.map((x) => ({ value: x.id, label: x.name, hint: hintOf?.(x.id) })),
              ]} />
      {v && !readOnly && (
        <Menu label={`${v.name} actions`} className="variant-menu" items={[
          { label: "Rename", onClick: () => onRename(v) },
          { label: "Duplicate", onClick: () => onDuplicate(v) },
          ...(onReplaceList ? [{ label: "Replace with a list…", onClick: () => onReplaceList(v) }] : []),
          ...(i > 0 ? [{ label: "Move up", onClick: () => onMove(v, -1) }] : []),
          ...(i < variants.length - 1 ? [{ label: "Move down", onClick: () => onMove(v, 1) }] : []),
          { label: "Make its own deck", onClick: () => onCopyOut(v) },
          "divider",
          { label: "Delete variant", danger: true, onClick: () => onDelete(v) },
        ]} />
      )}
      {!readOnly && <button type="button" className="ghost sm" onClick={onNew} title="A new variant: a copy of the one on screen, or a pasted list">+ Variant</button>}
    </div>
  );
}

const SECTION_ORDER = { main: 0, extra: 1, side: 2 } as const;

/** "Changes from Base": each change as "+2 Kycoo" or "−2 Sakuretsu Armor", with To base and ✕ (drop). */
export function ChangesSummary({ changes, base, readOnly = false, onApply, onDrop }: {
  changes: Change[]; base: DeckList; readOnly?: boolean; onApply: (c: Change) => void; onDrop: (c: Change) => void;
}) {
  const sorted = [...changes].sort((a, b) => SECTION_ORDER[a.section] - SECTION_ORDER[b.section]);
  return (
    <section className="variant-changes" aria-label="Changes from the base">
      <span className="muted small">Changes from Base:</span>
      {sorted.length === 0 ? <span className="muted small"> none yet. Edit the cards below; the base stays as it is.</span> : (
        <ul>
          {sorted.map((c) => {
            const stale = isStale(c, base);
            return (
              <li key={`${c.section}:${c.card.cardId}:${c.passcode}`} className={`${c.copies > 0 ? "plus" : "minus"}${stale ? " stale" : ""}`}
                  title={stale ? "The base doesn't have these copies any more; this change applies again if it gets them back" : undefined}>
                <span className="change-text">
                  {c.copies > 0 ? "+" : "−"}{Math.abs(c.copies)} {c.card.name}
                  {c.section !== "main" && <span className="muted"> ({SECTION_TITLE[c.section].replace(" Deck", "")})</span>}
                  {stale && <span className="muted"> · not in the base any more</span>}
                </span>
                {!stale && !readOnly && <button type="button" className="link sm" onClick={() => onApply(c)} title="Make this change in the base too (every variant sees it)">To base</button>}
                {!readOnly && <button type="button" className="link sm drop" onClick={() => onDrop(c)} aria-label={`Drop the change to ${c.card.name}`} title="Drop this change">✕</button>}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
