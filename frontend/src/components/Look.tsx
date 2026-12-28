import { type CSSProperties, createContext, useContext, useEffect, useState, type HTMLAttributes } from "react";
import type { LookView, SeatLooks } from "../api/cosmetics";
import { cardImageRetryUrl, cardImageUrl, useCardImages } from "./CardImage";
import { DESIGN_LABELS, DesignArt } from "./LookDesigns";

export { DESIGN_LABELS };

// Card sleeves and duel mats (YGO-279, docs/cosmetics.md). A look fills the box it's put in: an upload as it was cut,
// a card's artwork filling it, cut where its player framed it (Theo, 2026-12-27), or a design (LookDesigns.tsx) in the
// site's purples with its player's colour. No look is the standard one: nothing drawn, the box shows its own.


/**
 * A card's art for a look. Production serves card art from its own bucket, which holds only what's been asked for
 * before; a picture it doesn't have yet comes from the backend, which fills the bucket (as CardImage retries). A CSS
 * background can't retry, so the bucket is tried once per card, here, and every back with that art uses the answer.
 */
const coverUrls = new Map<number, Promise<string>>();
function coverUrl(passcode: number): Promise<string> {
  let url = coverUrls.get(passcode);
  if (!url) {
    url = new Promise((resolve) => {
      const first = cardImageUrl(passcode, "cover");
      const probe = new Image();
      probe.onload = () => resolve(first);
      probe.onerror = () => resolve(cardImageRetryUrl(passcode, "cover", 1));
      probe.src = first;
    });
    coverUrls.set(passcode, url);
  }
  return url;
}

function useCoverUrl(passcode: number | null | undefined): string | null {
  const [url, setUrl] = useState<{ passcode: number; url: string } | null>(null);
  useEffect(() => {
    if (!passcode) return;
    let live = true;
    void coverUrl(passcode).then((u) => live && setUrl({ passcode, url: u }));
    return () => { live = false; };
  }, [passcode]);
  return url && url.passcode === passcode ? url.url : null;
}

/** A card's art for a look: the bucket's picture or the backend's (as `coverUrl` found). */
export function useCardArt(passcode: number | null | undefined): string | null {
  return useCoverUrl(passcode);
}

/** `wide`: the mat's shape (its designs are drawn for it); else a sleeve's. */
export function LookFill({ look, className = "", wide = false }: { look: LookView | null | undefined; className?: string; wide?: boolean }) {
  const images = useCardImages();
  const cover = useCoverUrl(look?.kind === "card" && images ? look.passcode : null);
  if (!look) return null;
  if (look.kind === "upload" && look.url) {
    return <span className={`look-fill look-upload ${className}`} style={{ backgroundImage: `url(${look.url})` }} aria-hidden="true" />;
  }
  if (look.kind === "card" && look.passcode) {
    // Text-only mode (YGO-88) loads no card art: the standard look then.
    if (!images) return null;
    // Framed: the art at the size that makes the cut's width the box's, moved so the cut's corner is the box's (translate
    // goes by the picture's own size, so this needs neither's pixels). Unframed: the middle, as large as fits.
    const f = look.frame;
    return (
      <span className={`look-fill look-card ${className}`} aria-hidden="true">
        {cover && (f
          ? <img src={cover} alt="" draggable={false} className="look-card-framed"
                 style={{ width: `${100 / f.w}%`, transform: `translate(${-f.x * 100}%, ${-f.y * 100}%)` }} />
          : <img src={cover} alt="" draggable={false} className="look-card-whole" />)}
      </span>
    );
  }
  if (look.kind === "design" && look.design && DESIGN_LABELS[look.design]) {
    return <span className={`look-fill look-design ${className}`} aria-hidden="true"><DesignArt name={look.design} wide={wide} /></span>;
  }
  return null;
}

/**
 * The looks of a duel's two seats, as this viewer sees them (pages/duel/looks.ts: a reported upload or the "standard
 * look only" setting already put back to null). `me`: the seat at the bottom, whose colour is "yours".
 */
export interface Looks { seats: [SeatLooks | null, SeatLooks | null]; me: number }
export const LooksContext = createContext<Looks>({ seats: [null, null], me: 0 });

/**
 * A card back (YGO-279): in its owner's sleeve when they chose one. `seat` is whose card it is (its owner, else its
 * controller); none, or `mine` for your own when the seat isn't to hand, else the standard back.
 */
export function CardBack({ seat, mine, className = "", style, ...rest }: { seat?: number; mine?: boolean; className?: string }
  & Omit<HTMLAttributes<HTMLSpanElement>, "className">) {
  const looks = useContext(LooksContext);
  const images = useCardImages();
  const whose = seat ?? (mine ? looks.me : undefined);
  const chosen = whose === undefined ? null : looks.seats[whose]?.sleeve ?? null;
  const sleeve = chosen?.kind === "card" && !images ? null : chosen;
  // YGO-280: the border in the player's colour, on any back of theirs (the standard one too).
  const edge = whose === undefined ? null : looks.seats[whose]?.sleeveColour ?? null;
  return (
    <span className={`duel-card-back ${className} ${sleeve ? `sleeved ${whose === looks.me ? "look-mine" : "look-theirs"}` : ""}`}
          data-seat={sleeve || edge ? whose : undefined}
          style={edge ? { ...style, "--card-back-edge": edge } as CSSProperties : style} {...rest}>
      {sleeve && <LookFill look={sleeve} />}
    </span>
  );
}

/** The seat a card back belongs to: whose card it is (YGO-254), else who holds it. */
export function backSeat(card: { owner?: number; controller: number }): number {
  return card.owner ?? card.controller;
}
