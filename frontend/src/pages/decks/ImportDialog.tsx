import { useEffect, useRef, useState, type ReactNode } from "react";
import { deckApi, flatten, folderTree, total, type DeckFolder, type ImportPreview, type ImportProblem } from "../../api/decks";
import { duelApi, type PracticeDeck } from "../../api/duel";
import { Modal } from "./DeckDialogs";
import Select from "../../components/Select";

// Importing a deck (YGO-128): paste a list or a .ydk, choose or drop a file, or copy one of your Gauntlet decks. The
// pasted text is previewed on the server as you type (the same matching as the import), so you see what it will make
// and fix lines it couldn't match, by clicking a suggested name, before anything is saved.

const COUNT_FIRST = /^(\d{1,2}\s*(?:[x×]\s*|\s+))(.+)$/i;
const COUNT_LAST = /^(.+?)(\s+[x×]\s*\d{1,2})$/i;

/** The line with its card name swapped for `name`, keeping a count before or after it ("3x ", " x3"). */
function fixLine(line: string, name: string): string {
  const bullet = line.match(/^\s*(?:[-*•·]\s+)?/)?.[0] ?? "";
  const rest = line.slice(bullet.length).trim();
  let m = rest.match(COUNT_FIRST);
  if (m) return bullet + m[1] + name;
  m = rest.match(COUNT_LAST);
  if (m) return bullet + name + m[2];
  return bullet + name;
}

export default function ImportDialog({ folders, folderId, onImported, onClose }: {
  folders: DeckFolder[];
  folderId: string | null; // where the deck goes by default: the folder being viewed
  onImported: (deckId: string) => void;
  onClose: () => void;
}) {
  const [tab, setTab] = useState<"paste" | "gauntlet">("paste");
  const [name, setName] = useState("");
  const [folder, setFolder] = useState<string | null>(folderId);
  const [content, setContent] = useState("");
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const nameInput = useRef<HTMLInputElement>(null);

  const cards = cardCount(preview);
  const submit = async () => {
    if (!name.trim()) { setError("Give the deck a name"); nameInput.current?.focus(); return; }
    setBusy(true);
    setError(null);
    try {
      const created = await deckApi.importDeck(name.trim(), folder, content);
      onImported(created.id);
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const folderRows = flatten(folderTree(folders));
  const folderSelect = (
    <label className="field">
      <span>Folder</span>
      <Select value={folder ?? ""} onChange={(v) => setFolder(v || null)} options={[
        { value: "", label: "Top level" },
        ...folderRows.map((f) => ({ value: String(f.id), label: f.name, indent: f.depth + 1 })),
      ]} />
    </label>
  );

  return (
    <Modal title="Import a deck" className="import-dialog" onClose={onClose}>
      <nav className="tabs small" aria-label="Import from">
        <button type="button" className={tab === "paste" ? "active" : ""} aria-pressed={tab === "paste"} onClick={() => setTab("paste")}>
          A list or .ydk file
        </button>
        <button type="button" className={tab === "gauntlet" ? "active" : ""} aria-pressed={tab === "gauntlet"} onClick={() => setTab("gauntlet")}>
          A Gauntlet deck
        </button>
      </nav>

      {tab === "gauntlet" ? (
        <GauntletDecks folderSelect={folderSelect} folder={folder} onImported={(id) => { onImported(id); onClose(); }} />
      ) : (
        <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
          <div className="import-fields">
            <label className="field">
              <span>Deck name</span>
              <input ref={nameInput} value={name} maxLength={60} onChange={(e) => setName(e.target.value)} placeholder="e.g. Frog Monarch" />
            </label>
            {folderSelect}
          </div>
          <ListPaste content={content} onContent={setContent} onPreview={setPreview}
                     onFile={(file) => { if (!name.trim()) setName(file.replace(/\.(ydk|txt)$/i, "").slice(0, 60)); }} />
          {error && <p className="bad small">{error}</p>}
          <div className="dialog-actions">
            <button type="button" className="ghost" onClick={onClose}>Cancel</button>
            <button type="submit" className="primary" disabled={busy || cards === 0}>
              {cards > 0 ? `Import ${cards} cards` : "Import"}
            </button>
          </div>
        </form>
      )}
    </Modal>
  );
}

/** How many cards a preview found, in all three sections. */
export const cardCount = (p: ImportPreview | null) => (p ? total(p.main) + total(p.extra) + total(p.side) : 0);

/**
 * The paste box (YGO-128; shared with a variant's import, YGO-267): a list or .ydk typed, pasted, chosen or dropped,
 * previewed on the server as it changes, with the lines it couldn't match and their suggested names to click.
 * `onPreview` gets each preview (null while empty or unreadable); `onFile` a chosen file's name.
 */
export function ListPaste({ content, onContent, onPreview, onFile, rows = 11 }: {
  content: string;
  onContent: (text: string) => void;
  onPreview: (preview: ImportPreview | null) => void;
  onFile?: (fileName: string) => void;
  rows?: number;
}) {
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [dragging, setDragging] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);
  const report = useRef(onPreview);
  report.current = onPreview;

  // Preview a moment after the last change; a stale answer never replaces a newer one.
  useEffect(() => {
    const show = (p: ImportPreview | null, e: string | null) => { setPreview(p); setPreviewError(e); report.current(p); };
    if (!content.trim()) { show(null, null); return; }
    let live = true;
    const t = window.setTimeout(() => {
      deckApi.preview(content)
        .then((p) => { if (live) show(p, null); })
        .catch((e: Error) => { if (live) show(null, e.message); });
    }, 350);
    return () => { live = false; window.clearTimeout(t); };
  }, [content]);

  const readFile = async (file: File) => {
    if (file.size > 200_000) { setFileError("That file is too big to be a deck"); return; }
    onContent(await file.text());
    setFileError(null);
    onFile?.(file.name);
  };

  const applySuggestion = (p: ImportProblem, suggestion: string) => {
    const lines = content.split(/\r?\n/);
    if (p.line - 1 < lines.length) lines[p.line - 1] = fixLine(lines[p.line - 1], suggestion);
    onContent(lines.join("\n"));
  };

  const cards = cardCount(preview);
  return (
    <>
      <div className={`import-drop${dragging ? " dragging" : ""}`}
           onDragOver={(e) => { if (e.dataTransfer.types.includes("Files")) { e.preventDefault(); setDragging(true); } }}
           onDragLeave={() => setDragging(false)}
           onDrop={(e) => {
             e.preventDefault();
             setDragging(false);
             const f = e.dataTransfer.files[0];
             if (f) void readFile(f);
           }}>
        <textarea value={content} onChange={(e) => onContent(e.target.value)} rows={rows} spellCheck={false} autoFocus
                  aria-label="Deck list"
                  placeholder={"Paste a deck list or a .ydk file, or drop a file here.\n\nMain Deck:\n3x Des Frog\n1x Sangan\n---------\nExtra Deck:\n3x D.3.S. Frog"} />
        <div className="import-file-line">
          <button type="button" className="sm" onClick={() => fileInput.current?.click()}>Choose a file…</button>
          <input ref={fileInput} type="file" accept=".ydk,.txt,text/plain" hidden
                 onChange={(e) => { const f = e.target.files?.[0]; if (f) void readFile(f); e.target.value = ""; }} />
          <span className="muted small">.ydk from Dueling Nexus or YGOPro, or a text list like "3x Des Frog".</span>
        </div>
      </div>
      {fileError && <p className="bad small">{fileError}</p>}
      {previewError && <p className="bad small">{previewError}</p>}
      {preview && (
        <div className="import-preview">
          <p className="import-counts">
            <strong>{cards === 0 ? "No cards found" : `${cards} cards`}</strong>
            {cards > 0 && <span className="muted"> · Main {total(preview.main)} · Extra {total(preview.extra)} · Side {total(preview.side)}</span>}
            <span className="muted small"> · read as {preview.format === "ydk" ? "a .ydk file" : "a list"}</span>
          </p>
          {preview.problems.length > 0 && (
            <div className="import-problems">
              <p className="small">{preview.problems.length === 1 ? "1 line" : `${preview.problems.length} lines`} won't be imported:</p>
              <ul>
                {preview.problems.slice(0, 30).map((p) => (
                  <li key={p.line}>
                    <span className="muted">Line {p.line}</span> <code>{p.text}</code> <span className="muted">{p.reason.toLowerCase()}</span>
                    {p.suggestions.length > 0 && (
                      <span className="import-suggestions">
                        {" "}Did you mean{" "}
                        {p.suggestions.map((s) => (
                          <button key={s} type="button" className="chip" onClick={() => applySuggestion(p, s)} title="Use this name">{s}</button>
                        ))}
                      </span>
                    )}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      )}
    </>
  );
}

/** Your finished Gauntlet decks, each copied into your decks with one click. */
function GauntletDecks({ folderSelect, folder, onImported }: {
  folderSelect: ReactNode; folder: string | null; onImported: (deckId: string) => void;
}) {
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  useEffect(() => {
    duelApi.practiceDecks().then((list) => setDecks(list.filter((d) => d.mine))).catch((e: Error) => setError(e.message));
  }, []);
  const copy = async (d: PracticeDeck) => {
    setBusy(d.id);
    setError(null);
    try {
      onImported((await deckApi.fromGauntlet(d.id, folder)).id);
    } catch (e) {
      setError((e as Error).message);
      setBusy(null);
    }
  };
  return (
    <div className="gauntlet-import">
      {folderSelect}
      {error && <p className="bad small">{error}</p>}
      {decks === null ? <p className="muted small">Loading…</p>
        : decks.length === 0 ? <p className="muted small">You have no finished Gauntlet decks yet.</p>
        : (
          <ul className="gauntlet-import-list">
            {decks.map((d) => (
              <li key={d.id}>
                <div>
                  <strong>{d.name}</strong>
                  <span className="muted small"> · {d.gauntlet} · {d.cards} cards</span>
                </div>
                <button type="button" className="sm" disabled={busy !== null} onClick={() => void copy(d)}>
                  {busy === d.id ? "Copying…" : "Copy to my decks"}
                </button>
              </li>
            ))}
          </ul>
        )}
      <p className="muted small">A copy is yours to change; the Gauntlet deck itself stays as it was drafted.</p>
    </div>
  );
}
