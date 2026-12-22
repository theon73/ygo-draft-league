import { useEffect, useState } from "react";
import { apiGet } from "../../api/client";
import { type BoardCard, ATTRIBUTES, RACES, bitNames } from "../../api/duel";
import CardImage, { cardImageUrl } from "../../components/CardImage";

// Tokens drawn as cards (YGO-146). A token printed as a card of its own (Sheep Token, Ojama Token: the card catalog has
// it) shows that card. The rest, most of them, get a grey token frame with the token's name and, in its art window, the
// artwork of the card that makes it (the backend's stand-in, see image.TokenStandIns). Sizes scale with the card's width (container query units), from a board thumbnail up to
// the preview, where the level, Type line and stats show too. The outer box sets the size and is the container; the
// frame inside draws everything (an element can't size its own padding by its own width).

// Which tokens have a printed card of their own: asked once per page load, shared by every duel screen part.
let ownCards: Set<number> | null = null;
let loading: Promise<void> | null = null;
const waiting = new Set<() => void>();

function loadOwnCards(): Promise<void> {
  loading ??= apiGet<number[]>("/card-images/tokens")
    .then((codes) => { ownCards = new Set(codes); })
    .catch(() => { ownCards = new Set(); })   // unknown: every token gets the frame
    .finally(() => waiting.forEach((f) => f()));
  return loading;
}

/** The token is a printed card of its own: show its picture as is. False until the list has loaded. */
export const hasOwnCard = (code: number): boolean => ownCards?.has(code) ?? false;

/** Loads the list (once) and re-renders the caller when it arrives: the duel screen calls it, so the board follows. */
export function useOwnTokenCards(): void {
  const [, rerender] = useState(0);
  useEffect(() => {
    if (ownCards) return;
    const done = () => rerender((n) => n + 1);
    waiting.add(done);
    void loadOwnCards();
    return () => { waiting.delete(done); };
  }, []);
}

/** A token without a printed card of its own: drawn with the token frame. */
export const drawnAsToken = (card: { code: number; type?: number } | null | undefined): boolean => isToken(card) && !hasOwnCard(card!.code);

/** The card type bit for a token. */
export const TYPE_TOKEN = 0x4000;

export const isToken = (card: { type?: number } | null | undefined): boolean => !!card && ((card.type ?? 0) & TYPE_TOKEN) !== 0;

type TokenInfo = Pick<BoardCard, "code" | "name"> & Partial<Pick<BoardCard, "level" | "race" | "attribute" | "attack" | "defense">>;

/** A token as a card. `detailed`: the preview's size, with the level, Type line and ATK/DEF. */
export function TokenFace({ card, detailed = false }: { card: TokenInfo; detailed?: boolean }) {
  const name = card.name ?? "Token";
  const race = card.race ? bitNames(RACES, card.race) : null;
  const attribute = card.attribute ? bitNames(ATTRIBUTES, card.attribute) : null;
  return (
    <span className={`token-card${detailed ? " detailed" : ""}`} role="img" aria-label={name}>
      <span className="token-frame">
      <span className="token-name">
        <span className="token-name-text">{name}</span>
        {detailed && attribute && <span className="token-attribute">{attribute}</span>}
      </span>
      {detailed && !!card.level && <span className="token-level" aria-label={`Level ${card.level}`}>{"★".repeat(Math.min(12, card.level))}</span>}
      <span className="token-art"><CardImage passcode={card.code} size="art" alt="" eager /></span>
      {detailed && (
        <span className="token-text">
          <span className="token-type">[{race ? `${race} / ` : ""}Token]</span>
          {card.attack !== undefined && (
            <span className="token-stats">ATK/{card.attack < 0 ? "?" : card.attack} DEF/{(card.defense ?? 0) < 0 ? "?" : card.defense}</span>
          )}
        </span>
      )}
      </span>
    </span>
  );
}

/** The same card for a flying copy in the animations, which builds plain elements (no React). */
export function tokenElement(code: number, name: string | undefined): HTMLElement {
  const card = document.createElement("span");
  card.className = "token-card duel-ghost-face";
  const title = document.createElement("span");
  title.className = "token-name";
  const text = document.createElement("span");
  text.className = "token-name-text";
  text.textContent = name ?? "Token";
  title.append(text);
  const art = document.createElement("span");
  art.className = "token-art";
  const img = document.createElement("img");
  img.src = cardImageUrl(code, "art");
  img.alt = "";
  art.append(img);
  const frame = document.createElement("span");
  frame.className = "token-frame";
  frame.append(title, art);
  card.append(frame);
  return card;
}
