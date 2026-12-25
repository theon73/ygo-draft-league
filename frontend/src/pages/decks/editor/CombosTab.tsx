import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { deckApi, type Combo, type ComboGroup, type ComboSetup, type DeckCard, type DeckEntry, type DrawMark, type LevelCost } from "../../../api/decks";
import { useConfirm } from "../../../components/Feedback";
import { SEEN, SHUFFLES, type ComboOdds } from "./combos";
import type { ComboAnswer, ComboRequest } from "./comboWorker";
import { cardsByCopies, percent } from "./stats";
import Select from "../../../components/Select";
import InfoTip from "../../../components/InfoTip";
import { numberOptions } from "../../../components/selectOptions";
import { Modal } from "../DeckDialogs";
import { seenLabel, useSeen } from "./useSeen";

// The Stats panel's Combos tab (YGO-135): your combos, each a few slots filled by any one of their cards, and how often
// you see each in your first 5 to 10 cards. The setup is the deck's (shared by its variants, saved as you go); the odds
// are worked out against the list on screen, in a Web Worker (comboWorker.ts) so the page never stalls.
//
// YGO-258: the tab shows the odds; combos are built and changed in a wide dialog ("Edit combos"). In the editor's narrow
// side panel (`compact`) each combo is one line with one number, for the cards seen chosen (shared with the Odds tab);
// under the deck there's room for the whole 5 to 10 table.

type Show = (card: DeckCard, passcode: number, open: boolean) => void;

const SAVE_MS = 700;
const RUN_MS = 250;
const DRAWS = [1, 2, 3, 4, 5];
const DISCARDS = [0, 1, 2, 3, 4, 5];
const COST_LEVELS = Array.from({ length: 24 }, (_, i) => i + 1);

const isMonster = (c: DeckCard) => c.cardType.includes("Monster");

/**
 * Well-known draw cards, offered with one click when the deck holds them; nothing is marked until you choose. `needs`
 * picks the deck's cards it can't be played without (Trade-In discards a Level 8 monster), filled in when it's marked.
 */
const KNOWN_DRAWS: Record<string, { draws: number; discards: number; needs?: (c: DeckCard) => boolean; what?: string; after?: boolean }> = {
  "Pot of Greed": { draws: 2, discards: 0 },
  "Graceful Charity": { draws: 3, discards: 2 },
  "Upstart Goblin": { draws: 1, discards: 0 },
  "Jar of Greed": { draws: 1, discards: 0 },
  "Reckless Greed": { draws: 2, discards: 0 },
  "Trade-In": { draws: 2, discards: 0, needs: (c) => isMonster(c) && c.level === 8, what: "a Level 8 monster" },
  "Common Charity": { draws: 2, discards: 0, needs: (c) => isMonster(c) && c.frameType.startsWith("normal"), what: "a Normal Monster", after: true },
  "Allure of Darkness": { draws: 2, discards: 0, needs: (c) => isMonster(c) && c.attribute === "DARK", what: "a DARK monster", after: true },
  "Destiny Draw": { draws: 2, discards: 0, needs: (c) => c.name.startsWith("Destiny HERO"), what: "a Destiny HERO" },
};

/** A new combo's id: short and random, unique enough within one deck. */
const newId = () => (globalThis.crypto?.randomUUID?.() ?? Math.random().toString(36).slice(2) + Date.now().toString(36)).slice(0, 12);

/** Why a combo has no odds yet, or null when it's ready. */
function unfinished(c: Combo): string | null {
  const required = c.slots.filter((s) => !s.extra);
  if (required.length === 0) return "Add a slot that isn't an extra.";
  if (c.slots.some((s) => s.cardIds.length === 0)) return "Every slot needs a card.";
  return null;
}

/** `readOnly` (YGO-227, a [Bot Decks] deck you can only look at): changes work on screen but aren't saved. */
export default function CombosTab({ deckId, main, readOnly = false, compact = false, onShow }: {
  deckId: string; main: DeckEntry[]; readOnly?: boolean; compact?: boolean; onShow: Show;
}) {
  const confirm = useConfirm();
  const [setup, setSetup] = useState<ComboSetup | null>(null);
  const [loaded, setLoaded] = useState<DeckCard[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState<"saved" | "pending" | "error">("saved");

  // ---- Loading and saving ----
  useEffect(() => {
    let live = true;
    deckApi.combos(deckId)
      .then((v) => { if (live) { setSetup({
        // Combos saved before groups have no id: they get one here, saved with the next change.
        combos: v.combos.map((c) => ({ ...c, id: c.id ?? newId() })),
        draws: v.draws, normalSummons: v.normalSummons ?? [], levelCosts: v.levelCosts ?? [], groups: v.groups ?? [],
      }); setLoaded(v.cards); } })
      .catch((e: Error) => { if (live) setError(e.message); });
    return () => { live = false; };
  }, [deckId]);

  const unsaved = useRef<ComboSetup | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const flush = useCallback((keepalive = false) => {
    window.clearTimeout(timer.current);
    const next = unsaved.current;
    if (!next) return;
    unsaved.current = null;
    deckApi.saveCombos(deckId, next, keepalive)
      .then(() => { if (!unsaved.current) setSaving("saved"); })
      .catch(() => { unsaved.current ??= next; setSaving("error"); });   // kept, so the next change or leaving retries it
  }, [deckId]);
  useEffect(() => {
    const onUnload = () => flush(true);
    window.addEventListener("beforeunload", onUnload);
    return () => { window.removeEventListener("beforeunload", onUnload); flush(true); };   // leaving the tab or the page
  }, [flush]);

  const edit = (next: ComboSetup) => {
    setSetup(next);
    if (readOnly) return;
    unsaved.current = next;
    setSaving("pending");
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => flush(), SAVE_MS);
  };

  // ---- Cards ----
  const rows = useMemo(() => cardsByCopies(main), [main]);
  const cards = useMemo(() => {
    const m = new Map<number, { card: DeckCard; passcode: number }>();
    for (const c of loaded) m.set(c.cardId, { card: c, passcode: c.passcodes[0] });
    for (const r of rows) m.set(r.card.cardId, { card: r.card, passcode: r.passcode });
    return m;
  }, [loaded, rows]);
  const inList = useMemo(() => new Set(rows.map((r) => r.card.cardId)), [rows]);
  const deckSize = rows.reduce((s, r) => s + r.copies, 0);

  // ---- The simulation ----
  // Results by a combo's slots (not its place in the list), so moving or renaming a combo keeps its numbers.
  const [odds, setOdds] = useState<{ base: string; bySlots: Map<string, ComboOdds>; byGroup: Map<string, ComboOdds> } | null>(null);
  const worker = useRef<Worker | null>(null);
  const asked = useRef(0);
  useEffect(() => {
    // Vite bundles the worker from this URL (it's how Vite spells "a worker module next to this file").
    const w = new Worker(new URL("./comboWorker.ts", import.meta.url), { type: "module" });
    w.onmessage = (e: MessageEvent<ComboAnswer>) => {
      if (e.data.id !== asked.current) return;
      const { base, slots, groups } = pending.current;
      setOdds({ base, bySlots: new Map(slots.map((k, i) => [k, e.data.odds[i]])), byGroup: new Map(groups.map((k, i) => [k, e.data.groups[i]])) });
    };
    worker.current = w;
    return () => w.terminate();
  }, []);
  const simMain = useMemo(() => rows.map((r) => ({ cardId: r.card.cardId, copies: r.copies, level: isMonster(r.card) ? r.card.level : null })), [rows]);
  // What the numbers depend on: the cards and copies, the draw and Normal Summon marks (`base`), and each combo's slots
  // and extras; not the combos' names or order.
  const base = setup ? JSON.stringify([simMain, setup.draws, setup.normalSummons, setup.levelCosts]) : "";
  const slotKeys = setup ? setup.combos.map((c) => JSON.stringify(c.slots)) : [];
  const unique = [...new Set(slotKeys)].sort();
  // A group is its finished members' slots (so it's kept, too, whatever the combos are called or where they sit).
  const groupKey = (g: ComboGroup) => {
    const members = (setup?.combos ?? []).filter((c) => g.comboIds.includes(c.id) && !unfinished(c)).map((c) => JSON.stringify(c.slots));
    return members.length ? JSON.stringify([...new Set(members)].sort()) : null;
  };
  const groupKeys = [...new Set((setup?.groups ?? []).map(groupKey).filter((k): k is string => !!k))].sort();
  const runKey = JSON.stringify([base, unique, groupKeys]);
  const pending = useRef<{ base: string; slots: string[]; groups: string[] }>({ base: "", slots: [], groups: [] });
  const current = !!odds && odds.base === base && unique.every((k) => odds.bySlots.has(k)) && groupKeys.every((k) => odds.byGroup.has(k));
  useEffect(() => {
    if (!setup || !worker.current || unique.length === 0 || current) return;
    const t = window.setTimeout(() => {
      const combos = unique.map((k) => ({ id: "", name: "", slots: JSON.parse(k) as Combo["slots"] }));
      const groups = groupKeys.map((k) => (JSON.parse(k) as string[]).map((sk) => unique.indexOf(sk)));
      const request: ComboRequest = { id: ++asked.current, main: simMain, combos, draws: setup.draws, normalSummons: setup.normalSummons,
                                      levelCosts: setup.levelCosts, groups };
      pending.current = { base, slots: unique, groups: groupKeys };
      worker.current!.postMessage(request);
    }, RUN_MS);
    return () => window.clearTimeout(t);
  }, [runKey]);   // eslint-disable-line react-hooks/exhaustive-deps
  const working = unique.length > 0 && !current;
  // The editing dialog (YGO-258): which tab, and which combo is open in it.
  const [dialog, setDialog] = useState<{ tab: "combos" | "refine"; at: number } | null>(null);
  const [seen, setSeen] = useSeen();

  if (error) return <p className="error small">Couldn't load the deck's combos ({error}).</p>;
  if (!setup) return <p className="muted small">Loading combos…</p>;

  // ---- Edits ----
  const setCombo = (i: number, c: Combo) => edit({ ...setup, combos: setup.combos.map((x, j) => (j === i ? c : x)) });
  const addCombo = () => {
    edit({ ...setup, combos: [...setup.combos, { id: newId(), name: `Combo ${setup.combos.length + 1}`, slots: [{ cardIds: [], extra: false }] }] });
    setDialog({ tab: "combos", at: setup.combos.length });
  };
  /** A copy right below the original, to build on: same slots, its own id (groups keep naming the original). */
  const duplicateCombo = (i: number) => {
    const c = setup.combos[i];
    const copy: Combo = { id: newId(), name: `${c.name || `Combo ${i + 1}`} (copy)`.slice(0, 60), slots: c.slots.map((s) => ({ ...s, cardIds: [...s.cardIds] })) };
    edit({ ...setup, combos: [...setup.combos.slice(0, i + 1), copy, ...setup.combos.slice(i + 1)] });
    setDialog({ tab: "combos", at: i + 1 });
  };
  const setGroup = (i: number, g: ComboGroup | null) =>
    edit({ ...setup, groups: g ? setup.groups.map((x, j) => (j === i ? g : x)) : setup.groups.filter((_, j) => j !== i) });
  const addGroup = () => edit({ ...setup, groups: [...setup.groups, { name: `Any of ${setup.groups.length + 1}`, comboIds: [] }] });
  /** Swaps combo `i` with its neighbour above (-1) or below (+1); the table follows the same order. */
  const moveCombo = (i: number, by: -1 | 1) => {
    const j = i + by;
    if (j < 0 || j >= setup.combos.length) return;
    const combos = [...setup.combos];
    [combos[i], combos[j]] = [combos[j], combos[i]];
    edit({ ...setup, combos });
    setDialog((d) => (d ? { ...d, at: j } : d));
  };
  const removeCombo = async (i: number) => {
    const c = setup.combos[i];
    if (c.slots.some((s) => s.cardIds.length > 0)
        && !(await confirm({ title: `Delete ${c.name || "this combo"}?`, message: <>Its slots and cards go with it.</>, confirmLabel: "Delete", danger: true }))) return;
    edit({ ...setup, combos: setup.combos.filter((_, j) => j !== i),
           groups: setup.groups.map((g) => ({ ...g, comboIds: g.comboIds.filter((id) => id !== c.id) })) });
    setDialog((d) => (d ? { ...d, at: Math.max(0, Math.min(i, setup.combos.length - 2)) } : d));
  };
  const setDraws = (draws: DrawMark[]) => edit({ ...setup, draws });
  const setSummons = (normalSummons: number[]) => edit({ ...setup, normalSummons });
  const setCosts = (levelCosts: LevelCost[]) => edit({ ...setup, levelCosts });
  const costOf = new Map(setup.levelCosts.map((c) => [c.cardId, c.levels]));
  const costed = new Set(costOf.keys());
  // Ritual Spells that tribute from hand or field (not Advanced Ritual Art, which sends Normal Monsters from the Deck),
  // offered at the highest Ritual Monster's Level in the deck (End of the World: 8).
  const ritualTop = Math.max(0, ...rows.filter((r) => r.card.frameType.startsWith("ritual") && r.card.level).map((r) => r.card.level!));
  const costSuggestions = rows.filter((r) => !costed.has(r.card.cardId) && r.card.cardType.startsWith("Spell") && r.card.race === "Ritual"
                                             && r.card.name !== "Advanced Ritual Art");
  const summons = new Set(setup.normalSummons);
  const marked = new Set(setup.draws.map((d) => d.cardId));
  const suggestions = rows.filter((r) => !marked.has(r.card.cardId) && KNOWN_DRAWS[r.card.name]);
  const drawsInList = setup.draws.some((d) => inList.has(d.cardId));

  const name = (id: number) => cards.get(id)?.card.name ?? "Unknown card";
  const needs = (d: DrawMark) => d.needs ?? [];
  // In the dialog a card's name is text: the card panel is behind it, so there's nothing for a click to open.
  const cardButton = (id: number) => <span className="combo-card-name">{cards.get(id)?.card.name ?? "Unknown card"}</span>;
  void onShow;

  const status = (
    <span className="combos-status" aria-live="polite">
      {readOnly ? " Try changes here; they aren't saved (copy the deck to your decks to keep them)."
        : saving === "pending" ? " Saving…" : saving === "error" ? " Couldn't save; it will try again with your next change." : ""}
    </span>
  );
  const fullTable = (
    <div className="odds-table-wrap">
          <table className={`odds-table combo-odds small${working ? " working" : ""}`} aria-busy={working}>
            <thead>
              <tr><th>Cards seen<InfoTip label="About Cards seen">5 is the opening hand going first; 6 going second, or after one draw; each column after that is one more draw.</InfoTip></th>
                {SEEN.map((n) => <th key={n} className="num">{n}</th>)}</tr>
            </thead>
            <tbody>
              {setup.combos.map((c, i) => {
                const why = unfinished(c);
                const o = odds?.bySlots.get(slotKeys[i]);   // while working, the last numbers for these slots, dimmed
                const fresh = !!o;
                return [
                  <tr key={`c${i}`}>
                    <th scope="row">
                      <button type="button" className={`link combo-open${dialog?.tab === "combos" && dialog.at === i ? " on" : ""}`} onClick={() => setDialog({ tab: "combos", at: i })}>
                        {c.name || `Combo ${i + 1}`}
                      </button>
                    </th>
                    {why ? <td colSpan={SEEN.length} className="muted">{why}</td>
                      : SEEN.map((n, k) => <td key={n} className="num">{fresh ? percent(o.hit[k]) : "…"}</td>)}
                  </tr>,
                  !why && c.slots.some((s) => s.extra) && (
                    <tr key={`x${i}`} className="combo-extra-row">
                      <th scope="row">with an extra</th>
                      {SEEN.map((n, k) => <td key={n} className="num">{fresh && o.withExtra ? percent(o.withExtra[k]) : "…"}</td>)}
                    </tr>
                  ),
                ];
              })}
              {setup.groups.map((g, gi) => {
                const key = groupKey(g);
                const o = key ? odds?.byGroup.get(key) : undefined;
                const members = setup.combos.filter((c) => g.comboIds.includes(c.id));
                const why = members.length < 2 ? "Pick two or more combos below." : !key ? "Its combos aren't finished." : null;
                return [
                  <tr key={`g${gi}`} className={`combo-group-row${gi === 0 ? " first" : ""}`}>
                    <th scope="row" title={members.map((c) => c.name).join(" or ")}>{g.name || `Any of ${gi + 1}`} <span className="muted">(any of {members.length})</span></th>
                    {why ? <td colSpan={SEEN.length} className="muted">{why}</td>
                      : SEEN.map((n, k) => <td key={n} className="num">{o ? percent(o.hit[k]) : "…"}</td>)}
                  </tr>,
                  !why && o?.withExtra && (
                    <tr key={`gx${gi}`} className="combo-extra-row">
                      <th scope="row">with an extra</th>
                      {SEEN.map((n, k) => <td key={n} className="num">{percent(o.withExtra![k])}</td>)}
                    </tr>
                  ),
                ];
              })}
            </tbody>
          </table>
      {drawsInList && <p className="muted small">With draw cards played as soon as they're seen, and timing and once-per-turn limits ignored, these are the best case.</p>}
    </div>
  );
  const k = SEEN.indexOf(seen);
  /** The side panel's odds: each combo (and group) by name, one number for the cards seen chosen, and a bar. */
  const compactResults = (
    <>
      <p className="small combo-seen">
        <label>In the first{" "}
          <Select className="compact sm" value={String(seen)} onChange={(v) => setSeen(Number(v))} options={numberOptions(SEEN, seenLabel)} />
        </label>{" "}<span className="muted">cards of {deckSize}</span>
      </p>
      <ul className={`combo-results${working ? " working" : ""}`} aria-busy={working}>
        {setup.combos.map((c, i) => {
          const why = unfinished(c);
          const o = odds?.bySlots.get(slotKeys[i]);
          const p = o ? o.hit[k] : null;
          return (
            <li key={c.id}>
              <button type="button" className="combo-result" onClick={() => setDialog({ tab: "combos", at: i })}
                      title={o ? SEEN.map((n, j) => `${n} cards: ${percent(o.hit[j])}`).join(" · ") : undefined}>
                <span className="combo-result-name">{c.name || `Combo ${i + 1}`}</span>
                <span className="combo-result-pct">{why ? "" : p === null ? "…" : percent(p)}</span>
                {why ? <span className="muted small combo-result-why">{why}</span>
                  : <span className="combo-bar" aria-hidden><span style={{ width: `${(p ?? 0) * 100}%` }} /></span>}
                {!why && o?.withExtra && <span className="combo-result-extra">with an extra <strong>{percent(o.withExtra[k])}</strong></span>}
              </button>
            </li>
          );
        })}
        {setup.groups.map((g, gi) => {
          const key = groupKey(g);
          const o = key ? odds?.byGroup.get(key) : undefined;
          const members = setup.combos.filter((c) => g.comboIds.includes(c.id));
          const why = members.length < 2 ? "Pick two or more combos." : !key ? "Its combos aren't finished." : null;
          return (
            <li key={`g${gi}`} className="group">
              <button type="button" className="combo-result" onClick={() => setDialog({ tab: "refine", at: dialog?.at ?? 0 })}
                      title={members.map((c) => c.name).join(" or ")}>
                <span className="combo-result-name">{g.name || `Any of ${gi + 1}`} <span className="muted">(any of {members.length})</span></span>
                <span className="combo-result-pct">{why ? "" : o ? percent(o.hit[k]) : "…"}</span>
                {why ? <span className="muted small combo-result-why">{why}</span>
                  : <span className="combo-bar" aria-hidden><span style={{ width: `${(o?.hit[k] ?? 0) * 100}%` }} /></span>}
              </button>
            </li>
          );
        })}
      </ul>
      {drawsInList && <p className="muted small">Draw cards played as soon as they're seen: the best case.</p>}
    </>
  );

  const at = Math.min(dialog?.at ?? 0, setup.combos.length - 1);
  const editor = (i: number, c: Combo) => (
          <div className="combo-edit">
            <div className="combo-edit-head">
              <input value={c.name} maxLength={60} placeholder={`Combo ${i + 1}`} aria-label="Combo name" onChange={(e) => setCombo(i, { ...c, name: e.target.value })} />
              {setup.combos.length > 1 && (
                <span className="combo-move" role="group" aria-label="Move">
                  <button type="button" className="ghost sm" disabled={i === 0} onClick={() => moveCombo(i, -1)} aria-label={`Move ${c.name || `combo ${i + 1}`} up`} title="Move up">↑</button>
                  <button type="button" className="ghost sm" disabled={i === setup.combos.length - 1} onClick={() => moveCombo(i, 1)} aria-label={`Move ${c.name || `combo ${i + 1}`} down`} title="Move down">↓</button>
                </span>
              )}
              <button type="button" className="ghost sm combo-delete" disabled={setup.combos.length >= 20} onClick={() => duplicateCombo(i)}
                      title="A copy right below, to build on">Duplicate</button>
              <button type="button" className="ghost sm" onClick={() => void removeCombo(i)}>Delete</button>
            </div>
            <ol className="combo-slots">
              {c.slots.map((s, si) => {
                const setSlot = (next: typeof s | null) => setCombo(i, { ...c, slots: next ? c.slots.map((x, j) => (j === si ? next : x)) : c.slots.filter((_, j) => j !== si) });
                const label = s.extra ? "Extra" : `Slot ${c.slots.slice(0, si + 1).filter((x) => !x.extra).length}`;
                return (
                  <li key={si} className={s.extra ? "extra" : undefined}>
                    <span className="combo-slot-label">{label}</span>
                    <span className="combo-slot-cards">
                      {s.cardIds.map((id, ci) => (
                        <span key={id} className="combo-slot-card">
                          {ci > 0 && <span className="muted combo-or">or</span>}
                          <span className={`chip-removable${inList.has(id) ? "" : " missing"}`} title={inList.has(id) ? undefined : "Not in this list"}>
                            {cardButton(id)}
                            {summons.has(id) && <span className="combo-ns" title="Uses your Normal Summon">NS</span>}
                            {costOf.has(id) && <span className="combo-ns" title={`Tributes Levels ${costOf.get(id)} or more from hand or field`}>Trib {costOf.get(id)}</span>}
                            <button type="button" className="ghost sm" aria-label={`Take ${name(id)} out of ${label}`} onClick={() => setSlot({ ...s, cardIds: s.cardIds.filter((x) => x !== id) })}>×</button>
                          </span>
                        </span>
                      ))}
                      <CardSelect rows={rows} except={s.cardIds} label={s.cardIds.length ? "Or…" : "Add a card…"}
                                  onPick={(id) => setSlot({ ...s, cardIds: [...s.cardIds, id] })} />
                    </span>
                    <span className="combo-slot-actions">
                      <label className="small" title="Optional: counted in “with an extra”"><input type="checkbox" checked={s.extra} onChange={(e) => setSlot({ ...s, extra: e.target.checked })} /> Extra</label>
                      <button type="button" className="ghost sm" aria-label={`Remove ${label}`} title="Remove this slot" onClick={() => setSlot(null)}>×</button>
                    </span>
                  </li>
                );
              })}
            </ol>
            <span className="combo-add-slots">
              <button type="button" className="sm" disabled={c.slots.length >= 8} onClick={() => setCombo(i, { ...c, slots: [...c.slots, { cardIds: [], extra: false }] })}>Add a slot</button>
              <button type="button" className="ghost sm" disabled={c.slots.length >= 8} onClick={() => setCombo(i, { ...c, slots: [...c.slots, { cardIds: [], extra: true }] })}>Add an extra</button>
            </span>
          </div>
  );

  return (
    <div className="combos">
      <p className="muted small combos-intro">
        How often you see each combo in your first 5 to 10 cards.{" "}
        <InfoTip label="How combos work">
          A combo is a few slots. Any one of a slot's cards fills it, and one card fills one slot. An extra is a slot the combo
          doesn't need, counted separately in “with an extra”. The odds come from {SHUFFLES.toLocaleString()} shuffles of
          the {deckSize} cards, so they're close, not exact.
        </InfoTip>
        {status}
      </p>
      {setup.combos.length === 0 ? <p className="small combos-empty">No combos yet.</p>
        : deckSize === 0 ? null : compact ? compactResults : fullTable}
      {setup.combos.length === 0
        ? <button type="button" className="primary sm" onClick={addCombo}>New combo</button>
        : <button type="button" className="sm" onClick={() => setDialog({ tab: "combos", at: 0 })}>Edit combos</button>}

      {dialog && (
        <Modal title="Combos" className="combos-dialog" onClose={() => setDialog(null)}>
          <div className="combos">
            <nav className="tabs small" aria-label="Combos">
              <button type="button" className={dialog.tab === "combos" ? "active" : ""} aria-pressed={dialog.tab === "combos"} onClick={() => setDialog({ ...dialog, tab: "combos" })}>Combos</button>
              <button type="button" className={dialog.tab === "refine" ? "active" : ""} aria-pressed={dialog.tab === "refine"} onClick={() => setDialog({ ...dialog, tab: "refine" })}>Refine the odds</button>
            </nav>
            <p className="muted small combos-dialog-status">{status}</p>
            {setup.combos.length > 0 && deckSize > 0 && fullTable}
            {dialog.tab === "combos" ? (
              <div className="combo-editor">
                <ul className="combo-picker" aria-label="Your combos">
                  {setup.combos.map((c, i) => (
                    <li key={c.id}>
                      <button type="button" className={`combo-pick${i === at ? " on" : ""}`} aria-pressed={i === at} onClick={() => setDialog({ ...dialog, at: i })}>
                        {c.name || `Combo ${i + 1}`}
                      </button>
                    </li>
                  ))}
                  <li><button type="button" className="sm" disabled={setup.combos.length >= 20} onClick={addCombo}>+ New combo</button></li>
                </ul>
                <div className="combo-detail">
                  {at >= 0 ? editor(at, setup.combos[at]) : <p className="muted small">No combos yet: make one with New combo.</p>}
                </div>
              </div>
            ) : (
              <div className="combo-refine">
                <p className="muted small">Optional: tell the odds how your cards are played. Without these, every card simply counts once it's seen.</p>
      {setup.combos.length > 1 && (
        <section className="combo-draws" aria-label="Any of">
          <h4>Any of <InfoTip label="About Any of">
            The chance of hitting at least one of several combos, say two routes to the same play. They're worked out in the
            same shuffles, so combos that overlap aren't counted twice.
          </InfoTip></h4>
          {setup.groups.length > 0 && (
            <ul className="combo-group-list">
              {setup.groups.map((g, gi) => (
                <li key={gi}>
                  <div className="combo-edit-head">
                    <input value={g.name} maxLength={60} placeholder={`Any of ${gi + 1}`} aria-label="Group name" onChange={(e) => setGroup(gi, { ...g, name: e.target.value })} />
                    <button type="button" className="ghost sm combo-delete" onClick={() => setGroup(gi, null)}>Delete group</button>
                  </div>
                  <div className="chip-group" role="group" aria-label={`Combos in ${g.name || "this group"}`}>
                    {setup.combos.map((c, ci) => {
                      const on = g.comboIds.includes(c.id);
                      return (
                        <button key={c.id} type="button" className={`chip${on ? " on" : ""}`} aria-pressed={on}
                                onClick={() => setGroup(gi, { ...g, comboIds: on ? g.comboIds.filter((x) => x !== c.id) : [...g.comboIds, c.id] })}>
                          {c.name || `Combo ${ci + 1}`}
                        </button>
                      );
                    })}
                  </div>
                </li>
              ))}
            </ul>
          )}
          <button type="button" className="sm" disabled={setup.groups.length >= 20} onClick={addGroup}>New group</button>
        </section>
      )}

      <section className="combo-draws" aria-label="Normal Summon">
        <h4>Normal Summon <InfoTip label="About Normal Summon">
          Monsters that only do their part once they're Normal Summoned. You get one Normal Summon, so a combo can use only one of
          them: two such monsters together fill one slot, not two.
        </InfoTip></h4>
        <div className="combo-draw-add">
          {setup.normalSummons.map((id) => (
            <span key={id} className={`chip-removable${inList.has(id) ? "" : " missing"}`} title={inList.has(id) ? undefined : "Not in this list"}>
              {cardButton(id)}
              <button type="button" className="ghost sm" aria-label={`${name(id)} doesn't use the Normal Summon`} onClick={() => setSummons(setup.normalSummons.filter((x) => x !== id))}>×</button>
            </span>
          ))}
          <CardSelect rows={rows.filter((r) => r.card.cardType.includes("Monster"))} except={setup.normalSummons} label="Add a monster…"
                      onPick={(id) => setSummons([...setup.normalSummons, id])} />
        </div>
      </section>

      <section className="combo-draws" aria-label="Tribute costs">
        <h4>Tribute costs <InfoTip label="About Tribute costs">
          Cards that tribute monsters from your hand or field to be played, such as a Ritual Spell. The tributes come from monsters
          the combo isn't using, plus the one you Normal Summoned; nothing else counts as on the field.
        </InfoTip></h4>
        {setup.levelCosts.length > 0 && (
          <ul className="combo-draw-list">
            {setup.levelCosts.map((c, i) => {
              const set = (next: LevelCost | null) => setCosts(next ? setup.levelCosts.map((x, j) => (j === i ? next : x)) : setup.levelCosts.filter((_, j) => j !== i));
              return (
                <li key={c.cardId} className={inList.has(c.cardId) ? undefined : "missing"}>
                  <div className="combo-draw-line">
                    <span className="combo-draw-name">{cardButton(c.cardId)}{!inList.has(c.cardId) && <span className="muted small"> (not in this list)</span>}</span>
                    <label className="small">tributes Levels <Select className="compact sm" value={String(c.levels)} ariaLabel="Levels"
                                                                onChange={(v) => set({ ...c, levels: Number(v) })} options={numberOptions(COST_LEVELS)} /> or more</label>
                    <button type="button" className="ghost sm" aria-label={`${name(c.cardId)} costs nothing`} onClick={() => set(null)}>Remove</button>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
        <div className="combo-draw-add">
          {costSuggestions.map((r) => {
            const levels = r.card.name === "End of the World" ? 8 : ritualTop || 8;
            return (
              <button key={r.card.cardId} type="button" className="chip" onClick={() => setCosts([...setup.levelCosts, { cardId: r.card.cardId, levels }])}>
                + {r.card.name} (tributes Levels {levels})
              </button>
            );
          })}
          <CardSelect rows={rows} except={[...costed]} label="Add a card with a cost…" onPick={(id) => setCosts([...setup.levelCosts, { cardId: id, levels: ritualTop || 8 }])} />
        </div>
      </section>

      <section className="combo-draws" aria-label="Draw cards">
        <h4>Draw cards <InfoTip label="About Draw cards">
          Cards that draw more when they're seen, played at once; discards go to the cards a combo needs least. One that needs a
          card is played only when you hold one you can spare, and uses it up. Leave them unmarked for plain odds.
        </InfoTip></h4>
        {setup.draws.length > 0 && (
          <ul className="combo-draw-list">
            {setup.draws.map((d, i) => {
              const set = (next: DrawMark | null) => setDraws(next ? setup.draws.map((x, j) => (j === i ? next : x)) : setup.draws.filter((_, j) => j !== i));
              return (
                <li key={d.cardId} className={inList.has(d.cardId) ? undefined : "missing"}>
                  <div className="combo-draw-line">
                    <span className="combo-draw-name">{cardButton(d.cardId)}{!inList.has(d.cardId) && <span className="muted small"> (not in this list)</span>}</span>
                    <label className="small">draws <Select className="compact sm" value={String(d.draws)} ariaLabel="Draws" onChange={(v) => set({ ...d, draws: Number(v) })} options={numberOptions(DRAWS)} /></label>
                    <label className="small" title={needs(d).length ? "On top of the needed card, which it already uses up" : undefined}>
                      {needs(d).length ? "then also discards" : "then discards"} <Select className="compact sm" value={String(d.discards)} ariaLabel="Discards" onChange={(v) => set({ ...d, discards: Number(v) })} options={numberOptions(DISCARDS)} /></label>
                    <button type="button" className="ghost sm" aria-label={`Unmark ${name(d.cardId)}`} onClick={() => set(null)}>Unmark</button>
                  </div>
                  <div className="combo-draw-needs small">
                    <span className="muted">{needs(d).length ? "Needs one of" : "Needs nothing"}</span>
                    {needs(d).map((id, ni) => (
                      <span key={id} className="combo-slot-card">
                        {ni > 0 && <span className="muted combo-or">or</span>}
                        <span className={`chip-removable${inList.has(id) ? "" : " missing"}`} title={inList.has(id) ? undefined : "Not in this list"}>
                          {cardButton(id)}
                          <button type="button" className="ghost sm" aria-label={`${name(d.cardId)} no longer needs ${name(id)}`} onClick={() => set({ ...d, needs: needs(d).filter((x) => x !== id) })}>×</button>
                        </span>
                      </span>
                    ))}
                    <CardSelect rows={rows} except={needs(d)} label={needs(d).length ? "Or…" : "Needs a card…"}
                                onPick={(id) => set({ ...d, needs: [...needs(d), id] })} />
                    {needs(d).length > 0 && (
                      <span className="layout-toggle combo-pays" role="group" aria-label="When it uses the card up">
                        <button type="button" className={d.needsAfterDraw ? "" : "on"} aria-pressed={!d.needsAfterDraw} onClick={() => set({ ...d, needsAfterDraw: false })}
                                title="Paid before drawing, as a cost">Before drawing</button>
                        <button type="button" className={d.needsAfterDraw ? "on" : ""} aria-pressed={!!d.needsAfterDraw} onClick={() => set({ ...d, needsAfterDraw: true })}
                                title="Paid after drawing, so a card it draws can pay">After drawing</button>
                      </span>
                    )}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
        <div className="combo-draw-add">
          {suggestions.map((r) => {
            const k = KNOWN_DRAWS[r.card.name];
            const needIds = k.needs ? rows.filter((x) => x.card.cardId !== r.card.cardId && k.needs!(x.card)).map((x) => x.card.cardId) : [];
            return (
              <button key={r.card.cardId} type="button" className="chip" onClick={() => setDraws([...setup.draws, { cardId: r.card.cardId, draws: k.draws, discards: k.discards, needs: needIds, needsAfterDraw: !!k.after }])}
                      title={k.what && needIds.length === 0 ? `This deck has no ${k.what.replace(/^an? /, "")}, so it's never played` : undefined}>
                + {r.card.name} (draws {k.draws}{k.discards ? `, discards ${k.discards}` : ""}{k.what ? `, needs ${k.what}` : ""})
              </button>
            );
          })}
          <CardSelect rows={rows} except={[...marked]} label="Mark a draw card…" onPick={(id) => setDraws([...setup.draws, { cardId: id, draws: 1, discards: 0, needs: [], needsAfterDraw: false }])} />
        </div>
      </section>
              </div>
            )}
            <div className="dialog-actions"><button type="button" className="primary" onClick={() => setDialog(null)}>Done</button></div>
          </div>
        </Modal>
      )}
    </div>
  );
}

/** A Main Deck card picker: an action menu (a placeholder, no value), so it works the same with a mouse, a keyboard and a phone. */
function CardSelect({ rows, except, label, onPick }: {
  rows: { card: DeckCard; copies: number }[]; except: number[]; label: string; onPick: (cardId: number) => void;
}) {
  const left = rows.filter((r) => !except.includes(r.card.cardId));
  if (left.length === 0) return null;
  return (
    <Select className="combo-card-select sm" value="" placeholder={label} ariaLabel={label} onChange={(v) => onPick(Number(v))}
            options={left.map((r) => ({ value: String(r.card.cardId), label: r.card.name, hint: `×${r.copies}` }))} />
  );
}
