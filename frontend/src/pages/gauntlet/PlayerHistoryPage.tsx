import { useLayoutEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import type { GauntletHistory } from "../../api/client";
import { useSession } from "../../auth/session";
import { Loading } from "../../components/Feedback";
import PlayerAvatar from "../../components/PlayerAvatar";
import { useApi } from "../../hooks/useApi";
import { FriendButton } from "../FriendsPage";

// A player's ladder history (YGO-79): their rating now and at its best, a line of their rating after each result, and
// every confirmed result that moved it, newest first. Opened from a name on the Ladder. A Gauntlet is named and linked
// only when you play in it too; others show as "another Gauntlet".

type Entry = GauntletHistory["entries"][number];

function signed(n: number): string {
  return n > 0 ? `+${n}` : n < 0 ? `−${-n}` : "±0";
}

function day(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

export default function PlayerHistoryPage() {
  const { userId = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const history = useApi<GauntletHistory>(user ? `/gauntlet-ladder/players/${userId}` : null, `${user?.identity}-${userId}`);
  const h = history.data;

  if (!session) return <Loading />;
  if (!user) return <section><h1>Player</h1><p>Sign in to see the ladder.</p></section>;
  if (history.status === 404) return <section><h1>Player not found</h1><p><Link to="/gauntlets/stats">Back to the ladder</Link></p></section>;
  if (history.error) return <p className="bad">Couldn't load the history ({history.error})</p>;
  if (!h) return <Loading />;

  return (
    <section className="player-history">
      <p className="crumbs"><Link to="/gauntlets">Gauntlet</Link> / <Link to="/gauntlets/stats">Ladder</Link></p>
      <div className="history-head">
        <PlayerAvatar name={h.name} passcode={h.avatarPasscode} size="lg" />
        <div>
          <div className="history-name">
            <h1>{h.name}{h.you && <span className="badge">you</span>}</h1>
            <FriendButton userId={h.userId} name={h.name} relation={h.friend.relation} canRequest={h.friend.canRequest} onChanged={history.reload} />
          </div>
          {h.rating === null ? <p className="muted">No confirmed games yet.</p> : (
            <p className="history-facts">
              <span><strong>{h.rating}</strong>{h.provisional && <span className="rating-q" title="Provisional: fewer than 10 games">?</span>} rating</span>
              {h.rank !== null && <span>#{h.rank} on the ladder</span>}
              <span>{h.won}–{h.lost} in games</span>
              {h.peak !== null && <span>best {h.peak}</span>}
            </p>
          )}
        </div>
      </div>

      {h.entries.length > 0 && (
        <>
          <RatingChart entries={[...h.entries].reverse()} start={h.start} />
          <div className="table-scroll">
            <table className="standings history-table">
              <thead><tr>
                <th>Date</th><th>Opponent</th><th title="Games won – lost">Games</th>
                <th title="Your deck's score v theirs, when the result was reported" className="hide-phone">Decks</th>
                <th title="How much it moved the rating">Change</th><th title="Rating after it">Rating</th>
                <th className="hide-phone">Gauntlet</th>
              </tr></thead>
              <tbody>
                {h.entries.map((e, i) => (
                  <tr key={i}>
                    <td className="history-date">{day(e.at)}</td>
                    <td className="standings-player">
                      <PlayerAvatar name={e.opponent} passcode={e.opponentAvatar} size="sm" />
                      <Link to={`/gauntlets/players/${e.opponentId}`}>{e.opponent}</Link>
                    </td>
                    <td><strong>{e.won}–{e.lost}</strong></td>
                    <td className="hide-phone muted">{e.deckScore?.toFixed(1) ?? "–"} v {e.opponentDeckScore?.toFixed(1) ?? "–"}</td>
                    <td className={e.change > 0 ? "trend up" : e.change < 0 ? "trend down" : undefined}>{signed(e.change)}</td>
                    <td>{e.ratingAfter}</td>
                    <td className="hide-phone history-gauntlet">
                      {e.gauntletId ? <Link to={`/gauntlets/${e.gauntletId}`}>{e.gauntlet}</Link> : <span className="muted">another Gauntlet</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </section>
  );
}

const HEIGHT = 200;
const PAD = { top: 14, right: 16, bottom: 26, left: 44 };

/**
 * The rating after each result, oldest to newest, as one line (one point per result, evenly spaced: results come in
 * bursts, so a time axis would bunch them). A dashed line marks the starting rating. Hover or tap a point for its result.
 */
function RatingChart({ entries, start }: { entries: Entry[]; start: number }) {
  const box = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(640);
  const [hover, setHover] = useState<number | null>(null);
  useLayoutEffect(() => {
    const el = box.current;
    if (!el) return;
    const ro = new ResizeObserver(() => setWidth(el.clientWidth));
    ro.observe(el);
    setWidth(el.clientWidth);
    return () => ro.disconnect();
  }, []);

  // Points: the starting rating, then the rating after each result.
  const values = [start, ...entries.map((e) => e.ratingAfter)];
  const lo = Math.min(...values), hi = Math.max(...values);
  const span = Math.max(40, hi - lo);
  const min = Math.floor((lo - span * 0.15) / 10) * 10, max = Math.ceil((hi + span * 0.15) / 10) * 10;
  const innerW = Math.max(10, width - PAD.left - PAD.right), innerH = HEIGHT - PAD.top - PAD.bottom;
  const x = (i: number) => PAD.left + (values.length === 1 ? innerW / 2 : (i / (values.length - 1)) * innerW);
  const y = (v: number) => PAD.top + (1 - (v - min) / (max - min)) * innerH;
  const path = values.map((v, i) => `${i === 0 ? "M" : "L"}${x(i).toFixed(1)},${y(v).toFixed(1)}`).join(" ");
  const ticks = [min, Math.round((min + max) / 2 / 10) * 10, max];

  // Hovering anywhere picks the nearest result (bigger targets than the points themselves).
  const onMove = (clientX: number) => {
    const rect = box.current!.getBoundingClientRect();
    const px = clientX - rect.left;
    const i = values.length === 1 ? 0 : Math.round(((px - PAD.left) / innerW) * (values.length - 1));
    setHover(Math.max(1, Math.min(values.length - 1, i)));   // point 0 is the start, not a result
  };
  const e = hover !== null ? entries[hover - 1] : null;

  return (
    <figure className="rating-chart" aria-label="Rating after each result">
      <div ref={box} className="rating-chart-box" onMouseMove={(ev) => onMove(ev.clientX)} onMouseLeave={() => setHover(null)}
           onTouchStart={(ev) => onMove(ev.touches[0].clientX)}>
        <svg width={width} height={HEIGHT} role="img" aria-label={`Rating from ${start} to ${values[values.length - 1]} over ${entries.length} results`}>
          {ticks.map((t) => (
            <g key={t}>
              <line x1={PAD.left} x2={width - PAD.right} y1={y(t)} y2={y(t)} className="chart-grid" />
              <text x={PAD.left - 8} y={y(t)} className="chart-axis" textAnchor="end" dominantBaseline="middle">{t}</text>
            </g>
          ))}
          <line x1={PAD.left} x2={width - PAD.right} y1={y(start)} y2={y(start)} className="chart-start" />
          <text x={width - PAD.right} y={y(start) - 5} className="chart-axis" textAnchor="end">start {start}</text>
          <path d={path} className="chart-line" />
          {hover !== null && <line x1={x(hover)} x2={x(hover)} y1={PAD.top} y2={HEIGHT - PAD.bottom} className="chart-crosshair" />}
          {values.length <= 40 && values.slice(1).map((v, i) => (
            <circle key={i} cx={x(i + 1)} cy={y(v)} r={hover === i + 1 ? 5 : 3} className="chart-dot" />
          ))}
          {hover !== null && values.length > 40 && <circle cx={x(hover)} cy={y(values[hover])} r={5} className="chart-dot" />}
          <text x={PAD.left} y={HEIGHT - 6} className="chart-axis">first result</text>
          <text x={width - PAD.right} y={HEIGHT - 6} className="chart-axis" textAnchor="end">latest</text>
        </svg>
        {e && (
          <div className="chart-tip" style={{ left: Math.min(Math.max(x(hover!), 90), width - 90) }}>
            <strong>{e.ratingAfter}</strong> <span className={e.change > 0 ? "trend up" : e.change < 0 ? "trend down" : undefined}>{signed(e.change)}</span>
            <div className="muted small">{e.won}–{e.lost} v {e.opponent} · {day(e.at)}</div>
          </div>
        )}
      </div>
    </figure>
  );
}
