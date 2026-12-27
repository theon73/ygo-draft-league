import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { type DuelSummary, type MatchView, duelApi, matchApi } from "../../api/duel";
import { Menu } from "../decks/DeckDialogs";
import { ByDay, MatchKind, opponentOf, timeOfDay, useDeleteDuel, without } from "./duelLists";

/** How many finished duels and matches show before "Show more". */
const PAGE = 12;

type Item = { kind: "duel"; at: string; duel: DuelSummary } | { kind: "match"; at: string; match: MatchView };

/**
 * Your finished duels and matches with their replays (YGO-203), on your own profile: the duel pages list only what's
 * still open. Bot duels and hand tests, and matches against people (their games inside them), newest first, by day.
 */
export default function DuelHistory() {
  const [duels, setDuels] = useState<DuelSummary[] | null>(null);
  const [matches, setMatches] = useState<MatchView[] | null>(null);
  const [shown, setShown] = useState(PAGE);
  const reload = useCallback(() => {
    duelApi.list().then(setDuels).catch(() => setDuels([]));
    matchApi.mine().then(setMatches).catch(() => setMatches([]));
  }, []);
  useEffect(reload, [reload]);

  if (duels === null || matches === null) return <p className="muted small">Loading…</p>;
  const items: Item[] = [
    // A game against a person shows inside its match; a duel that couldn't go on shows so it can be deleted.
    ...duels.filter((d) => d.status !== "ACTIVE" && d.purpose !== "PERSON").map((d): Item => ({ kind: "duel", at: d.createdAt, duel: d })),
    ...matches.filter((m) => m.you !== null && m.status === "FINISHED").map((m): Item => ({ kind: "match", at: m.createdAt, match: m })),
  ].sort((a, b) => b.at.localeCompare(a.at));
  if (items.length === 0) return <p className="muted small">No finished duels yet. Their replays show here.</p>;
  return (
    <>
      <ByDay items={items.slice(0, shown)} when={(i) => i.at} label="Finished duels"
             keyOf={(i) => (i.kind === "duel" ? i.duel.id : i.match.code)}
             render={(i) => (i.kind === "duel" ? <DuelItem key={i.duel.id} duel={i.duel} onDeleted={(id) => { setDuels((l) => without(l, (x) => x.id === id)); reload(); }} /> : <MatchItem key={i.match.code} m={i.match} />)} />
      {items.length > shown && <button className="link small" onClick={() => setShown((n) => n + PAGE)}>Show more</button>}
    </>
  );
}

function DuelItem({ duel, onDeleted }: { duel: DuelSummary; onDeleted: (id: string) => void }) {
  const { remove, deleting } = useDeleteDuel(duel, onDeleted);
  const r = duel.result;
  const outcome = duel.status === "VOID" ? "Couldn't go on" : !r ? "" : r.winner === null ? "Draw" : r.winner === duel.player ? "Won" : "Lost";
  const title = duel.purpose === "HAND_TEST" ? "Hand test" : duel.opponent ? `vs ${duel.opponent}` : duel.purpose === "TEST" ? "Test duel" : "Duel";
  return (
    <li className={`duel-list-item${deleting ? " deleting" : ""}`} aria-busy={deleting}>
      <div><strong className="duel-list-name" title={title}>{title}</strong> <span className="pill kind-pill">{duel.hardBot ? "Hard bot" : "Bot"}</span></div>
      <span className={`duel-outcome ${outcome === "Won" ? "won" : outcome === "Lost" ? "lost" : ""}`}>{outcome}</span>
      <span className="muted duel-list-date">{deleting ? "Deleting…" : timeOfDay(duel.createdAt)}</span>
      <div className="duel-row-actions">
        {duel.status === "FINISHED" && <Link to={`/duels/${duel.id}/replay`} className="button sm">Watch replay</Link>}
        <Menu label="More" items={[{ label: "Delete", danger: true, onClick: () => void remove() }]} />
      </div>
    </li>
  );
}

function MatchItem({ m }: { m: MatchView }) {
  const navigate = useNavigate();
  const other = opponentOf(m);
  const title = `vs ${other?.name ?? "?"}`;
  const won = m.winner === m.you;
  const mine = m.you === 1 ? [m.guestWins, m.hostWins] : [m.hostWins, m.guestWins];
  const outcome = m.expired ? "Closed" : m.winner === null ? "Draw" : `${won ? "Won" : "Lost"}${m.settings.bestOf > 1 ? ` ${mine[0]}–${mine[1]}` : ""}`;
  const games = m.games.filter((g) => g.status === "FINISHED");
  return (
    <li className="duel-list-item">
      <div><Link to={`/duels/match/${m.code}`} className="duel-list-name" title={title}><strong>{title}</strong></Link> <MatchKind m={m} /></div>
      <span className={`duel-outcome ${m.winner === null ? "" : won ? "won" : "lost"}`}>{m.forfeitedBy !== null ? `${outcome} (forfeit)` : outcome}</span>
      <span className="muted duel-list-date">{timeOfDay(m.createdAt)}</span>
      <div className="duel-row-actions">
        {games.length === 1 ? <Link to={`/duels/${games[0].duelId}/replay`} className="button sm">Watch replay</Link>
          : games.map((g) => (
            <Link key={g.duelId} to={`/duels/${g.duelId}/replay`} className={`button sm ${g.replayed ? "ghost" : ""}`}
                  title={`Game ${m.games.indexOf(g) + 1}${g.replayed ? ", replayed: didn't count" : ""}: watch its replay`}>
              G{m.games.indexOf(g) + 1}
            </Link>
          ))}
        {/* Every row ends in a ⋯, so the replay buttons line up with the bot duels' (whose ⋯ holds Delete). */}
        <Menu label="More" items={[{ label: "Open the match", onClick: () => navigate(`/duels/match/${m.code}`) }]} />
      </div>
    </li>
  );
}
