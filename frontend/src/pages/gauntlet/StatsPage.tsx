import { useMemo, useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router-dom";
import type { CardKind, GauntletLadder, GauntletRates, GauntletStatsView } from "../../api/client";
import { useSession } from "../../auth/session";
import CardImage from "../../components/CardImage";
import CardPreview from "../../components/CardPreview";
import { Loading } from "../../components/Feedback";
import InfoTip from "../../components/InfoTip";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useApi } from "../../hooks/useApi";
import { TIER_LABEL, tierClass } from "./tiers";
import PickShare from "./PickShare";
import { RATING_INFO } from "./ratingInfo";
import PlayerLink from "../../components/PlayerLink";
import Select from "../../components/Select";

// Gauntlet stats (YGO-77): how often each card and bundle is offered and taken, how decks holding it do, and how players
// do, across every Gauntlet or those made from one preset. Each rate also shows over its latest uses, so a card that was
// re-rated shows whether it plays differently now. The tab and preset live in the URL (?tab=bundles&preset=standard), so
// a view can be shared or bookmarked. Since YGO-78 the Ladder tab comes first: everyone's Elo rating from their games.

type Tab = "ladder" | "cards" | "bundles" | "players" | "tiers";
const TABS: { id: Tab; label: string }[] = [
  { id: "ladder", label: "Ladder" }, { id: "cards", label: "Cards" }, { id: "bundles", label: "Bundles" }, { id: "players", label: "Players" }, { id: "tiers", label: "By tier" },
];
const KIND_LABEL: Record<CardKind, string> = { MONSTER: "Monster", SPELL: "Spell", TRAP: "Trap" };
const PAGE = 100;

/** "45%", or a dash with why when below the sample. */
function pct(v: number | null, why?: string): ReactNode {
  return v === null ? <span className="muted" title={why}>–</span> : `${Math.round(v * 100)}%`;
}

/** The recent rate beside the all-time one, with an arrow when it's 10 points or more away. */
function Recent({ recent, all, why }: { recent: number | null; all: number | null; why: string }) {
  if (recent === null || all === null) return <>{pct(recent, why)}</>;
  const d = recent - all;
  if (Math.abs(d) < 0.1) return <>{pct(recent)}</>;
  return <span className={d > 0 ? "trend up" : "trend down"} title={`${d > 0 ? "Up" : "Down"} ${Math.round(Math.abs(d) * 100)} points on all-time`}>
    {pct(recent)} {d > 0 ? "↑" : "↓"}
  </span>;
}

type Sort = { key: string; desc: boolean };

/**
 * A sortable column header: click to sort by it, again to flip. {@code info}: what the column means, in an ⓘ right after
 * the header (docs/ux-guidelines.md), for columns that need it.
 */
function Th({ k, sort, setSort, children, info, className }: {
  k: string; sort: Sort; setSort: (s: Sort) => void; children: ReactNode; info?: ReactNode; className?: string;
}) {
  const on = sort.key === k;
  return (
    <th className={className} aria-sort={on ? (sort.desc ? "descending" : "ascending") : undefined}>
      <button className="sort-head" onClick={() => setSort({ key: k, desc: on ? !sort.desc : k !== "name" })}>
        {children}{on && <span aria-hidden="true">{sort.desc ? " ▾" : " ▴"}</span>}
      </button>
      {info && <InfoTip label={`About ${typeof children === "string" ? children : "this column"}`}>{info}</InfoTip>}
    </th>
  );
}

/** Sorts rows by a key; missing values (rates below the sample) always go last. */
function sortRows<T>(rows: T[], sort: Sort, value: (row: T, key: string) => number | string | null): T[] {
  return [...rows].sort((a, b) => {
    const x = value(a, sort.key), y = value(b, sort.key);
    if (x === null && y === null) return 0;
    if (x === null) return 1;
    if (y === null) return -1;
    const c = typeof x === "string" ? x.localeCompare(y as string) : (x as number) - (y as number);
    return sort.desc ? -c : c;
  });
}

function rateValue(r: GauntletRates, key: string): number | null {
  switch (key) {
    case "offered": return r.offered;
    case "picked": return r.picked;
    case "pickRate": return r.pickRate;
    case "recentPick": return r.recentPickRate;
    case "decks": return r.decks;
    case "games": return r.gamesWon + r.gamesLost;
    case "winRate": return r.winRate;
    case "recentWin": return r.recentWinRate;
    default: return null;
  }
}

/** The rate columns shared by cards and bundles. */
function RateHeads({ sort, setSort, recent, recentGames, minOffers, minGames }: {
  sort: Sort; setSort: (s: Sort) => void; recent: number; recentGames: number; minOffers: number; minGames: number;
}) {
  return (
    <>
      <Th k="offered" sort={sort} setSort={setSort} info="Times it was one of the choices in an offer, on its own (not inside a bundle or package).">Offered</Th>
      <Th k="picked" sort={sort} setSort={setSort} className="hide-phone">Picked</Th>
      <Th k="pickRate" sort={sort} setSort={setSort} info={`Picked ÷ offered. Shows after ${minOffers} offers.`}>Pick rate</Th>
      <Th k="recentPick" sort={sort} setSort={setSort} className="hide-phone"
          info={`The pick rate over its latest ${recent} offers, with an arrow when it's 10 points or more from all-time (after a re-rating, say).`}>Last {recent}</Th>
      <Th k="decks" sort={sort} setSort={setSort} className="hide-phone" info="Decks holding it, from drafts that have counted.">Decks</Th>
      <Th k="games" sort={sort} setSort={setSort} className="hide-phone" info="Games won – lost by decks holding it, in confirmed results.">Games</Th>
      <Th k="winRate" sort={sort} setSort={setSort} info={`The share of games won by decks holding it. Shows after ${minGames} games.`}>Win rate</Th>
      <Th k="recentWin" sort={sort} setSort={setSort} className="hide-phone"
          info={`The win rate over its latest ${recentGames} games, with an arrow when it's 10 points or more from all-time.`}>Last {recentGames}</Th>
    </>
  );
}

function RateCells({ r, minOffers, minGames }: { r: GauntletRates; minOffers: number; minGames: number }) {
  const offers = `Shows after ${minOffers} offers`;
  const matches = `Shows after ${minGames} games`;
  return (
    <>
      <td>{r.offered}</td>
      <td className="hide-phone">{r.picked}</td>
      <td><strong>{pct(r.pickRate, offers)}</strong></td>
      <td className="hide-phone"><Recent recent={r.recentPickRate} all={r.pickRate} why={offers} /></td>
      <td className="hide-phone">{r.decks}</td>
      <td className="hide-phone">{r.gamesWon + r.gamesLost > 0 ? `${r.gamesWon}–${r.gamesLost}` : <span className="muted">–</span>}</td>
      <td><strong>{pct(r.winRate, matches)}</strong></td>
      <td className="hide-phone"><Recent recent={r.recentWinRate} all={r.winRate} why={matches} /></td>
    </>
  );
}

function TierCell({ tier }: { tier: number | null }) {
  return tier ? <span className={`tier-label${tierClass(tier)}`} title={TIER_LABEL[tier]}>{tier}</span> : <span className="muted">–</span>;
}

export default function StatsPage() {
  const { session } = useSession();
  const user = session?.user;
  const [params, setParams] = useSearchParams();
  const tab = (TABS.find((t) => t.id === params.get("tab"))?.id ?? "ladder") as Tab;
  const preset = params.get("preset") ?? "all";
  const stats = useApi<GauntletStatsView>(user ? `/gauntlet-stats?preset=${encodeURIComponent(preset)}` : null, `${user?.identity}-${preset}`);
  const ladder = useApi<GauntletLadder>(user && tab === "ladder" ? "/gauntlet-ladder" : null, user?.identity);
  const [search, setSearch] = useState("");
  const [kind, setKind] = useState<CardKind | "">("");
  const [bundleKind, setBundleKind] = useState<"" | "starter" | "mid">("");
  const [enough, setEnough] = useState(false);
  const [offTier, setOffTier] = useState(false);
  const [shown, setShown] = useState(PAGE);
  const [sort, setSort] = useState<Sort>({ key: "offered", desc: true });
  const set = (key: string, value: string | null) => {
    const next = new URLSearchParams(params);
    if (value === null) next.delete(key); else next.set(key, value);
    setParams(next, { replace: true });
    setShown(PAGE);
  };
  const s = stats.data;
  const q = search.trim().toLowerCase();

  const cards = useMemo(() => !s ? [] : sortRows(
    s.cards.filter((c) => (!q || c.name.toLowerCase().includes(q)) && (!kind || c.kind === kind) && (!enough || c.rates.pickRate !== null)
      && (!offTier || !!c.pickVsTier?.flag)),
    sort, (c, k) => k === "name" ? c.name : k === "tier" ? c.tier : k === "share" ? (c.pickVsTier?.share ?? null)
      : rateValue(c.rates, k)), [s, q, kind, enough, offTier, sort]);
  const bundles = useMemo(() => !s ? [] : sortRows(
    s.bundles.filter((b) => (!q || b.name.toLowerCase().includes(q)) && (!bundleKind || (bundleKind === "starter") === b.starter)
      && (!enough || b.rates.pickRate !== null)),
    sort, (b, k) => k === "name" ? b.name : k === "tier" ? b.tier : rateValue(b.rates, k)), [s, q, bundleKind, enough, sort]);
  const players = useMemo(() => !s ? [] : sortRows(s.players.filter((p) => !q || p.name.toLowerCase().includes(q)), sort, (p, k) => {
    switch (k) {
      case "name": return p.name;
      case "gauntlets": return p.gauntlets;
      case "decks": return p.decks;
      case "games": return p.gamesWon + p.gamesLost;
      case "rating": return p.rating;
      case "winRate": return p.winRate;
      case "recentWin": return p.recentWinRate;
      case "score": return p.averageScore;
      default: return p.gamesWon + p.gamesLost;
    }
  }), [s, q, sort]);

  if (!session) return <Loading />;
  if (!user) return <section><h1>Gauntlet Stats</h1><p>Sign in to see the stats.</p></section>;

  return (
    <section className="gauntlet-stats">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link></p>
      <div className="section-head page-head">
        <h1>Stats</h1>
        {tab !== "ladder" && <label className="stats-preset">
          <span className="muted small">Gauntlets</span>
          <Select value={preset} onChange={(v) => set("preset", v === "all" ? null : v)}
                  options={(s?.presets ?? [{ id: preset, name: preset === "all" ? "All Gauntlets" : preset, gauntlets: 0 }])
                    .map((p) => ({ value: p.id, label: p.name, hint: s ? `${p.gauntlets}` : undefined }))} />
        </label>}
      </div>
      {s && tab !== "ladder" && (
        <p className="muted lead small">
          {s.totals.gauntlets} {s.totals.gauntlets === 1 ? "Gauntlet" : "Gauntlets"}, {s.totals.decks} finished {s.totals.decks === 1 ? "deck" : "decks"},{" "}
          {s.totals.offers} offers answered, {s.totals.games} confirmed {s.totals.games === 1 ? "game" : "games"}.
          <InfoTip label="About these stats">
            A draft counts once it has ended and its player has a confirmed game with it; games count wherever they were played,
            Gauntlets deleted after a result included. Each column's ⓘ says what it measures.
          </InfoTip>
        </p>
      )}

      <nav className="tabs small" aria-label="Stats">
        {TABS.map((t) => (
          <button key={t.id} className={t.id === tab ? "active" : ""} onClick={() => {
            set("tab", t.id === "ladder" ? null : t.id);
            setSort({ key: t.id === "players" ? "rating" : "offered", desc: true });
          }}>{t.label}</button>
        ))}
      </nav>

      {tab === "ladder" ? <LadderTab ladder={ladder.data} error={ladder.error} />
        : stats.error ? <p className="bad">Couldn't load the stats ({stats.error})</p> : !s ? <Loading /> : (
        <>
          {tab !== "tiers" && (
            <div className="stats-filters">
              <input type="search" placeholder={tab === "players" ? "Find a player" : tab === "cards" ? "Find a card" : "Find a bundle"}
                     value={search} onChange={(e) => { setSearch(e.target.value); setShown(PAGE); }} aria-label="Search" />
              {tab === "cards" && (
                <Select value={kind} onChange={(v) => setKind(v as CardKind | "")} ariaLabel="Kind" options={[
                  { value: "", label: "All kinds" },
                  ...(["MONSTER", "SPELL", "TRAP"] as CardKind[]).map((k) => ({ value: k, label: `${KIND_LABEL[k]}s` })),
                ]} />
              )}
              {tab === "bundles" && (
                <Select value={bundleKind} onChange={(v) => setBundleKind(v as "" | "starter" | "mid")} ariaLabel="Kind of bundle" options={[
                  { value: "", label: "Starters and mid-draft" },
                  { value: "starter", label: "Starters" },
                  { value: "mid", label: "Mid-draft" },
                ]} />
              )}
              {tab !== "players" && (
                <label className="check small"><input type="checkbox" checked={enough} onChange={(e) => setEnough(e.target.checked)} />
                  <span>Only with a pick rate ({s.minOffers}+ offers)</span></label>
              )}
              {tab === "cards" && (
                <label className="check small"><input type="checkbox" checked={offTier} onChange={(e) => setOffTier(e.target.checked)} />
                  <span>Only picked off their tier</span>
                  <InfoTip label="About picked off their tier">
                    A card's pick rate depends on what it was offered beside: most offers show three cards of one tier, so a card is
                    measured against its tier-mates. "Share" is how many times its share it's taken: ×1 is as often as its tier would be
                    in the same offers, ×2 twice as often. An arrow marks a card taken far more (↑) or less (↓) often than that, two
                    standard deviations or more, from {s.minOffers} offers: cards to look at when re-rating. Tiers are the ones shown in
                    each offer.
                  </InfoTip>
                </label>
              )}
            </div>
          )}

          {tab === "cards" && (cards.length === 0 ? <p className="muted">No cards to show yet.</p> : (
            <>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr>
                    <Th k="name" sort={sort} setSort={setSort}>Card</Th>
                    <Th k="tier" sort={sort} setSort={setSort} className="hide-phone" info="Its tier now. Offers count with the tier it had then.">Tier</Th>
                    <Th k="share" sort={sort} setSort={setSort} info={<>
                      How many times its fair share it's taken, against what it was offered beside: ×1 is as often as its tier would be in
                      the same offers, ×2 twice as often. Most offers show three cards of one tier, so this compares a card with its
                      tier-mates. An arrow marks a card far off (two standard deviations or more), a candidate to re-rate. Shows after
                      {" "}{s.minOffers} offers.
                    </>}>Share</Th>
                    <RateHeads sort={sort} setSort={setSort} recent={s.recent} recentGames={s.recentGames} minOffers={s.minOffers} minGames={s.minGames} />
                  </tr></thead>
                  <tbody>
                    {cards.slice(0, shown).map((c) => (
                      <tr key={c.cardId}>
                        <td><div className="stats-name">
                          <CardPreview cardId={c.cardId}>
                            <CardImage passcode={c.passcode ?? 0} size="small" alt="" className={`deck-thumb${tierClass(c.tier)}`} />
                          </CardPreview>
                          <span title={c.name}>{c.name}</span>
                        </div></td>
                        <td className="hide-phone"><TierCell tier={c.tier} /></td>
                        <td><PickShare v={c.pickVsTier} why={`Shows after ${s.minOffers} offers`} /></td>
                        <RateCells r={c.rates} minOffers={s.minOffers} minGames={s.minGames} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <More shown={shown} total={cards.length} onMore={() => setShown((n) => n + PAGE)} />
            </>
          ))}

          {tab === "bundles" && (bundles.length === 0 ? <p className="muted">No bundles to show yet.</p> : (
            <>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr>
                    <Th k="name" sort={sort} setSort={setSort}>Bundle</Th>
                    <Th k="tier" sort={sort} setSort={setSort} className="hide-phone" info="Its tier now. Offers count with the tier it had then.">Tier</Th>
                    <RateHeads sort={sort} setSort={setSort} recent={s.recent} recentGames={s.recentGames} minOffers={s.minOffers} minGames={s.minGames} />
                  </tr></thead>
                  <tbody>
                    {bundles.slice(0, shown).map((b) => (
                      <tr key={`${b.id ?? ""}-${b.name}`}>
                        <td><div className="stats-name">
                          <span title={b.name}>{b.name}</span>
                          {b.starter && <span className="badge neutral">starter</span>}
                          {b.id === null && <span className="badge neutral" title="No longer in the bundle files">removed</span>}
                        </div></td>
                        <td className="hide-phone"><TierCell tier={b.tier} /></td>
                        <RateCells r={b.rates} minOffers={s.minOffers} minGames={s.minGames} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <More shown={shown} total={bundles.length} onMore={() => setShown((n) => n + PAGE)} />
            </>
          ))}

          {tab === "players" && (players.length === 0 ? <p className="muted">Nobody has drafted yet.</p> : (
            <div className="table-scroll">
              <table className="standings stats-table">
                <thead><tr>
                  <Th k="name" sort={sort} setSort={setSort}>Player</Th>
                  <Th k="gauntlets" sort={sort} setSort={setSort} className="hide-phone" info="Gauntlets they've drafted in, once the draft has counted.">Gauntlets</Th>
                  <Th k="decks" sort={sort} setSort={setSort} className="hide-phone" info="Their finished decks.">Decks</Th>
                  <Th k="games" sort={sort} setSort={setSort} info="Games won – lost, in confirmed results.">Games</Th>
                  <Th k="winRate" sort={sort} setSort={setSort} info={`The share of games they won. Shows after ${s.minGames} games.`}>Win rate</Th>
                  <Th k="recentWin" sort={sort} setSort={setSort} className="hide-phone"
                      info={`The win rate over their latest ${s.recentGames} games, with an arrow when it's 10 points or more from all-time.`}>Last {s.recentGames}</Th>
                  <Th k="score" sort={sort} setSort={setSort} className="hide-phone" info="The average score of their finished decks, as each stood when finished.">Deck score</Th>
                  <Th k="rating" sort={sort} setSort={setSort} info={RATING_INFO}>Rating</Th>
                </tr></thead>
                <tbody>
                  {players.map((p) => (
                    <tr key={p.name} className={p.you ? "mine" : undefined}>
                      <td className="standings-player">
                        <PlayerAvatar name={p.name} passcode={p.avatarPasscode} size="sm" />
                        <PlayerLink userId={p.userId} name={p.name} />{p.you && <span className="badge you">you</span>}
                      </td>
                      <td className="hide-phone">{p.gauntlets}</td>
                      <td className="hide-phone">{p.decks}</td>
                      <td>{p.gamesWon + p.gamesLost > 0 ? `${p.gamesWon}–${p.gamesLost}` : <span className="muted">–</span>}</td>
                      <td><strong>{pct(p.winRate, `Shows after ${s.minGames} games`)}</strong></td>
                      <td className="hide-phone"><Recent recent={p.recentWinRate} all={p.winRate} why={`Shows after ${s.minGames} games`} /></td>
                      <td className="hide-phone">{p.averageScore !== null ? p.averageScore.toFixed(1) : <span className="muted">–</span>}</td>
                      <td>{p.rating !== null ? <span className={p.provisional ? "rating-tag provisional" : "rating-tag"}>{p.rating}{p.provisional && <span className="rating-q">?</span>}</span> : <span className="muted">–</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ))}

          {tab === "tiers" && (s.tiers.length === 0 ? <p className="muted">No offers answered yet.</p> : (
            <>
              <p className="muted small">How often a card is taken, by the tier it had when it was offered (offers from before these stats use its tier now).</p>
              <div className="table-scroll">
                <table className="standings stats-table">
                  <thead><tr><th>Tier</th><th>Offered</th><th>Picked</th>
                    <th>Pick rate<InfoTip label="About Pick rate">Picked ÷ offered, by the tier cards had when offered. Most offers show three cards of one tier, so expect about 33% each; the Cards tab's Share column compares cards within a tier.</InfoTip></th></tr></thead>
                  <tbody>
                    {s.tiers.map((t) => (
                      <tr key={t.tier ?? 0}>
                        <td><div className="stats-name">{t.tier ? <><TierCell tier={t.tier} /> {TIER_LABEL[t.tier]}</> : <span className="muted">Unrated</span>}</div></td>
                        <td>{t.offered}</td><td>{t.picked}</td><td><strong>{pct(t.pickRate)}</strong></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          ))}
        </>
      )}
    </section>
  );
}

// The Elo ladder (YGO-78): everyone with a confirmed game, by rating. Ratings come from every game, weighed by the decks'
// scores; under `provisionalGames` games a rating is marked provisional.
function LadderTab({ ladder, error }: { ladder: GauntletLadder | null; error: string | null }) {
  // Friends only (YGO-81): you and your friends, keeping everyone's overall rank.
  const [friendsOnly, setFriendsOnly] = useState(false);
  if (error) return <p className="bad">Couldn't load the ladder ({error})</p>;
  if (!ladder) return <Loading />;
  const rows = friendsOnly ? ladder.rows.filter((r) => r.friend || r.you) : ladder.rows;
  const friendCount = ladder.rows.filter((r) => r.friend).length;
  return (
    <>
      <p className="muted small">
        Everyone starts at {ladder.start}. Each game won or lost moves your rating: more for beating a higher-rated player or
        winning with a weaker deck. A ? marks a rating with fewer than {ladder.provisionalGames} games. Choose a name to see
        their results and rating over time.
        <InfoTip label="How ratings work">
          Elo by games, K 20 per game: an even game won gains 10. The expected result counts the rating gap plus 100 points per
          tier of difference between the decks' scores, as they were when the result was reported. Every confirmed result in
          every Gauntlet counts, in the order they were reported; correcting one replays the rest.
        </InfoTip>
      </p>
      {ladder.rows.length > 0 && (
        <nav className="tabs small" aria-label="Who">
          <button className={!friendsOnly ? "active" : ""} aria-pressed={!friendsOnly} onClick={() => setFriendsOnly(false)}>Everyone</button>
          <button className={friendsOnly ? "active" : ""} aria-pressed={friendsOnly} onClick={() => setFriendsOnly(true)}>
            Friends{friendCount > 0 && <span className="tab-count">{friendCount}</span>}
          </button>
        </nav>
      )}
      {ladder.rows.length === 0 ? <p className="muted">Nobody has a confirmed game yet.</p>
        : friendsOnly && friendCount === 0 ? (
          <p className="muted">None of your friends has a confirmed game yet. <Link to="/friends">Add friends</Link></p>
        ) : (
        <div className="table-scroll">
          <table className="standings ladder-table">
            <thead><tr><th>#</th><th>Player</th><th>Rating<InfoTip label="About Rating">{RATING_INFO}</InfoTip></th><th>Games</th></tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.userId} className={r.you ? "mine" : undefined}>
                  <td>{r.rank}</td>
                  <td className="standings-player">
                    <PlayerAvatar name={r.name} passcode={r.avatarPasscode} size="sm" />
                    <Link to={`/players/${r.userId}`} title="Their profile: results and rating over time">{r.name}</Link>
                    {r.you && <span className="badge you">you</span>}
                    {r.friend && !friendsOnly && <span className="badge neutral" title="Your friend">friend</span>}
                  </td>
                  <td><strong className={r.provisional ? "rating-tag provisional" : undefined}
                              title={r.provisional ? `Provisional: ${r.games} of ${ladder.provisionalGames} games` : undefined}>
                    {r.rating}{r.provisional && <span className="rating-q">?</span>}</strong></td>
                  <td>{r.won}–{r.lost}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}

function More({ shown, total, onMore }: { shown: number; total: number; onMore: () => void }) {
  if (total <= shown) return <p className="muted small stats-count">{total} shown</p>;
  return (
    <p className="stats-count small">
      <span className="muted">{shown} of {total} shown</span> <button className="sm" onClick={onMore}>Show more</button>
    </p>
  );
}
