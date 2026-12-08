import { Menu } from "../DeckDialogs";
import { SECTION_TITLE, type DeckList } from "./deckState";
import { isStale, type Change } from "./variants";

// Variants in the editor (YGO-131): the tabs above the deck, and on a variant's tab the summary of its changes from the
// base, each of which can be applied to the base or dropped.

export interface VariantName { id: string; name: string }

export function VariantTabs({ variants, current, onPick, onNew, onRename, onDuplicate, onMove, onCopyOut, onDelete }: {
  variants: VariantName[];
  current: string | null;
  onPick: (id: string | null) => void;
  onNew: () => void;
  onRename: (v: VariantName) => void;
  onDuplicate: (v: VariantName) => void;
  onMove: (v: VariantName, by: -1 | 1) => void;
  onCopyOut: (v: VariantName) => void;
  onDelete: (v: VariantName) => void;
}) {
  if (variants.length === 0) {
    return (
      <button type="button" className="ghost sm new-variant" onClick={onNew}
              title="A named version of this deck (vs an opponent, a side plan) that keeps only its changes from the base">
        + Variant
      </button>
    );
  }
  return (
    <nav className="variant-tabs" aria-label="Variants">
      <button type="button" className={`variant-tab${current === null ? " on" : ""}`} aria-current={current === null ? "page" : undefined}
              onClick={() => onPick(null)}>Base</button>
      {variants.map((v, i) => (
        <span key={v.id} className={`variant-tab-wrap${current === v.id ? " on" : ""}`}>
          <button type="button" className={`variant-tab${current === v.id ? " on" : ""}`} aria-current={current === v.id ? "page" : undefined}
                  onClick={() => onPick(v.id)} title={v.name}>{v.name}</button>
          {current === v.id && (
            <Menu label={`${v.name} actions`} className="variant-menu" items={[
              { label: "Rename", onClick: () => onRename(v) },
              { label: "Duplicate", onClick: () => onDuplicate(v) },
              ...(i > 0 ? [{ label: "Move left", onClick: () => onMove(v, -1) }] : []),
              ...(i < variants.length - 1 ? [{ label: "Move right", onClick: () => onMove(v, 1) }] : []),
              { label: "Make its own deck", onClick: () => onCopyOut(v) },
              "divider",
              { label: "Delete variant", danger: true, onClick: () => onDelete(v) },
            ]} />
          )}
        </span>
      ))}
      <button type="button" className="variant-tab add" onClick={onNew} title="A new variant, starting from the one on screen" aria-label="New variant">+</button>
    </nav>
  );
}

const SECTION_ORDER = { main: 0, extra: 1, side: 2 } as const;

/** "Changes from Base": each change as "+2 Kycoo" or "−2 Sakuretsu Armor", with To base and ✕ (drop). */
export function ChangesSummary({ changes, base, onApply, onDrop }: {
  changes: Change[]; base: DeckList; onApply: (c: Change) => void; onDrop: (c: Change) => void;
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
                {!stale && <button type="button" className="link sm" onClick={() => onApply(c)} title="Make this change in the base too (every variant sees it)">To base</button>}
                <button type="button" className="link sm drop" onClick={() => onDrop(c)} aria-label={`Drop the change to ${c.card.name}`} title="Drop this change">✕</button>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
