import { Link } from "react-router-dom";
import { useState } from "react";
import type { Schedule, SeasonTransaction } from "../../api/client";
import { EmptyState, Loading } from "../../components/Feedback";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useApi } from "../../hooks/useApi";
import CardChip from "./CardChip";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import Select from "../../components/Select";

// The Transactions tab: the league's activity feed, newest first: free-agent claims and executed
// trades. For a trade, the entry is from the proposer's side (the other player got the reverse).
// YGO-34: each entry is a card with the player's avatar, what kind it was, and the cards with their
// art on both sides, instead of a text table.
// YGO-139: grouped under a divider per week, quiet weeks included (so "nothing happened in week 3"
// is visible), with a card search and a player filter. While filtering, only weeks with a match show.

const fmtDay = (iso: string) => new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric" });

export default function TransactionsPage() {
  const { league } = useLeague();
  const { season, openChat } = useSeason();
  const base = `/leagues/${league.id}/seasons/${season.id}`;
  const feed = useApi<SeasonTransaction[]>(`${base}/transactions`);
  const schedule = useApi<Schedule>(season.status === "ACTIVE" || season.status === "COMPLETE" ? `${base}/schedule` : null);
  const [query, setQuery] = useState("");
  const [player, setPlayer] = useState("");
  const avatars = new Map(season.participants.map((p) => [p.memberId, p.avatar]));

  // Allowances the player received (or gave) in a trade, as their own chips after the cards.
  const allowances = (t: SeasonTransaction, received: boolean) =>
    t.allowances.filter((a) => (received ? a.toMemberId : a.fromMemberId) === t.memberId).map((a, i) => (
      <span key={`a${i}`} className="allowance-chip">
        + {a.quantity} {a.kind === "TRADE" ? "trade" : "free-agent claim"}{a.quantity === 1 ? "" : "s"} <span className="muted">(week {a.week})</span>
      </span>
    ));

  if (feed.error) return <p className="bad">Couldn't load the transactions ({feed.error})</p>;
  if (!feed.data) return <Loading />;

  const q = query.trim().toLowerCase();
  const filtering = q !== "" || player !== "";
  const shown = feed.data.filter((t) =>
    (!player || t.memberId === player || t.counterpartyMemberId === player)
    && (!q || [...t.added, ...t.dropped].some((c) => c.name.toLowerCase().includes(q))));

  // The weeks so far (all of them once the season is over), newest first; weeks past the schedule (the playoffs) come
  // from the transactions themselves. Before week 1 only shows when something happened then, or it's now.
  const weeks = new Map<number, { start: string | null; end: string | null }>();
  const now = schedule.data?.currentWeek ?? season.currentWeek ?? null;
  for (const w of schedule.data?.weeks ?? []) {
    if (season.status === "COMPLETE" || now === null || w.week <= now) weeks.set(w.week, { start: w.start, end: w.end });
  }
  for (const t of feed.data) if (!weeks.has(t.week)) weeks.set(t.week, { start: null, end: null });
  if (now === 0) weeks.set(0, { start: null, end: null });
  const byWeek = [...weeks.entries()].sort((x, y) => y[0] - x[0])
    .map(([week, dates]) => ({ week, dates, items: shown.filter((t) => t.week === week) }))
    .filter((w) => w.items.length > 0 || !filtering);

  const entry = (t: SeasonTransaction, i: number) => {
    const got = [...t.added.map((c) => <CardChip key={c.cardId} card={c} />), ...allowances(t, true)];
    const gave = [...t.dropped.map((c) => <CardChip key={c.cardId} card={c} />), ...allowances(t, false)];
    return (
      <li key={i} className="tx">
        <div className="tx-head">
          <PlayerAvatar name={t.player} passcode={avatars.get(t.memberId)} size="sm" />
          <Link to={`../rosters/${t.memberId}`} className="tx-player">{t.player}</Link>
          {t.kind === "TRADE" ? (
            <span className="badge">trade with <Link to={`../rosters/${t.counterpartyMemberId}`}>{t.counterparty}</Link></span>
          ) : <span className="badge good">free-agent claim</span>}
          {t.onBehalfBy && <span className="muted small">by {t.onBehalfBy}</span>}
          <span className="tx-when muted small">
            {new Date(t.at).toLocaleString(undefined, { weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" })}
          </span>
        </div>
        <div className="tx-body">
          <div className="tx-side"><h6>{t.kind === "TRADE" ? "Got" : "Picked up"}</h6>{got.length ? got : <span className="muted small">Nothing</span>}</div>
          <span className="tx-arrow" aria-hidden="true">⇄</span>
          <div className="tx-side"><h6>{t.kind === "TRADE" ? "Gave" : "Dropped"}</h6>{gave.length ? gave : <span className="muted small">Nothing</span>}</div>
        </div>
      </li>
    );
  };

  return (
    <>
      <p className="muted small">
        {season.status === "ACTIVE"
          ? <>Claim from the <Link to="../rosters/free-agents">Free agents</Link>, or propose trades in{" "}
              <button className="link inline" onClick={() => openChat()}>Messages</button>.</>
          : season.status === "COMPLETE" ? "The league is over." : "Free agency opens when the draft is complete."}
      </p>
      {feed.data.length > 0 && (
        <div className="tx-filters">
          <input type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search for a card" aria-label="Search for a card" />
          <Select value={player} onChange={setPlayer} ariaLabel="Player" options={[
            { value: "", label: "All players" },
            ...season.participants.map((p) => ({ value: p.memberId, label: p.displayName })),
          ]} />
          {filtering && (
            <span className="muted small">
              {shown.length} of {feed.data.length}{" "}
              <button className="link" onClick={() => { setQuery(""); setPlayer(""); }}>clear</button>
            </span>
          )}
        </div>
      )}
      {feed.data.length === 0 && byWeek.length === 0 ? (
        <EmptyState title="No transactions yet"><p>Claims and completed trades show up here.</p></EmptyState>
      ) : filtering && shown.length === 0 ? (
        <p className="muted">No transactions match.</p>
      ) : (
        byWeek.map(({ week, dates, items }) => (
          <section key={week} className="tx-week">
            <h5 className="tx-week-head">
              <span>{week === 0 ? "Before week 1" : `Week ${week}`}</span>
              {dates.start && dates.end && <span className="muted small">{fmtDay(dates.start)} – {fmtDay(dates.end)}</span>}
              {week === now && season.status === "ACTIVE" && <span className="pill accent">this week</span>}
            </h5>
            {items.length === 0
              ? <p className="muted small tx-quiet">No transactions this week.</p>
              : <ul className="tx-feed">{items.map(entry)}</ul>}
          </section>
        ))
      )}
    </>
  );
}
