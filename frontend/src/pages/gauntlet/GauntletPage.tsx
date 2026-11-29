import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  ApiError, apiGet, apiPost, type CardKind, type CatalogCard, type GauntletDeck, type GauntletOffer, type GauntletPackageOption,
  type GauntletView, type SynergyChip,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { cardStats } from "../../components/cardStats";
import { Loading, useConfirm, useToast } from "../../components/Feedback";
import PlayerAvatar from "../../components/PlayerAvatar";
import InfoTip from "../../components/InfoTip";
import { useApi } from "../../hooks/useApi";
import { fmtDay } from "../explore/Explore";
import { statusLabel } from "../explore/banStatus";
import { copyText } from "../leagues/InviteList";

const KIND_LABEL: Record<CardKind, string> = { MONSTER: "Monster", SPELL: "Spell", TRAP: "Trap" };

// Card value tiers (YGO-44), shown as coloured borders like rarity. Rated within each kind of card.
const TIER_LABEL: Record<number, string> = {
  6: "Forbidden in this format", 5: "Limited in this format", 4: "Semi-Limited in this format",
  3: "Strong", 2: "Playable", 1: "Filler",
};
const tierClass = (tier?: number | null) => (tier ? ` tier-${tier}` : "");

function TierLegend() {
  return (
    <span className="tier-legend">
      {[6, 5, 4, 3, 2, 1].map((t) => <span key={t}><span className={`tier-dot tier-${t}`} />{t} {TIER_LABEL[t]}</span>)}
    </span>
  );
}

/** A card's kind from its catalog type ("Spell Card", "Effect Monster", ...). */
export function kindOf(c: CatalogCard): CardKind {
  if (c.cardType.startsWith("Spell")) return "SPELL";
  if (c.cardType.startsWith("Trap")) return "TRAP";
  return "MONSTER";
}

export const gauntletInviteLink = (code: string) => `${window.location.origin}/gauntlet-invite/${code}`;

// One Gauntlet (YGO-43). The main column is your draft: the offer on the table (three cards with
// their text; take one, or press 1-3), or your finished deck with its .ydk download. The side
// column has the players (progress always, cards when picks are visible) and the deck you're
// looking at: yours by default, or another player's.
export default function GauntletPage() {
  const { id = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const view = useApi<GauntletView>(user ? `/gauntlets/${id}` : null, user?.identity);
  const g = view.data;

  // The offer isn't fetched with useApi: picking replaces it with the one the POST returns.
  const [offer, setOffer] = useState<GauntletOffer | null | undefined>(undefined);   // undefined: loading; null: none
  const [offerError, setOfferError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [viewing, setViewing] = useState<string | null>(null);   // a player id; null: your own deck
  const [deckVersion, setDeckVersion] = useState(0);
  const confirm = useConfirm();
  const toast = useToast();

  const loadOffer = () => {
    setOfferError(null);
    fetch(`/api/gauntlets/${id}/offer`, { credentials: "include" })
      .then(async (res) => {
        if (res.status === 204) return setOffer(null);
        if (!res.ok) throw new ApiError(res.status, `${res.status} ${res.statusText}`);
        setOffer((await res.json()) as GauntletOffer);
      })
      .catch((e: Error) => setOfferError(e.message));
  };
  useEffect(() => {
    if (user && g) loadOffer();
  }, [user?.identity, g?.id]);   // eslint-disable-line react-hooks/exhaustive-deps

  const take = async (card: CatalogCard) => {
    if (!offer || busy) return;
    setBusy(true);
    try {
      const res = await apiPost<{ offer: GauntletOffer | null }>(`/gauntlets/${id}/picks`, { pickNumber: offer.pickNumber, cardId: card.cardId });
      setOffer(res.offer);
      setDeckVersion((v) => v + 1);
      view.reload();   // your progress in the players list
      if (!res.offer) toast("Your deck is complete.");
    } catch (e) {
      toast((e as Error).message, "bad");
      loadOffer();   // e.g. picked in another tab: show what's on the table now
    } finally {
      setBusy(false);
    }
  };

  const choosePackage = async (option: GauntletPackageOption) => {
    if (!offer?.packages || busy) return;
    setBusy(true);
    try {
      const res = await apiPost<{ offer: GauntletOffer | null }>(`/gauntlets/${id}/package`, { name: option.name });
      setOffer(res.offer);
      setDeckVersion((v) => v + 1);
      view.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
      loadOffer();
    } finally {
      setBusy(false);
    }
  };

  // Other players' progress: refetch every 20 s while the tab is visible (no live push yet).
  const { reload } = view;
  useEffect(() => {
    if (!user || g?.status !== "OPEN") return;
    const timer = window.setInterval(() => { if (document.visibilityState === "visible") reload(); }, 20_000);
    return () => window.clearInterval(timer);
  }, [user, g?.status, reload]);

  // Keys 1, 2, 3 take the first, second or third card (or package).
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!offer || busy || e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      const n = Number(e.key);
      if (offer.packages) {
        if (n >= 1 && n <= offer.packages.length) void choosePackage(offer.packages[n - 1]);
      } else if (n >= 1 && n <= offer.cards.length) {
        void take(offer.cards[n - 1]);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  if (!session) return <Loading />;
  if (!user) return <section><h2>Gauntlet</h2><p>Sign in to see this Gauntlet.</p></section>;
  if (view.status === 404) {
    return <section><h2>Gauntlet not found</h2><p>It doesn't exist, or you haven't joined it. Ask a player for its invite link.</p></section>;
  }
  if (view.error) return <p className="bad">Couldn't load the Gauntlet ({view.error})</p>;
  if (!g) return <Loading />;

  const me = g.you;
  const ended = g.status === "ENDED";
  const viewedPlayer = g.players.find((p) => p.playerId === (viewing ?? me?.playerId));
  const canSee = (playerId: string) => playerId === me?.playerId || g.picksVisible;

  const deckPanel = (className: string) => viewedPlayer && canSee(viewedPlayer.playerId) && (
    <DeckPanel gauntletId={g.id} playerId={viewedPlayer.playerId} title={viewedPlayer.you ? "Your deck" : `${viewedPlayer.name}'s deck`}
               version={deckVersion} className={className} />
  );

  const end = async () => {
    const unfinished = g.players.filter((p) => !p.finished).length;
    if (!(await confirm({
      title: "End the drafting?",
      message: <>Joining closes and everyone's picks are revealed.{unfinished > 0 && <> {unfinished} {unfinished === 1 ? "player hasn't" : "players haven't"} finished; their decks stay as they are.</>}</>,
      confirmLabel: "End drafting", danger: true,
    }))) return;
    try {
      await apiPost(`/gauntlets/${id}/end`);
      view.reload();
      loadOffer();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  return (
    <section className="gauntlet">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <div className="section-head page-head">
        <h1>{g.name}</h1>
        {g.youOwn && !ended && <button className="ghost" onClick={() => void end()}>End drafting</button>}
      </div>
      <div className="pill-row">
        <span className="pill">{g.format.banList ?? "No ban list"}</span>
        <span className="pill">Cards to {fmtDay(g.format.tcgCutoff)}</span>
        <span className="pill">{g.settings.deckSize} picks · {g.settings.balanced
          ? `${g.settings.proportions.monsters} / ${g.settings.proportions.spells} / ${g.settings.proportions.traps}`
          : "random"}</span>
        <span className="pill">{g.settings.picksPublic ? "Picks public" : "Picks private until the end"}</span>
        {g.settings.packages && <span className="pill">Starts with a package</span>}
        {g.settings.synergy && <span className="pill">Synergy ×{g.settings.synergyWeight}</span>}
        {ended && <span className="pill status-COMPLETE">Ended</span>}
      </div>

      {g.joinCode && (
        <p className="invite-line small">
          <button className="sm" onClick={() => void copyText(gauntletInviteLink(g.joinCode!)).then(() => toast("Invite link copied."))}>Copy invite link</button>
        </p>
      )}

      <div className="gauntlet-layout">
        <div className="gauntlet-draft">
          {offerError ? <p className="bad">Couldn't load your offer ({offerError})</p>
            : offer === undefined ? <Loading />
            : offer?.packages ? <PackageChoice offer={offer} busy={busy} onChoose={(o) => void choosePackage(o)} />
            : offer ? <Offer offer={offer} busy={busy} onTake={(c) => void take(c)} />
            : <Done gauntlet={g} />}
          {/* Not drafting: the deck gets the main column's width. */}
          {offer === null && deckPanel("wide")}
        </div>

        <aside className="gauntlet-side">
          <section className="panel">
            <h3>Players <span className="muted">{g.players.length}</span>
              {!g.picksVisible && <InfoTip>Other players' cards are hidden until the drafting ends; you see how far along they are.</InfoTip>}
            </h3>
            <ul className="gauntlet-players">
              {g.players.map((p) => (
                <li key={p.playerId} className={p.playerId === viewedPlayer?.playerId ? "active" : undefined}>
                  <PlayerAvatar name={p.name} passcode={p.avatarPasscode} size="sm" />
                  <span className="who">{p.name}{p.you && <span className="muted"> (you)</span>}</span>
                  <span className="muted small">{p.finished ? "✓ done" : `${p.picks}/${g.settings.deckSize}`}</span>
                  {canSee(p.playerId) && p.picks > 0 && p.playerId !== viewedPlayer?.playerId && (
                    <button className="link small" onClick={() => setViewing(p.you ? null : p.playerId)}>Deck</button>
                  )}
                </li>
              ))}
            </ul>
          </section>
          {offer !== null && deckPanel("")}
        </aside>
      </div>
    </section>
  );
}

function Offer({ offer, busy, onTake }: { offer: GauntletOffer; busy: boolean; onTake: (c: CatalogCard) => void }) {
  return (
    <section className="offer">
      <div className="offer-head">
        <h2>Pick {offer.pickNumber} <span className="muted">of {offer.deckSize}</span></h2>
        {offer.kind && <span className="pill accent">{KIND_LABEL[offer.kind]}</span>}
        <InfoTip>
          Take one card; it joins your deck. Keys 1–{offer.cards.length} take the first to last card.
          Borders show each card's value tier, compared with cards of the same kind: <TierLegend />
        </InfoTip>
      </div>
      <div className="progress" aria-hidden="true"><span style={{ width: `${(100 * (offer.pickNumber - 1)) / offer.deckSize}%` }} /></div>
      <ol className="offer-cards">
        {offer.cards.map((c, i) => (
          <li key={c.cardId}>
            <CardImage passcode={c.passcode} size="full" alt={c.name} className={`offer-art${tierClass(offer.tiers[String(c.cardId)])}`} />
            <div className="offer-body">
              <div className="offer-name">
                {c.name}
                {offer.tiers[String(c.cardId)] && (
                  <span className={`tier-label${tierClass(offer.tiers[String(c.cardId)])}`} title={TIER_LABEL[offer.tiers[String(c.cardId)]]}>
                    Tier {offer.tiers[String(c.cardId)]}
                  </span>
                )}
              </div>
              <div className="muted small">{cardStats(c)}</div>
              {c.banStatus && <span className={`badge ban-${c.banStatus.toLowerCase()}`}>{statusLabel[c.banStatus]}</span>}
              <SynergyChips chips={offer.synergy[String(c.cardId)]} />
              <p className="offer-text">{offer.texts[String(c.cardId)]}</p>
              <button className="primary" disabled={busy} onClick={() => onTake(c)}>Take <kbd>{i + 1}</kbd></button>
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}

// The opening pick (YGO-44): three packages of 5 cards, each a different plan of similar strength.
function PackageChoice({ offer, busy, onChoose }: { offer: GauntletOffer; busy: boolean; onChoose: (o: GauntletPackageOption) => void }) {
  return (
    <section className="offer">
      <div className="offer-head">
        <h2>Choose a package <span className="muted">picks 1–5 of {offer.deckSize}</span></h2>
        <InfoTip>
          Your first five cards come as a package: a small plan to build around. Cards that only work together (Exodia's
          pieces, rituals and their spells, cards that need one specific card) only ever come in packages. Keys 1–3 choose.
          The rest of the draft fills in around it. <TierLegend />
        </InfoTip>
      </div>
      <ol className="package-options">
        {offer.packages!.map((o, i) => (
          <li key={o.name}>
            <div className="package-head">
              <span className="package-name">{o.name}</span>
              <span className="pill">{o.strategy}</span>
            </div>
            <p className="muted small package-why">{o.why}</p>
            <ul className="package-cards">
              {o.cards.map((c, j) => (
                <li key={j}>
                  <CardPreview cardId={c.cardId}>
                    <CardImage passcode={c.passcode} size="small" alt="" className={`package-thumb${tierClass(o.tiers[String(c.cardId)])}`} />
                  </CardPreview>
                  <span className="deck-name" title={c.name}>{c.name}</span>
                </li>
              ))}
            </ul>
            {o.score !== null && <div className="deck-score package-score">Score {o.score.toFixed(1)}</div>}
            <button className="primary" disabled={busy} onClick={() => onChoose(o)}>Choose <kbd>{i + 1}</kbd></button>
          </li>
        ))}
      </ol>
    </section>
  );
}

// Why a card fits what you've drafted: short chips, with the reasons behind one ⓘ.
function SynergyChips({ chips }: { chips?: SynergyChip[] }) {
  if (!chips?.length) return null;
  return (
    <div className="synergy-chips">
      {chips.map((c, i) => <span key={i} className={`syn-chip syn-${c.kind.toLowerCase()}`}>{c.label}</span>)}
      <InfoTip label="Why this card fits">{chips.map((c, i) => <span key={i} className="syn-detail">{c.detail}</span>)}</InfoTip>
    </div>
  );
}

function Done({ gauntlet: g }: { gauntlet: GauntletView }) {
  const me = g.you;
  const finished = me?.finished;
  return (
    <section className="panel gauntlet-done">
      <h2>{finished ? "Your deck is complete" : "The drafting has ended"}</h2>
      <p>
        {finished ? <>All {g.settings.deckSize} picks made. </> : <>You made {me?.picks ?? 0} of {g.settings.deckSize} picks. </>}
        {g.status === "ENDED" ? "Everyone's decks are visible now." : "The drafting ends when everyone has finished."}
      </p>
      {me && me.picks > 0 && (
        <>
          <p className="download-line">
            <a className="button primary" href={`/api/gauntlets/${g.id}/players/${me.playerId}/deck.ydk`} download>Download .ydk</a>
            <InfoTip>On Dueling Nexus: Deck Builder → Import, then choose the file.</InfoTip>
          </p>
        </>
      )}
    </section>
  );
}

// A deck grouped into monsters, spells and traps, copies counted. Refetches when `version`
// changes (after each of your picks).
function DeckPanel({ gauntletId, playerId, title, version, className = "" }: {
  gauntletId: string; playerId: string; title: string; version: number; className?: string;
}) {
  const [deck, setDeck] = useState<GauntletDeck | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    apiGet<GauntletDeck>(`/gauntlets/${gauntletId}/players/${playerId}/deck`)
      .then((d) => { if (!cancelled) { setDeck(d); setError(null); } })
      .catch((e: Error) => { if (!cancelled) setError(e.message); });
    return () => { cancelled = true; };
  }, [gauntletId, playerId, version]);

  if (error) return <p className="bad small">Couldn't load the deck ({error})</p>;
  if (!deck || deck.playerId !== playerId) return <section className="panel"><h3>{title}</h3><Loading /></section>;

  const groups = (["MONSTER", "SPELL", "TRAP"] as CardKind[]).map((kind) => {
    const counts = new Map<number, { card: CatalogCard; n: number; tier: number | null }>();
    for (const p of deck.picks) {
      if (kindOf(p.card) !== kind) continue;
      const e = counts.get(p.card.cardId);
      if (e) e.n++;
      else counts.set(p.card.cardId, { card: p.card, n: 1, tier: p.tier });
    }
    const rows = [...counts.values()].sort((a, b) => a.card.name.localeCompare(b.card.name));
    return { kind, rows, total: rows.reduce((s, r) => s + r.n, 0) };
  });

  return (
    <section className={`panel deck-panel ${className}`}>
      <h3>
        {title} <span className="muted">{deck.picks.length}/{deck.deckSize}</span>
        {deck.score !== null && (
          <span className="deck-score">
            Score {deck.score.toFixed(1)}
            <InfoTip label="About the score">The average value tier of the cards in this deck, from 1 to 6: a rough guide to its strength. <TierLegend /></InfoTip>
          </span>
        )}
      </h3>
      {deck.packageName && <p className="muted small deck-package">Opened with {deck.packageName}</p>}
      {deck.picks.length === 0 ? <p className="muted small">No picks yet.</p> : <div className="deck-groups">{groups.filter((gr) => gr.total > 0).map((gr) => (
        <div key={gr.kind} className="deck-group">
          <h4>{KIND_LABEL[gr.kind]}s <span className="muted">{gr.total}</span></h4>
          <ul>
            {gr.rows.map(({ card, n, tier }) => (
              <li key={card.cardId}>
                <CardPreview cardId={card.cardId}>
                  <CardImage passcode={card.passcode} size="small" alt="" className={`deck-thumb${tierClass(tier)}`} />
                </CardPreview>
                <span className="deck-name" title={card.name}>{card.name}</span>
                {n > 1 && <span className="muted small">×{n}</span>}
              </li>
            ))}
          </ul>
        </div>
      ))}</div>}
    </section>
  );
}
