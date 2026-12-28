import { useEffect, useRef, useState } from "react";
import { type Frame, LOOK_SIZE, type LookKind, NAME_MAX } from "../api/cosmetics";
import LookFrame, { cutPicture, defaultFrame } from "./LookFrame";

// Framing an upload (YGO-279, Theo: "drag to frame it"): what's in the frame is cut out here, at the size it is stored
// at, so every player sees the same thing. The backend only re-encodes it (cosmetic/CosmeticImages).

export default function LookCrop({ kind, file, busy, error, onCut, onClose }: {
  kind: LookKind; file: File; busy: boolean; error: string | null;
  onCut: (picture: Blob, name: string) => void;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const img = useRef<HTMLImageElement | null>(null);
  const [url, setUrl] = useState<string | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [unreadable, setUnreadable] = useState(false);
  const [frame, setFrame] = useState<Frame | null>(null);
  const [name, setName] = useState(() => suggestedName(file.name));
  const size = LOOK_SIZE[kind];

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
  }, []);

  // The browser opens the file itself: anything it can show works (PNG, JPEG, WebP, GIF's first frame; HEIC on Safari).
  useEffect(() => {
    const u = URL.createObjectURL(file);
    setUrl(u);
    setLoaded(false);
    setUnreadable(false);
    setFrame(null);
    return () => URL.revokeObjectURL(u);
  }, [file]);

  const current = (): Frame | null => frame ?? (img.current ? defaultFrame(img.current.naturalWidth, img.current.naturalHeight, kind) : null);
  // How many of the picture's own pixels make the cut's width: fewer than the stored size means it was enlarged.
  const f = loaded ? current() : null;
  const pixels = f && img.current ? Math.round(f.w * img.current.naturalWidth) : null;
  const enlarged = pixels !== null && pixels < size.w * 0.95;

  const cut = async () => {
    const fr = current();
    if (!img.current || !fr) return;
    const blob = await cutPicture(img.current, fr, kind);
    if (blob) onCut(blob, name);
  };

  return (
    <dialog ref={ref} className={`confirm look-crop look-crop-${kind}`} aria-labelledby="look-crop-title"
            onCancel={(e) => { e.preventDefault(); onClose(); }}>
      <div className="dialog-body">
        <h4 id="look-crop-title">Frame your {kind}</h4>
        {unreadable ? (
          <p className="bad">
            Your browser couldn&apos;t open “{file.name}”{file.type ? ` (${file.type})` : ""} as a picture. PNG, JPEG and WebP
            files work in every browser: save it as one of those and try again.
          </p>
        ) : (
          <>
            <p className="muted small">Drag the picture to move it; zoom with the slider or your mouse wheel. What&apos;s inside the frame is what everyone sees.</p>
            {url && (
              <LookFrame src={url} kind={kind} onChange={setFrame} label={`Your ${kind}, framed`}
                         onImage={(i) => { img.current = i; setLoaded(true); }} onError={() => setUnreadable(true)} />
            )}
            <label className="look-name-field">
              <span>Name <span className="muted small">(optional, only you see it)</span></span>
              <input type="text" value={name} maxLength={NAME_MAX} onChange={(e) => setName(e.target.value)}
                     placeholder={`My ${kind}`} />
            </label>
            {enlarged && (
              <p className="warn-text">
                The framed part is {pixels} pixels across, so it&apos;s enlarged to {size.w} to fill the {kind} and may look a
                little soft. Zooming out, or a larger picture, keeps it sharp.
              </p>
            )}
          </>
        )}
        {error && <p className="bad">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="button" className="primary" disabled={!loaded || unreadable || busy} onClick={() => void cut()}>
            {busy ? "Uploading…" : "Upload"}
          </button>
        </div>
      </div>
    </dialog>
  );
}

/** A name to start from: the file's, without its extension and with dashes and underscores as spaces ("dark_magician.png"). */
export function suggestedName(fileName: string): string {
  return fileName.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").replace(/\s+/g, " ").trim().slice(0, NAME_MAX);
}
