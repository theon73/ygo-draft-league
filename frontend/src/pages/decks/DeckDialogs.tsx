import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { apiGet, type CardPage } from "../../api/client";
import { deckApi, flatten, folderTree, type DeckEntry, type DeckFolder } from "../../api/decks";
import CardImage from "../../components/CardImage";

// The deck library's dialogs and menu (YGO-128). Dialogs are the browser's native <dialog> opened with showModal(), like
// the app's confirm: it traps focus and closes on Escape without a library.

export function Modal({ title, className = "", onClose, children }: {
  title: string; className?: string; onClose: () => void; children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);
  return (
    <dialog ref={ref} className={`confirm ${className}`} aria-label={title}
            onCancel={(e) => { e.preventDefault(); onClose(); }}
            onClick={(e) => { if (e.target === ref.current) onClose(); }}>
      <div className="dialog-body">
        <h4>{title}</h4>
        {children}
      </div>
    </dialog>
  );
}

/** Asks for a name (a new deck or folder, or a rename); `save` may throw, and its message shows in the dialog. */
export function NameDialog({ title, label, initial = "", saveLabel = "Save", onSave, onClose }: {
  title: string; label: string; initial?: string; saveLabel?: string;
  onSave: (name: string) => Promise<void>; onClose: () => void;
}) {
  const [name, setName] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const submit = async () => {
    if (!name.trim() || busy) return;
    setBusy(true);
    setError(null);
    try {
      await onSave(name.trim());
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  return (
    <Modal title={title} onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
        <label className="field">
          <span>{label}</span>
          <input value={name} maxLength={60} autoFocus onChange={(e) => setName(e.target.value)}
                 onFocus={(e) => e.target.select()} />
        </label>
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={busy || !name.trim()}>{saveLabel}</button>
        </div>
      </form>
    </Modal>
  );
}

/**
 * Choose a folder (or the top level). `current`: where it is now (undefined when several things in different places are
 * moved). `exclude`: a folder being moved, which can't go into itself or its subfolders.
 */
export function FolderPicker({ title, folders, current, exclude, saveLabel = "Move here", onPick, onClose }: {
  title: string; folders: DeckFolder[]; current: string | null | undefined; exclude?: string; saveLabel?: string;
  onPick: (folderId: string | null) => Promise<void>; onClose: () => void;
}) {
  const [chosen, setChosen] = useState<string | null>(current ?? null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const tree = folderTree(folders);
  const hidden = new Set<string>();
  if (exclude) {
    const walk = (id: string) => { hidden.add(id); folders.filter((f) => f.parentId === id).forEach((f) => walk(f.id)); };
    walk(exclude);
  }
  const rows = flatten(tree).filter((f) => !hidden.has(f.id));
  const pick = async () => {
    setBusy(true);
    try {
      await onPick(chosen);
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  return (
    <Modal title={title} className="folder-picker" onClose={onClose}>
      <ul className="folder-choices" role="listbox" aria-label="Folders">
        <li>
          <button type="button" role="option" aria-selected={chosen === null} className={chosen === null ? "selected" : ""}
                  onClick={() => setChosen(null)} onDoubleClick={() => void pick()}>
            <span className="folder-glyph" aria-hidden="true">⌂</span> Top level
          </button>
        </li>
        {rows.map((f) => (
          <li key={f.id}>
            <button type="button" role="option" aria-selected={chosen === f.id} className={chosen === f.id ? "selected" : ""}
                    style={{ paddingLeft: `${0.6 + (f.depth + 1) * 1.1}rem` }}
                    onClick={() => setChosen(f.id)} onDoubleClick={() => { setChosen(f.id); void pick(); }}>
              <FolderGlyph /> {f.name}
            </button>
          </li>
        ))}
      </ul>
      {error && <p className="bad small">{error}</p>}
      <div className="dialog-actions">
        <button type="button" className="ghost" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || chosen === current} onClick={() => void pick()}>{saveLabel}</button>
      </div>
    </Modal>
  );
}

export function FolderGlyph({ open = false }: { open?: boolean }) {
  return (
    <svg className="folder-glyph" viewBox="0 0 16 16" width="15" height="15" aria-hidden="true">
      {open
        ? <path d="M1.5 4.5v8h11l2-5.5H4l-2 5.5M1.5 4.5V3h4l1.2 1.5h6.3V7" fill="none" stroke="currentColor" strokeWidth="1.2" strokeLinejoin="round" />
        : <path d="M1.5 3.5h4.2l1.3 1.5h7.5v8h-13z" fill="none" stroke="currentColor" strokeWidth="1.2" strokeLinejoin="round" />}
    </svg>
  );
}

/** The deck as text ("3x Des Frog"), to read or copy. */
export function TextListDialog({ deckId, variant = null, name, onClose }: {
  deckId: string; variant?: string | null; name: string; onClose: () => void;
}) {
  const [text, setText] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    deckApi.text(deckId, variant).then(setText).catch((e: Error) => setError(e.message));
  }, [deckId, variant]);
  const copy = async () => {
    if (text === null) return;
    await navigator.clipboard.writeText(text);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  };
  return (
    <Modal title={name} className="text-list-dialog" onClose={onClose}>
      {error ? <p className="bad small">{error}</p>
        : text === null ? <p className="muted small">Loading…</p>
        : text === "" ? <p className="muted small">This deck has no cards yet.</p>
        : <pre className="deck-text">{text}</pre>}
      <div className="dialog-actions">
        <button type="button" className="ghost" onClick={onClose}>Close</button>
        <button type="button" className="primary" disabled={!text} onClick={() => void copy()}>{copied ? "Copied ✓" : "Copy"}</button>
      </div>
    </Modal>
  );
}

type PickedCard = { cardId: number; name: string; passcodes: number[] };

/**
 * The deck's cover: one of its own cards (shown first) or any card from a search, and which artwork. "Use the first
 * card" goes back to the default, the first Main Deck card.
 */
export function CoverPicker({ deckName, entries, current, onSave, onClose }: {
  deckName: string; entries: DeckEntry[];
  current: { cardId: number; passcode: number } | null;
  onSave: (cover: { cardId: number; passcode: number } | null) => Promise<void>; onClose: () => void;
}) {
  const own: PickedCard[] = [];
  const seen = new Set<number>();
  for (const e of entries) {
    if (seen.has(e.card.cardId)) continue;
    seen.add(e.card.cardId);
    own.push({ cardId: e.card.cardId, name: e.card.name, passcodes: e.card.passcodes });
  }
  const [card, setCard] = useState<PickedCard | null>(() => (current && own.find((c) => c.cardId === current.cardId)) || null);
  const [passcode, setPasscode] = useState<number | null>(current?.passcode ?? null);
  const [q, setQ] = useState("");
  const [results, setResults] = useState<PickedCard[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Search as you type, a moment after the last keystroke; a stale answer never replaces a newer one.
  useEffect(() => {
    const term = q.trim();
    if (term.length < 2) { setResults(null); return; }
    let live = true;
    const t = window.setTimeout(() => {
      apiGet<CardPage>(`/explore/cards?q=${encodeURIComponent(term)}`)
        .then((page) => live && setResults(page.items.filter((c) => c.passcodes?.length)
          .map((c) => ({ cardId: c.id, name: c.name, passcodes: c.passcodes! }))))
        .catch((e: Error) => live && setError(e.message));
    }, 250);
    return () => { live = false; window.clearTimeout(t); };
  }, [q]);

  const save = async (cover: { cardId: number; passcode: number } | null) => {
    setBusy(true);
    setError(null);
    try {
      await onSave(cover);
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };
  const choose = (c: PickedCard) => { setCard(c); setPasscode(c.passcodes[0]); };
  const shown = results ?? own;

  return (
    <Modal title={`Cover for ${deckName}`} className="cover-picker" onClose={onClose}>
      <div className="cover-preview">
        {passcode ? <CardImage passcode={passcode} size="cover" alt="" className="cover-art" /> : <div className="cover-art cover-empty" />}
        <div>
          <strong>{card?.name ?? (current ? "Current cover" : "The first card")}</strong>
          <p className="muted small">Shown on the deck's tile. Pick one of the deck's cards, or search for any card.</p>
          {card && card.passcodes.length > 1 && (
            <div className="cover-arts" role="radiogroup" aria-label="Artwork">
              {card.passcodes.map((p, i) => (
                <button key={p} type="button" role="radio" aria-checked={passcode === p} className={passcode === p ? "selected" : ""}
                        onClick={() => setPasscode(p)} title={`Artwork ${i + 1}`}>
                  <CardImage passcode={p} size="art" alt={`Artwork ${i + 1}`} />
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
      <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search any card by name" aria-label="Search cards" />
      <div className="cover-results">
        {results === null && own.length === 0 ? <p className="muted small">The deck has no cards yet: search for one.</p>
          : shown.length === 0 ? <p className="muted small">No cards match.</p>
          : (
            <>
              {results === null && <p className="muted small cover-results-title">In this deck</p>}
              <ul>
                {shown.map((c) => (
                  <li key={c.cardId}>
                    <button type="button" className={card?.cardId === c.cardId ? "selected" : ""} onClick={() => choose(c)} title={c.name}>
                      <CardImage passcode={c.passcodes[0]} size="small" alt="" />
                      <span>{c.name}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </>
          )}
      </div>
      {error && <p className="bad small">{error}</p>}
      <div className="dialog-actions">
        {current && <button type="button" className="ghost" disabled={busy} onClick={() => void save(null)} style={{ marginRight: "auto" }}>Use the first card</button>}
        <button type="button" className="ghost" onClick={onClose}>Cancel</button>
        <button type="button" className="primary" disabled={busy || !card || !passcode}
                onClick={() => card && passcode && void save({ cardId: card.cardId, passcode })}>Save cover</button>
      </div>
    </Modal>
  );
}

/** A ⋯ button with a menu of actions; closes on a choice, a click elsewhere or Escape. */
/**
 * A drop-down of actions. By default the button is a quiet "⋯" (`label` is its accessible name); with `text` it's a
 * labelled button with a caret ("Export ▾"), for grouping related actions in a toolbar (YGO-144). An item's `hint`
 * shows under its label.
 */
export function Menu({ label, text, items, className = "", primary = false }: {
  label: string; text?: string; className?: string;
  primary?: boolean;   // a labelled menu that is the view's main action (YGO-258: the editor's Play)
  items: ({ label: string; onClick: () => void; danger?: boolean; hint?: string } | "divider")[];
}) {
  const [open, setOpen] = useState(false);
  // The list is portalled to <body> and fixed to the viewport under the button. Inside the page it broke: a deck tile
  // lifts on hover with a CSS transform, and a transformed ancestor becomes the box `position: fixed` is measured from,
  // which threw the list off screen (YGO-160); a scrolling container (the folder sidebar) could also clip it.
  // It opens leftwards from the button's right edge, rightwards when there's no room on the left, and upwards when
  // there's no room below. Scrolling the page closes it.
  const [anchor, setAnchor] = useState<DOMRect | null>(null);
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);
  const ref = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const inside = (t: EventTarget | null) => !!t && (ref.current?.contains(t as Node) || listRef.current?.contains(t as Node));
  useEffect(() => {
    if (!open) return;
    const close = (e: Event) => { if (!inside(e.target)) setOpen(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === "Escape") setOpen(false); };
    document.addEventListener("pointerdown", close);
    document.addEventListener("keydown", esc);
    window.addEventListener("scroll", close, true);
    window.addEventListener("resize", close);
    return () => {
      document.removeEventListener("pointerdown", close); document.removeEventListener("keydown", esc);
      window.removeEventListener("scroll", close, true); window.removeEventListener("resize", close);
    };
  }, [open]); // eslint-disable-line react-hooks/exhaustive-deps -- inside() only reads refs
  // Place the list once it's rendered and its size is known (before paint, so it never flashes in the wrong spot).
  useLayoutEffect(() => {
    if (!open || !anchor || !listRef.current) { setPos(null); return; }
    const { width, height } = listRef.current.getBoundingClientRect();
    const gap = 4, margin = 8, vw = window.innerWidth, vh = window.innerHeight;
    let left = anchor.right - width;
    if (left < margin) left = Math.min(anchor.left, vw - width - margin);
    left = Math.max(margin, left);
    let top = anchor.bottom + gap;
    if (top + height > vh - margin && anchor.top - gap - height >= margin) top = anchor.top - gap - height;
    setPos({ top: Math.max(margin, top), left });
  }, [open, anchor]);
  return (
    <div className={`menu ${className}`} ref={ref} onClick={(e) => e.stopPropagation()}>
      <button type="button" className={text ? `sm${primary ? " primary" : ""} menu-text-button` : "menu-button"} aria-label={text ? undefined : label}
              title={text ? label : undefined} aria-haspopup="menu" aria-expanded={open}
              onClick={(e) => {
                e.preventDefault();
                setAnchor(e.currentTarget.getBoundingClientRect());
                setOpen((o) => !o);
              }}>
        {text ? <>{text} <span className="menu-caret" aria-hidden="true" /></> : "⋯"}
      </button>
      {open && createPortal(
        <ul className="menu-list" role="menu" ref={listRef} onClick={(e) => e.stopPropagation()}
            style={{ position: "fixed", top: pos?.top ?? 0, left: pos?.left ?? 0, right: "auto", visibility: pos ? "visible" : "hidden" }}>
          {items.map((it, i) => it === "divider" ? <li key={i} className="menu-divider" role="separator" /> : (
            <li key={i}>
              <button type="button" role="menuitem" className={it.danger ? "danger-text" : ""}
                      onClick={(e) => { e.preventDefault(); setOpen(false); it.onClick(); }}>
                {it.label}{it.hint && <span className="menu-hint">{it.hint}</span>}
              </button>
            </li>
          ))}
        </ul>, document.body)}
    </div>
  );
}

/** "just now", "5 min ago", "3 h ago", "2 days ago", else the date. */
export function ago(iso: string): string {
  const s = Math.max(0, (Date.now() - new Date(iso).getTime()) / 1000);
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.floor(s / 60)} min ago`;
  if (s < 86400) return `${Math.floor(s / 3600)} h ago`;
  if (s < 30 * 86400) { const d = Math.floor(s / 86400); return d === 1 ? "yesterday" : `${d} days ago`; }
  return new Date(iso).toLocaleDateString();
}
