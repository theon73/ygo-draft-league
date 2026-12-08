import type { CatalogCard, CatalogPage, PoolFacets } from "../../../api/client";
import type { DeckCard } from "../../../api/decks";
import CardImage from "../../../components/CardImage";
import { cardStats } from "../../../components/cardStats";
import { Loading } from "../../../components/Feedback";
import { useApi } from "../../../hooks/useApi";
import PoolFilters from "../../leagues/PoolFilters";
import { poolQueryString } from "../../leagues/poolQuery";
import { usePoolParams } from "../../leagues/usePoolParams";
import { copiesOf, type DeckList, type Limits } from "./deckState";

// The editor's left column (YGO-129): the whole catalog, searched as you type with the Cards page's filters, a page at a
// time from the server. Click a card to add a copy to the deck, shift-click (or "Side") for the Side Deck, or drag it
// onto a section. Cards dragged out of the deck and dropped here are taken out. The search lives in the URL like the
// Cards page's, so reloading keeps it.

const PAGE_SIZE = 40;

/** A catalog row as the deck's card type (the catalog sends one artwork; the editor uses the card's first). */
export function deckCard(c: CatalogCard): DeckCard {
  return {
    cardId: c.cardId, name: c.name, cardType: c.cardType, frameType: "", race: c.race, attribute: c.attribute, level: c.level,
    rank: c.rank, linkRating: c.linkRating, atk: c.atk, def: c.def, passcodes: [c.passcode],
  };
}

export default function SearchPanel({ list, limits, onAdd, onFocus, onDragCard, onDropOut, dropping, onCollapse }: {
  list: DeckList;
  limits: Limits;
  onAdd: (card: DeckCard, side: boolean) => void;
  onFocus: (card: DeckCard, open: boolean) => void;   // open: show the card panel (a tap on phones)
  onDragCard: (card: DeckCard | null) => void;
  onDropOut: () => void;                                // a deck card dropped here
  dropping: boolean;                                    // a deck card is being dragged
  onCollapse?: () => void;                              // fold the panel away (wide screens)
}) {
  const { params, setParam, setParams, setList, clearFilters } = usePoolParams();
  const page = Number(params.get("page") ?? 0);
  const facets = useApi<PoolFacets>("/explore/catalog/facets");
  const cards = useApi<CatalogPage>(`/explore/catalog?${poolQueryString(params, page, PAGE_SIZE)}`);
  const c = cards.data;
  const lastPage = c ? Math.max(0, Math.ceil(c.total / c.pageSize) - 1) : 0;

  return (
    <section className={`editor-search${dropping ? " drop-out" : ""}`} aria-label="Add cards"
             onDragOver={(e) => { if (dropping) { e.preventDefault(); e.dataTransfer.dropEffect = "move"; } }}
             onDrop={(e) => { if (dropping) { e.preventDefault(); onDropOut(); } }}>
      {onCollapse && (
        <div className="panel-head">
          <h2>Add cards</h2>
          <button type="button" className="ghost sm" onClick={onCollapse} title="Hide the card search" aria-label="Hide the card search">«</button>
        </div>
      )}
      <PoolFilters live params={params} setOne={setParam} setSome={setParams} setList={setList} clear={clearFilters}
                   facets={facets.data} hasBanList={false} />
      {dropping && <p className="drop-out-note">Drop here to take it out of the deck</p>}
      {cards.error && <p className="bad small">Couldn't load cards ({cards.error})</p>}
      {!c ? <Loading /> : c.items.length === 0 ? <p className="muted small">No cards match.</p> : (
        <>
          <p className="muted small editor-search-count">
            {c.total.toLocaleString()} card{c.total === 1 ? "" : "s"}
            <span className="hint-mouse"> · click to add, shift-click for the Side Deck, or drag</span>
            <span className="hint-touch"> · tap to add, or Side for the Side Deck</span>
          </p>
          <ul className="editor-results">
            {c.items.map((item) => {
              const card = deckCard(item);
              const n = copiesOf(list, card.cardId);
              return (
                <li key={card.cardId} draggable
                    onDragStart={(e) => { e.dataTransfer.effectAllowed = "copy"; e.dataTransfer.setData("text/plain", card.name); onDragCard(card); }}
                    onDragEnd={() => onDragCard(null)}
                    onMouseEnter={() => onFocus(card, false)}>
                  <button type="button" className="result-main" title={`Add ${card.name} (shift-click: Side Deck)`}
                          onClick={(e) => onAdd(card, e.shiftKey)}>
                    <CardImage passcode={item.passcode} size="small" alt="" />
                    <span className="result-text">
                      <span className="result-name">{card.name}</span>
                      <span className="muted small">{cardStats(item)}</span>
                    </span>
                  </button>
                  <span className="result-side">
                    {n > 0 && <span className={`in-deck${n >= limits.copies ? " at-limit" : ""}`} title="Copies in the deck">{n}/{limits.copies}</span>}
                    <button type="button" className="ghost sm" onClick={() => onAdd(card, true)} aria-label={`Add ${card.name} to the Side Deck`}>Side</button>
                    <button type="button" className="ghost sm info" onClick={() => onFocus(card, true)} aria-label={`About ${card.name}`}>i</button>
                  </span>
                </li>
              );
            })}
          </ul>
          {c.total > c.pageSize && (
            <p className="pager">
              <button disabled={page === 0} onClick={() => setParam("page", String(page - 1))}>Previous</button>
              <span className="muted">Page {page + 1} of {lastPage + 1}</span>
              <button disabled={page >= lastPage} onClick={() => setParam("page", String(page + 1))}>Next</button>
            </p>
          )}
        </>
      )}
    </section>
  );
}
