import { useCallback, useEffect, useMemo, useState, type DragEvent } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { deckApi, folderPath, folderTree, KEEP_DELETED_DAYS, type DeckFolder, type DeckLibrary, type DeckSummary, type FolderNode, type FormatGroup } from "../../api/decks";
import { useSession } from "../../auth/session";
import CardImage from "../../components/CardImage";
import { EmptyState, Loading, useConfirm, useToast } from "../../components/Feedback";
import { ago, FolderGlyph, FolderPicker, Menu, NameDialog } from "./DeckDialogs";
import ImportDialog from "./ImportDialog";
import { FolderBanListDialog } from "../duel/BotDeckDialogs";
import { useDeckActions } from "./useDeckActions";
import Select from "../../components/Select";
import { getDeckLibrary, setDeckLibrary, showingDeckLibrary, type LibraryChoice } from "../../api/client";
import { useWorkspace } from "../../hooks/useWorkspace";
import { listLabel } from "./editor/FormatPieces";

// The deck library (YGO-128): your decks in folders. Folders nest (a tree on the left; a drop-down on phones). Decks
// show as tiles with their cover art, or as a list. Select with the tick on a tile or shift-click, then move or delete
// several at once; drag decks (or folders) onto a folder to move them. Deleting is undoable from the toast, and
// deleted decks wait under Recently deleted for 30 days.
//
// Where you are lives in the URL (?folder=<id>, ?folder=unfiled, ?view=deleted), so the browser's back button and
// links work. "All decks" is the default.
//
// YGO-223: the side can show ban lists in place of your folders (?list=<group key>): one per list your decks are built
// for, newest first, then league formats, then decks with no list. A deck shows under its own list, and again under each
// list one of its variants is built for (YGO-222), opening that variant.

type Place = { kind: "all" } | { kind: "unfiled" } | { kind: "folder"; id: string } | { kind: "format"; key: string } | { kind: "deleted" };
type Sort = "edited" | "name";
type GroupBy = "folders" | "lists";
/** A deck as shown: under a ban list, possibly as one of its variants. */
type Shown = { d: DeckSummary; group: string | null; variantId: string | null; variantName: string | null };

const groupLabel = (g: FormatGroup) => g.key.startsWith("season:") ? `${g.name} (league)` : listLabel(g);
const deckLink = (e: Shown) => `/decks/${e.d.id}${e.variantId ? `?variant=${e.variantId}` : ""}`;

const DRAG_DECKS = "application/x-ygo-decks";
const DRAG_FOLDER = "application/x-ygo-deck-folder";

function stored<T extends string>(key: string, fallback: T): T {
  try { return (localStorage.getItem(key) as T | null) ?? fallback; } catch { return fallback; }
}
function store(key: string, value: string) {
  try { localStorage.setItem(key, value); } catch { /* private mode: not remembered */ }
}

export default function DecksPage() {
  useWorkspace();   // YGO-204: the library fits the window; its folders and its decks scroll on their own
  const { session } = useSession();
  const navigate = useNavigate();
  const toast = useToast();
  const confirm = useConfirm();
  const [params, setParams] = useSearchParams();
  const [lib, setLib] = useState<DeckLibrary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [q, setQ] = useState("");
  const [hits, setHits] = useState<Map<string, string[]>>(new Map());
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [sort, setSort] = useState<Sort>(() => stored("decks.sort", "edited"));
  const [layout, setLayout] = useState<"tiles" | "list">(() => stored("decks.layout", "tiles"));
  const [collapsed, setCollapsed] = useState<Set<string>>(() => new Set(stored("decks.collapsed", "").split(",").filter(Boolean)));
  const [dropTarget, setDropTarget] = useState<string | null>(null);
  const [groupBy, setGroupBy] = useState<GroupBy>(() => stored("decks.groupBy", "folders"));

  const place: Place = params.get("view") === "deleted" ? { kind: "deleted" }
    : params.get("list") ? { kind: "format", key: params.get("list")! }
    : params.get("folder") === "unfiled" ? { kind: "unfiled" }
    : params.get("folder") ? { kind: "folder", id: params.get("folder")! }
    : { kind: "all" };
  const placeKey = place.kind === "folder" ? place.id : place.kind === "format" ? `list=${place.key}` : place.kind;
  const go = (p: Place) => {
    setSelected(new Set());
    setQ("");
    setParams(p.kind === "deleted" ? { view: "deleted" } : p.kind === "unfiled" ? { folder: "unfiled" } : p.kind === "folder" ? { folder: p.id }
      : p.kind === "format" ? { list: p.key } : {});
  };
  // A link to a folder shows folders, a link to a ban list shows ban lists.
  const showing: GroupBy = place.kind === "format" ? "lists" : place.kind === "folder" || place.kind === "unfiled" ? "folders" : groupBy;
  const switchGrouping = (to: GroupBy) => {
    setGroupBy(to);
    store("decks.groupBy", to);
    if (to !== showing) go({ kind: "all" });
  };

  // The shared [Bot Decks] library (YGO-153): the same page, the deck calls just carry a header. Site admins edit it;
  // everyone else may look, export and copy (YGO-227: the server refuses their changes).
  const admin = session?.user?.admin ?? false;
  const [library, setLibrary] = useState<LibraryChoice>(() => getDeckLibrary());
  const viewOnly = library === "bots" && !admin;
  const switchLibrary = (to: LibraryChoice) => {
    if (to === library) return;
    setDeckLibrary(to);
    setLibrary(to);
    setLib(null);
    setParams({});
  };

  useEffect(() => {   // before the load below: a non-admin's [Bot Decks] calls carry the header only on this page
    showingDeckLibrary(true);
    return () => showingDeckLibrary(false);
  }, []);
  const load = useCallback(() => {
    deckApi.library().then((l) => { setLib(l); setError(null); }).catch((e: Error) => setError(e.message));
  }, [library]); // eslint-disable-line react-hooks/exhaustive-deps -- reload when the library changes
  useEffect(() => { if (session?.user) load(); }, [load, session?.user]);

  const actions = useDeckActions({ folders: lib?.folders ?? [], changed: load, onOpenCopy: (id) => navigate(`/decks/${id}`) });

  // Card search: decks holding a card whose name contains the text, a moment after the last keystroke.
  useEffect(() => {
    const term = q.trim();
    if (term.length < 2) { setHits(new Map()); return; }
    let live = true;
    const t = window.setTimeout(() => {
      deckApi.withCard(term).then((list) => live && setHits(new Map(list.map((h) => [h.deckId, h.cards])))).catch(() => {});
    }, 250);
    return () => { live = false; window.clearTimeout(t); };
  }, [q]);

  // Escape clears the selection; Delete or Backspace deletes it (undoable from the toast).
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (viewOnly || selected.size === 0 || (e.target as HTMLElement).closest("input, textarea, select, dialog")) return;
      if (e.key === "Escape") setSelected(new Set());
      if ((e.key === "Delete" || e.key === "Backspace") && lib) {
        e.preventDefault();
        void actions.remove(lib.decks.filter((d) => selected.has(d.id)), () => setSelected(new Set()));
      }
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [selected, lib, actions, viewOnly]);

  const tree = useMemo(() => folderTree(lib?.folders ?? []), [lib]);
  // Decks per folder, counting those in its subfolders too.
  const counts = useMemo(() => {
    const out = new Map<string, number>();
    if (!lib) return out;
    const byId = new Map(lib.folders.map((f) => [f.id, f]));
    for (const d of lib.decks) {
      for (let f = d.folderId ? byId.get(d.folderId) : undefined; f; f = f.parentId ? byId.get(f.parentId) : undefined) {
        out.set(f.id, (out.get(f.id) ?? 0) + 1);
      }
    }
    return out;
  }, [lib]);
  // Decks (and variants) per ban list.
  const formatCounts = useMemo(() => {
    const out = new Map<string, number>();
    for (const d of lib?.decks ?? []) for (const f of d.formats ?? []) out.set(f.group, (out.get(f.group) ?? 0) + 1);
    return out;
  }, [lib]);

  if (!session?.user) {
    return <div className="page"><h1>Decks</h1><p>Sign in to keep your decks here.</p></div>;
  }
  if (error) return <div className="page"><h1>Decks</h1><p className="bad">Couldn't load your decks ({error})</p></div>;
  if (!lib) return <div className="page"><h1>Decks</h1><Loading what="your decks" /></div>;

  const folderOf = new Map(lib.folders.map((f) => [f.id, f]));
  if (place.kind === "folder" && !folderOf.has(place.id)) {
    // A folder that's gone (deleted in another tab, or an old link).
    return <div className="page"><h1>Decks</h1><p>That folder doesn't exist any more. <Link to="/decks">All decks</Link></p></div>;
  }
  const formatOf = new Map((lib.formats ?? []).map((g) => [g.key, g]));
  if (place.kind === "format" && !formatOf.has(place.key)) {
    return <div className="page"><h1>Decks</h1><p>None of your decks is built for that ban list any more. <Link to="/decks">All decks</Link></p></div>;
  }
  const searching = q.trim().length > 0;
  const term = q.trim().toLowerCase();
  const inPlace = (d: DeckSummary) => place.kind === "all" || (place.kind === "unfiled" && d.folderId === null)
    || (place.kind === "folder" && d.folderId === place.id);
  const byName = (a: DeckSummary, b: DeckSummary) => a.name.localeCompare(b.name, undefined, { sensitivity: "base", numeric: true });
  // By ban list, All decks is every list's decks in turn, under a heading each.
  const sectioned = showing === "lists" && place.kind === "all" && !searching;
  const shown: Shown[] = ((place.kind === "format" || sectioned) && !searching
    ? lib.decks.flatMap((d) => (d.formats ?? []).filter((f) => place.kind !== "format" || f.group === place.key)
        .map((f) => ({ d, group: f.group, variantId: f.variantId, variantName: f.variantName })))
    : lib.decks.filter((d) => searching ? d.name.toLowerCase().includes(term) || hits.has(d.id) : inPlace(d))
        .map((d) => ({ d, group: null, variantId: null, variantName: null })))
    .sort((a, b) => (sort === "name" ? byName(a.d, b.d) : b.d.updatedAt.localeCompare(a.d.updatedAt))
      || (a.variantName ?? "").localeCompare(b.variantName ?? ""));
  const subfolders = !searching && place.kind === "folder" ? lib.folders.filter((f) => f.parentId === place.id)
    .sort((a, b) => a.name.localeCompare(b.name)) : [];
  const currentFolderId = place.kind === "folder" ? place.id : null;
  const selectedDecks = lib.decks.filter((d) => selected.has(d.id));
  const showPath = searching || place.kind === "all";
  const sections: { group: FormatGroup | null; entries: Shown[] }[] = sectioned
    ? (lib.formats ?? []).map((g) => ({ group: g, entries: shown.filter((e) => e.group === g.key) })).filter((x) => x.entries.length > 0)
    : [{ group: null, entries: shown }];
  const entryKey = (e: Shown) => `${e.d.id}:${e.variantId ?? ""}`;

  const toggle = (id: string) => viewOnly ? undefined : setSelected((s) => {
    const n = new Set(s);
    if (n.has(id)) n.delete(id); else n.add(id);
    return n;
  });
  const toggleCollapsed = (id: string) => setCollapsed((c) => {
    const n = new Set(c);
    if (n.has(id)) n.delete(id); else n.add(id);
    store("decks.collapsed", [...n].join(","));
    return n;
  });

  // ---- Drag and drop: decks and folders onto a folder (or Unfiled, the top level) ----
  const onDragDeck = (e: DragEvent, d: DeckSummary) => {
    if (viewOnly) { e.preventDefault(); return; }
    const ids = selected.has(d.id) ? [...selected] : [d.id];
    e.dataTransfer.setData(DRAG_DECKS, JSON.stringify(ids));
    e.dataTransfer.effectAllowed = "move";
  };
  const onDragFolder = (e: DragEvent, f: DeckFolder) => {
    if (viewOnly) { e.preventDefault(); return; }
    e.dataTransfer.setData(DRAG_FOLDER, f.id);
    e.dataTransfer.effectAllowed = "move";
  };
  const dropProps = (target: string | null) => ({
    onDragOver: (e: DragEvent) => {
      if (viewOnly || !e.dataTransfer.types.includes(DRAG_DECKS) && !e.dataTransfer.types.includes(DRAG_FOLDER)) return;
      e.preventDefault();
      e.dataTransfer.dropEffect = "move";
      setDropTarget(target ?? "top");
    },
    onDragLeave: () => setDropTarget(null),
    onDrop: async (e: DragEvent) => {
      e.preventDefault();
      setDropTarget(null);
      const deckIds = e.dataTransfer.getData(DRAG_DECKS);
      const folderId = e.dataTransfer.getData(DRAG_FOLDER);
      try {
        if (deckIds) {
          const ids: string[] = JSON.parse(deckIds);
          if (ids.every((id) => lib.decks.find((d) => d.id === id)?.folderId === target)) return;
          await deckApi.move(ids, target);
          setSelected(new Set());
          toast(`Moved ${ids.length === 1 ? lib.decks.find((d) => d.id === ids[0])?.name ?? "the deck" : `${ids.length} decks`} to ${target ? folderOf.get(target)?.name : "the top level"}`);
        } else if (folderId && folderId !== target && folderOf.get(folderId)?.parentId !== target) {
          await deckApi.moveFolder(folderId, target);
        }
        load();
      } catch (err) {
        toast((err as Error).message, "bad");
      }
    },
  });

  // ---- Folder actions ----
  const newFolder = (parentId: string | null) => actions.setDialog(
    <NameDialog title={parentId ? `New folder in ${folderOf.get(parentId)?.name}` : "New folder"} label="Folder name" saveLabel="Create"
                onClose={actions.close}
                onSave={async (name) => {
                  const f = await deckApi.createFolder(name, parentId);
                  if (parentId && collapsed.has(parentId)) toggleCollapsed(parentId);
                  load();
                  go({ kind: "folder", id: f.id });
                }} />);
  // ---- A new, empty deck (YGO-129): named, then opened in the editor ----
  const newDeck = () => actions.setDialog(
    <NameDialog title="New deck" label="Deck name" saveLabel="Create and edit" onClose={actions.close}
                onSave={async (name) => { const c = await deckApi.create(name, currentFolderId); navigate(`/decks/${c.id}`); }} />);
  const renameFolder = (f: DeckFolder) => actions.setDialog(
    <NameDialog title="Rename folder" label="Folder name" initial={f.name} onClose={actions.close}
                onSave={async (name) => { await deckApi.renameFolder(f.id, name); load(); }} />);
  const moveFolder = (f: DeckFolder) => actions.setDialog(
    <FolderPicker title={`Move ${f.name}`} folders={lib.folders} current={f.parentId} exclude={f.id} onClose={actions.close}
                  onPick={async (parentId) => { await deckApi.moveFolder(f.id, parentId); load(); }} />);
  const deleteFolder = async (f: DeckFolder) => {
    const decks = lib.decks.filter((d) => d.folderId === f.id).length;
    const folders = lib.folders.filter((x) => x.parentId === f.id).length;
    const parent = f.parentId ? folderOf.get(f.parentId)?.name : null;
    const contents = [decks && `${decks} deck${decks === 1 ? "" : "s"}`, folders && `${folders} folder${folders === 1 ? "" : "s"}`].filter(Boolean).join(" and ");
    const ok = await confirm({
      title: `Delete the folder ${f.name}?`,
      message: contents ? `Its ${contents} move to ${parent ?? "the top level"}. No decks are deleted.` : "It's empty.",
      confirmLabel: "Delete folder", danger: true,
    });
    if (!ok) return;
    try {
      await deckApi.removeFolder(f.id);
      if (currentFolderId === f.id) go(f.parentId ? { kind: "folder", id: f.parentId } : { kind: "all" });
      load();
    } catch (e) { toast((e as Error).message, "bad"); }
  };
  const folderMenu = (f: DeckFolder) => [
    { label: "New folder inside", onClick: () => newFolder(f.id) },
    { label: "Rename", onClick: () => renameFolder(f) },
    { label: "Move to…", onClick: () => moveFolder(f) },
    // YGO-153: a top-level folder's ban list is its decks' format (and, in [Bot Decks], the lobby's default).
    ...(!f.parentId ? [{ label: "Ban list…", onClick: () => actions.setDialog(
      <FolderBanListDialog folder={f} onClose={actions.close} onDone={load} />) }] : []),
    "divider" as const,
    { label: "Delete folder", onClick: () => void deleteFolder(f), danger: true },
  ];
  const copyToMine = async (d: DeckSummary) => {
    try {
      const c = await deckApi.copyToMine(d.id, d.name);
      toast(`Copied to your decks as “${d.name}”`, "good", { label: "Open", onClick: () => navigate(`/decks/${c.id}`) });
    } catch (e) { toast((e as Error).message, "bad"); }
  };
  const deckMenu = (d: DeckSummary) => viewOnly ? [
    { label: "Open", onClick: () => navigate(`/decks/${d.id}`) },
    { label: "Copy to my decks", onClick: () => void copyToMine(d) },
    "divider" as const,
    { label: "Download .ydk", onClick: () => actions.download(d) },
    { label: "View as text", onClick: () => actions.textList(d) },
  ] : [
    { label: "Open", onClick: () => navigate(`/decks/${d.id}`) },
    { label: "Rename", onClick: () => actions.rename(d) },
    { label: "Duplicate", onClick: () => void actions.duplicate(d) },
    { label: "Move to…", onClick: () => actions.move([d]) },
    { label: "Change cover", onClick: () => void actions.cover(d) },
    "divider" as const,
    { label: "Download .ydk", onClick: () => actions.download(d) },
    { label: "View as text", onClick: () => actions.textList(d) },
    "divider" as const,
    { label: "Delete", onClick: () => void actions.remove([d]), danger: true },
  ];

  const title = place.kind === "all" ? "All decks" : place.kind === "unfiled" ? "Unfiled" : place.kind === "deleted" ? "Recently deleted"
    : place.kind === "format" ? groupLabel(formatOf.get(place.key)!) : folderOf.get(place.id)!.name;
  const unfiled = lib.decks.filter((d) => d.folderId === null).length;

  const renderNode = (n: FolderNode) => {
    const open = !collapsed.has(n.id);
    return (
      <li key={n.id}>
        <div className={`folder-row${placeKey === n.id ? " active" : ""}${dropTarget === n.id ? " drop" : ""}`}
             style={{ paddingLeft: `${0.25 + n.depth * 0.9}rem` }} draggable={!viewOnly}
             onDragStart={(e) => onDragFolder(e, n)} {...dropProps(n.id)}>
          {n.children.length > 0
            ? <button type="button" className="caret" aria-label={open ? `Collapse ${n.name}` : `Expand ${n.name}`} aria-expanded={open}
                      onClick={() => toggleCollapsed(n.id)}>{open ? "▾" : "▸"}</button>
            : <span className="caret" />}
          <button type="button" className="folder-name" onClick={() => go({ kind: "folder", id: n.id })} title={n.name}>
            <FolderGlyph open={placeKey === n.id} /> <span>{n.name}</span>
          </button>
          <span className="folder-count">{counts.get(n.id) ?? 0}</span>
          {!viewOnly && <Menu label={`${n.name} folder actions`} className="folder-menu" items={folderMenu(n)} />}
        </div>
        {open && n.children.length > 0 && <ul>{n.children.map(renderNode)}</ul>}
      </li>
    );
  };

  const flat = (nodes: FolderNode[]): FolderNode[] => nodes.flatMap((n) => [n, ...flat(n.children)]);

  const groupToggle = (
    <div className="layout-toggle group-by" role="group" aria-label="Group decks by">
      <button type="button" className={showing === "folders" ? "on" : ""} aria-pressed={showing === "folders"}
              onClick={() => switchGrouping("folders")}>Folders</button>
      <button type="button" className={showing === "lists" ? "on" : ""} aria-pressed={showing === "lists"}
              onClick={() => switchGrouping("lists")} title="One group per ban list your decks (or their variants) are built for">Ban lists</button>
    </div>
  );

  return (
    <div className="page decks-page">
      <div className="page-head decks-head">
        <h1>Decks</h1>
        <nav className="tabs small" aria-label="Library">
            <button className={library === "mine" ? "active" : undefined} aria-pressed={library === "mine"}
                    onClick={() => switchLibrary("mine")}>My decks</button>
            <button className={library === "bots" ? "active" : undefined} aria-pressed={library === "bots"}
                    onClick={() => switchLibrary("bots")}
                    title={admin ? "Shared by every site admin: the source of truth for bot decks"
                      : "The decks the bots play: look, download or copy one to your decks"}>[Bot Decks]</button>
          </nav>
        {viewOnly ? <span className="muted small head-actions">View only: copy a deck to your decks to change it</span> : <div className="head-actions">
          <button type="button" className="ghost" onClick={() => newFolder(currentFolderId)}>New folder</button>
          <button type="button" onClick={() => actions.setDialog(
            <ImportDialog folders={lib.folders} folderId={currentFolderId} onClose={actions.close}
                          onImported={(id) => navigate(`/decks/${id}`)} />)}>
            Import a deck
          </button>
          <button type="button" className="primary" onClick={newDeck}>New deck</button>
        </div>}
      </div>

      <div className="decks-layout">
        <aside className="deck-folders" aria-label={showing === "lists" ? "Ban lists" : "Folders"}>
          {groupToggle}
          <button type="button" className={`place-row${place.kind === "all" ? " active" : ""}`} onClick={() => go({ kind: "all" })}>
            <span>All decks</span><span className="folder-count">{lib.decks.length}</span>
          </button>
          {showing === "lists" ? (
            <ul className="folder-tree format-list">
              {(lib.formats ?? []).map((g) => (
                <li key={g.key}>
                  <button type="button" className={`place-row${placeKey === `list=${g.key}` ? " active" : ""}${g.key === "none" ? " muted-row" : ""}`}
                          onClick={() => go({ kind: "format", key: g.key })} title={groupLabel(g)}>
                    <span>{groupLabel(g)}</span><span className="folder-count">{formatCounts.get(g.key) ?? 0}</span>
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <>
              <ul className="folder-tree">{tree.map(renderNode)}</ul>
              <button type="button" className={`place-row${place.kind === "unfiled" ? " active" : ""}${dropTarget === "top" ? " drop" : ""}`}
                      onClick={() => go({ kind: "unfiled" })} {...dropProps(null)} title="Decks not in a folder. Drop here to take a deck out of its folder.">
                <span>Unfiled</span><span className="folder-count">{unfiled}</span>
              </button>
              {!viewOnly && <button type="button" className="ghost sm new-folder" onClick={() => newFolder(null)}>+ New folder</button>}
            </>
          )}
          {!viewOnly && <button type="button" className={`place-row deleted-row${place.kind === "deleted" ? " active" : ""}`} onClick={() => go({ kind: "deleted" })}>
            <span>Recently deleted</span>{lib.deleted.length > 0 && <span className="folder-count">{lib.deleted.length}</span>}
          </button>}
        </aside>

        {/* Phones: the tree is a drop-down. */}
        <div className="deck-place-select">
          {groupToggle}
          <Select value={placeKey} ariaLabel={showing === "lists" ? "Ban list" : "Folder"} onChange={(v) => {
            go(v === "all" ? { kind: "all" } : v === "unfiled" ? { kind: "unfiled" } : v === "deleted" ? { kind: "deleted" }
              : v.startsWith("list=") ? { kind: "format", key: v.slice(5) } : { kind: "folder", id: v });
          }} options={[
            { value: "all", label: "All decks", hint: `${lib.decks.length}` },
            ...(showing === "lists"
              ? (lib.formats ?? []).map((g) => ({ value: `list=${g.key}`, label: groupLabel(g), hint: `${formatCounts.get(g.key) ?? 0}`, indent: 1 }))
              : [...flat(tree).map((f) => ({ value: String(f.id), label: f.name, hint: `${counts.get(f.id) ?? 0}`, indent: f.depth + 1 })),
                 { value: "unfiled", label: "Unfiled", hint: `${unfiled}` }]),
            ...(viewOnly ? [] : [{ value: "deleted", label: "Recently deleted", hint: `${lib.deleted.length}` }]),
          ]} />
        </div>

        <section className={`deck-main${place.kind === "deleted" ? " deck-main-scrolls" : ""}`} aria-label={title}>
          {place.kind === "deleted" && !viewOnly ? (
            <DeletedList decks={lib.deleted} folders={lib.folders} onRestore={async (d) => {
              try {
                await deckApi.restore([d.id]);
                load();
                toast(`Restored ${d.name}`);
              } catch (e) { toast((e as Error).message, "bad"); }
            }} />
          ) : (
            <>
              <div className="deck-toolbar">
                <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search decks by name or card"
                       aria-label="Search decks by name or card" />
                <Select className="compact" value={sort} ariaLabel="Sort" onChange={(v) => { setSort(v as Sort); store("decks.sort", v); }}
                        options={[{ value: "edited", label: "Last edited" }, { value: "name", label: "Name" }]} />
                <div className="layout-toggle" role="group" aria-label="Layout">
                  <button type="button" className={layout === "tiles" ? "on" : ""} aria-pressed={layout === "tiles"} title="Tiles"
                          onClick={() => { setLayout("tiles"); store("decks.layout", "tiles"); }}>▦</button>
                  <button type="button" className={layout === "list" ? "on" : ""} aria-pressed={layout === "list"} title="List"
                          onClick={() => { setLayout("list"); store("decks.layout", "list"); }}>☰</button>
                </div>
              </div>

              <h2 className="deck-place-title">
                {searching ? <>Results for “{q.trim()}”</> : place.kind === "folder" ? (
                  <>
                    {folderPath(lib.folders, place.id).slice(0, -1).map((f) => (
                      <span key={f.id}><button type="button" className="link crumb" onClick={() => go({ kind: "folder", id: f.id })}>{f.name}</button> › </span>
                    ))}
                    {title}
                    {!viewOnly && <Menu label={`${title} folder actions`} className="title-menu" items={folderMenu(folderOf.get(place.id)!)} />}
                  </>
                ) : title}
              </h2>

              {selected.size > 0 && (
                <div className="selection-bar" role="toolbar" aria-label="Selected decks">
                  <strong>{selected.size} selected</strong>
                  <button type="button" className="sm" onClick={() => actions.move(selectedDecks)}>Move to…</button>
                  <button type="button" className="sm danger" onClick={() => void actions.remove(selectedDecks, () => setSelected(new Set()))}>Delete</button>
                  <button type="button" className="ghost sm" onClick={() => setSelected(new Set(shown.map((e) => e.d.id)))}>Select all</button>
                  <button type="button" className="ghost sm" onClick={() => setSelected(new Set())}>Clear</button>
                </div>
              )}

              {/* YGO-204: from tablet width up the page is the window's height; only the decks (and subfolders) scroll, under
                  the toolbar, beside the folders. */}
              <div className="deck-scroll">
              {subfolders.length > 0 && (
                <ul className="subfolders">
                  {subfolders.map((f) => (
                    <li key={f.id}>
                      <button type="button" className={`subfolder${dropTarget === f.id ? " drop" : ""}`} draggable={!viewOnly}
                              onDragStart={(e) => onDragFolder(e, f)} {...dropProps(f.id)} onClick={() => go({ kind: "folder", id: f.id })}>
                        <FolderGlyph /> <span>{f.name}</span> <span className="folder-count">{counts.get(f.id) ?? 0}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}

              {shown.length === 0 ? (
                searching ? <p className="muted">No deck's name or cards match.</p>
                  : lib.decks.length === 0 && !viewOnly ? (
                    <EmptyState title="No decks yet" actions={<>
                      <button type="button" className="primary" onClick={newDeck}>New deck</button>
                      <button type="button" onClick={() => actions.setDialog(
                        <ImportDialog folders={lib.folders} folderId={currentFolderId} onClose={actions.close}
                                      onImported={(id) => navigate(`/decks/${id}`)} />)}>Import a deck</button>
                    </>}>
                      <p className="muted">Build a deck from scratch, bring yours over from Dueling Nexus or YGOPro (a .ydk file or a pasted list),
                        or copy one of your Gauntlet decks. Then sort them into folders.</p>
                    </EmptyState>
                  ) : subfolders.length === 0 && (
                    <p className="muted empty-folder">{viewOnly ? (place.kind === "folder" ? "This folder is empty." : "No decks here.") : place.kind === "folder" ? "This folder is empty. Drag decks onto it in the list of folders, or import one here."
                      : "Every deck is in a folder."}</p>
                  )
              ) : layout === "tiles" ? sections.map(({ group, entries }) => (
                <div key={group?.key ?? "all"} className={group ? "deck-section" : undefined}>
                  {group && (
                    <h3 className="deck-section-head">
                      <button type="button" className="link" onClick={() => go({ kind: "format", key: group.key })}>{groupLabel(group)}</button>
                      <span className="folder-count">{entries.length}</span>
                    </h3>
                  )}
                  <ul className="deck-tiles">
                    {entries.map((e) => (
                      <DeckTile key={entryKey(e)} deck={e.d} to={deckLink(e)} variant={e.variantName}
                                selected={selected.has(e.d.id)} selecting={selected.size > 0}
                                path={showPath ? folderPath(lib.folders, e.d.folderId).map((f) => f.name).join(" › ") : ""}
                                hits={hits.get(e.d.id)} menu={deckMenu(e.d)} viewOnly={viewOnly} onToggle={() => toggle(e.d.id)} onDragStart={(ev) => onDragDeck(ev, e.d)} />
                    ))}
                  </ul>
                </div>
              )) : (
                <table className="deck-table">
                  <thead>
                    <tr><th aria-label="Select" /><th>Deck</th>{showPath && <th>Folder</th>}<th className="num">Main</th><th className="num">Extra</th><th className="num">Side</th><th>Edited</th><th aria-label="Actions" /></tr>
                  </thead>
                  {sections.map(({ group, entries }) => (
                  <tbody key={group?.key ?? "all"}>
                    {group && (
                      <tr className="deck-section-row">
                        <th colSpan={showPath ? 8 : 7}>
                          <button type="button" className="link" onClick={() => go({ kind: "format", key: group.key })}>{groupLabel(group)}</button>
                          <span className="folder-count">{entries.length}</span>
                        </th>
                      </tr>
                    )}
                    {entries.map(({ d, ...v }) => (
                      <tr key={entryKey({ d, ...v })} className={selected.has(d.id) ? "selected" : ""} draggable={!viewOnly} onDragStart={(e) => onDragDeck(e, d)}>
                        <td>{!viewOnly && <input type="checkbox" checked={selected.has(d.id)} onChange={() => toggle(d.id)} aria-label={`Select ${d.name}`} />}</td>
                        <td>
                          <Link to={deckLink({ d, ...v })} className="deck-row-name"
                                onClick={(e) => { if (e.shiftKey || selected.size > 0) { e.preventDefault(); toggle(d.id); } }}>
                            {d.name}
                          </Link>
                          {v.variantName && <span className="muted small"> › {v.variantName}</span>}
                          {hits.get(d.id) && <span className="muted small"> · has {hits.get(d.id)!.join(", ")}</span>}
                        </td>
                        {showPath && <td className="muted small">{folderPath(lib.folders, d.folderId).map((f) => f.name).join(" › ")}</td>}
                        <td className="num">{d.main}</td><td className="num">{d.extra}</td><td className="num">{d.side}</td>
                        <td className="muted small">{ago(d.updatedAt)}</td>
                        <td><Menu label={`${d.name} actions`} items={deckMenu(d)} /></td>
                      </tr>
                    ))}
                  </tbody>
                  ))}
                </table>
              )}
              </div>
              {lib.decks.length > 0 && selected.size === 0 && !viewOnly && (
                <p className="muted small deck-hint">{showing === "folders" ? "Shift-click or tick decks to select several; drag them onto a folder to move them."
                  : "A deck shows under its own ban list and under each list one of its variants is built for. Change a variant's list from the editor."}</p>
              )}
            </>
          )}
        </section>
      </div>
      {actions.dialog}
    </div>
  );
}

function DeckTile({ deck: d, to, variant, selected, selecting, path, hits, menu, viewOnly, onToggle, onDragStart }: {
  deck: DeckSummary; to: string; variant: string | null; selected: boolean; selecting: boolean; path: string; hits?: string[]; viewOnly: boolean;
  menu: Parameters<typeof Menu>[0]["items"]; onToggle: () => void; onDragStart: (e: DragEvent) => void;
}) {
  return (
    <li className={`deck-tile${selected ? " selected" : ""}${selecting ? " selecting" : ""}`} draggable={!viewOnly} onDragStart={onDragStart}>
      <Link to={to} className="deck-tile-link" draggable={false}
            onClick={(e) => { if (e.shiftKey || selecting) { e.preventDefault(); onToggle(); } }}>
        <div className="deck-cover">
          {d.coverPasscode ? <CardImage passcode={d.coverPasscode} size="cover" alt="" /> : <div className="deck-cover-empty">No cards</div>}
        </div>
        <div className="deck-tile-text">
          <strong className="deck-tile-name" title={d.name}>{d.name}</strong>
          {variant && <span className="deck-tile-variant" title={`The ${variant} variant`}>› {variant}</span>}
          <span className="deck-tile-meta">
            <span title="Main Deck">{d.main}</span>
            {d.extra > 0 && <span title="Extra Deck"> · {d.extra} extra</span>}
            {d.side > 0 && <span title="Side Deck"> · {d.side} side</span>}
            {d.variants > 1 && <span title="Variants besides the base"> · +{d.variants - 1} variant{d.variants > 2 ? "s" : ""}</span>}
            <span> · {ago(d.updatedAt)}</span>
          </span>
          {path && <span className="deck-tile-path" title={path}>{path}</span>}
          {hits && <span className="deck-tile-hits" title={hits.join(", ")}>Has {hits.join(", ")}</span>}
        </div>
      </Link>
      {!viewOnly && (
        <label className="deck-tick" title={selected ? "Unselect" : "Select"}>
          <input type="checkbox" checked={selected} onChange={onToggle} aria-label={`Select ${d.name}`} />
        </label>
      )}
      <Menu label={`${d.name} actions`} className="deck-tile-menu" items={menu} />
    </li>
  );
}

function DeletedList({ decks, folders, onRestore }: {
  decks: DeckSummary[]; folders: DeckFolder[]; onRestore: (d: DeckSummary) => Promise<void>;
}) {
  if (decks.length === 0) {
    return <>
      <h2 className="deck-place-title">Recently deleted</h2>
      <p className="muted">Nothing here. Deleted decks wait here for {KEEP_DELETED_DAYS} days in case you want them back.</p>
    </>;
  }
  const byId = new Map(folders.map((f) => [f.id, f.name]));
  return (
    <>
      <h2 className="deck-place-title">Recently deleted</h2>
      <p className="muted small">Deleted decks wait here for {KEEP_DELETED_DAYS} days, then they're gone for good.</p>
      <ul className="deleted-list">
        {decks.map((d) => {
          const left = Math.max(0, KEEP_DELETED_DAYS - Math.floor((Date.now() - new Date(d.deletedAt!).getTime()) / 86_400_000));
          return (
            <li key={d.id}>
              <div>
                <strong>{d.name}</strong>
                <span className="muted small"> · deleted {ago(d.deletedAt!)} · {left === 0 ? "goes today" : `${left} day${left === 1 ? "" : "s"} left`}
                  {d.folderId && byId.has(d.folderId) && <> · from {byId.get(d.folderId)}</>}</span>
              </div>
              <button type="button" className="sm" onClick={() => void onRestore(d)}>Restore</button>
            </li>
          );
        })}
      </ul>
    </>
  );
}
