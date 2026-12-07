import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ApiError } from "../../api/client";
import { type DuelSummary, type PracticeDeck, duelApi } from "../../api/duel";
import { useSession } from "../../auth/session";

/**
 * Duels (YGO-112): start a practice duel with one of your finished Gauntlet decks against the bot, who plays a random
 * finished Gauntlet deck from the same card pool; and your duels so far, to carry on or look back at.
 */
export default function DuelsPage() {
  const { session } = useSession();
  const navigate = useNavigate();
  const [decks, setDecks] = useState<PracticeDeck[] | null>(null);
  const [duels, setDuels] = useState<DuelSummary[] | null>(null);
  const [starting, setStarting] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!session?.user) return;
    duelApi.practiceDecks().then(setDecks).catch(() => setDecks([]));
    duelApi.list().then(setDuels).catch(() => setDuels([]));
  }, [session?.user]);

  if (session && !session.user) {
    return (
      <div className="page">
        <h1>Duels</h1>
        <p>Sign in to duel.</p>
      </div>
    );
  }

  async function start(deck: string) {
    setStarting(deck);
    setError(null);
    try {
      const { id } = await duelApi.startPractice(deck);
      navigate(`/duels/${id}`);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Couldn't start the duel");
      setStarting(null);
    }
  }

  const active = duels?.filter((d) => d.status === "ACTIVE") ?? [];
  const done = duels?.filter((d) => d.status !== "ACTIVE") ?? [];

  return (
    <div className="page duels-page">
      <h1>Duels</h1>

      {active.length > 0 && (
        <section>
          <h2>Carry on</h2>
          <ul className="duel-list">{active.map((d) => <DuelRow key={d.id} duel={d} />)}</ul>
        </section>
      )}

      <section>
        <h2>Practice</h2>
        <p className="muted">
          Pick one of your finished Gauntlet decks. The bot plays a random finished Gauntlet deck from the same card pool.
        </p>
        {error && <p className="bad" role="alert">{error}</p>}
        {decks === null ? (
          <p className="muted">Loading…</p>
        ) : decks.length === 0 ? (
          <p>You have no finished Gauntlet decks yet. <Link to="/gauntlets">Draft one in a Gauntlet</Link>, then come back.</p>
        ) : (
          <ul className="duel-list">
            {decks.map((d) => (
              <li key={d.id} className="duel-list-item">
                <div>
                  <strong>{d.name}</strong>
                  <span className="muted"> · {d.gauntlet} · cards to {formatDate(d.tcgCutoff)}</span>
                </div>
                <button type="button" disabled={starting !== null} onClick={() => start(d.id)}>
                  {starting === d.id ? "Starting…" : "Duel the bot"}
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      {done.length > 0 && (
        <section>
          <h2>Finished</h2>
          <ul className="duel-list">{done.map((d) => <DuelRow key={d.id} duel={d} />)}</ul>
        </section>
      )}
    </div>
  );
}

function DuelRow({ duel }: { duel: DuelSummary }) {
  const r = duel.result;
  const outcome = duel.status === "VOID" ? "Can't be resumed"
    : !r ? "In progress"
    : r.winner === null ? "Draw" : r.winner === duel.player ? "Won" : "Lost";
  return (
    <li className="duel-list-item">
      <div>
        <strong>{duel.opponent ? `vs ${duel.opponent}` : duel.purpose === "TEST" ? "Test duel" : "Duel"}</strong>
        <span className="muted"> · {new Date(duel.createdAt).toLocaleString()}</span>
      </div>
      <span className={`duel-outcome ${outcome === "Won" ? "won" : outcome === "Lost" ? "lost" : ""}`}>{outcome}</span>
      {duel.status !== "VOID" && <Link to={`/duels/${duel.id}`} className="button ghost">{duel.status === "ACTIVE" ? "Resume" : "View"}</Link>}
    </li>
  );
}

function formatDate(iso: string): string {
  return new Date(`${iso}T00:00:00`).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
}
