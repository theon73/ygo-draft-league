import { useLayoutEffect, useRef, useState } from "react";
import { Link, Navigate, useParams } from "react-router-dom";
import type { GauntletHistory } from "../../api/client";
import PlayerAvatar from "../../components/PlayerAvatar";
import InfoTip from "../../components/InfoTip";
import { RATING_INFO } from "./ratingInfo";

// A player's ladder history (YGO-79): a line of their rating after each result, and every confirmed result that moved it,
// newest first. Since YGO-84 these are parts of the profile page (ProfilePage), and the old address redirects there. A
// Gauntlet is named and linked only when you play in it too; others show as "another Gauntlet".

export type Entry = GauntletHistory["entries"][number];

export function signed(n: number): string {
  return n > 0 ? `+${n}` : n < 0 ? `−${-n}` : "±0";
}

export function day(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

/** The old history page's address (YGO-79) now opens the player's profile (YGO-84), where the history lives. */
export default function PlayerHistoryPage() {
  const { userId = "" } = useParams();
  return <Navigate to={`/players/${userId}`} replace />;
}

/** Every confirmed result, newest first: opponent (to their profile), games, decks, change and rating after. */
export function HistoryTable({ entries }: { entries: Entry[] }) {
  return (
          <div className="table-scroll">
            <table className="standings history-table">
              <thead><tr>
                <th>Date</th><th>Opponent</th><th>Games</th>
                <th className="hide-phone">Decks<InfoTip label="About Decks">Your deck's score v theirs, when the result was reported. A stronger deck is expected to win more, so the rating moves less when it does.</InfoTip></th>
                <th>Change<InfoTip label="About Change">How much the result moved the rating.</InfoTip></th>
                <th>Rating<InfoTip label="About Rating">The rating after it. {RATING_INFO}</InfoTip></th>
                <th className="hide-phone">Gauntlet</th>
              </tr></thead>
              <tbody>
                {entries.map((e, i) => (
                  <tr key={i}>
                    <td className="history-date">{day(e.at)}</td>
                    <td className="standings-player">
                      <PlayerAvatar name={e.opponent} passcode={e.opponentAvatar} size="sm" />
                      <Link to={`/players/${e.opponentId}`}>{e.opponent}</Link>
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
  );
}

const DEFAULT_HEIGHT = 200, MIN_HEIGHT = 110, MAX_HEIGHT = 360;
const PAD = { top: 14, right: 16, bottom: 26, left: 44 };

/**
 * The rating after each result, oldest to newest, as one line (one point per result, evenly spaced: results come in
 * bursts, so a time axis would bunch them). A dashed line marks the starting rating. Hover or tap a point for its result.
 */
export function RatingChart({ entries, start, fill = false }: { entries: Entry[]; start: number; fill?: boolean }) {
  const box = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(640);
  // `fill` (YGO-203, the profile fitting the window): as tall as the space its box is given, within limits; without it,
  // or where the box isn't given a height (a phone, where the page scrolls), the usual HEIGHT.
  const [boxHeight, setBoxHeight] = useState(0);
  const HEIGHT = fill && boxHeight >= MIN_HEIGHT ? Math.min(boxHeight, MAX_HEIGHT) : DEFAULT_HEIGHT;
  const [hover, setHover] = useState<number | null>(null);
  useLayoutEffect(() => {
    const el = box.current;
    if (!el) return;
    const ro = new ResizeObserver(() => { setWidth(el.clientWidth); setBoxHeight(el.clientHeight); });
    ro.observe(el);
    setWidth(el.clientWidth);
    setBoxHeight(el.clientHeight);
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
    <figure className={`rating-chart ${fill ? "fill" : ""}`} aria-label="Rating after each result">
      <div ref={box} className={`rating-chart-box ${fill ? "fill" : ""}`} onMouseMove={(ev) => onMove(ev.clientX)} onMouseLeave={() => setHover(null)}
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
