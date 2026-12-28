import { type CSSProperties, useEffect, useRef, useState } from "react";
import { apiGet, type CardPage } from "../api/client";
import { cosmeticsApi, type LookChoice, type LookKind, type LookView, type MyLooks, NAME_MAX, type UploadView } from "../api/cosmetics";
import CardImage from "./CardImage";
import ColourChoice, { rgbTriple } from "./ColourChoice";
import { useConfirm } from "./Feedback";
import { DESIGN_LABELS, LookFill, useCardArt } from "./Look";
import LookCrop from "./LookCrop";
import LookFrame from "./LookFrame";

// Choosing a sleeve or a mat (YGO-279, docs/cosmetics.md): one of your uploads (up to `uploadsEach` of each), any card's
// art, one of the designs, or the standard look. The choice shows in every duel you play, to everyone in it.

type Source = "uploads" | "card" | "designs";

/** What a choice looks like, as the duel draws it. */
export function choiceLook(choice: LookChoice, mine: MyLooks, kind: LookKind): LookView | null {
  switch (choice.kind) {
    case "standard": return null;
    case "upload": {
      const u = (kind === "sleeve" ? mine.sleeves : mine.mats).find((x) => x.key === choice.key);
      return u ? { kind: "upload", key: u.key, url: u.url } : null;
    }
    case "card": return { kind: "card", passcode: choice.passcode, frame: choice.frame ?? null };
    case "design": return { kind: "design", design: choice.design };
  }
}

function choiceOf(look: LookView | null): LookChoice {
  if (!look) return { kind: "standard" };
  if (look.kind === "upload" && look.key) return { kind: "upload", key: look.key };
  if (look.kind === "card" && look.passcode) return look.frame ? { kind: "card", passcode: look.passcode, frame: look.frame } : { kind: "card", passcode: look.passcode };
  if (look.kind === "design" && look.design) return { kind: "design", design: look.design };
  return { kind: "standard" };
}

const same = (a: LookChoice, b: LookChoice) => JSON.stringify(a) === JSON.stringify(b);

/** The ideal size, said on the upload screen (Theo, 2026-12-27). */
export const UPLOAD_GUIDE: Record<LookKind, string> = {
  sleeve: "Best: a tall picture, the shape of a card, at least 240 × 350 pixels.",
  mat: "Best: a wide picture, about 3½ times as wide as it is tall, at least 1600 × 450 pixels.",
};

/**
 * A look in its shape: a card back for a sleeve, a strip of field (with its zones drawn over it) for a mat. `colour`
 * (YGO-280): the sleeve's border, or the mat's zone outlines.
 */
export function LookPreview({ kind, look, colour = null, size = "md" }: {
  kind: LookKind; look: LookView | null; colour?: string | null; size?: "sm" | "md" | "lg";
}) {
  if (kind === "sleeve") {
    return (
      <span className={`look-preview look-preview-sleeve ${size}`}>
        <span className={`duel-card-back ${look ? "sleeved look-mine" : ""}`}
              style={colour ? { "--card-back-edge": colour } as CSSProperties : undefined}>{look && <LookFill look={look} />}</span>
      </span>
    );
  }
  return (
    <span className={`look-preview look-preview-mat ${size} ${look ? "" : "standard"}`}
          style={colour ? { "--you-rgb": rgbTriple(colour) } as CSSProperties : undefined}>
      {look && <LookFill look={look} wide className="look-mine" />}
      <span className="look-preview-zones" aria-hidden="true">{Array.from({ length: 14 }, (_, i) => <i key={i} />)}</span>
    </span>
  );
}

export default function LookPicker({ kind, mine, onChanged, onClose }: {
  kind: LookKind; mine: MyLooks;
  /** After an upload, a delete or a save: the page reloads what it shows. */
  onChanged: () => void;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const confirm = useConfirm();
  const current = choiceOf(kind === "sleeve" ? mine.sleeve : mine.mat);
  const uploads = kind === "sleeve" ? mine.sleeves : mine.mats;
  const [choice, setChoice] = useState<LookChoice>(current);
  const currentColour = (kind === "sleeve" ? mine.sleeveColour : mine.matColour) ?? null;
  const [colour, setColour] = useState<string | null>(currentColour);
  const [source, setSource] = useState<Source>(current.kind === "card" ? "card" : current.kind === "design" ? "designs" : "uploads");
  const [cropping, setCropping] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [cropError, setCropError] = useState<string | null>(null);
  // The card art search (as the avatar picker's).
  const [q, setQ] = useState("");
  const [results, setResults] = useState<CardPage["items"] | null>(null);
  const [card, setCard] = useState<CardPage["items"][number] | null>(null);

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);

  useEffect(() => {
    const term = q.trim();
    if (term.length < 2) { setResults(null); return; }
    let live = true;
    const t = window.setTimeout(() => {
      apiGet<CardPage>(`/explore/cards?q=${encodeURIComponent(term)}`)
        .then((page) => live && setResults(page.items))
        .catch((e: Error) => live && setError(e.message));
    }, 250);
    return () => { live = false; window.clearTimeout(t); };
  }, [q]);

  const upload = async (picture: Blob, name: string) => {
    setBusy(true);
    setCropError(null);
    try {
      const made = await cosmeticsApi.upload(kind, picture, name);
      setCropping(null);
      setChoice({ kind: "upload", key: made.key });
      onChanged();
    } catch (e) {
      setCropError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const remove = async (key: string) => {
    if (!(await confirm({ title: `Delete this ${kind}?`, message: "It's gone for good, and its slot is free again.",
      confirmLabel: "Delete", danger: true }))) return;
    setError(null);
    try {
      await cosmeticsApi.deleteUpload(key);
      if (choice.kind === "upload" && choice.key === key) setChoice({ kind: "standard" });
      onChanged();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const rename = async (key: string, name: string) => {
    setError(null);
    try {
      await cosmeticsApi.rename(key, name);
      onChanged();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const save = async () => {
    setBusy(true);
    setError(null);
    try {
      await cosmeticsApi.choose(kind, choice, colour);
      onChanged();
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const shown = choiceLook(choice, mine, kind);
  const framing = source === "card" && choice.kind === "card";
  const art = useCardArt(choice.kind === "card" ? choice.passcode : null);
  const full = uploads.length >= mine.uploadsEach;
  const title = kind === "sleeve" ? "Choose your card sleeve" : "Choose your duel mat";
  return (
    <>
      <dialog ref={ref} className={`confirm look-picker look-picker-${kind}`} aria-labelledby="look-picker-title"
              onCancel={(e) => { e.preventDefault(); if (!cropping) onClose(); }}
              onClick={(e) => { if (e.target === ref.current && !cropping) onClose(); }}>
        <div className="dialog-body">
          <h4 id="look-picker-title">{title}</h4>
          <div className={`look-picker-head ${framing ? "framing" : ""}`}>
            {/* A card's art fills the sleeve or mat (Theo, 2026-12-27): the player frames which part shows. */}
            {framing && art && choice.kind === "card" ? (
              <LookFrame key={choice.passcode} src={art} kind={kind} frame={choice.frame} label={`The art, framed as your ${kind}`}
                         onChange={(frame) => setChoice({ kind: "card", passcode: choice.passcode, frame })} />
            ) : <LookPreview kind={kind} look={shown} colour={colour} size="lg" />}
            <p className="muted small">
              {framing ? "Drag the art to choose which part shows; zoom with the slider or your mouse wheel. " : ""}
              {kind === "sleeve" ? "On the back of every card of yours that's face down, in every duel you play."
                : "Under your half of the field, in every duel you play."} Your opponent and anyone watching see it too.
            </p>
          </div>

          <span className="layout-toggle" role="group" aria-label="Where it comes from">
            {([["uploads", "Your pictures"], ["card", "Card art"], ["designs", "Designs"]] as const).map(([id, label]) => (
              <button key={id} type="button" className={source === id ? "on" : ""} aria-pressed={source === id} onClick={() => setSource(id)}>{label}</button>
            ))}
          </span>

          {source === "uploads" && (
            <div className="look-source">
              <p className="muted small">
                {UPLOAD_GUIDE[kind]} You frame it after choosing it. Keep to pictures you&apos;d show at a public
                tournament: anyone can report one, and a site admin takes down what shouldn&apos;t be here.
              </p>
              <ul className={`look-grid look-grid-${kind}`}>
                {uploads.map((u) => {
                  const selected = choice.kind === "upload" && choice.key === u.key;
                  return (
                    <li key={u.key}>
                      <button type="button" className={`look-option ${selected ? "selected" : ""}`} aria-pressed={selected}
                              onClick={() => setChoice({ kind: "upload", key: u.key })} title={`Uploaded ${new Date(u.createdAt).toLocaleString()}`}>
                        <LookPreview kind={kind} look={{ kind: "upload", key: u.key, url: u.url }} size="sm" />
                      </button>
                      <UploadName upload={u} onRename={(n) => rename(u.key, n)} />
                      <button type="button" className="link sm look-delete" onClick={() => void remove(u.key)}>Delete</button>
                    </li>
                  );
                })}
              </ul>
              <div className="look-upload-row">
                <button type="button" disabled={full || busy} onClick={() => fileRef.current?.click()}>Upload a picture</button>
                <span className="muted small">
                  {full ? `You have ${mine.uploadsEach} already: delete one to upload another.` : `${uploads.length} of ${mine.uploadsEach} used`}
                </span>
                <input ref={fileRef} type="file" accept="image/*" hidden
                       onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) { setCropError(null); setCropping(f); } }} />
              </div>
            </div>
          )}

          {source === "card" && (
            <div className="look-source">
              <p className="muted small">Any card&apos;s art, filling the {kind}. Choose a card, then frame it above.</p>
              {card && (card.passcodes?.length ?? 0) > 1 && (
                <div className="avatar-arts" role="radiogroup" aria-label="Artwork">
                  {card.passcodes!.map((p, i) => {
                    const on = choice.kind === "card" && choice.passcode === p;
                    return (
                      <button key={p} type="button" role="radio" aria-checked={on} className={on ? "selected" : undefined}
                              onClick={() => setChoice({ kind: "card", passcode: p })} title={`Artwork ${i + 1}`}>
                        <LookPreview kind={kind} look={{ kind: "card", passcode: p }} size="sm" />
                      </button>
                    );
                  })}
                </div>
              )}
              <input type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search cards by name" aria-label="Search cards" />
              <div className="avatar-results">
                {results === null ? <p className="muted small">Type at least two letters.</p>
                  : results.length === 0 ? <p className="muted small">No cards match.</p> : (
                    <ul>
                      {results.filter((c) => c.passcodes?.length).map((c) => (
                        <li key={c.id}>
                          <button type="button" className={card?.id === c.id ? "selected" : undefined} title={c.name}
                                  onClick={() => { setCard(c); setChoice({ kind: "card", passcode: c.passcodes![0] }); }}>
                            <CardImage passcode={c.passcodes![0]} size="small" alt="" />
                            <span>{c.name}</span>
                          </button>
                        </li>
                      ))}
                    </ul>
                  )}
              </div>
            </div>
          )}

          {source === "designs" && (
            <div className="look-source">
              <p className="muted small">Drawn in your colour; your opponent sees it in theirs.</p>
              <ul className={`look-grid look-grid-${kind}`}>
                {mine.designs.filter((d) => DESIGN_LABELS[d]).map((d) => {
                  const selected = choice.kind === "design" && choice.design === d;
                  return (
                    <li key={d}>
                      <button type="button" className={`look-option ${selected ? "selected" : ""}`} aria-pressed={selected}
                              onClick={() => setChoice({ kind: "design", design: d })}>
                        <LookPreview kind={kind} look={{ kind: "design", design: d }} size="sm" />
                        <span className="small">{DESIGN_LABELS[d]}</span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          )}

          {/* YGO-280: a colour of your own, whatever the look (the standard one too). */}
          {kind === "sleeve" ? (
            <ColourChoice label="Border colour" value={colour} onChange={setColour} standard="var(--card-back-edge)"
                          hint="The edge around every one of your card backs." />
          ) : (
            <ColourChoice label="Outline and text colour" value={colour} onChange={setColour} standard="var(--you)"
                          hint="Your half's zone outlines and labels. Standard is each side's player colour; a colour of your own is what everyone sees." />
          )}

          {error && <p className="bad">{error}</p>}
          <div className="dialog-actions">
            <button type="button" className="ghost" disabled={busy || (choice.kind === "standard" && colour === null)} onClick={() => { setChoice({ kind: "standard" }); setColour(null); }}
                    style={{ marginRight: "auto" }}>Standard look</button>
            <button type="button" className="ghost" onClick={onClose}>Cancel</button>
            <button type="button" className="primary" disabled={busy || (same(choice, current) && colour === currentColour)} onClick={() => void save()}>
              Save {kind}
            </button>
          </div>
        </div>
      </dialog>
      {cropping && <LookCrop kind={kind} file={cropping} busy={busy} error={cropError} onCut={(b, n) => void upload(b, n)}
                             onClose={() => { setCropping(null); setCropError(null); }} />}
    </>
  );
}

/**
 * An upload's name under its picture: click it to rename it in place (Enter or leaving the box saves, Escape doesn't).
 * Clearing it takes the name away.
 */
function UploadName({ upload, onRename }: { upload: UploadView; onRename: (name: string) => Promise<void> }) {
  const [editing, setEditing] = useState<string | null>(null);
  const name = upload.name ?? "";
  if (editing === null) {
    return (
      <button type="button" className={`link sm look-name ${name ? "" : "muted"}`} title={name ? `${name}: click to rename` : "Name it"}
              onClick={() => setEditing(name)}>
        <span>{name || "Add a name"}</span>
      </button>
    );
  }
  const done = (save: boolean) => {
    const next = editing.trim();
    setEditing(null);
    if (save && next !== name) void onRename(next);
  };
  return (
    <input type="text" className="look-name-input" value={editing} maxLength={NAME_MAX} autoFocus aria-label="Name"
           onChange={(e) => setEditing(e.target.value)} onBlur={() => done(true)}
           onKeyDown={(e) => {
             if (e.key === "Enter") { e.preventDefault(); done(true); }
             if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); done(false); }
           }} />
  );
}
