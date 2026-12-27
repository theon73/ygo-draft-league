import { useCallback, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState, type DragEvent, type ReactNode, type RefObject } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { ApiError, type BanStatus } from "../../api/client";
import { deckApi, folderPath, type BanListChoice, type DeckCard, type DeckEntry, type DeckFolder, type DeckView } from "../../api/decks";
import CardImage from "../../components/CardImage";
import { Loading, useConfirm, useToast } from "../../components/Feedback";
import { statusLabel } from "../explore/banStatus";
import CardPanel, { type Focus } from "./editor/CardPanel";
import {
  add, check, DEFAULT_LIMITS, MAX_COPIES, entryKey, history, holding, isSorted, kind, maxCopies, moveOne, remove, reorder, SECTION_TITLE, setArt,
  sectionTotal, sortAll, toggleSide, type CheckRules, type DeckList, type Edit, type History, type HistoryAction, type Holding, type Problem,
  type Section,
} from "./editor/deckState";
import { AgainstPicker, FormatDialog, formatSummary, LegalInDialog, listLabel, VariantFormatDialog, type Against, type FormatChoice } from "./editor/FormatPieces";
import { useSeasonRules } from "./editor/useSeasonRules";
import SearchPanel from "./editor/SearchPanel";
import StatsPanel from "./editor/StatsPanel";
import { duelApi } from "../../api/duel";
import { useSession } from "../../auth/session";
import { BotDeckPanel } from "../duel/BotDeckDialogs";
import { useListStatuses } from "./editor/useListStatuses";
import { useAutosave, type SaveStatus } from "./editor/useAutosave";
import { applyToBase, dropChange, listFor, withList, type DeckState } from "./editor/variants";
import { ChangesSummary, VariantTabs, type VariantName } from "./editor/VariantPieces";
import { Menu, NameDialog } from "./DeckDialogs";
import { NewVariantDialog, ReplaceListDialog } from "./VariantListDialogs";
import { useDeckActions } from "./useDeckActions";
import { useWorkspace } from "../../hooks/useWorkspace";

// The deck editor (YGO-129, docs/deck-editor-plan.md §4.2) at /decks/:id. Three columns on a wide screen: card search,
// the deck, and the card panel; on a phone, two tabs (Deck, Add cards) with the card panel as a bottom sheet.
//
// The list lives in one reducer with an undo history (editor/deckState.ts), so undo and redo are purely client-side and
// every change, undo included, is autosaved as a whole list (editor/useAutosave.ts). Dragging uses the browser's own
// drag and drop (desktop); on touch screens the tap controls do the same jobs.

type Drag = { from: "search"; card: DeckCard } | { from: Section; key: string };
type Selected = { section: Section; key: string };

const NARROW = "(max-width: 1180px)";   // below this the card panel is a sheet
const PHONE = "(max-width: 760px)";     // below this, tabs

/**
 * The side panels' place (YGO-161). They stick just below the site's top bar (which is sticky itself) and reach the
 * bottom of the window: from where the editor starts on screen, or the sticky line once it has scrolled up. So a panel
 * always fills the visible space and its bottom (the search's pager) is on screen. CSS can't express "the rest of the
 * viewport below this element", so it's measured on scroll and resize and handed to the stylesheet as --editor-top
 * (the sticky line), --editor-avail (a panel's height now) and --editor-full (its height once stuck).
 */
function useAvailableHeight(ref: RefObject<HTMLElement | null>) {
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const GAP = 12;
    let frame = 0;
    const measure = () => {
      frame = 0;
      const bar = document.querySelector(".topbar")?.getBoundingClientRect().bottom ?? 0;
      const stick = Math.max(bar, 0) + GAP;
      const top = Math.max(el.getBoundingClientRect().top, stick);
      el.style.setProperty("--editor-top", `${stick}px`);
      el.parentElement?.style.setProperty("--editor-top", `${stick}px`);   // the phone's sticky Deck / Add cards tabs (YGO-258)
      el.style.setProperty("--editor-avail", `${Math.max(window.innerHeight - top - GAP, 240)}px`);
      el.style.setProperty("--editor-full", `${Math.max(window.innerHeight - stick - GAP, 240)}px`);
    };
    const soon = () => { if (!frame) frame = requestAnimationFrame(measure); };
    measure();
    window.addEventListener("scroll", soon, { passive: true });
    window.addEventListener("resize", soon);
    const seen = new ResizeObserver(soon);   // things above the editor (a notice, the header wrapping) move it
    seen.observe(document.body);
    return () => {
      window.removeEventListener("scroll", soon); window.removeEventListener("resize", soon);
      seen.disconnect(); cancelAnimationFrame(frame);
    };
  }, [ref]);
}

/**
 * The deck's fixed layout (YGO-176, Theo's mock-up): the deck is always 10 cards wide and 5 card rows tall, 4 rows for the
 * Main Deck and 1 that the Extra and Side Decks share, whatever it holds. Crowded rows overlap rather than growing, so
 * nothing on screen moves or resizes as cards come and go: the card size comes from the window alone.
 *
 * The size is the largest at which those 5 rows fit the deck column's height (its tabs, headings and the checks stay in
 * view) and 10 cards fit the width the side panels leave (the search keeps at least SEARCH_MIN). It is set as
 * --deck-card-w on the column, and the column's width as --deck-col-w on the editor's body: the search panel takes the
 * rest. Dueling Nexus lays a deck out the same way.
 */
function useFitCards(ref: RefObject<HTMLElement | null>, enabled: boolean, names: boolean) {
  useLayoutEffect(() => {
    const el = ref.current;
    const body = el?.parentElement;
    if (!el || !body || !enabled) {
      el?.style.removeProperty("--deck-card-w");
      body?.style.removeProperty("--deck-col-w");
      return;
    }
    let frame = 0;
    // Spread view shows art only (as Dueling Nexus does); Stacked keeps a name line under each card.
    const MIN = 40, MAX = 130, GAP_X = 6, GAP_Y = 8, NAME = names ? 15 : 0, SEARCH_MIN = 288;
    const measure = () => {
      frame = 0;
      const main = el.querySelector<HTMLElement>(".editor-main ul.editor-cards");
      const mainSection = el.querySelector<HTMLElement>(".editor-main .editor-section");
      if (!main || !mainSection) return;
      // Height: everything in the column from its top to the shared row's end, but the two card areas, stays as it is.
      const shared = el.querySelector<HTMLElement>(".editor-extra-side");
      const sharedRow = Math.max(0, ...[...el.querySelectorAll<HTMLElement>(".editor-extra-side ul.editor-cards")].map((ul) => ul.getBoundingClientRect().height));
      const top = el.getBoundingClientRect().top - el.scrollTop;
      const deckEnd = (shared ?? mainSection).getBoundingClientRect().bottom - top;
      const checks = el.querySelector<HTMLElement>(".editor-checks")?.getBoundingClientRect().height ?? 0;
      const chrome = deckEnd - main.getBoundingClientRect().height - sharedRow;
      const room = el.clientHeight - chrome - checks - 16;
      const byHeight = ((room - 3 * GAP_Y) / 5 - NAME) * 59 / 86;
      // Width: the body less the side panels (the search at its least) and the gaps between columns.
      const columns = [...body.children] as HTMLElement[];
      const gap = parseFloat(getComputedStyle(body).columnGap) || 0;
      const others = columns.filter((c) => c !== el).reduce((w, c) => w + (c.matches(".editor-search") ? SEARCH_MIN : c.getBoundingClientRect().width), 0);
      const sectionChrome = mainSection.getBoundingClientRect().width - main.clientWidth;
      const room_w = body.clientWidth - others - gap * (columns.length - 1) - sectionChrome;
      const byWidth = (room_w - 9 * GAP_X) / 10;
      const w = Math.max(MIN, Math.floor(Math.min(byHeight, byWidth, MAX)));
      el.style.setProperty("--deck-card-w", `${w}px`);
      body.style.setProperty("--deck-col-w", `${Math.ceil(10 * w + 9 * GAP_X + sectionChrome)}px`);
    };
    const soon = () => { if (!frame) frame = requestAnimationFrame(measure); };
    measure();
    const seen = new ResizeObserver(soon);
    seen.observe(body);
    return () => { seen.disconnect(); cancelAnimationFrame(frame); };
  }, [ref, enabled, names]);
}

function useMedia(query: string): boolean {
  const [on, setOn] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const m = window.matchMedia(query);
    const change = () => setOn(m.matches);
    m.addEventListener("change", change);
    return () => m.removeEventListener("change", change);
  }, [query]);
  return on;
}

/** Which sidebars are folded to a rail (wide screens). */
interface Folded { search: boolean; card: boolean }
const FOLDED_KEY = "deckEditor.folded";
const storedFolded = (): Folded => {
  try {
    const f = JSON.parse(localStorage.getItem(FOLDED_KEY) ?? "{}") as Partial<Folded>;
    return { search: f.search === true, card: f.card === true };
  } catch { return { search: false, card: false }; }
};

/** A folded sidebar: a slim strip that opens it again. */
function Rail({ label, side, onOpen }: { label: string; side: "left" | "right"; onOpen: () => void }) {
  return (
    <button type="button" className={`editor-rail ${side}`} onClick={onOpen} title={`Show ${label.toLowerCase()}`} aria-label={`Show ${label.toLowerCase()}`}>
      <span aria-hidden>{side === "left" ? "»" : "«"}</span>
      <span className="editor-rail-label">{label}</span>
    </button>
  );
}

/**
 * What the right-hand panel shows (YGO-258): the card, or the deck's stats. The stats sat under the deck, below the
 * fold; in the panel they're one click away. Clicking a card shows the Card tab again; pointing at one doesn't.
 */
type SideTab = "card" | "stats";
const SIDE_KEY = "deckEditor.sideTab";
const storedSideTab = (): SideTab => { try { return localStorage.getItem(SIDE_KEY) === "stats" ? "stats" : "card"; } catch { return "card"; } };

/** Every copy laid out side by side (the default, Dueling Nexus's way), or copies of a card as one tile with a count. */
type Layout = "stacked" | "spread";
const LAYOUT_KEY = "deckEditor.layout";
/** On a variant's tab, whether what it changed from the base shows (YGO-176): the +n / −n marks, cards it took out, the list. */
const CHANGES_KEY = "deckEditor.showChanges";
// Spread by default (Theo, YGO-176): every copy its own card, so rows of 10 are 10 cards; Stacked is one click away.
const storedLayout = (): Layout => { try { return localStorage.getItem(LAYOUT_KEY) === "stacked" ? "stacked" : "spread"; } catch { return "spread"; } };

/** The deck as the editor holds it: the base's list and each variant's changes (YGO-131). */
const stateOf = (d: DeckView): DeckState => ({
  base: { main: d.main, extra: d.extra, side: d.side },
  variants: d.variants.filter((v) => !v.base).map((v) => ({
    id: v.id, name: v.name,
    changes: v.changes.map((c) => ({ section: c.section.toLowerCase() as Section, card: c.card, passcode: c.passcode, copies: c.copies })),
  })),
});
const namesOf = (d: DeckView): VariantName[] => d.variants.filter((v) => !v.base).map((v) => ({ id: v.id, name: v.name }));

export default function DeckPage() {
  const { deckId } = useParams();
  const [deck, setDeck] = useState<DeckView | null>(null);
  const [folders, setFolders] = useState<DeckFolder[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [missing, setMissing] = useState(false);

  const load = useCallback(() => {
    if (!deckId) return;
    Promise.all([deckApi.get(deckId), deckApi.library()])
      .then(([d, lib]) => { setDeck(d); setFolders(lib.folders); setError(null); })
      .catch((e: Error) => { if (e instanceof ApiError && e.status === 404) setMissing(true); else setError(e.message); });
  }, [deckId]);
  useEffect(() => { setDeck(null); setMissing(false); load(); }, [load]);

  if (missing) {
    return <div className="page"><h1>Deck not found</h1><p>It may have been deleted. <Link to="/decks">Your decks</Link> · <Link to="/decks?view=deleted">Recently deleted</Link></p></div>;
  }
  if (error) return <div className="page"><p className="bad">Couldn't load the deck ({error})</p></div>;
  if (!deck) return <div className="page"><Loading what="the deck" /></div>;
  // Keyed on the deck, so opening another deck (a duplicate's "Open") starts a fresh editor and history.
  return <Editor key={deck.id} initial={deck} folders={folders} reloadMeta={load} />;
}

function Editor({ initial, folders, reloadMeta }: { initial: DeckView; folders: DeckFolder[]; reloadMeta: () => void }) {
  const navigate = useNavigate();
  const toast = useToast();
  const admin = !!useSession().session?.user?.admin;
  const confirm = useConfirm();
  const [meta, setMeta] = useState(initial);   // name, cover, folder: changed through the deck actions, not the list
  /** YGO-227: a [Bot Decks] deck you may look at but not change: no search, edits or deck actions; export and copy only. */
  const readOnly = !!initial.readOnly;
  useEffect(() => setMeta(initial), [initial]);
  const [state, dispatch] = useReducer((s: History<DeckState>, a: HistoryAction<DeckState>) => history(s, a),
    { value: stateOf(initial), past: [], future: [], rev: 0 });
  const save = useAutosave(initial.id, initial.version, state.value, state.rev);

  // Variants (YGO-131): the tab on screen is in the URL (?variant=); names and order live outside the undo history.
  const [params, setParams] = useSearchParams();
  const [names, setNames] = useState<VariantName[]>(() => namesOf(initial));
  const variantId = names.some((v) => v.id === params.get("variant")) ? params.get("variant") : null;
  const variant = variantId ? state.value.variants.find((v) => v.id === variantId) ?? null : null;
  const variantName = names.find((v) => v.id === variantId)?.name ?? null;
  const goTo = (id: string | null) => setParams((p) => {
    const next = new URLSearchParams(p);
    if (id) next.set("variant", id); else next.delete("variant");
    return next;
  }, { replace: true });
  const list = useMemo(() => listFor(state.value, variantId), [state.value, variantId]);
  const baseVariantId = initial.variants.find((v) => v.base)!.id;   // the lobby names a deck by its variant, the base's included
  /** Replaces the list on screen: the base's, or the variant's (worked out again as changes). */
  const commit = (next: DeckList) => { if (!readOnly) dispatch({ type: "set", value: withList(state.value, variantId, next) }); };
  const commitState = (next: DeckState) => { if (!readOnly) dispatch({ type: "set", value: next }); };
  const [selected, setSelected] = useState<Selected | null>(null);
  // The card panel's card: the one you last clicked (pinned) unless you're pointing at another (hovered). Moving the
  // mouse into the panel drops the hover, so the clicked card comes back however many cards the mouse crossed on the way.
  const [pinned, setPinned] = useState<Focus | null>(null);
  const [hovered, setHovered] = useState<Focus | null>(null);
  const focus = hovered ?? pinned;
  const setFocus = (f: Focus) => { setPinned(f); setHovered(null); };
  const [sheetOpen, setSheetOpen] = useState(false);
  const [tab, setTab] = useState<"deck" | "add">("deck");
  const [drag, setDrag] = useState<Drag | null>(null);
  const [layout, setLayout] = useState<Layout>(storedLayout);
  const chooseLayout = (l: Layout) => { setLayout(l); try { localStorage.setItem(LAYOUT_KEY, l); } catch { /* private mode */ } };
  const [showChanges, setShowChanges] = useState(() => { try { return localStorage.getItem(CHANGES_KEY) === "on"; } catch { return false; } });
  const toggleChanges = () => setShowChanges((on) => {
    try { localStorage.setItem(CHANGES_KEY, on ? "off" : "on"); } catch { /* private mode */ }
    return !on;
  });
  const narrow = useMedia(NARROW);
  // Wide screens: either sidebar folds to a slim rail (remembered). A folded card panel works like a narrow screen's:
  // clicking a card opens the bottom sheet.
  const [folded, setFolded] = useState<Folded>(storedFolded);
  const fold = (side: keyof Folded, on: boolean) => setFolded((f) => {
    const next = { ...f, [side]: on };
    try { localStorage.setItem(FOLDED_KEY, JSON.stringify(next)); } catch { /* private mode */ }
    return next;
  });
  const phone = useMedia(PHONE);
  const [sideTab, setSideTabState] = useState<SideTab>(storedSideTab);
  const setSideTab = (t: SideTab) => { setSideTabState(t); try { localStorage.setItem(SIDE_KEY, t); } catch { /* private mode */ } };
  const bodyRef = useRef<HTMLDivElement>(null);
  useAvailableHeight(bodyRef);
  useWorkspace();
  const deckRef = useRef<HTMLElement>(null);
  const limits = DEFAULT_LIMITS;

  // What the checks run against (YGO-130): the deck's format by default, or any list you can see, or none.
  const [lists, setLists] = useState<BanListChoice[] | null>(null);
  useEffect(() => { deckApi.banLists().then(setLists, () => setLists([])); }, []);
  // YGO-222: a variant built for its own ban list is checked and searched under it; otherwise the deck's format.
  const ownFormat = variantId ? meta.variants.find((v) => v.id === variantId)?.format ?? null : null;
  const shownFormat = ownFormat ?? meta.format;
  /** A variant's own ban list, for the variant switcher. */
  const variantHint = (id: string) => {
    const f = meta.variants.find((v) => v.id === id)?.format;
    return f?.banList ? listLabel({ name: f.banList, league: f.league }) : undefined;
  };
  const fmt = shownFormat && !shownFormat.unavailable && (shownFormat.season || shownFormat.banListId !== null || shownFormat.cutoff !== null)
    ? shownFormat : null;
  // A season deck (YGO-133): the season's pool, limits and rosters drive the search and, by default, the checks.
  const seasonFmt = fmt?.season ?? null;
  const season = useSeasonRules(seasonFmt);
  const [againstChoice, setAgainst] = useState<Against>("format");
  const against: Against = againstChoice === "format" && !fmt ? "none" : againstChoice;
  const bySeason = against === "format" && seasonFmt !== null;
  const target = against === "format" ? { listId: fmt!.banListId, cutoff: fmt!.cutoff }
    : against === "none" ? { listId: null, cutoff: null }
    : { listId: against, cutoff: lists?.find((l) => l.id === against)?.effectiveDate ?? null };
  const listStatuses = useListStatuses(target.listId);
  const statuses = bySeason ? season.rules?.statuses ?? listStatuses : listStatuses;
  const seasonCheck = bySeason ? season.rules?.check ?? null : null;
  const rules: CheckRules = useMemo(() => ({ statuses, cutoff: target.cutoff, season: seasonCheck }), [statuses, target.cutoff, seasonCheck]);
  const holdingOf = useCallback((cardId: number): Holding | null => (seasonCheck ? holding(seasonCheck, cardId) : null), [seasonCheck]);
  const targetList = lists?.find((l) => l.id === target.listId) ?? null;
  const checkedListName = bySeason ? (season.rules?.raw.banList ?? null) : targetList ? listLabel(targetList) : fmt?.banList ?? null;
  const problems = useMemo(() => check(list, limits, rules), [list, limits, rules]);
  const flagged = useMemo(() => new Set(problems.flatMap((p) => p.cardIds ?? [])), [problems]);

  // Actions that read the deck from the server (duplicate, export, cover) save first, so they see what's on screen.
  const actions = useDeckActions({
    folders,
    changed: reloadMeta,   // the page reloads the deck; its name, cover and folder come back through `initial`
    onOpenCopy: (id) => navigate(`/decks/${id}`),
  });
  const saved = async <T,>(run: () => T | Promise<T>) => { await save.flush(); return run(); };

  const apply = (edit: Edit, quiet = false): boolean => {
    if ("refused" in edit) { if (!quiet) toast(edit.refused, "bad"); return false; }
    commit(edit.list);
    return true;
  };
  const addCard = (card: DeckCard, passcode: number, side: boolean) => {
    const edit = add(list, card, passcode, side ? "side" : "main", limits);
    if ("list" in edit && seasonCheck && holding(seasonCheck, card.cardId) === "other") {
      toast(`${card.name} is on ${seasonCheck.others.get(card.cardId)}'s roster`, "bad");   // added all the same: problems are advice
    }
    if (apply(edit) && "list" in edit && edit.section) setFocus({ card, passcode, section: edit.section });
  };
  const removeOne = (section: Section, key: string, n = 1) => commit(remove(list, section, key, n));
  /**
   * An artwork chosen in the card panel (YGO-136): a card picked from the deck switches that entry, every copy, to it;
   * any other card (a search result) is just shown in it, so + adds that art.
   */
  const chooseArt = (passcode: number) => {
    if (!focus || passcode === focus.passcode) return;
    const key = entryKey(focus);
    if (focus.section && list[focus.section].some((e) => entryKey(e) === key)) {
      commit(setArt(list, focus.section, key, passcode));
      const moved = entryKey({ card: focus.card, passcode });
      if (selected && selected.section === focus.section && selected.key === key) setSelected({ section: focus.section, key: moved });
    }
    setFocus({ ...focus, passcode });
  };
  const makeCover = async (card: DeckCard, passcode: number) => {
    await deckApi.cover(meta.id, { cardId: card.cardId, passcode });
    reloadMeta();
    // Until you choose an ace, a monster on the cover is the deck's ace too (YGO-243).
    toast(!meta.aceChosen && card.cardType.includes("Monster") ? `${card.name} is the cover, and the deck's ace` : `${card.name} is the cover`);
  };
  // The deck's ace (YGO-243): a monster, or none (`passcode` null).
  const makeAce = async (card: DeckCard, passcode: number | null) => {
    try {
      await deckApi.ace(meta.id, passcode === null ? null : { cardId: card.cardId, passcode });
      reloadMeta();
      toast(passcode === null ? "This deck has no ace now" : `${card.name} is the deck's ace: its first summon in a duel is announced`);
    } catch (e) {
      toast(e instanceof Error ? e.message : "Couldn't change the ace", "bad");
    }
  };

  // Keyboard: on the selected card, + / − / Delete / S; anywhere, undo and redo. Not while typing in a box or a dialog.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement).closest("input, textarea, select, dialog, [contenteditable]")) return;
      if (readOnly) { if (e.key === "Escape") setSelected(null); return; }
      const mod = e.ctrlKey || e.metaKey;
      if (mod && e.key.toLowerCase() === "z") { e.preventDefault(); dispatch({ type: e.shiftKey ? "redo" : "undo" }); return; }
      if (mod && e.key.toLowerCase() === "y") { e.preventDefault(); dispatch({ type: "redo" }); return; }
      if (mod || e.altKey || !selected) return;
      const entry = list[selected.section].find((x) => entryKey(x) === selected.key);
      if (!entry) return;
      if (e.key === "+" || e.key === "=") { e.preventDefault(); addCard(entry.card, entry.passcode, selected.section === "side"); }
      else if (e.key === "-" || e.key === "_") { e.preventDefault(); removeOne(selected.section, selected.key); }
      else if (e.key === "Delete" || e.key === "Backspace") { e.preventDefault(); removeOne(selected.section, selected.key, Infinity); setSelected(null); }
      else if (e.key.toLowerCase() === "s") {
        e.preventDefault();
        const edit = toggleSide(list, selected.section, selected.key, limits);
        if (apply(edit) && "list" in edit && edit.section) setSelected({ section: edit.section, key: selected.key });
      }
      else if (e.key === "Escape") setSelected(null);
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  });   // every render: the handler reads the current list

  // A selected entry that's gone (taken out, undone) is no longer selected.
  useEffect(() => {
    if (selected && !list[selected.section].some((e) => entryKey(e) === selected.key)) setSelected(null);
  }, [list, selected]);

  const searchFolded = folded.search && !phone;
  const cardFolded = folded.card && !narrow;
  const sheetMode = narrow || cardFolded;
  const statsInSide = !narrow && !cardFolded;   // the right-hand panel is there: the stats are its second tab
  /** The problems chip (YGO-258): to the list under the deck (on a phone, the Deck tab first). */
  const showProblems = () => {
    if (phone && tab !== "deck") setTab("deck");
    requestAnimationFrame(() => document.querySelector(".editor-checks")?.scrollIntoView({ behavior: "smooth", block: "nearest" }));
  };
  const showCard = (card: DeckCard, passcode: number, section: Section | null, open: boolean) => {
    if (open) { setFocus({ card, passcode, section }); if (sideTab !== "card") setSideTab("card"); }
    else setHovered({ card, passcode, section });
    if (open && sheetMode) setSheetOpen(true);
  };

  // ---- Variant actions: these change the deck on the server at once (after saving what's pending) and start a fresh
  // undo history from the deck as it then is.
  const reloadDeck = async (goToId: string | null, then?: (fresh: DeckState) => DeckState) => {
    const d = await deckApi.get(meta.id);
    dispatch({ type: "load", value: stateOf(d) });
    // An edit on top of the fresh copy (YGO-267: a new variant's pasted list): saved like any edit, and undone with Undo.
    if (then) dispatch({ type: "set", value: then(stateOf(d)) });
    setNames(namesOf(d));
    setMeta((m) => ({ ...m, variants: d.variants }));   // their formats (YGO-222)
    save.reset(d.version);
    goTo(goToId);
  };
  // A copy of the list on screen, or a pasted list (YGO-267): made from the base, then given the list's cards.
  const newVariant = () => actions.setDialog(
    <NewVariantDialog from={variantName ?? "Base"} initial={names.length === 0 ? "Side plan" : ""} onClose={actions.close}
                      onCreate={async (name, list) => {
                        await save.flush();
                        const v = await deckApi.createVariant(meta.id, name, list ? null : variantId);
                        await reloadDeck(v.id, list ? (fresh) => withList(fresh, v.id, list) : undefined);
                      }} />);
  const replaceWithList = (v: VariantName) => actions.setDialog(
    <ReplaceListDialog variant={v.name} onClose={actions.close}
                       onReplace={(list) => commitState(withList(state.value, v.id, list))} />);
  const renameVariant = (v: VariantName) => actions.setDialog(
    <NameDialog title="Rename variant" label="Variant name" initial={v.name} onClose={actions.close}
                onSave={async (name) => {
                  await deckApi.renameVariant(meta.id, v.id, name);
                  setNames((ns) => ns.map((x) => (x.id === v.id ? { ...x, name } : x)));
                }} />);
  /** "vs Chaos (copy)", or "(copy 2)" and on when that's taken; cut to fit the 40-character limit. */
  const copyName = (original: string) => {
    const name = original.replace(/ \(copy(?: \d+)?\)$/, "");   // a copy of a copy is "(copy 2)", not "(copy) (copy)"
    for (let i = 1; ; i++) {
      const suffix = i === 1 ? " (copy)" : ` (copy ${i})`;
      const n = `${name.slice(0, 40 - suffix.length).trim()}${suffix}`;
      if (!names.some((x) => x.name === n)) return n;
    }
  };
  const duplicateVariant = async (v: VariantName) => {
    try {
      await save.flush();
      const c = await deckApi.createVariant(meta.id, copyName(v.name), v.id);
      await reloadDeck(c.id);
    } catch (e) { toast((e as Error).message, "bad"); }
  };
  const moveVariant = (v: VariantName, by: -1 | 1) => {
    const i = names.findIndex((x) => x.id === v.id);
    const next = [...names];
    [next[i], next[i + by]] = [next[i + by], next[i]];
    setNames(next);
    deckApi.orderVariants(meta.id, next.map((x) => x.id)).catch((e: Error) => toast(e.message, "bad"));
  };
  const copyOut = async (v: VariantName) => {
    try {
      await save.flush();
      const c = await deckApi.copyOut(meta.id, v.id);
      toast(`Made ${meta.name} - ${v.name} its own deck`, "good", { label: "Open", onClick: () => navigate(`/decks/${c.id}`) });
    } catch (e) { toast((e as Error).message, "bad"); }
  };
  const deleteVariant = async (v: VariantName) => {
    if (!(await confirm({ title: `Delete ${v.name}?`, message: "Its changes go; the base and the other variants stay as they are.", confirmLabel: "Delete", danger: true }))) return;
    try {
      await save.flush();
      await deckApi.deleteVariant(meta.id, v.id);
      await reloadDeck(null);
      toast(`Deleted ${v.name}`, "good");
    } catch (e) { toast((e as Error).message, "bad"); }
  };

  // On a variant's tab: which entries changed (+n / −n on the card), and base cards it took out entirely (shown dimmed).
  const marks = useMemo(() => {
    const out = new Map<string, number>();
    if (!variant || !showChanges) return out;
    for (const c of variant.changes) out.set(`${c.section}:${entryKey(c)}`, c.copies);
    return out;
  }, [variant, showChanges]);
  const ghosts = (s: Section): DeckEntry[] => {
    if (!variant || !showChanges) return [];
    const present = new Set(list[s].map((e) => entryKey(e)));
    return state.value.base[s].filter((e) => !present.has(entryKey(e)));
  };

  const dropOn = (section: Section, beforeKey: string | null) => {
    const d = drag;
    setDrag(null);
    if (!d) return;
    if (d.from === "search") {
      const edit = add(list, d.card, d.card.passcodes[0], section, limits);
      if ("list" in edit && edit.section === section && beforeKey && !variantId) {
        commit(reorder(edit.list, section, entryKey({ card: d.card, passcode: d.card.passcodes[0] }), beforeKey));
      } else {
        apply(edit);
      }
    } else if (d.from === section) {
      if (variantId) { toast("A variant follows the base's order; reorder on the Base tab", "bad"); return; }
      commit(reorder(list, section, d.key, beforeKey));
    } else {
      const edit = moveOne(list, d.from, d.key, section, limits);
      if ("list" in edit && edit.section === section && beforeKey && !variantId) {
        commit(reorder(edit.list, section, d.key, beforeKey));   // one undo step, not two
      } else {
        apply(edit);
      }
    }
  };

  const path = folderPath(folders, meta.folderId);
  const ref = { id: meta.id, name: meta.name, folderId: meta.folderId };
  const sortedAlready = isSorted(list.main) && isSorted(list.extra) && isSorted(list.side);

  // Tiles per section on screen, for the card size that fits them (YGO-176).
  useFitCards(deckRef, !phone, layout === "stacked");

  const deckColumn = (
    <section className={`editor-deck${layout === "spread" ? " spread" : " stacked-names"}`} aria-label="Deck" ref={deckRef}>
      {/* Variant tabs and the toolbar share one line (YGO-176): the deck keeps the height. */}
      <div className="editor-bar">
      {/* The variant control first (YGO-258): it picks which list you edit, and "+ Variant" sits where the picker will. */}
      <VariantTabs variants={names} current={variantId} hintOf={variantHint} onPick={goTo} onNew={newVariant} onRename={renameVariant} onDuplicate={(v) => void duplicateVariant(v)}
                   onMove={moveVariant} onReplaceList={replaceWithList} onCopyOut={(v) => void copyOut(v)} onDelete={(v) => void deleteVariant(v)} readOnly={readOnly} />
      <div className="editor-toolbar">
        {!readOnly && <>
        <button type="button" className="ghost sm" disabled={state.past.length === 0} onClick={() => dispatch({ type: "undo" })} title="Undo (Ctrl+Z)">↶ Undo</button>
        <button type="button" className="ghost sm" disabled={state.future.length === 0} onClick={() => dispatch({ type: "redo" })} title="Redo (Ctrl+Shift+Z)">↷ Redo</button>
        {/* YGO-268: a variant follows the base's order, so Sort there sorts the base; a sorted base shows its variants sorted. */}
        <button type="button" className="ghost sm" disabled={sortedAlready}
                onClick={() => (variantId ? commitState({ ...state.value, base: sortAll(state.value.base) }) : commit(sortAll(list)))}
                title={variantId ? "Sorts the base, which every variant follows: monsters (highest Level first), spells, traps; then by name"
                  : "Monsters (highest Level first), spells, traps; then by name. Drag cards for your own order."}>Sort</button>
        </>}
        {(!phone || readOnly) && <span className="layout-toggle quiet editor-layout" role="group" aria-label="Copies">
          <button type="button" className={layout === "spread" ? "on" : ""} aria-pressed={layout === "spread"} onClick={() => chooseLayout("spread")}
                  title="Every copy as its own card, side by side (as in Dueling Nexus)">Spread</button>
          <button type="button" className={layout === "stacked" ? "on" : ""} aria-pressed={layout === "stacked"} onClick={() => chooseLayout("stacked")}
                  title="One card per name, with a count (×3)">Stacked</button>
        </span>}
        {variant && (
          <button type="button" className={`ghost sm${showChanges ? " on" : ""}`} aria-pressed={showChanges} onClick={toggleChanges}
                  title="What this variant changes from the base: +n / −n on its cards, and the base's cards it takes out">
            {showChanges ? "Hide changes" : "Show changes"}
          </button>
        )}
        {!readOnly && <SaveNote status={save.status} onRetry={() => void save.flush()}
                  onReload={async () => {
                    const d = await deckApi.get(meta.id);
                    dispatch({ type: "load", value: stateOf(d) });
                    setNames(namesOf(d));
                    save.reset(d.version);
                  }}
                  onKeepMine={() => void save.overwrite()} />}
        {readOnly && <span className="muted small view-only-note" title="Only site admins can change [Bot Decks] decks">View only</span>}
      </div>
      </div>
      {variant && showChanges && (
        <ChangesSummary changes={variant.changes} base={state.value.base} readOnly={readOnly}
                        onApply={(c) => commitState(applyToBase(state.value, variant.id, c))}
                        onDrop={(c) => commitState(dropChange(state.value, variant.id, c))} />
      )}
      {/* The Extra and Side Decks share one row beside each other (YGO-176), each overlapping its cards once full. */}
      {((sections: Section[][]) => sections.map((group) => (
        <div key={group.join("-")} className={group.length > 1 ? "editor-extra-side" : "editor-main"}>{group.map((s) => (
        <SectionGrid key={s} readOnly={readOnly} section={s} fixed={!phone} oneRow={!phone && s !== "main"} entries={list[s]} aceCard={meta.ace?.cardId ?? null} marks={marks} ghosts={ghosts(s)} layout={layout} statuses={statuses} limits={limits} flagged={flagged} holdingOf={holdingOf} selected={selected} drag={drag}
                     onSelect={(e) => { setSelected({ section: s, key: entryKey(e) }); showCard(e.card, e.passcode, s, true); }}
                     onHover={(e) => showCard(e.card, e.passcode, s, false)}
                     onPlus={(e) => addCard(e.card, e.passcode, s === "side")}
                     onMinus={(e) => removeOne(s, entryKey(e))}
                     onDragStart={(e) => setDrag({ from: s, key: entryKey(e) })}
                     onDragEnd={() => setDrag(null)}
                     onDrop={(beforeKey) => dropOn(s, beforeKey)} />
        ))}</div>
      )))(phone ? [["main"], ["extra"], ["side"]] : [["main"], ["extra", "side"]])}
      <Checks problems={problems}
              note={bySeason && seasonFmt && !seasonFmt.player ? `You don't play in ${seasonFmt.name}, so cards aren't checked against a roster.`
                : bySeason && season.error ? `Couldn't load ${seasonFmt!.name}'s rules (${season.error}); checking sizes only.` : null}
              picker={<AgainstPicker value={against} format={fmt} lists={lists} onChange={setAgainst}
                                     formatLabel={ownFormat ? "The variant's format" : "The deck's format"} />}
              onLegalIn={() => actions.setDialog(<LegalInDialog load={legalIn} onClose={actions.close} />)} />
      {!statsInSide && <StatsPanel deckId={initial.id} list={list} readOnly={readOnly} onShow={(card, passcode, open) => showCard(card, passcode, null, open)} />}
    </section>
  );

  const flush = save.flush;
  const legalIn = useCallback(async () => { await flush(); return deckApi.legalIn(initial.id, variantId); }, [flush, initial.id, variantId]);

  const searchColumn = (
    <SearchPanel list={list} limits={limits} formatCutoff={fmt?.cutoff ?? null} formatLabel={ownFormat ? "the variant's format" : undefined} statuses={statuses} maxOf={(id) => maxCopies(rules, id, limits)}
                 season={seasonFmt && { leagueId: seasonFmt.leagueId, seasonId: seasonFmt.seasonId, player: seasonFmt.player,
                                        banList: !!season.rules?.raw.banList, check: season.rules?.check ?? null }}
                 officialList={targetList?.official ? targetList.id : null} onCollapse={phone ? undefined : () => fold("search", true)}
                 onAdd={(card, side) => addCard(card, card.passcodes[0], side)}
                 onFocus={(card, open) => showCard(card, card.passcodes[0], null, open)}
                 onDragCard={(card) => setDrag(card ? { from: "search", card } : null)}
                 dropping={drag !== null && drag.from !== "search"}
                 onDropOut={() => { if (drag && drag.from !== "search") removeOne(drag.from, drag.key); setDrag(null); }} />
  );

  const sideTabs = (
    <nav className="tabs small side-tabs" aria-label="Side panel">
      {([["card", "Card"], ["stats", "Stats"]] as [SideTab, string][]).map(([t, label]) => (
        <button key={t} type="button" className={sideTab === t ? "active" : ""} aria-pressed={sideTab === t} onClick={() => setSideTab(t)}>{label}</button>
      ))}
    </nav>
  );
  const collapseSide = (
    <button type="button" className="ghost sm" onClick={() => fold("card", true)} title="Hide this panel" aria-label="Hide the card and stats panel">»</button>
  );

  return (
    <div className="page deck-editor">
      {/* One toolbar row (YGO-176): where the deck is, its name, counts and format, and the actions. The cover is changed
          from the ⋯ menu or the card panel. */}
      <header className="editor-header">
        <nav className="crumbs small" aria-label="Breadcrumb">
          <Link to="/decks">Decks</Link>
          {path.map((f) => <span key={f.id}> › <Link to={`/decks?folder=${f.id}`}>{f.name}</Link></span>)}
          <span aria-hidden> ›</span>
        </nav>
        <DeckName name={meta.name} readOnly={readOnly} onRename={async (name) => {
          await deckApi.rename(meta.id, name);
          setMeta((m) => ({ ...m, name }));
        }} />
        <p className="editor-counts muted">
          {/* On a phone only (YGO-258): wider screens show each section's count in its heading. */}
          <span className="editor-count-line">Main <strong>{sectionTotal(list.main)}</strong> · Extra <strong>{sectionTotal(list.extra)}</strong> · Side <strong>{sectionTotal(list.side)}</strong></span>
          {readOnly ? (
            <span className={`format-chip${shownFormat ? " set" : ""}`}>
              {formatSummary(shownFormat)}{variantId && !ownFormat && meta.format ? <span className="muted"> (the deck's)</span> : null}
            </span>
          ) : <button type="button" className={`format-chip${shownFormat ? " set" : ""}`}
                  title={variantId ? "This variant's format: the deck's, or a ban list of its own" : "The deck's format: a ban list and release cutoff, or a league"}
                  onClick={() => actions.setDialog(variantId && variantName ? (
                    <VariantFormatDialog variant={variantName} own={ownFormat} deckFormat={meta.format} lists={lists} onClose={actions.close}
                                         onSave={async (banListId) => {
                                           await deckApi.setVariantFormat(meta.id, variantId, banListId);
                                           setAgainst("format");
                                           reloadMeta();
                                         }} />
                  ) : (
                    <FormatDialog format={meta.format} lists={lists} onClose={actions.close}
                                  onSave={async (choice: FormatChoice) => {
                                    if (choice.kind === "season") await deckApi.setSeason(meta.id, choice.leagueId, choice.seasonId);
                                    else if (choice.kind === "list") await deckApi.setFormat(meta.id, choice.banListId, choice.tcgCutoff);
                                    else await deckApi.setFormat(meta.id, null, null);
                                    setAgainst("format");
                                    reloadMeta();
                                  }} />
                  ))}>
            {formatSummary(shownFormat)}{variantId && !ownFormat && meta.format ? <span className="muted"> (the deck's)</span> : null} <span aria-hidden>▾</span>
          </button>}
          {problems.length > 0 && (
            <button type="button" className="problems-chip" onClick={showProblems} title="What the checks found: the deck still saves and plays">
              {problems.length} problem{problems.length === 1 ? "" : "s"}
            </button>
          )}
          {seasonFmt && (
            <Link className="small" to={`/leagues/${seasonFmt.leagueId}/seasons/${seasonFmt.seasonId}/rosters`} title="The season's rosters">Rosters</Link>
          )}
        </p>
        <div className="editor-header-actions">
          {/* Related actions share a drop-down (YGO-144): fewer buttons in the header. Each saves first, so they use the saved deck. */}
          {readOnly && (
            <button type="button" className="sm" title="A copy in your own decks (unfiled), to play or change"
                    onClick={async () => {
                      try {
                        const name = variantName ? `${meta.name} - ${variantName}` : meta.name;
                        const c = await deckApi.copyToMine(meta.id, name, variantId);
                        toast(`Copied to your decks as “${name}”`, "good", { label: "Open", onClick: () => navigate(`/decks/${c.id}`) });
                      } catch (e) { toast((e as Error).message, "bad"); }
                    }}>Copy to my decks</button>
          )}
          {!readOnly && <Menu text="Play" primary label="Play this deck (or the variant on screen)" items={[
            { label: "Duel a bot", hint: "A practice duel against the bot",
              onClick: () => void saved(() => navigate(`/duels?deck=${encodeURIComponent(variantId ?? baseVariantId)}`)) },
            { label: "Test hands", hint: "Random opening hands against an opponent that does nothing",
              onClick: () => void saved(async () => {
                try {
                  const { id } = await duelApi.startHandTest(variantId ?? baseVariantId);
                  navigate(`/duels/${id}`);
                } catch (e) { toast((e as Error).message, "bad"); }
              }) },
          ]} />}
          <Menu text="Export" label="Export this deck (or the variant on screen)" items={[
            { label: "Download .ydk", hint: "For YGOPro, EDOPro and Dueling Nexus", onClick: () => void saved(() => actions.download(ref, variantId)) },
            { label: "View as text", hint: "A list to copy or share",
              onClick: () => void saved(() => actions.textList(ref, variantId && variantName ? { id: variantId, name: variantName } : null)) },
          ]} />
          {!readOnly && <Menu label="More deck actions" items={[
            { label: "Duplicate", onClick: () => void saved(() => actions.duplicate(ref)) },
            { label: "Change cover", onClick: () => void saved(() => actions.cover(ref)) },
            { label: "Move to…", onClick: () => actions.move([ref]) },
            ...(phone ? [{ label: layout === "spread" ? "Stack copies" : "Show every copy",
                           hint: layout === "spread" ? "One card per name, with a count (×3)" : "Every copy as its own card",
                           onClick: () => chooseLayout(layout === "spread" ? "stacked" : "spread") }] : []),
            { label: "Clear the deck", onClick: async () => {
              if (await confirm({ title: "Clear the deck?", message: "Every card comes out of the Main, Extra and Side Deck. You can undo it.", confirmLabel: "Clear", danger: true })) {
                commit({ main: [], extra: [], side: [] });
              }
            } },
            "divider",
            { label: "Delete", danger: true, onClick: () => void saved(() => actions.remove([ref], () => navigate(meta.folderId ? `/decks?folder=${meta.folderId}` : "/decks"))) },
          ]} />}
        </div>
      </header>
      {admin && <BotDeckPanel deckId={meta.id} />}

      {seasonFmt?.newerSeasonId && (
        <p className="newer-season small">
          {seasonFmt.newerSeason} is now {seasonFmt.league}'s current season; this deck is still built for {seasonFmt.name}.{" "}
          <button type="button" className="link" onClick={async () => {
            try {
              await deckApi.setSeason(meta.id, seasonFmt.leagueId, seasonFmt.newerSeasonId!);
              setAgainst("format");
              reloadMeta();
              toast(`Built for ${seasonFmt.newerSeason} now`, "good");
            } catch (e) { toast((e as Error).message, "bad"); }
          }}>Build it for {seasonFmt.newerSeason}</button>
        </p>
      )}

      {phone && !readOnly && (
        <nav className="tabs small editor-tabs" aria-label="Editor">
          <button type="button" className={tab === "deck" ? "active" : ""} onClick={() => setTab("deck")}>Deck ({sectionTotal(list.main)})</button>
          <button type="button" className={tab === "add" ? "active" : ""} onClick={() => setTab("add")}>Add cards</button>
        </nav>
      )}

      <div ref={bodyRef} className={`editor-body${narrow ? " narrow" : ""}${readOnly ? " view-only" : searchFolded ? " search-folded" : ""}${cardFolded ? " card-folded" : ""}`}>
        {readOnly ? null : searchFolded ? <Rail label="Card search" side="left" onOpen={() => fold("search", false)} />
          : (!phone || tab === "add") && searchColumn}
        {(!phone || tab === "deck" || readOnly) && deckColumn}
        {!narrow && (cardFolded ? <Rail label="Card and stats" side="right" onOpen={() => fold("card", false)} /> : sideTab === "stats" ? (
          <aside className="editor-card-panel side-stats" aria-label="Deck stats">
            <div className="panel-head">{sideTabs}{collapseSide}</div>
            <StatsPanel deckId={initial.id} list={list} readOnly={readOnly} inPanel onShow={(card, passcode, open) => showCard(card, passcode, null, open)} />
          </aside>
        ) : (
          <CardPanel tabs={sideTabs} focus={focus} list={list} limits={limits} rules={rules} listName={checkedListName} sheet={false} readOnly={readOnly} onCollapse={() => fold("card", true)}
                     onEnter={() => { if (pinned) setHovered(null); }}
                     onAdd={addCard} onRemove={(s, card, passcode) => removeOne(s, entryKey({ card, passcode }))}
                     onArt={chooseArt} coverPasscode={meta.cover?.passcode ?? null} onCover={(card, passcode) => void makeCover(card, passcode)}
                     aceCard={meta.ace?.cardId ?? null} onAce={(card, passcode) => void makeAce(card, passcode)} onClose={() => {}} />
        ))}
      </div>
      {sheetMode && sheetOpen && focus && (
        <>
          <div className="sheet-backdrop" onClick={() => setSheetOpen(false)} />
          <CardPanel focus={focus} list={list} limits={limits} rules={rules} listName={checkedListName} sheet readOnly={readOnly}
                     onAdd={addCard} onRemove={(s, card, passcode) => removeOne(s, entryKey({ card, passcode }))}
                     onArt={chooseArt} coverPasscode={meta.cover?.passcode ?? null} onCover={(card, passcode) => void makeCover(card, passcode)}
                     aceCard={meta.ace?.cardId ?? null} onAce={(card, passcode) => void makeAce(card, passcode)}
                     onClose={() => setSheetOpen(false)} />
        </>
      )}
      {actions.dialog}
    </div>
  );
}

// ---- Pieces ---------------------------------------------------------------------------------------------------------

function DeckName({ name, readOnly, onRename }: { name: string; readOnly: boolean; onRename: (name: string) => Promise<void> }) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState(name);
  const [error, setError] = useState<string | null>(null);
  const done = useRef(false);
  const commit = async () => {
    if (done.current) return;
    done.current = true;
    const n = draft.trim();
    if (!n || n === name) { setEditing(false); return; }
    try { await onRename(n); setEditing(false); setError(null); }
    catch (e) { setError((e as Error).message); done.current = false; }
  };
  if (!editing) {
    return (
      readOnly ? <h1 className="editor-name">{name}</h1> : <h1 className="editor-name">
        <button type="button" className="editor-name-button" title="Rename" onClick={() => { setDraft(name); setError(null); done.current = false; setEditing(true); }}>
          {name}<span className="editor-name-pen" aria-hidden>✎</span>
        </button>
      </h1>
    );
  }
  return (
    <div className="editor-name">
      <input className="editor-name-input" value={draft} maxLength={60} autoFocus aria-label="Deck name"
             onFocus={(e) => e.target.select()} onChange={(e) => { setDraft(e.target.value); done.current = false; }}
             onBlur={() => void commit()}
             onKeyDown={(e) => {
               if (e.key === "Enter") { e.preventDefault(); void commit(); }
               if (e.key === "Escape") { done.current = true; setEditing(false); setError(null); }
             }} />
      {error && <p className="bad small">{error}</p>}
    </div>
  );
}

function SaveNote({ status, onRetry, onReload, onKeepMine }: {
  status: SaveStatus; onRetry: () => void; onReload: () => void; onKeepMine: () => void;
}) {
  switch (status.kind) {
    case "saved": return <span className="save-note muted small" role="status">Saved ✓</span>;
    case "pending": return <span className="save-note muted small" role="status">Saving…</span>;
    case "error": return (
      <span className="save-note bad small" role="status">
        Couldn't save ({status.message}) <button type="button" className="link" onClick={onRetry}>Try again</button>
      </span>
    );
    case "conflict": return (
      <span className="save-note conflict small" role="alert">
        Changed in another tab or device.{" "}
        <button type="button" className="link" onClick={onReload}>Load that version</button>{" · "}
        <button type="button" className="link" onClick={onKeepMine}>Keep this one</button>
      </span>
    );
  }
}

const KIND_LABEL = ["M", "S", "T"];

/** An empty section's hint, for a mouse or a touch screen (on touch, a tap on a result opens it first: YGO-258). */
const MainHint = () => <>
  <span className="hint-mouse">Click a card in the search to add it, shift-click for the Side Deck, or drag it here.</span>
  <span className="hint-touch">Tap a card in Add cards to read it and add it, or + to add it at once.</span>
</>;
const SideHint = () => <>
  <span className="hint-mouse">Shift-click a card, or press S on a selected one.</span>
  <span className="hint-touch">S on a card in Add cards, or + Side on an open card.</span>
</>;

function SectionGrid({ readOnly, section, fixed, oneRow, entries, aceCard, marks, ghosts, layout, statuses, limits, flagged, holdingOf, selected, drag, onSelect, onHover, onPlus, onMinus, onDragStart, onDragEnd, onDrop }: {
  readOnly: boolean;            // YGO-227: no drag, no + and −
  section: Section;
  fixed: boolean;               // the fixed layout (YGO-176): a section keeps its space, empty or crowded
  oneRow: boolean;              // the Extra or Side Deck there: one row, overlapping past full
  entries: DeckEntry[];
  aceCard: number | null;       // the deck's ace (YGO-243), marked on its tiles in the Main and Extra Deck
  marks: Map<string, number>;   // on a variant's tab: "section:card:passcode" → its change (+2 / −1)
  ghosts: DeckEntry[];          // on a variant's tab: base cards it takes out entirely
  limits: typeof DEFAULT_LIMITS;
  flagged: Set<number>;
  holdingOf: (cardId: number) => Holding | null;   // a season deck: whose card it is (YGO-133)
  selected: Selected | null;
  drag: Drag | null;
  layout: Layout;
  statuses: Map<number, BanStatus>;
  onSelect: (e: DeckEntry) => void;
  onHover: (e: DeckEntry) => void;
  onPlus: (e: DeckEntry) => void;
  onMinus: (e: DeckEntry) => void;
  onDragStart: (e: DeckEntry) => void;
  onDragEnd: () => void;
  onDrop: (beforeKey: string | null) => void;
}) {
  const [over, setOver] = useState<string | null>(null);   // "end", or the key of the tile the drop would go before
  const n = sectionTotal(entries);
  // The fixed layout's Main Deck: 4 rows of at least 10; more tiles than 40 make longer, overlapping rows.
  const tiles = (layout === "spread" ? n : entries.length) + ghosts.length;
  const perRow = Math.max(10, Math.ceil(tiles / 4));
  const crowded = fixed && !oneRow && perRow > 10;
  const [min, max] = limits[section];
  const byKind = [0, 1, 2].map((k) => sectionTotal(entries.filter((e) => kind(e.card) === k)));
  const outside = n < min || n > max;
  const accepts = drag !== null;
  const allow = (e: DragEvent, at: string) => {
    if (!accepts) return;
    e.preventDefault();
    e.stopPropagation();
    e.dataTransfer.dropEffect = drag?.from === "search" ? "copy" : "move";
    if (over !== at) setOver(at);
  };
  const drop = (e: DragEvent, beforeKey: string | null) => {
    if (!accepts) return;
    e.preventDefault();
    e.stopPropagation();
    setOver(null);
    onDrop(beforeKey);
  };

  return (
    <section className={`editor-section${over ? " drop-on" : ""}${oneRow ? " one-row" : ""}`} aria-label={SECTION_TITLE[section]}
             onDragOver={(e) => allow(e, "end")} onDragLeave={(e) => { if (!e.currentTarget.contains(e.relatedTarget as Node)) setOver(null); }}
             onDrop={(e) => drop(e, null)}>
      <h2>
        {SECTION_TITLE[section]} <span className={outside && (n > 0 || section === "main") ? "bad" : "muted"}>{n}</span>
        {n > 0 && section !== "extra" && (
          <span className="muted small section-kinds">({byKind.map((c, k) => c > 0 ? `${c} ${KIND_LABEL[k]}` : null).filter(Boolean).join(" · ")})</span>
        )}
      </h2>
      {entries.length === 0 && ghosts.length === 0 && !fixed ? (
        <p className="muted small section-empty">
          {readOnly ? "None." : section === "main" ? <MainHint /> : section === "extra" ? "Fusion, Synchro, Xyz and Link monsters land here." : <SideHint />}
        </p>
      ) : (
        <ul className={`editor-cards${crowded ? " crowded" : ""}`} style={crowded ? {
              // Past 40 cards the Main Deck keeps its 4 rows: each row's cards move closer and overlap (YGO-176).
              gridTemplateColumns: `repeat(${perRow - 1}, calc((9 * var(--deck-card-w) + 54px) / ${perRow - 1})) var(--deck-card-w)`,
            } : undefined}>
          {/* The fixed layout keeps an empty section's space (YGO-176): the drop zone, with its hint. */}
          {entries.length === 0 && ghosts.length === 0 && (
            <li className="row-hint muted small">
              {readOnly ? "None." : section === "main" ? <MainHint />
                : section === "extra" ? "Fusion, Synchro, Xyz and Link monsters land here." : <SideHint />}
            </li>
          )}
          {entries.flatMap((e) => (layout === "spread" ? Array.from({ length: e.copies }, (_, i) => i) : [0]).map((copy) => {
            const key = entryKey(e);
            const isSel = selected?.section === section && selected.key === key;
            const stacked = layout === "stacked";
            return (
              <li key={`${key}#${copy}`} className={`${isSel ? "selected" : ""}${over === key && copy === 0 ? " drop-before" : ""}`}
                  draggable={!readOnly} onDragStart={(ev) => { ev.dataTransfer.effectAllowed = "move"; ev.dataTransfer.setData("text/plain", e.card.name); onDragStart(e); }}
                  onDragEnd={onDragEnd}
                  onDragOver={(ev) => allow(ev, key)} onDrop={(ev) => drop(ev, key)}
                  onMouseEnter={() => onHover(e)}>
                <button type="button" className="editor-card" onClick={() => onSelect(e)} aria-pressed={isSel}
                        aria-label={stacked ? `${e.card.name}, ${e.copies} cop${e.copies === 1 ? "y" : "ies"}` : `${e.card.name}, copy ${copy + 1} of ${e.copies}`}>
                  <CardImage passcode={e.passcode} size="small" alt="" />
                  {statuses.get(e.card.cardId) && (
                    <span className={`ban-mark ban-${statuses.get(e.card.cardId)!.toLowerCase()}`} title={statusLabel[statuses.get(e.card.cardId)!]}>
                      {MAX_COPIES[statuses.get(e.card.cardId)!]}
                    </span>
                  )}
                  {stacked && e.copies > 1 && <span className={`copies${flagged.has(e.card.cardId) ? " over" : ""}`}>×{e.copies}</span>}
                  {(!stacked || e.copies === 1) && flagged.has(e.card.cardId) && <span className="copies over">!</span>}
                  {holdingOf(e.card.cardId) === "free" && (
                    <span className="holder-mark" title="A free agent: claim it to play it in league matches">FA</span>
                  )}
                  {aceCard === e.card.cardId && section !== "side" && (
                    <span className="ace-mark" title="The deck's ace: the first time you summon it in a duel, it is announced across the board">Ace</span>
                  )}
                  {copy === 0 && marks.has(`${section}:${key}`) && (
                    <span className={`change-mark ${marks.get(`${section}:${key}`)! > 0 ? "plus" : "minus"}`} title="Changed from the base">
                      {marks.get(`${section}:${key}`)! > 0 ? "+" : "−"}{Math.abs(marks.get(`${section}:${key}`)!)}
                    </span>
                  )}
                </button>
                {!readOnly && (
                  <span className="editor-card-controls">
                    <button type="button" onClick={() => onMinus(e)} aria-label={`One fewer ${e.card.name}`}>−</button>
                    <button type="button" onClick={() => onPlus(e)} aria-label={`One more ${e.card.name}`}>+</button>
                  </span>
                )}
                <span className="deck-card-name" title={e.card.name}>{e.card.name}</span>
              </li>
            );
          }))}
          {ghosts.map((e) => (
            <li key={`ghost:${entryKey(e)}`} className="ghost" title={`${e.card.name}: in the base, taken out in this variant`} onMouseEnter={() => onHover(e)}>
              <span className="editor-card">
                <CardImage passcode={e.passcode} size="small" alt="" />
                <span className="change-mark minus">−{e.copies}</span>
              </span>
              {!readOnly && (
                <span className="editor-card-controls">
                  <button type="button" onClick={() => onPlus(e)} aria-label={`Put one ${e.card.name} back`}>+</button>
                </span>
              )}
              <span className="deck-card-name">{e.card.name}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

/**
 * The checks under the deck (YGO-258): what they found first, then what they're checked against (a quiet drop-down:
 * the deck's format unless you choose another list) and Legal in…, all on one line when there's nothing to report.
 */
function Checks({ problems, picker, note, onLegalIn }: { problems: Problem[]; picker: ReactNode; note: string | null; onLegalIn: () => void }) {
  return (
    <section className={`editor-checks${problems.length ? " has-problems" : ""}`} aria-label="Checks">
      <div className="checks-head">
        {problems.length === 0 ? <span className="good small">✓ No problems</span>
          : <span className="small"><strong>{problems.length} problem{problems.length === 1 ? "" : "s"}</strong> <span className="muted">(the deck still saves)</span></span>}
        <span className="checks-tools">
          {picker}
          <button type="button" className="link small" onClick={onLegalIn} title="Every official list this deck keeps to">Legal in…</button>
        </span>
      </div>
      {note && <p className="muted small">{note}</p>}
      {problems.length > 0 && <ul className="small">{problems.map((p) => <li key={p.message}>{p.message}</li>)}</ul>}
    </section>
  );
}
