import { useEffect, useState, type ReactNode } from "react";
import type { CardDetail } from "../../../api/client";
import type { DeckCard } from "../../../api/decks";
import CardImage from "../../../components/CardImage";
import { cardDetail } from "../../../components/CardPreview";
import { cardStats } from "../../../components/cardStats";
import { Loading } from "../../../components/Feedback";
import { statusLabel } from "../../explore/banStatus";
import { fmtDay } from "../../explore/Explore";
import { holding, home, maxCopies, placesOf, releasedBy, SECTION_TITLE, type CheckRules, type DeckList, type Limits, type Section } from "./deckState";

// The editor's card panel (YGO-129): the card last clicked stays here (one you point at shows meanwhile, until the mouse
// comes into the panel), or with nothing clicked the card last pointed at, as on the duel screen, with its text,
// how many copies the deck has and where, and buttons to add or take out a copy. On narrower screens it's a sheet at the
// bottom of the screen, opened by tapping a card. A card with several artworks shows them (YGO-136): pick one to switch a
// deck entry to it, or to add a search result in it.

export interface Focus { card: DeckCard; passcode: number; section: Section | null }

export default function CardPanel({ tabs, focus, list, limits, rules, listName, sheet, readOnly = false, coverPasscode, aceCard, onAdd, onRemove, onArt, onCover, onAce, onClose, onCollapse, onEnter }: {
  tabs?: ReactNode;   // the side panel's Card | Stats tabs (YGO-258), in place of the "Card" heading
  focus: Focus | null;
  list: DeckList;
  limits: Limits;
  rules: CheckRules;          // the checked list and cutoff (YGO-130)
  listName: string | null;
  sheet: boolean;   // shown as the bottom sheet (narrow screens) rather than the column
  readOnly?: boolean;   // YGO-227: a deck you can only look at: no add, remove, artwork or cover
  onAdd: (card: DeckCard, passcode: number, side: boolean) => void;
  onRemove: (section: Section, card: DeckCard, passcode: number) => void;
  coverPasscode: number | null;   // the deck's chosen cover, if any
  aceCard: number | null;         // the deck's ace (YGO-243), by card id, if it has one
  onArt: (passcode: number) => void;
  onCover: (card: DeckCard, passcode: number) => void;
  onAce: (card: DeckCard, passcode: number | null) => void;   // null: the deck has no ace
  onClose: () => void;
  onCollapse?: () => void;   // fold the panel away (wide screens)
  onEnter?: () => void;      // the mouse came into the panel: show the clicked card again
}) {
  const [detail, setDetail] = useState<CardDetail | null>(null);
  const cardId = focus?.card.cardId;
  useEffect(() => {
    if (cardId === undefined) return;
    let live = true;
    setDetail(null);
    cardDetail(cardId).then((d) => live && setDetail(d), () => {});
    return () => { live = false; };
  }, [cardId]);

  const head = onCollapse && (
    <div className="panel-head">
      {tabs ?? <h2>Card</h2>}
      <button type="button" className="ghost sm" onClick={onCollapse} title="Hide this panel" aria-label="Hide the card and stats panel">»</button>
    </div>
  );

  if (!focus) {
    return (
      <aside className="editor-card-panel idle" onMouseEnter={onEnter}>
        {head}
        <p className="muted small">Point at a card to read it here.</p>
        <Shortcuts />
      </aside>
    );
  }
  const { card, passcode } = focus;
  const places = placesOf(list, card.cardId);
  const total = places.main + places.extra + places.side;
  const status = rules.statuses.get(card.cardId);
  const max = maxCopies(rules, card.cardId, limits);
  const late = !releasedBy(card, rules.cutoff);
  // A season deck (YGO-133): where the card stands in the season.
  const season = rules.season ?? null;
  const h = season ? holding(season, card.cardId) : null;
  const why = season?.limits.get(card.cardId)?.why;
  const standing = !season || !h ? null
    : h === "outside" ? <span className="bad">Not in the league's pool</span>
    : h === "mine" ? <span className="good">On your roster</span>
    : h === "other" ? <span className="bad">On {season.others.get(card.cardId)}'s roster</span>
    : season.mine ? <span className="holder-free-text">A free agent: claim it to play it in league matches</span>
    : <span className="muted">Nobody holds it</span>;
  const deckSection = home(card);
  const inSection = (s: Section) => list[s].some((e) => e.card.cardId === card.cardId && e.passcode === passcode);
  // Every artwork: the card's details have them all (a search result's card carries only its first).
  const arts = detail?.id === card.cardId && detail.passcodes.length ? detail.passcodes : card.passcodes;
  const entry = focus.section ? list[focus.section].find((e) => e.card.cardId === card.cardId && e.passcode === passcode) : undefined;
  const artHint = entry
    ? `Pick one for ${entry.copies === 1 ? "this copy" : `these ${entry.copies} copies`} in the ${SECTION_TITLE[focus.section!]}`
    : "Pick one to add the card in it";

  return (
    <aside className={`editor-card-panel${sheet ? " sheet" : ""}`} aria-label={card.name} onMouseEnter={onEnter}>
      {sheet ? <button type="button" className="ghost sm sheet-close" onClick={onClose} aria-label="Close">✕</button> : head}
      <CardImage passcode={passcode} size="full" alt={card.name} />
      <div className="card-panel-text">
        <p className="popover-name">{card.name}</p>
        <p className="muted popover-stats">{card.cardType} · {cardStats(card)}{detail?.archetype ? ` · ${detail.archetype}` : ""}</p>
        {(status || late) && (
          <p className="card-panel-status small">
            {status && <><span className={`badge ban-${status.toLowerCase()}`}>{statusLabel[status]}</span>{listName && <span className="muted"> on {listName}</span>}</>}
            {late && <span className="bad">{status ? " · " : ""}{card.tcgDate ? `Released ${fmtDay(card.tcgDate)}, after ${fmtDay(rules.cutoff!)}` : "Never released in the TCG"}</span>}
          </p>
        )}
        {standing && (
          <p className="card-panel-status small">
            {standing}
            {why === "SOFT_BANNED" && <span className="bad"> · soft-banned</span>}
            {why === "LEAGUE_LIMIT" && <span className="muted"> · league limit {max}</span>}
          </p>
        )}
        <p className={`card-panel-count${total > max ? " bad" : ""}`}>
          {total === 0 ? "Not in the deck" : (
            <>In the deck: {(["main", "extra", "side"] as Section[]).filter((s) => places[s] > 0)
              .map((s) => `${places[s]} ${SECTION_TITLE[s].replace(" Deck", "")}`).join(" · ")} ({total} of {max})</>
          )}
        </p>
        {!readOnly && <div className="card-panel-actions">
          <button type="button" className="primary sm" onClick={() => onAdd(card, passcode, false)}>+ {SECTION_TITLE[deckSection]}</button>
          <button type="button" className="sm" onClick={() => onAdd(card, passcode, true)}>+ Side</button>
          {inSection(deckSection) && <button type="button" className="sm" onClick={() => onRemove(deckSection, card, passcode)}>− {SECTION_TITLE[deckSection].replace(" Deck", "")}</button>}
          {inSection("side") && <button type="button" className="sm" onClick={() => onRemove("side", card, passcode)}>− Side</button>}
          {coverPasscode !== passcode
            ? <button type="button" className="ghost sm" onClick={() => onCover(card, passcode)} title="Make this card, in this artwork, the deck's cover">Use as cover</button>
            : <span className="muted small card-panel-cover">The cover</span>}
          {/* YGO-243: a monster can be the deck's ace, announced the first time it's summoned in a duel. */}
          {card.cardType.includes("Monster") && (aceCard !== card.cardId
            ? <button type="button" className="ghost sm" onClick={() => onAce(card, passcode)}
                      title="Make this monster the deck's ace: the first time you summon it in a duel, it is announced across the board">Make it the ace</button>
            : <>
                <span className="muted small card-panel-cover">The ace</span>
                <button type="button" className="ghost sm" onClick={() => onAce(card, null)} title="The deck has no ace: no intro in duels">No ace</button>
              </>)}
        </div>}
        {!readOnly && arts.length > 1 && (
          <div className="card-panel-arts">
            <p className="muted small">Artworks · {artHint}</p>
            <div className="card-panel-arts-list" role="radiogroup" aria-label={`${card.name} artworks`}>
              {arts.map((p, i) => (
                <button key={p} type="button" role="radio" aria-checked={p === passcode} className={p === passcode ? "on" : undefined}
                        onClick={() => onArt(p)} aria-label={`Artwork ${i + 1}`} title={`Artwork ${i + 1}`}>
                  <CardImage passcode={p} size="small" alt="" />
                </button>
              ))}
            </div>
          </div>
        )}
        {!detail ? <Loading /> : <p className="popover-text">{detail.description}</p>}
      </div>
      {!sheet && !readOnly && <Shortcuts />}
    </aside>
  );
}

function Shortcuts() {
  return (
    <details className="editor-shortcuts">
      <summary className="muted small">Keyboard shortcuts</summary>
      <dl className="small">
        <dt>Click a deck card</dt><dd>select it</dd>
        <dt>+ / −</dt><dd>one more / one fewer</dd>
        <dt>Delete</dt><dd>take every copy out</dd>
        <dt>S</dt><dd>move one copy to or from the Side Deck</dd>
        <dt>Ctrl+Z / Ctrl+Shift+Z</dt><dd>undo / redo (⌘ on a Mac)</dd>
        <dt>Shift-click a result</dt><dd>add it to the Side Deck</dd>
      </dl>
    </details>
  );
}
