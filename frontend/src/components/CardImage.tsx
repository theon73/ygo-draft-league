import { useEffect, useState } from "react";
import { useSession } from "../auth/session";

// Card images are addressed as {size}/{passcode}.webp under one base URL. In dev the base is the
// backend's cache endpoint. In production (YGO-88) VITE_CARD_IMAGE_BASE, set at build time, points at
// the R2 bucket's public domain (cards.<domain>), so browsers load images from Cloudflare's cache and
// never touch the backend. See PLANNING.md "Card images".
//
// The bucket only has images someone has asked for before. When one isn't there yet, the retry goes to
// the backend's endpoint instead, which fetches it from YGOPRODeck, stores it in the bucket for next time,
// and serves it.
//
// WebP (YGO-215): about 40% smaller than the JPEG at the same look. The backend keeps each image's JPEG as
// its master copy and makes the WebP from it. Every browser the site supports shows WebP; the last retries
// ask for the JPEG, in case making a WebP is what failed.
const API_BASE = "/api/card-images";
const BASE = (import.meta.env.VITE_CARD_IMAGE_BASE ?? API_BASE).replace(/\/$/, "");
/** True when images load from the bucket first (production): a miss there only means "not stored yet". */
export const FROM_BUCKET = BASE !== API_BASE;

// art: the artwork alone, cropped, 200px (avatars, small chips); cover: the same crop at 480px (deck covers)
export type CardImageSize = "small" | "full" | "art" | "cover";

export function cardImageUrl(passcode: number, size: CardImageSize): string {
  return `${BASE}/${size}/${passcode}.webp`;
}

/**
 * A retry's URL: always the backend, which can fill the cache, and never the cached failure. The first
 * retry asks for the WebP again; later ones for the JPEG.
 */
export function cardImageRetryUrl(passcode: number, size: CardImageSize, attempt: number): string {
  return `${API_BASE}/${size}/${passcode}.${attempt <= 1 ? "webp" : "jpg"}?retry=${attempt}`;
}

/**
 * False in text-only mode (YGO-88), the site's switch for a copyright takedown: cards show by name and
 * no image is requested. Images stay on until the session says otherwise.
 */
export function useCardImages(): boolean {
  return useSession().session?.cardImages !== false;
}

const MAX_RETRIES = 3;

interface Props {
  passcode: number;
  size: CardImageSize;
  alt: string;
  className?: string;
  /**
   * Load at once instead of when scrolled near (YGO-236). For images that are on screen as soon as they exist, like the
   * duel board's, which are also decoded the ordinary way (YGO-236: iPhone Safari showed the field and hand as empty
   * boxes while the same image flying onto the board showed).
   */
  eager?: boolean;
}

// A card image with a fixed-ratio placeholder while it loads. The backend answers 503 while an
// image is still being fetched from YGOPRODeck for the first time, so a failed load is retried a
// few times (5 s apart) before showing "unavailable".
//
// Keyed on passcode + size, so a different image always starts from fresh state. (An earlier
// version reset its state in an effect instead; with images already in the browser cache the
// load event could fire before that effect ran, the reset then hid an already-loaded image, and
// with no second load event it stayed invisible.)
export default function CardImage(props: Props) {
  const images = useCardImages();
  if (!images) {
    // The same box an image fills, with the card's name in it (hidden on thumbnails too small to read).
    return (
      <span className={`card-image card-image-${props.size} text-only ${props.className ?? ""}`} title={props.alt}>
        <span className="card-image-text">{props.alt}</span>
      </span>
    );
  }
  return <CardImageFor key={`${props.passcode}-${props.size}`} {...props} />;
}

function CardImageFor({ passcode, size, alt, className, eager }: Props) {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<"loading" | "loaded" | "failed">("loading");

  useEffect(() => {
    if (state !== "failed" || attempt >= MAX_RETRIES) return;
    // A miss on the bucket (production's first try) just means nobody has viewed this image yet: go to the
    // backend at once, which fills the bucket. Only the backend's own failures (e.g. YGOPRODeck down) wait.
    const delay = attempt === 0 && FROM_BUCKET ? 0 : 5000;
    const t = window.setTimeout(() => {
      setAttempt((a) => a + 1);
      setState("loading");
    }, delay);
    return () => window.clearTimeout(t);
  }, [state, attempt]);

  const giveUp = state === "failed" && attempt >= MAX_RETRIES;
  return (
    <span className={`card-image card-image-${size} ${state} ${className ?? ""}`}>
      {giveUp ? (
        <span className="card-image-missing">Image unavailable</span>
      ) : (
        <img
          // The retry count only changes the URL after a failure; successful loads keep the plain URL so caching works.
          key={attempt}
          src={attempt === 0 ? cardImageUrl(passcode, size) : cardImageRetryUrl(passcode, size, attempt)}
          alt={alt}
          loading={eager ? "eager" : "lazy"}
          // Board images decode the ordinary way: iPhone Safari left some async-decoded ones unpainted (YGO-236).
          decoding={eager ? "auto" : "async"}
          // Belt and braces: an image the browser already finished (e.g. from its cache) when the
          // element attaches counts as loaded even if we never see its load event.
          ref={(el) => {
            if (el?.complete && el.naturalWidth > 0) setState((s) => (s === "loading" ? "loaded" : s));
          }}
          onLoad={() => setState("loaded")}
          onError={() => setState("failed")}
        />
      )}
    </span>
  );
}
