import { useState } from "react";
import type { ImportPreview } from "../../api/decks";
import { Modal } from "./DeckDialogs";
import { ListPaste, cardCount } from "./ImportDialog";
import type { DeckList } from "./editor/deckState";

// A variant from a pasted list (YGO-267; Theo: lists from a chat are updated versions of a deck, so they belong in a
// variant, not a new deck). The list is read exactly as a deck import reads it (the same preview, lines it couldn't
// match and suggested names); the editor then turns it into the variant's changes from the base, so the base and the
// other variants stay as they are, and Undo takes it back.

const listOf = (p: ImportPreview): DeckList => ({ main: p.main, extra: p.extra, side: p.side });

/**
 * "+ Variant": a name, then either a copy of the list on screen (`from`: "Base" or a variant's name) or a pasted list.
 * `onCreate` gets the list to put in it, or null for a copy.
 */
export function NewVariantDialog({ from, initial, onCreate, onClose }: {
  from: string;
  initial: string;
  onCreate: (name: string, list: DeckList | null) => Promise<void>;
  onClose: () => void;
}) {
  const [name, setName] = useState(initial);
  const [source, setSource] = useState<"copy" | "list">("copy");
  const [content, setContent] = useState("");
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const cards = cardCount(preview);
  const ready = !!name.trim() && (source === "copy" || cards > 0);

  const submit = async () => {
    if (!ready || busy) return;
    setBusy(true);
    setError(null);
    try {
      await onCreate(name.trim(), source === "list" && preview ? listOf(preview) : null);
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  return (
    <Modal title="New variant" className={source === "list" ? "import-dialog" : ""} onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
        <label className="field">
          <span>Variant name</span>
          <input value={name} maxLength={40} autoFocus onChange={(e) => setName(e.target.value)} onFocus={(e) => e.target.select()} />
        </label>
        <nav className="tabs small" aria-label="Start from">
          <button type="button" className={source === "copy" ? "active" : ""} aria-pressed={source === "copy"} onClick={() => setSource("copy")}>
            A copy of {from}
          </button>
          <button type="button" className={source === "list" ? "active" : ""} aria-pressed={source === "list"} onClick={() => setSource("list")}>
            A pasted list
          </button>
        </nav>
        {source === "copy"
          ? <p className="muted small">The variant starts as {from === "Base" ? "the base" : from} is now; change its cards after.</p>
          : <>
            <ListPaste content={content} onContent={setContent} onPreview={setPreview} rows={9}
                       onFile={(file) => { if (!name.trim()) setName(file.replace(/\.(ydk|txt)$/i, "").slice(0, 40)); }} />
            <p className="muted small">The variant gets exactly this list. It keeps only its differences from the base, which stays as it is.</p>
          </>}
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={busy || !ready}>
            {source === "list" && cards > 0 ? `Create with ${cards} cards` : "Create"}
          </button>
        </div>
      </form>
    </Modal>
  );
}

/** A variant's ⋯ "Replace with a list": its cards become the pasted list's. */
export function ReplaceListDialog({ variant, onReplace, onClose }: {
  variant: string;
  onReplace: (list: DeckList) => void;
  onClose: () => void;
}) {
  const [content, setContent] = useState("");
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const cards = cardCount(preview);
  return (
    <Modal title={`Replace ${variant} with a list`} className="import-dialog" onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => {
        e.preventDefault();
        if (!preview || cards === 0) return;
        onReplace(listOf(preview));
        onClose();
      }}>
        <ListPaste content={content} onContent={setContent} onPreview={setPreview} />
        <p className="muted small">{variant}'s cards become this list; the base and other variants stay as they are. Undo takes it back.</p>
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={cards === 0}>{cards > 0 ? `Replace with ${cards} cards` : "Replace"}</button>
        </div>
      </form>
    </Modal>
  );
}
