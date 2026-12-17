import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
  apiPatch, apiPut,
  ApiError, apiGet, apiPost, type CardKind, type CatalogCard, type GauntletBundleOption, type GauntletDeck, type GauntletLockProgress, type GauntletOffer,
  type GauntletPackageOption, type GauntletView, type SynergyChip,
} from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage, { cardImageUrl, useCardImages } from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { cardStats } from "../../components/cardStats";
import { Loading, useConfirm, useToast } from "../../components/Feedback";
import PlayerAvatar from "../../components/PlayerAvatar";
import InfoTip from "../../components/InfoTip";
import { useApi } from "../../hooks/useApi";
import { useDeleteGauntlet } from "./deleteGauntlet";
import InviteFriends from "../../components/InviteFriends";
import { fmtDay } from "../explore/Explore";
import { copyText } from "../leagues/InviteList";
import { RatingTag, ResultsSection, useGauntletResults, WaitingForYou } from "./Results";
import { ruleParts } from "./settingsSummary";
import DeckBreakdown from "./DeckBreakdown";
import { Menu } from "../decks/DeckDialogs";
import { deckApi } from "../../api/decks";
import { TIER_LABEL, TierLegend, tierClass } from "./tiers";
import PlayerLink from "../../components/PlayerLink";
import { draftedAt } from "../../components/drafted";

const KIND_LABEL: Record<CardKind, string> = { MONSTER: "Monster", SPELL: "Spell", TRAP: "Trap" };

/** A card's kind from its catalog type ("Spell Card", "Effect Monster", ...). */
export function kindOf(c: CatalogCard): CardKind {
  if (c.cardType.startsWith("Spell")) return "SPELL";
  if (c.cardType.startsWith("Trap")) return "TRAP";
  return "MONSTER";
}

export const gauntletInviteLink = (code: string) => `${window.location.origin}/gauntlet-invite/${code}`;

// One Gauntlet (YGO-43). The main column is your draft: the offer on the table (three cards with
// their text; take one, or press 1-3), or your finished deck (its .ydk download in the deck's more-actions menu since YGO-149). The side
// column has the players (progress always, cards when picks are visible) and the deck you're
// looking at: yours by default, or another player's.
/** Inside a top offer: per-card weights (YGO-56), or the old Elite / Premium / Broken split a pre-YGO-56 Gauntlet keeps. */
/** The most bots one Gauntlet can have (GauntletService.MAX_BOTS). */
const MAX_BOTS = 7;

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
  const [renaming, setRenaming] = useState<string | null>(null);   // the name being typed (YGO-75); null: not renaming
  const [deckVersion, setDeckVersion] = useState(0);
  // Results (YGO-76): fetched beside the view; the match being disputed, reported again or corrected.
  const results = useGauntletResults(id, !!user && !!g);
  const [addingBot, setAddingBot] = useState(false);   // YGO-212
  const [editingMatch, setEditingMatch] = useState<{ matchId: string; mode: "report" | "correct" | "dispute" } | null>(null);
  const confirm = useConfirm();
  const navigate = useNavigate();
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

  // YGO-95: while you choose, the server works out the next offer for each choice (nothing is picked) and the browser
  // loads those images, so whatever you take, the next offer's cards are already here. `new Image()` warms the
  // browser's cache; the list keeps the requests referenced until they finish.
  const images = useCardImages();
  const preloading = useRef<HTMLImageElement[]>([]);
  const offerPick = offer?.pickNumber;
  const offerIsPackages = !!offer?.packages;
  useEffect(() => {
    if (!user || !images || offerPick === undefined) return;
    let cancelled = false;
    apiGet<{ full: number[]; small: number[] }>(`/gauntlets/${id}/offer/upcoming`)
      .then((u) => {
        if (cancelled) return;
        const load = (src: string) => { const img = new Image(); img.decoding = "async"; img.src = src; return img; };
        preloading.current = [...u.full.map((p) => load(cardImageUrl(p, "full"))), ...u.small.map((p) => load(cardImageUrl(p, "small")))];
      })
      .catch(() => { /* only a head start: the next offer still loads normally */ });
    return () => { cancelled = true; };
  }, [id, user?.identity, images, offerPick, offerIsPackages]);   // eslint-disable-line react-hooks/exhaustive-deps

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

  // Taking the offer's bundle (YGO-47): one option, one pick per card.
  const takeBundle = async (bundle: GauntletBundleOption) => {
    if (!offer || busy) return;
    setBusy(true);
    try {
      const res = await apiPost<{ offer: GauntletOffer | null }>(`/gauntlets/${id}/picks`, { pickNumber: offer.pickNumber, bundle: bundle.name });
      setOffer(res.offer);
      setDeckVersion((v) => v + 1);
      view.reload();
      toast(res.offer ? `${bundle.name}: ${bundle.picks} cards added.` : "Your deck is complete.");
    } catch (e) {
      toast((e as Error).message, "bad");
      loadOffer();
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

  // Keys 1, 2, 3 take the first, second or third card (or package); a bundle comes after the cards.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!offer || busy || e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.target instanceof HTMLElement && e.target.closest("input, textarea, select")) return;
      const n = Number(e.key);
      if (offer.packages) {
        if (n >= 1 && n <= offer.packages.length) void choosePackage(offer.packages[n - 1]);
      } else if (n >= 1 && n <= offer.cards.length) {
        void take(offer.cards[n - 1]);
      } else if (offer.bundle && n === offer.cards.length + 1) {
        void takeBundle(offer.bundle);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  const deleteGauntlet = useDeleteGauntlet();   // a hook: before the early returns below, so every render calls it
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

  // YGO-212: any player adds a bot, any time until the Gauntlet is deleted; it drafts its whole deck at once.
  const addBot = async () => {
    setAddingBot(true);
    try {
      await apiPost(`/gauntlets/${id}/bots`);
      view.reload();
      results.reload();
      toast("A bot joined and drafted its deck. Duel it from Results once your deck is done.", "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setAddingBot(false);
    }
  };

  const rename = async () => {
    const name = (renaming ?? "").trim();
    if (!name || name === g.name) { setRenaming(null); return; }
    try {
      await apiPatch(`/gauntlets/${id}`, { name });
      setRenaming(null);
      view.reload();
    } catch (e) {
      toast((e as Error).message, "bad");
    }
  };

  const remove = async () => {
    if (await deleteGauntlet({ id: g.id, name: g.name, players: g.players.length, keptOnDelete: g.keptOnDelete })) navigate("/gauntlets");
  };

  return (
    <section className="gauntlet">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <div className="section-head page-head">
        {renaming !== null ? (
          <div className="rename-row">
            <input value={renaming} maxLength={80} autoFocus aria-label="Gauntlet name" onChange={(e) => setRenaming(e.target.value)}
                   onKeyDown={(e) => { if (e.key === "Enter") void rename(); if (e.key === "Escape") setRenaming(null); }} />
            <button className="primary sm" disabled={!renaming.trim()} onClick={() => void rename()}>Save</button>
            <button className="ghost sm" onClick={() => setRenaming(null)}>Cancel</button>
          </div>
        ) : <h1>{g.name}</h1>}
        {g.youOwn && renaming === null && !g.archivedAt && (
          <div className="head-actions">
            <button className="ghost" onClick={() => setRenaming(g.name)}>Rename</button>
            {!ended && <button className="ghost" onClick={() => void end()}>End drafting</button>}
            <button className="danger" onClick={() => void remove()}>Delete</button>
          </div>
        )}
      </div>
      <div className="pill-row">
        <span className="pill">Cards to {fmtDay(g.format.tcgCutoff)}</span>
        {ruleParts(g.settings).map((part) => <span key={part} className="pill">{part.charAt(0).toUpperCase() + part.slice(1)}</span>)}
        {g.archivedAt ? <span className="pill">Deleted</span> : ended && <span className="pill status-COMPLETE">Ended</span>}
      </div>
      {g.archivedAt && (
        // Kept for its results (YGO-80): its players can still look, nobody can change anything.
        <p className="panel archived-note small">
          {g.youOwn ? "You" : g.ownerName} deleted this Gauntlet on {new Date(g.archivedAt).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" })}. It's kept read-only so its
          players can look back at the decks and results; nothing can be changed or recorded.
        </p>
      )}

      <WaitingForYou gauntletId={g.id} results={results} onDispute={(matchId) => {
        setEditingMatch({ matchId, mode: "dispute" });
        document.getElementById("results")?.scrollIntoView({ behavior: "smooth", block: "start" });
      }} />

      {g.joinCode && (g.youOwn && !ended && g.players.length === 1 ? (
        // Just started and nobody else is in yet (YGO-75): say plainly how to bring people in.
        <div className="panel invite-callout">
          <div>
            <strong>Invite players</strong>
            <p className="muted small">Send them the link: they join, then draft at their own pace. You can start drafting now.</p>
          </div>
          <div className="invite-callout-actions">
            <InviteFriends base={`/gauntlets/${g.id}`} what={g.name} className="sm" />
            <button className="primary sm" onClick={() => void copyText(gauntletInviteLink(g.joinCode!)).then(() => toast("Invite link copied."))}>Copy invite link</button>
          </div>
        </div>
      ) : (
        <p className="invite-line small">
          <button className="sm" onClick={() => void copyText(gauntletInviteLink(g.joinCode!)).then(() => toast("Invite link copied."))}>Copy invite link</button>
          {" "}<InviteFriends base={`/gauntlets/${g.id}`} what={g.name} className="sm" />
        </p>
      ))}

      <div className="gauntlet-layout">
        <div className="gauntlet-draft">
          {offerError ? <p className="bad">Couldn't load your offer ({offerError})</p>
            : offer === undefined ? <Loading />
            : offer?.packages ? <PackageChoice offer={offer} busy={busy} onChoose={(o) => void choosePackage(o)} />
            : offer ? <Offer offer={offer} busy={busy} onTake={(c) => void take(c)} onTakeBundle={(b) => void takeBundle(b)} />
            : <Done gauntlet={g} onRenamed={view.reload} />}
          {offer === null && <ResultsSection gauntletId={g.id} results={results} editing={editingMatch} setEditing={setEditingMatch} />}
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
                  {/* The bot (YGO-212) has no profile: its name, "Bot", says what it is. */}
                  <span className="who" title={p.bot ? "Drafted its deck as the Gauntlet started; duel it from Results" : undefined}>
                    <PlayerLink userId={p.bot ? undefined : p.userId} name={p.name} />{p.you && <span className="muted"> (you)</span>}</span>
                  <RatingTag rating={results.data?.ratings[p.playerId]} />
                  <span className="muted small" title={p.finishedAt ? `Drafted ${draftedAt(p.finishedAt)}` : undefined}>
                    {p.finished ? <>✓ {p.finishedAt ? draftedAt(p.finishedAt) : "done"}</> : `${p.picks}/${g.settings.deckSize}`}
                  </span>
                  {canSee(p.playerId) && p.picks > 0 && p.playerId !== viewedPlayer?.playerId && (
                    <button className="link small" onClick={() => setViewing(p.you ? null : p.playerId)}>Deck</button>
                  )}
                </li>
              ))}
            </ul>
            {g.you && !g.archivedAt && g.players.filter((p) => p.bot).length < MAX_BOTS && (
              <p className="add-bot">
                <button type="button" className="sm" disabled={addingBot} onClick={() => void addBot()}>
                  {addingBot ? "Adding a bot…" : "Add a bot"}
                </button>
                <InfoTip label="Bots">
                  A bot drafts its whole deck as it joins, by the same rules, so there's someone to play. Duel it from Results
                  once your deck is done. Games against bots are listed there, but don't count for standings, the ladder
                  rating or card stats.
                </InfoTip>
              </p>
            )}
          </section>
          {offer !== null && deckPanel("")}
        </aside>
      </div>
    </section>
  );
}

function Offer({ offer, busy, onTake, onTakeBundle }: {
  offer: GauntletOffer; busy: boolean; onTake: (c: CatalogCard) => void; onTakeBundle: (b: GauntletBundleOption) => void;
}) {
  const options = offer.cards.length + (offer.bundle ? 1 : 0);
  return (
    <section className="offer">
      <div className="offer-head">
        <h2>Pick {offer.pickNumber} <span className="muted">of {offer.deckSize}</span></h2>
        {offer.kind && <span className="pill accent">{KIND_LABEL[offer.kind]}</span>}
        <InfoTip>
          Take one card; it joins your deck. Keys 1–{options} take the first to last option.
          {offer.bundle && <> A bundle is cards that only work together: taking it adds all of them, one pick each (Extra Deck cards come free).</>}
          Borders show each card's value tier, compared with cards of the same kind: <TierLegend />
        </InfoTip>
      </div>
      <div className="progress" aria-hidden="true"><span style={{ width: `${(100 * (offer.pickNumber - 1)) / offer.deckSize}%` }} /></div>
      <LockProgress locks={offer.locks ?? []} />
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
              <SynergyChips chips={offer.synergy[String(c.cardId)]} />
              <UnlockChips unlockedBy={offer.unlockedBy?.[String(c.cardId)]} unlocks={offer.unlocks?.[String(c.cardId)]} />
              <p className="offer-text">{offer.texts[String(c.cardId)]}</p>
              <button className="primary" disabled={busy} onClick={() => onTake(c)}>Take <kbd>{i + 1}</kbd></button>
            </div>
          </li>
        ))}
        {offer.bundle && <BundleTile bundle={offer.bundle} texts={offer.texts} n={options} busy={busy} onTake={onTakeBundle} />}
      </ol>
    </section>
  );
}

// A bundle in an offer (YGO-47): its cards side by side, the bundle's tier, and each card's text on request.
function BundleTile({ bundle, texts, n, busy, onTake }: {
  bundle: GauntletBundleOption; texts: Record<string, string>; n: number; busy: boolean; onTake: (b: GauntletBundleOption) => void;
}) {
  const all = [...bundle.cards, ...bundle.extraDeck];
  const distinct = all.filter((c, i) => all.findIndex((x) => x.cardId === c.cardId) === i);
  const isExtra = (c: CatalogCard) => bundle.extraDeck.some((x) => x.cardId === c.cardId);
  return (
    <li className={`offer-bundle${tierClass(bundle.tier)}`}>
      <div className="bundle-art">
        {all.map((c, i) => (
          <CardPreview key={i} cardId={c.cardId}>
            <span className="bundle-thumb-wrap">
              <CardImage passcode={c.passcode} size="small" alt={c.name} className={`bundle-thumb${tierClass(bundle.tiers[String(c.cardId)])}`} />
              {i >= bundle.cards.length && <span className="extra-tag" title="Extra Deck: free, no pick">ED</span>}
            </span>
          </CardPreview>
        ))}
      </div>
      <div className="offer-body">
        <div className="offer-name">
          {bundle.name}
          <span className={`tier-label${tierClass(bundle.tier)}`} title={TIER_LABEL[bundle.tier]}>Tier {bundle.tier}</span>
        </div>
        <div className="muted small">
          Bundle · {bundle.picks} cards, uses {bundle.picks} {bundle.picks === 1 ? "pick" : "picks"}
          {bundle.extraDeck.length > 0 && <> · +{bundle.extraDeck.length} Extra Deck, free</>}
        </div>
        <UnlockChips unlockedBy={bundle.unlockedBy ?? undefined} unlocks={bundle.unlocks} />
        {bundle.why && <p className="offer-text">{bundle.why}</p>}
        <details className="bundle-cards">
          <summary className="small">The cards</summary>
          {distinct.map((c) => (
            <div key={c.cardId} className="small">
              <strong>{c.name}</strong>{all.filter((x) => x.cardId === c.cardId).length > 1 && ` ×${all.filter((x) => x.cardId === c.cardId).length}`}
              <span className="muted"> · {isExtra(c) ? "Extra Deck, free · " : ""}{cardStats(c)}</span>
              <p className="offer-text">{texts[String(c.cardId)]}</p>
            </div>
          ))}
        </details>
        <button className="primary" disabled={busy} onClick={() => onTake(bundle)}>Take bundle <kbd>{n}</kbd></button>
      </div>
    </li>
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
              {[...o.cards, ...o.extraDeck].map((c, j) => (
                <li key={j}>
                  <CardPreview cardId={c.cardId}>
                    <CardImage passcode={c.passcode} size="small" alt="" className={`package-thumb${tierClass(o.tiers[String(c.cardId)])}`} />
                  </CardPreview>
                  <span className="deck-name" title={c.name}>{c.name}</span>
                  {j >= o.cards.length && <span className="muted small" title="Extra Deck: free, no pick">ED</span>}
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

/** "A, B and 3 more": the first few names of a list. */
function shortList(names: string[], shown = 2): string {
  if (names.length <= shown + 1) return names.length === 1 ? names[0] : `${names.slice(0, -1).join(", ")} and ${names[names.length - 1]}`;
  return `${names.slice(0, shown).join(", ")} and ${names.length - shown} more`;
}

// Unlock rules (YGO-54): a card unlocked by what you've drafted says why, and a card (or bundle) that would
// unlock others says which.
function UnlockChips({ unlockedBy, unlocks }: { unlockedBy?: string; unlocks?: string[] }) {
  if (!unlockedBy && !unlocks?.length) return null;
  return (
    <div className="synergy-chips">
      {unlockedBy && <span className="syn-chip unlock-chip" title="It's in offers, or at this tier, because of what you've drafted">Unlocked by {unlockedBy}</span>}
      {unlocks && unlocks.length > 0 && (
        <>
          <span className="syn-chip unlock-next">Unlocks {shortList(unlocks)}</span>
          {unlocks.length > 3 && <InfoTip label="What it unlocks">{unlocks.join(", ")}</InfoTip>}
        </>
      )}
    </div>
  );
}

// Locked cards waiting on an archetype you've started: "1 more Gladiator Beast unlocks 9 cards".
function LockProgress({ locks }: { locks: GauntletLockProgress[] }) {
  if (locks.length === 0) return null;
  return (
    <ul className="unlock-progress small">
      {locks.map((l) => {
        const more = l.need - l.have;
        return (
          <li key={`${l.archetype}-${l.need}`}>
            {more} more {l.archetype} {more === 1 ? "monster unlocks" : "monsters unlock"} {l.cards.length === 1 ? l.cards[0] : `${l.cards.length} cards`}
            {l.cards.length > 1 && <InfoTip label="Which cards">{l.cards.join(", ")}</InfoTip>}
          </li>
        );
      })}
    </ul>
  );
}

function Done({ gauntlet: g, onRenamed }: { gauntlet: GauntletView; onRenamed: () => void }) {
  const me = g.you;
  const finished = me?.finished;
  const toast = useToast();
  // YGO-100: the deck's name is the .ydk's file name. `editing` is the name being typed; null: not editing.
  const [editing, setEditing] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const saveName = async () => {
    if (editing === null || saving) return;
    const name = editing.trim();
    if (name === (me?.deckNameSet ? me.deckName : "")) { setEditing(null); return; }
    setSaving(true);
    try {
      await apiPut(`/gauntlets/${g.id}/deck-name`, { name });
      setEditing(null);
      onRenamed();
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setSaving(false);
    }
  };
  return (
    <section className="panel gauntlet-done">
      <h2>{finished ? "Your deck is complete" : "The drafting has ended"}</h2>
      <p>
        {finished ? <>All {g.settings.deckSize} picks made. </> : <>You made {me?.picks ?? 0} of {g.settings.deckSize} picks. </>}
        {g.status === "ENDED" ? "Everyone's decks are visible now." : "The drafting ends when everyone has finished."}
      </p>
      {me && me.picks > 0 && (
        <>
          {editing !== null ? (
            <div className="deck-name-line rename-row">
              <span className="muted">Deck name</span>
              <input value={editing} maxLength={60} autoFocus aria-label="Deck name" placeholder="Empty: the default name"
                     onChange={(e) => setEditing(e.target.value)}
                     onKeyDown={(e) => { if (e.key === "Enter") void saveName(); if (e.key === "Escape") setEditing(null); }} />
              <button className="primary sm" disabled={saving} onClick={() => void saveName()}>Save</button>
              <button className="ghost sm" onClick={() => setEditing(null)}>Cancel</button>
            </div>
          ) : (
            <p className="deck-name-line">
              <span className="muted">Deck name</span> <strong>{me.deckName}</strong>
              {!g.archivedAt && <button className="ghost sm" onClick={() => setEditing(me.deckNameSet ? me.deckName : "")}>Rename</button>}
              {me.finishedAt && <span className="muted small drafted-at">Drafted {draftedAt(me.finishedAt)}</span>}
            </p>
          )}
          {/* YGO-149: duels are played here now, so the .ydk download (for other sims) is a quiet "more" menu item. */}
          <div className="download-line">
            {finished && <DuelBotButton playerId={me.playerId} />}
            {finished && <CopyToDecksButton playerId={me.playerId} />}
            <Menu label="More deck actions" items={[
              { label: "Download .ydk", hint: "For Dueling Nexus, YGOPro or EDOPro; saved as the deck's name",
                onClick: () => download(`/api/gauntlets/${g.id}/players/${me.playerId}/deck.ydk`) },
            ]} />
          </div>
        </>
      )}
    </section>
  );
}

/** Downloads a file the backend serves with its own name (Content-Disposition). */
function download(href: string) {
  const a = document.createElement("a");
  a.href = href;
  a.download = "";
  a.click();
}

/** YGO-128: copies the finished deck into your decks (the Gauntlet's own deck stays as drafted), then opens the copy. */
function CopyToDecksButton({ playerId }: { playerId: string }) {
  const navigate = useNavigate();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const copy = async () => {
    setBusy(true);
    try {
      const created = await deckApi.fromGauntlet(playerId, null);
      toast("Copied to your decks", "good", { label: "Open", onClick: () => navigate(`/decks/${created.id}`) });
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };
  return (
    <button type="button" disabled={busy} onClick={() => void copy()}
            title="A copy in Decks that you can organise and change; this deck stays as drafted">
      Copy to my decks
    </button>
  );
}

/**
 * YGO-124: a practice duel with this deck. Since YGO-127 it opens the duel lobby on the Duels page with this deck chosen,
 * to pick the bot's deck and the rules there.
 */
function DuelBotButton({ playerId }: { playerId: string }) {
  return (
    <Link to={`/duels?deck=${encodeURIComponent(playerId)}`} className="button primary"
      title="Choose the bot's deck and the rules in the duel lobby. Practice only: it doesn't count towards anything.">
      Duel a bot with this deck
    </Link>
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
    const counts = new Map<number, { card: CatalogCard; n: number; tier: number | null; unlockedBy: string | null; tributes: number | null }>();
    for (const p of deck.picks) {
      if (kindOf(p.card) !== kind) continue;
      const e = counts.get(p.card.cardId);
      if (e) {
        e.n++;
        e.unlockedBy ??= p.unlockedBy;
      } else counts.set(p.card.cardId, { card: p.card, n: 1, tier: p.tier, unlockedBy: p.unlockedBy ?? null, tributes: p.tributes ?? null });
    }
    const rows = [...counts.values()].sort((a, b) => a.card.name.localeCompare(b.card.name));
    // Copies needing 1, 2 and 3 Tributes (YGO-69), for the heading's tally.
    const tributes = [1, 2, 3].map((t) => ({ t, n: rows.filter((r) => r.tributes === t).reduce((s, r) => s + r.n, 0) })).filter((x) => x.n > 0);
    return { kind, rows, total: rows.reduce((s, r) => s + r.n, 0), tributes };
  });

  // The Extra Deck (YGO-52): cards that came free with bundles, copies counted.
  const extra = new Map<number, { card: CatalogCard; n: number }>();
  for (const e of deck.extraDeck ?? []) {
    const x = extra.get(e.card.cardId);
    if (x) x.n++;
    else extra.set(e.card.cardId, { card: e.card, n: 1 });
  }
  const extraRows = [...extra.values()].sort((a, b) => a.card.name.localeCompare(b.card.name));

  return (
    <section className={`panel deck-panel ${className}`}>
      <h3>
        {title} <span className="muted">{deck.picks.length}/{deck.deckSize}</span>
        {deck.score !== null && (
          <span className="deck-score">
            Score {deck.score.toFixed(1)}
            <InfoTip label="About the score">The average value tier of the cards in this deck, from 1 to 6: a rough guide to its strength. A card marked ▲ is unlocked by others in the deck: while drafting it counts at its tier when taken; once the deck is done, the whole deck counts. <TierLegend /></InfoTip>
          </span>
        )}
      </h3>
      {deck.packageName && <p className="muted small deck-package">Opened with {deck.packageName}</p>}
      {(() => {
        const taken = [...new Set(deck.picks.map((p) => p.bundle).filter((b): b is string => !!b))];
        return taken.length > 0 && <p className="muted small deck-package">Bundles: {taken.join(", ")}</p>;
      })()}
      {deck.picks.length === 0 ? <p className="muted small">No picks yet.</p> : <div className="deck-groups">{groups.filter((gr) => gr.total > 0).map((gr) => (
        <div key={gr.kind} className="deck-group">
          <h4>
            {KIND_LABEL[gr.kind]}s <span className="muted">{gr.total}</span>
            {gr.tributes.length > 0 && (
              <span className="tribute-tally" title="Monsters needing 1, 2 or 3 Tributes, copies counted">
                {gr.tributes.map(({ t, n }) => <span key={t}><TributeMark n={t} />×{n}</span>)}
              </span>
            )}
          </h4>
          <ul>
            {gr.rows.map(({ card, n, tier, unlockedBy, tributes }) => (
              <li key={card.cardId}>
                <CardPreview cardId={card.cardId}>
                  <CardImage passcode={card.passcode} size="small" alt="" className={`deck-thumb${tierClass(tier)}`} />
                </CardPreview>
                <span className="deck-name" title={card.name}>{card.name}</span>
                {tributes && <TributeMark n={tributes} />}
                {unlockedBy && <span className="unlock-mark" title={`Unlocked by ${unlockedBy}`} aria-label={`Unlocked by ${unlockedBy}`}>▲</span>}
                {n > 1 && <span className="muted small">×{n}</span>}
              </li>
            ))}
          </ul>
        </div>
      ))}{extraRows.length > 0 && (
        <div className="deck-group">
          <h4>
            Extra Deck <span className="muted">{deck.extraDeck.length}</span>
            <InfoTip label="About the Extra Deck">Came free with bundles, without using picks. Not counted in the score.</InfoTip>
          </h4>
          <ul>
            {extraRows.map(({ card, n }) => (
              <li key={card.cardId}>
                <CardPreview cardId={card.cardId}>
                  <CardImage passcode={card.passcode} size="small" alt="" className="deck-thumb" />
                </CardPreview>
                <span className="deck-name" title={card.name}>{card.name}</span>
                {n > 1 && <span className="muted small">×{n}</span>}
              </li>
            ))}
          </ul>
        </div>
      )}</div>}
      <DeckBreakdown monsters={deck.picks.map((p) => p.card).filter((c) => kindOf(c) === "MONSTER")} />
    </section>
  );
}

// A circled 1, 2 or 3 (YGO-69): how many Tributes a monster needs, so a deck heavy on big monsters shows.
function TributeMark({ n }: { n: number }) {
  const label = `Needs ${n} Tribute${n > 1 ? "s" : ""}`;
  return <span className={`tribute-mark t${n}`} title={label} aria-label={label}>{n}</span>;
}
