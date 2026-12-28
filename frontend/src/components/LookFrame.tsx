import { type PointerEvent, type SyntheticEvent, useEffect, useLayoutEffect, useRef, useState } from "react";
import { type Frame, LOOK_SIZE, type LookKind } from "../api/cosmetics";

// Framing a picture for a sleeve or mat (YGO-279): the picture under a window in the sleeve's or mat's shape; drag it to
// move it, zoom with the slider or the mouse wheel. Always filled: at the least zoom the picture just covers the window,
// so a small one is enlarged rather than leaving a gap. Used for an upload (LookCrop cuts what's framed) and for a card's
// art (the framing is stored with the choice).

const MAX_ZOOM = 5;

const aspect = (kind: LookKind) => LOOK_SIZE[kind].w / LOOK_SIZE[kind].h;

/** The middle of a picture, as large as fits: what an unframed choice shows. */
export function defaultFrame(iw: number, ih: number, kind: LookKind): Frame {
  const cutW = Math.min(iw, aspect(kind) * ih), cutH = cutW / aspect(kind);
  return { x: (iw - cutW) / 2 / iw, y: (ih - cutH) / 2 / ih, w: cutW / iw };
}

/** A position in the picture (its pixels): the window's centre and the zoom. */
interface At { cx: number; cy: number; zoom: number }

export default function LookFrame({ src, kind, frame, onChange, onImage, onError, label }: {
  src: string; kind: LookKind;
  /** Where to start; none: the middle. */
  frame?: Frame | null;
  /** Each time the player moves or zooms it. */
  onChange: (f: Frame) => void;
  onImage?: (img: HTMLImageElement) => void;
  /** The browser couldn't open the picture. */
  onError?: () => void;
  label: string;
}) {
  const windowRef = useRef<HTMLDivElement>(null);
  const [natural, setNatural] = useState<{ src: string; w: number; h: number } | null>(null);
  const [view, setView] = useState({ w: 0, h: 0 });
  const [at, setAt] = useState<At | null>(null);
  const drag = useRef<{ id: number; x: number; y: number } | null>(null);
  const a = aspect(kind);
  const nat = natural?.src === src ? natural : null;

  useLayoutEffect(() => {
    const el = windowRef.current;
    if (!el) return;
    const measure = () => setView({ w: el.clientWidth, h: el.clientHeight });
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  const onLoad = (e: SyntheticEvent<HTMLImageElement>) => {
    const img = e.currentTarget;
    // A load for a picture that's since been replaced counts for nothing.
    if (img.getAttribute("src") !== src) return;
    const iw = img.naturalWidth, ih = img.naturalHeight;
    setNatural({ src, w: iw, h: ih });
    const f = frame ?? defaultFrame(iw, ih, kind);
    const cutW = f.w * iw, cutH = cutW / a;
    setAt({ cx: f.x * iw + cutW / 2, cy: f.y * ih + cutH / 2, zoom: Math.min(iw, a * ih) / cutW });
    onImage?.(img);
  };

  // The cut's size in picture pixels, and its centre kept far enough in that the picture always fills the window.
  const cut = (zoom: number) => {
    const w = nat ? Math.min(nat.w, a * nat.h) / zoom : 1;
    return { w, h: w / a };
  };
  const clamp = (p: At): At => {
    if (!nat) return p;
    const zoom = Math.min(MAX_ZOOM, Math.max(1, p.zoom));
    const c = cut(zoom);
    return {
      zoom,
      cx: Math.min(Math.max(p.cx, c.w / 2), nat.w - c.w / 2),
      cy: Math.min(Math.max(p.cy, c.h / 2), nat.h - c.h / 2),
    };
  };
  const move = (next: At) => {
    if (!nat) return;
    const p = clamp(next);
    setAt(p);
    const c = cut(p.zoom);
    // Rounded, and kept inside the picture: a cut flush with an edge comes out a hair outside it in floating point.
    const round = (v: number) => Math.round(v * 10000) / 10000;
    const w = Math.min(1, round(c.w / nat.w));
    onChange({ x: Math.min(Math.max(0, round((p.cx - c.w / 2) / nat.w)), 1 - w), y: Math.max(0, round((p.cy - c.h / 2) / nat.h)), w });
  };

  const shown = nat && at ? clamp(at) : null;
  const scale = shown && view.w ? view.w / cut(shown.zoom).w : 0;

  const onPointerDown = (e: PointerEvent<HTMLDivElement>) => {
    e.currentTarget.setPointerCapture(e.pointerId);
    drag.current = { id: e.pointerId, x: e.clientX, y: e.clientY };
  };
  const onPointerMove = (e: PointerEvent<HTMLDivElement>) => {
    const d = drag.current;
    if (!d || d.id !== e.pointerId || !shown || !scale) return;
    drag.current = { id: d.id, x: e.clientX, y: e.clientY };
    move({ ...shown, cx: shown.cx - (e.clientX - d.x) / scale, cy: shown.cy - (e.clientY - d.y) / scale });
  };
  const onPointerUp = () => { drag.current = null; };

  // The wheel zooms (a React onWheel listener is passive, so it couldn't stop the page scrolling).
  useEffect(() => {
    const el = windowRef.current;
    if (!el) return;
    const onWheel = (e: WheelEvent) => {
      if (!shown) return;
      e.preventDefault();
      move({ ...shown, zoom: shown.zoom * (e.deltaY < 0 ? 1.1 : 1 / 1.1) });
    };
    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  });

  return (
    <div className={`look-frame look-frame-${kind}`}>
      <div ref={windowRef} className="look-frame-window" style={{ aspectRatio: `${LOOK_SIZE[kind].w} / ${LOOK_SIZE[kind].h}` }}
           onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerUp}
           role="img" aria-label={label}>
        <img key={src} src={src} alt="" draggable={false} onLoad={onLoad}
             onError={(e) => { if (e.currentTarget.getAttribute("src") === src) onError?.(); }}
             style={shown && scale && nat
               ? { left: view.w / 2 - shown.cx * scale, top: view.h / 2 - shown.cy * scale, width: nat.w * scale, height: nat.h * scale }
               : { visibility: "hidden" }} />
      </div>
      <label className="look-frame-zoom">
        <span>Zoom</span>
        <input type="range" min={1} max={MAX_ZOOM} step={0.01} value={shown?.zoom ?? 1} disabled={!shown}
               onChange={(e) => shown && move({ ...shown, zoom: Number(e.target.value) })}
               aria-valuetext={`${Math.round((shown?.zoom ?? 1) * 100)}%`} />
      </label>
    </div>
  );
}

/** What's framed, cut out at the size it's stored at (an upload: the backend only re-encodes it). JPEG: every browser writes it. */
export function cutPicture(img: HTMLImageElement, frame: Frame, kind: LookKind): Promise<Blob | null> {
  const size = LOOK_SIZE[kind];
  const canvas = document.createElement("canvas");
  canvas.width = size.w;
  canvas.height = size.h;
  const g = canvas.getContext("2d");
  if (!g) return Promise.resolve(null);
  g.imageSmoothingQuality = "high";
  const iw = img.naturalWidth, ih = img.naturalHeight;
  const cutW = frame.w * iw, cutH = cutW / aspect(kind);
  g.drawImage(img, frame.x * iw, frame.y * ih, cutW, cutH, 0, 0, size.w, size.h);
  return new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.92));
}
