import { useState } from "react";
import { Navigate, useNavigate, useParams } from "react-router-dom";
import { apiPost, type GauntletInvitePreview } from "../../api/client";
import { useSession } from "../../auth/session";
import { Loading } from "../../components/Feedback";
import { rulesSentence } from "./settingsSummary";
import { useApi } from "../../hooks/useApi";
import { fmtDay } from "../explore/Explore";
import { rememberPendingPath } from "../../auth/pendingPath";

// A Gauntlet's invite link (YGO-43). The preview works signed out; joining needs an account. If
// you've already joined, it just takes you there.
export default function GauntletInvitePage() {
  const { code = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const navigate = useNavigate();
  const preview = useApi<GauntletInvitePreview>(`/gauntlet-invites/${encodeURIComponent(code)}`, user?.identity ?? "signed-out");
  const [error, setError] = useState<string | null>(null);
  const [joining, setJoining] = useState(false);

  if (preview.status === 404) {
    return <section><h2>Invite not found</h2><p>This link isn't valid. Check you copied all of it, or ask for a new one.</p></section>;
  }
  if (preview.error) return <p className="bad">Couldn't load the invite ({preview.error})</p>;
  if (!preview.data || !session) return <Loading />;
  const p = preview.data;
  if (p.gauntletId) return <Navigate to={`/gauntlets/${p.gauntletId}`} replace />;

  const join = async () => {
    setJoining(true);
    setError(null);
    try {
      const { id } = await apiPost<{ id: string }>(`/gauntlet-invites/${encodeURIComponent(code)}/join`);
      navigate(`/gauntlets/${id}`);
    } catch (e) {
      setError((e as Error).message);
      setJoining(false);
    }
  };
  const s = p.settings;

  return (
    <section>
      <h2>You're invited to a Gauntlet: {p.name}</h2>
      <p>
        {p.ownerName} started a deck draft: {s.deckSize} picks, choosing 1 of {s.offerSize} cards each time, from
        {" "}cards released by {fmtDay(p.format.tcgCutoff)}.
        {" "}{p.players} {p.players === 1 ? "player has" : "players have"} joined.
      </p>
      <p className="muted">{rulesSentence(s)}</p>
      {p.status === "ENDED" ? (
        <p className="bad">This Gauntlet has ended, so it can't be joined any more.</p>
      ) : !user ? (
        <>
          <p>Sign in to join.</p>
          {session.providers.includes("google") && (
            <a className="button" href="/api/oauth2/authorization/google" onClick={() => rememberPendingPath(`/gauntlet-invite/${code}`)}>
              Sign in with Google
            </a>
          )}
          {session.devLogin && <p className="muted">Or use "Dev: log in as…" in the header.</p>}
        </>
      ) : (
        <button className="primary" onClick={() => void join()} disabled={joining}>Join and start drafting</button>
      )}
      {error && <p className="bad">{error}</p>}
    </section>
  );
}
