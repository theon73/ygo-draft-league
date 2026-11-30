import { Link } from "react-router-dom";
import type { GauntletSummary } from "../../api/client";
import { useSession } from "../../auth/session";
import { EmptyState, Loading } from "../../components/Feedback";
import { useApi } from "../../hooks/useApi";
import { useDeleteGauntlet } from "./deleteGauntlet";
import { fmtDay } from "../explore/Explore";

// Gauntlet (YGO-43): your Gauntlets, newest first, and the way to start one. A Gauntlet is a
// standalone deck draft (pick 1 of 3 cards until the deck is full), so it lives outside leagues.
export default function GauntletsPage() {
  const { session } = useSession();
  const user = session?.user;
  const list = useApi<GauntletSummary[]>(user ? "/gauntlets" : null, user?.identity);
  const deleteGauntlet = useDeleteGauntlet();
  const remove = async (g: GauntletSummary) => {
    if (await deleteGauntlet(g)) list.reload();
  };

  if (!session) return <Loading />;

  return (
    <section className="gauntlets">
      <div className="section-head page-head">
        <h1>Gauntlet</h1>
        {user?.admin && <Link className="button ghost" to="/gauntlets/ratings">Card ratings</Link>}
        {user && <Link className="button primary" to="/gauntlets/new">New Gauntlet</Link>}
      </div>
      <p className="muted lead">
        A quick deck draft, no league needed. Each pick you choose 1 of 3 cards from a format; when you've made all your picks,
        they're your deck. Everyone drafts at their own pace, then you play each other on Dueling Nexus.
      </p>
      {!user ? (
        <EmptyState title="Sign in to play"><p>Sign in to start a Gauntlet or join one from a link.</p></EmptyState>
      ) : list.error ? (
        <p className="bad">Couldn't load your Gauntlets ({list.error})</p>
      ) : !list.data ? (
        <Loading />
      ) : list.data.length === 0 ? (
        <EmptyState title="No Gauntlets yet" actions={<Link className="button primary" to="/gauntlets/new">New Gauntlet</Link>}>
          <p>Start one and share its link, or open a link someone sent you.</p>
        </EmptyState>
      ) : (
        <ul className="gauntlet-list">
          {list.data.map((g) => (
            <li key={g.id} className="panel">
              <div className="gauntlet-row">
                <div className="gauntlet-main">
                  <Link to={`/gauntlets/${g.id}`} className="gauntlet-name">{g.name}</Link>
                  <div className="muted small">
                    {g.format.banList ?? "No ban list"} · cards to {fmtDay(g.format.tcgCutoff)} · by {g.ownerName}
                  </div>
                </div>
                <div className="gauntlet-meta">
                  <span className="pill">{g.players} {g.players === 1 ? "player" : "players"}</span>
                  {g.status === "ENDED" ? <span className="pill status-COMPLETE">Ended</span>
                    : g.youFinished ? <span className="pill">Deck done</span>
                    : <span className="pill accent">{g.yourPicks} / {g.deckSize} picks</span>}
                  {g.youOwn && (
                    <button className="ghost sm danger-text" onClick={() => void remove(g)} aria-label={`Delete ${g.name}`}>Delete</button>
                  )}
                </div>
              </div>
              {!g.youFinished && g.status === "OPEN" && (
                <div className="progress" aria-hidden="true"><span style={{ width: `${(100 * g.yourPicks) / g.deckSize}%` }} /></div>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
