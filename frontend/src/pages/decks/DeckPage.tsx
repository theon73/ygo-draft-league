import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { ApiError } from "../../api/client";
import { deckApi, folderPath, kindOfType, total, type DeckEntry, type DeckFolder, type DeckView, type Kind } from "../../api/decks";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { Loading } from "../../components/Feedback";
import DeckBreakdown from "../gauntlet/DeckBreakdown";
import { ago, Menu } from "./DeckDialogs";
import { useDeckActions } from "./useDeckActions";

// One deck (YGO-128): its cards by section (Main, Extra, Side), the Main Deck grouped into monsters, spells and traps,
// and what you can do with it: download the .ydk, read or copy it as text, rename, duplicate, change the cover, move,
// delete. Adding and removing cards comes with the editor (next).

const KIND_TITLE: Record<Kind, string> = { MONSTER: "Monsters", SPELL: "Spells", TRAP: "Traps" };

export default function DeckPage() {
  const { deckId } = useParams();
  const navigate = useNavigate();
  const [deck, setDeck] = useState<DeckView | null>(null);
  const [folders, setFolders] = useState<DeckFolder[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [missing, setMissing] = useState(false);

  const load = useCallback(() => {
    if (!deckId) return;
    Promise.all([deckApi.get(deckId), deckApi.library()])
      .then(([d, lib]) => { setDeck(d); setFolders(lib.folders); setError(null); })
      .catch((e: Error) => { if (e instanceof ApiError && e.status === 404) setMissing(true); else setError(e.message); });
  }, [deckId]);
  useEffect(() => { setDeck(null); setMissing(false); load(); }, [load]);

  const actions = useDeckActions({ folders, changed: load, onOpenCopy: (id) => navigate(`/decks/${id}`) });

  if (missing) {
    return <div className="page"><h1>Deck not found</h1><p>It may have been deleted. <Link to="/decks">Your decks</Link> · <Link to="/decks?view=deleted">Recently deleted</Link></p></div>;
  }
  if (error) return <div className="page"><p className="bad">Couldn't load the deck ({error})</p></div>;
  if (!deck) return <div className="page"><Loading what="the deck" /></div>;

  const path = folderPath(folders, deck.folderId);
  const ref = { id: deck.id, name: deck.name, folderId: deck.folderId };
  const monsters = deck.main.filter((e) => kindOfType(e.card.cardType) === "MONSTER")
    .flatMap((e) => Array.from({ length: e.copies }, () => e.card));

  return (
    <div className="page deck-page">
      <nav className="crumbs small" aria-label="Breadcrumb">
        <Link to="/decks">Decks</Link>
        {path.map((f) => <span key={f.id}> › <Link to={`/decks?folder=${f.id}`}>{f.name}</Link></span>)}
      </nav>

      <header className="deck-header">
        <button type="button" className="deck-header-cover" onClick={() => void actions.cover(ref)} title="Change the cover">
          {deck.coverPasscode ? <CardImage passcode={deck.coverPasscode} size="art" alt="" /> : <span className="deck-cover-empty">No cards</span>}
        </button>
        <div className="deck-header-text">
          <h1>
            {deck.name}
            <button type="button" className="ghost sm" onClick={() => actions.rename(ref)}>Rename</button>
          </h1>
          <p className="muted">
            Main {total(deck.main)} · Extra {total(deck.extra)} · Side {total(deck.side)} · edited {ago(deck.updatedAt)}
          </p>
          <div className="deck-header-actions">
            <a className="button primary" href={deckApi.ydkUrl(deck.id)} download>Download .ydk</a>
            <button type="button" onClick={() => actions.textList(ref)}>View as text</button>
            <Menu label="More deck actions" items={[
              { label: "Duplicate", onClick: () => void actions.duplicate(ref) },
              { label: "Change cover", onClick: () => void actions.cover(ref) },
              { label: "Move to…", onClick: () => actions.move([ref]) },
              "divider",
              { label: "Delete", onClick: () => void actions.remove([ref], () => navigate(deck.folderId ? `/decks?folder=${deck.folderId}` : "/decks")), danger: true },
            ]} />
          </div>
        </div>
      </header>

      <DeckSection title="Main Deck" entries={deck.main} grouped />
      {deck.extra.length > 0 && <DeckSection title="Extra Deck" entries={deck.extra} />}
      {deck.side.length > 0 && <DeckSection title="Side Deck" entries={deck.side} grouped />}
      {monsters.length > 0 && <section className="panel"><DeckBreakdown monsters={monsters} /></section>}
      {actions.dialog}
    </div>
  );
}

function DeckSection({ title, entries, grouped = false }: { title: string; entries: DeckEntry[]; grouped?: boolean }) {
  const groups = grouped
    ? (["MONSTER", "SPELL", "TRAP"] as Kind[]).map((k) => ({ title: KIND_TITLE[k], entries: entries.filter((e) => kindOfType(e.card.cardType) === k) }))
      .filter((g) => g.entries.length > 0)
    : [{ title: null, entries }];
  return (
    <section className="panel deck-section">
      <h2>{title} <span className="muted">{total(entries)}</span></h2>
      {entries.length === 0 ? <p className="muted small">No cards.</p> : groups.map((g) => (
        <div key={g.title ?? "all"} className="deck-kind">
          {g.title && <h3>{g.title} <span className="muted">{total(g.entries)}</span></h3>}
          <ul className="deck-cards">
            {g.entries.map((e) => (
              <li key={`${e.card.cardId}:${e.passcode}`}>
                <CardPreview cardId={e.card.cardId}>
                  <span className="deck-card">
                    <CardImage passcode={e.passcode} size="small" alt={e.card.name} />
                    {e.copies > 1 && <span className="copies" aria-label={`${e.copies} copies`}>×{e.copies}</span>}
                  </span>
                </CardPreview>
                <span className="deck-card-name" title={e.card.name}>{e.card.name}</span>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}
