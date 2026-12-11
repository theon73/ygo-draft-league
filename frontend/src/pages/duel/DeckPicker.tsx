import { useEffect, useMemo, useRef, useState } from "react";
import type { PracticeDeck } from "../../api/duel";
import { draftedAt } from "../../components/drafted";
import { FolderGlyph } from "../decks/DeckDialogs";

// The duel lobby's deck picker (YGO-132, Theo: the plain drop-down would get huge). A button showing the chosen deck opens
// a panel with a search box and a folder tree:
//   - Your decks: your deck folders, each deck with its variants under it (the deck's row is its base).
//   - Gauntlet decks: one folder, closed until opened; in the bot's list, split by owner ("Yours", then each player).
//   - Bot decks (YGO-150): the site's own, by their folders (formats), closed until opened.
// With one top-level folder only (the bot's list shows one source at a time), its contents are shown without it.
// `random` adds rows for letting the lobby draw the bot's deck (YGO-150): "Random …" ones at the top, and (YGO-159) one
// at the top of each bot deck folder, whose row also names its ban list.
// Typing searches every deck, variant, Gauntlet, owner and folder name and shows the matches as a flat list with their
// path. Up and Down move through the rows, Enter picks (or opens a folder), Escape closes.

/** `bot`: a bot deck folder's name (its format), for its random row and ban list. */
interface FolderNode { kind: "folder"; key: string; label: string; children: TreeNode[]; count: number; bot?: string }
interface DeckNode { kind: "deck"; key: string; deck: PracticeDeck; variants: PracticeDeck[] }
type TreeNode = FolderNode | DeckNode;

/** A row on screen: a folder, a deck, or one of a deck's variants. */
type Row =
  | { kind: "random"; choice: RandomChoice; depth: number }
  | { kind: "folder"; node: FolderNode; depth: number }
  | { kind: "deck"; deck: PracticeDeck; depth: number; node?: DeckNode; path?: string };

const ROOT_EDITOR = "root:editor";
const ROOT_GAUNTLET = "root:gauntlet";
const ROOT_BOT = "root:bot";

function count(nodes: TreeNode[]): number {
  return nodes.reduce((n, x) => n + (x.kind === "folder" ? x.count : 1), 0);   // decks; a deck's variants don't add to it
}

function folder(key: string, label: string, children: TreeNode[]): FolderNode {
  return { kind: "folder", key, label, children, count: count(children) };
}

/** The tree: your decks by folder (variants under their deck), then the Gauntlet decks (by owner when `byOwner`). */
function buildTree(decks: PracticeDeck[], byOwner: boolean): TreeNode[] {
  const roots: TreeNode[] = [];

  const editor = decks.filter((d) => d.source === "EDITOR");
  if (editor.length > 0) {
    type Dir = { folders: Map<string, Dir>; decks: DeckNode[] };
    const top: Dir = { folders: new Map(), decks: [] };
    const byDeck = new Map<string, DeckNode>();
    for (const d of editor) {
      const id = d.deckId ?? d.id;
      let node = byDeck.get(id);
      if (!node) {
        node = { kind: "deck", key: `deck:${id}`, deck: d, variants: [] };
        byDeck.set(id, node);
        let dir = top;
        for (const name of d.folders) {
          if (!dir.folders.has(name)) dir.folders.set(name, { folders: new Map(), decks: [] });
          dir = dir.folders.get(name)!;
        }
        dir.decks.push(node);
      }
      if (d.variant === null) node.deck = d; else node.variants.push(d);
    }
    const toNodes = (dir: Dir, path: string): TreeNode[] => [
      ...[...dir.folders.entries()].sort(([a], [b]) => a.localeCompare(b, undefined, { sensitivity: "base" }))
        .map(([name, sub]) => folder(`dir:${path}/${name}`, name, toNodes(sub, `${path}/${name}`))),
      ...dir.decks,
    ];
    roots.push(folder(ROOT_EDITOR, "Your decks", toNodes(top, "")));
  }

  const gauntlet = decks.filter((d) => d.source === "GAUNTLET");
  if (gauntlet.length > 0) {
    const asNode = (d: PracticeDeck): DeckNode => ({ kind: "deck", key: `g:${d.id}`, deck: d, variants: [] });
    const owners = [...new Set(gauntlet.filter((d) => !d.mine).map((d) => d.owner ?? ""))].sort((a, b) => a.localeCompare(b));
    const split = byOwner && (owners.length > 1 || (owners.length === 1 && gauntlet.some((d) => d.mine)));
    roots.push(folder(ROOT_GAUNTLET, "Gauntlet decks", split ? [
      ...(gauntlet.some((d) => d.mine) ? [folder("owner:you", "Yours", gauntlet.filter((d) => d.mine).map(asNode))] : []),
      ...owners.map((o) => folder(`owner:${o}`, o, gauntlet.filter((d) => !d.mine && d.owner === o).map(asNode))),
    ] : gauntlet.map(asNode)));
  }

  const bot = decks.filter((d) => d.source === "BOT");
  if (bot.length > 0) {
    const names = [...new Set(bot.map((d) => d.folders[0] ?? ""))];   // already in the backend's order (by name)
    roots.push(folder(ROOT_BOT, "Bot decks", names.map((n) => ({ ...folder(`bot:${n}`, n,
      bot.filter((d) => (d.folders[0] ?? "") === n).map((d): DeckNode => ({ kind: "deck", key: `b:${d.id}`, deck: d, variants: [] }))), bot: n }))));
  }
  // A lone folder at the top says nothing the lobby hasn't: show what's in it.
  let out: TreeNode[] = roots;
  while (out.length === 1 && out[0].kind === "folder") out = out[0].children;
  return out;
}

/** The folders a deck sits in (their keys), to open them when it's the chosen one. */
function pathTo(nodes: TreeNode[], id: string, trail: string[] = []): string[] | null {
  for (const n of nodes) {
    if (n.kind === "folder") {
      const found = pathTo(n.children, id, [...trail, n.key]);
      if (found) return found;
    } else if (n.deck.id === id) {
      return trail;
    } else if (n.variants.some((v) => v.id === id)) {
      return [...trail, n.key];
    }
  }
  return null;
}

const label = (d: PracticeDeck) => d.variant ?? d.name;

function allFolders(nodes: TreeNode[]): string[] {
  return nodes.flatMap((n) => n.kind === "folder" ? [n.key, ...allFolders(n.children)] : []);
}

function meta(d: PracticeDeck, showOwner: boolean): string {
  const parts = [`${d.cards} cards`];
  if (d.source === "GAUNTLET") {
    if (d.gauntlet) parts.push(d.gauntlet);
    if (d.draftedAt) parts.push(`drafted ${draftedAt(d.draftedAt)}`);
    if (showOwner && !d.mine && d.owner) parts.push(d.owner);
  } else if (d.source === "BOT") {
    // Under its folder in the tree, and its path says it in a search (YGO-159).
  } else if (d.tcgCutoff) {
    parts.push(`format to ${d.tcgCutoff}`);
  }
  return parts.join(" · ");
}

function matches(d: PracticeDeck, q: string): boolean {
  return [d.name, d.variant, d.gauntlet, d.owner, ...d.folders].some((s) => s?.toLowerCase().includes(q));
}

/** A "Random …" row: chosen when the lobby will draw the deck this way; `onPick` chooses it. The hint shows in the list only. */
export interface RandomChoice { key: string; label: string; hint?: string; chosen: boolean; onPick: () => void }

/**
 * The lobby drawing the bot's deck (YGO-159): `top` rows first; `inFolder` a bot deck folder's own row (at the top of its
 * decks) and `folderHint` what its row says after its name (its ban list); `chosen` the button's text while one is chosen.
 */
export interface RandomChoices {
  top: RandomChoice[];
  inFolder?: (folder: string) => RandomChoice | undefined;
  folderHint?: (folder: string) => string | undefined;
  chosen: { label: string; detail?: string } | null;
}

export default function DeckPicker({ decks, value, onChange, label: ariaLabel, byOwner = false, placeholder = "Choose a deck", random }: {
  decks: PracticeDeck[];
  value: string | null;
  onChange: (id: string) => void;
  label: string;           // what the picker is for, e.g. "Your deck"
  byOwner?: boolean;       // the bot's list: Gauntlet decks by owner
  placeholder?: string;
  random?: RandomChoices;
}) {
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  // A short list opens with every folder open (a handful of bot deck formats); a long one with your decks only.
  const [expanded, setExpanded] = useState<Set<string>>(() => new Set([ROOT_EDITOR, ...(decks.length <= 40 ? allFolders(buildTree(decks, byOwner)) : [])]));
  const [active, setActive] = useState(0);
  const box = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLUListElement>(null);

  const tree = useMemo(() => buildTree(decks, byOwner), [decks, byOwner]);
  const chosen = random?.chosen ? null : decks.find((d) => d.id === value) ?? null;
  const randomRows = (choices: RandomChoice[], depth: number): Row[] => choices.map((choice) => ({ kind: "random", choice, depth }));

  // Opening: a fresh search, and the chosen deck's folders open.
  const show = () => {
    setQ("");
    setActive(0);
    const path = value ? pathTo(tree, value) : null;
    if (path) setExpanded((e) => new Set([...e, ...path]));
    setOpen(true);
  };
  const close = (refocus = true) => { setOpen(false); if (refocus) button.current?.focus(); };

  useEffect(() => {
    if (!open) return;
    const outside = (e: Event) => { if (!box.current?.contains(e.target as Node)) close(false); };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, [open]);

  const query = q.trim().toLowerCase();
  const rows: Row[] = useMemo(() => {
    if (query) {
      return decks.filter((d) => matches(d, query)).map((d) => ({
        kind: "deck" as const, deck: d, depth: 0,
        path: d.source === "EDITOR" ? ["Your decks", ...d.folders].join(" › ")
          : d.source === "BOT" ? ["Bot decks", ...d.folders].join(" › ")
          : ["Gauntlet decks", ...(byOwner && !d.mine && d.owner ? [d.owner] : [])].join(" › "),
      }));
    }
    const out: Row[] = random ? randomRows(random.top, 0) : [];
    const walk = (nodes: TreeNode[], depth: number) => {
      for (const n of nodes) {
        if (n.kind === "folder") {
          out.push({ kind: "folder", node: n, depth });
          if (expanded.has(n.key)) {
            const own = n.bot !== undefined ? random?.inFolder?.(n.bot) : undefined;
            if (own) out.push(...randomRows([own], depth + 1));
            walk(n.children, depth + 1);
          }
        } else {
          out.push({ kind: "deck", deck: n.deck, depth, node: n });
          if (n.variants.length && expanded.has(n.key)) for (const v of n.variants) out.push({ kind: "deck", deck: v, depth: depth + 1 });
        }
      }
    };
    walk(tree, 0);
    return out;
  }, [query, decks, tree, expanded, byOwner, random]);

  useEffect(() => { setActive(0); }, [query]);
  useEffect(() => {
    list.current?.querySelector(`[data-row="${active}"]`)?.scrollIntoView({ block: "nearest" });
  }, [active]);

  const toggle = (key: string) => setExpanded((e) => {
    const next = new Set(e);
    if (next.has(key)) next.delete(key); else next.add(key);
    return next;
  });
  const pick = (d: PracticeDeck) => {
    if (d.cards === 0) return;
    onChange(d.id);
    close();
  };
  const enter = (r: Row | undefined) => {
    if (!r) return;
    if (r.kind === "random") { r.choice.onPick(); close(); }
    else if (r.kind === "folder") toggle(r.node.key); else pick(r.deck);
  };

  return (
    <div className="deck-picker" ref={box}>
      <button type="button" ref={button} className="deck-picker-button" aria-haspopup="listbox" aria-expanded={open} aria-label={ariaLabel}
              onClick={() => (open ? close() : show())}>
        {random?.chosen ? (
          <span className="deck-picker-current">
            <span className="deck-picker-name">{random.chosen.label}</span>
            {random.chosen.detail && <span className="muted small">{random.chosen.detail}</span>}
          </span>
        ) : chosen ? (
          <span className="deck-picker-current">
            <span className="deck-picker-name">{chosen.name}</span>
            <span className="muted small">
              {chosen.source === "EDITOR" ? ["Your decks", ...chosen.folders].join(" › ")
                : chosen.source === "BOT" ? ["Bot decks", ...chosen.folders].join(" › ")
                : `Gauntlet deck · ${chosen.gauntlet}${chosen.draftedAt ? ` · drafted ${draftedAt(chosen.draftedAt)}` : ""}`}
              {!chosen.mine && chosen.owner ? ` · ${chosen.owner}` : ""}
            </span>
          </span>
        ) : <span className="muted">{placeholder}</span>}
        <span aria-hidden className="deck-picker-caret">▾</span>
      </button>
      {open && (
        <div className="deck-picker-panel" role="dialog" aria-label={ariaLabel}>
          <input autoFocus className="deck-picker-search" placeholder="Search decks and folders" value={q}
                 aria-label="Search decks" onChange={(e) => setQ(e.target.value)}
                 onKeyDown={(e) => {
                   if (e.key === "ArrowDown") { e.preventDefault(); setActive((a) => Math.min(rows.length - 1, a + 1)); }
                   else if (e.key === "ArrowUp") { e.preventDefault(); setActive((a) => Math.max(0, a - 1)); }
                   else if (e.key === "Enter") { e.preventDefault(); enter(rows[active]); }
                   else if (e.key === "Escape") { e.preventDefault(); close(); }
                   else if (e.key === "ArrowRight" && rows[active]?.kind === "folder" && !expanded.has((rows[active] as { node: FolderNode }).node.key)) {
                     e.preventDefault(); toggle((rows[active] as { node: FolderNode }).node.key);
                   } else if (e.key === "ArrowLeft" && rows[active]?.kind === "folder" && expanded.has((rows[active] as { node: FolderNode }).node.key)) {
                     e.preventDefault(); toggle((rows[active] as { node: FolderNode }).node.key);
                   }
                 }} />
          {rows.length === 0 ? <p className="muted small deck-picker-empty">No deck matches.</p> : (
            <ul className="deck-picker-rows" role="listbox" ref={list}>
              {rows.map((r, i) => r.kind === "random" ? (
                <li key={`random:${r.choice.key}`} data-row={i} role="option" aria-selected={r.choice.chosen}
                    className={`deck-picker-deck deck-picker-random${r.depth === 0 ? " top" : ""}${i === active ? " active" : ""}${r.choice.chosen ? " chosen" : ""}`}
                    style={{ paddingLeft: `${0.5 + r.depth * 1.1}rem` }} onMouseEnter={() => setActive(i)} onClick={() => enter(r)}>
                  <span className="deck-picker-chevron" aria-hidden />
                  <span className="deck-picker-text">
                    <span className="deck-picker-name">{r.choice.label}</span>
                    {r.choice.hint && <span className="muted small">{r.choice.hint}</span>}
                  </span>
                  {r.choice.chosen && <span className="deck-picker-check" aria-hidden>✓</span>}
                </li>
              ) : r.kind === "folder" ? (
                <li key={r.node.key} data-row={i} className={`deck-picker-folder${i === active ? " active" : ""}`}
                    style={{ paddingLeft: `${0.5 + r.depth * 1.1}rem` }} onMouseEnter={() => setActive(i)}
                    onClick={() => toggle(r.node.key)}>
                  <span className="deck-picker-chevron" aria-hidden>{expanded.has(r.node.key) ? "▾" : "▸"}</span>
                  <FolderGlyph open={expanded.has(r.node.key)} />
                  <span className="deck-picker-name">{r.node.label}</span>
                  <span className="muted small">
                    {r.node.bot !== undefined && random?.folderHint?.(r.node.bot) ? `${random.folderHint(r.node.bot)} · ` : ""}{r.node.count}
                  </span>
                </li>
              ) : (
                <li key={r.deck.id} data-row={i} role="option" aria-selected={r.deck.id === value} aria-disabled={r.deck.cards === 0}
                    className={`deck-picker-deck${i === active ? " active" : ""}${r.deck.id === value ? " chosen" : ""}${r.deck.cards === 0 ? " empty" : ""}`}
                    style={{ paddingLeft: `${0.5 + r.depth * 1.1}rem` }} onMouseEnter={() => setActive(i)} onClick={() => pick(r.deck)}>
                  {r.node && r.node.variants.length > 0 ? (
                    <button type="button" className="deck-picker-chevron" aria-label={`${expanded.has(r.node.key) ? "Hide" : "Show"} ${r.node.variants.length} variants`}
                            onClick={(e) => { e.stopPropagation(); toggle(r.node!.key); }}>
                      {expanded.has(r.node.key) ? "▾" : "▸"}
                    </button>
                  ) : <span className="deck-picker-chevron" aria-hidden />}
                  <span className="deck-picker-text">
                    <span className="deck-picker-name">
                      {query ? r.deck.name : label(r.deck)}
                      {r.node && r.node.variants.length > 0 && <span className="muted small"> + {r.node.variants.length} variant{r.node.variants.length === 1 ? "" : "s"}</span>}
                    </span>
                    <span className="muted small">{r.path ? `${r.path} · ` : ""}{r.deck.cards === 0 ? "no cards" : meta(r.deck, byOwner && !!query)}</span>
                  </span>
                  {r.deck.id === value && <span className="deck-picker-check" aria-hidden>✓</span>}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  );
}
