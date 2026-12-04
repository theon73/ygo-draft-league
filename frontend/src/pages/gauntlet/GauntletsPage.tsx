import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { apiPost, type CreateGauntletRequest, type GauntletPreset, type GauntletSummary } from "../../api/client";
import { useSession } from "../../auth/session";
import { EmptyState, Loading, useToast } from "../../components/Feedback";
import { useApi } from "../../hooks/useApi";
import { useDeleteGauntlet } from "./deleteGauntlet";
import { fmtDay } from "../explore/Explore";
import { DEFAULT_LIST_DATE, newGauntletName, STANDARD_PRESET } from "./presets";
import { rulesSentence } from "./settingsSummary";

// Gauntlet (YGO-43): a standalone deck draft (pick 1 of 3 cards until the deck is full), so it lives outside leagues.
// Since YGO-75 this is the quick start page: one click starts a Standard Gauntlet, one more any other preset, and Custom…
// opens the full form; your Gauntlets are listed below, and the admin tools sit at the bottom, for admins only.
export default function GauntletsPage() {
  const { session } = useSession();
  const user = session?.user;
  const navigate = useNavigate();
  const toast = useToast();
  const list = useApi<GauntletSummary[]>(user ? "/gauntlets" : null, user?.identity);
  const presets = useApi<GauntletPreset[]>(user ? "/gauntlet-presets" : null, user?.identity);
  const [starting, setStarting] = useState<string | null>(null);
  const deleteGauntlet = useDeleteGauntlet();
  const remove = async (g: GauntletSummary) => {
    if (await deleteGauntlet(g)) list.reload();
  };

  if (!session) return <Loading />;

  /** One click: a Gauntlet with the preset's settings (and card pool, for one of yours), straight to its first offer. */
  const start = async (p: GauntletPreset) => {
    if (!user) return;
    setStarting(p.id);
    const body: CreateGauntletRequest = { name: newGauntletName(user.displayName), tcgCutoff: p.tcgCutoff ?? DEFAULT_LIST_DATE, settings: p.settings };
    try {
      const { id } = await apiPost<{ id: string }>("/gauntlets", body);
      navigate(`/gauntlets/${id}`);
    } catch (e) {
      toast(`Couldn't start the Gauntlet: ${(e as Error).message}`, "bad");
      setStarting(null);
    }
  };
  const standard = presets.data?.find((p) => p.id === STANDARD_PRESET);
  const others = presets.data?.filter((p) => p.id !== STANDARD_PRESET) ?? [];

  return (
    <section className="gauntlets">
      <div className="section-head page-head">
        <h1>Gauntlet</h1>
        {user && <Link className="button ghost" to="/gauntlets/stats">Stats</Link>}
      </div>
      <p className="muted lead">
        A quick deck draft, no league needed. Each pick you choose 1 of 3 cards from a format; when you've made all your picks,
        they're your deck. Everyone drafts at their own pace, then you play each other on Dueling Nexus.
      </p>
      {user && (
        <div className="panel quick-start">
          <div className="quick-main">
            <div>
              <h2>Start a Gauntlet</h2>
              <p className="muted small">
                {standard ? <>{standard.summary} Cards up to March 2008; you can rename it and invite players once it's started.</>
                  : presets.error ? <span className="bad">Couldn't load the presets ({presets.error})</span> : "Loading…"}
              </p>
            </div>
            <button className="primary quick-go" disabled={!standard || starting !== null} onClick={() => standard && void start(standard)}>
              {starting === STANDARD_PRESET ? "Starting…" : "Start a Gauntlet"}
            </button>
          </div>
          <div className="quick-presets">
            <span className="muted small">Or start with</span>
            {others.map((p) => (
              <button key={p.id} className="sm" disabled={starting !== null} onClick={() => void start(p)}
                      title={p.summary ?? `${p.tcgCutoff ? `Cards up to ${fmtDay(p.tcgCutoff)}. ` : ""}${rulesSentence(p.settings)}`}>
                {starting === p.id ? "Starting…" : p.name}
              </button>
            ))}
            <Link className="button sm ghost" to="/gauntlets/new">Custom…</Link>
          </div>
        </div>
      )}
      {user && <h2 className="quick-list-head">Your Gauntlets</h2>}
      {!user ? (
        <EmptyState title="Sign in to play"><p>Sign in to start a Gauntlet or join one from a link.</p></EmptyState>
      ) : list.error ? (
        <p className="bad">Couldn't load your Gauntlets ({list.error})</p>
      ) : !list.data ? (
        <Loading />
      ) : list.data.length === 0 ? (
        <p className="muted">None yet. Start one above and share its link, or open a link someone sent you.</p>
      ) : (
        <ul className="gauntlet-list">
          {list.data.map((g) => (
            <li key={g.id} className="panel">
              <div className="gauntlet-row">
                <div className="gauntlet-main">
                  <Link to={`/gauntlets/${g.id}`} className="gauntlet-name">{g.name}</Link>
                  <div className="muted small">
                    Cards to {fmtDay(g.format.tcgCutoff)} · by {g.ownerName}
                  </div>
                </div>
                <div className="gauntlet-meta">
                  {g.toConfirm > 0 && (
                    <Link className="pill accent" to={`/gauntlets/${g.id}`}>{g.toConfirm === 1 ? "A result to confirm" : `${g.toConfirm} results to confirm`}</Link>
                  )}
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
      {user?.admin && (
        <div className="admin-tools small">
          <span className="pill">Admin</span>
          <Link to="/gauntlets/ratings">Card ratings</Link>
          <span className="muted">rate cards and bundles, edit bundles and unlock rules, review cards</span>
        </div>
      )}
    </section>
  );
}
