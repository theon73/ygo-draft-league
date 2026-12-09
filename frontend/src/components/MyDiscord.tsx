import { useState } from "react";
import { Link } from "react-router-dom";
import { apiPut, type MyDiscord } from "../api/client";
import { useApi } from "../hooks/useApi";
import { useToast } from "./Feedback";
import InfoTip from "./InfoTip";

// Your Discord pings, on your own profile (YGO-139; they were on each league's settings page before): your Discord user
// id once, entered by hand (Discord only pings by id, so a typed @name wouldn't work), and for each of your leagues
// whether its "on the clock" messages should @mention you.
export default function MyDiscordWidget() {
  const mine = useApi<MyDiscord>("/me/discord");
  const [id, setId] = useState<string | null>(null); // null = not edited: show the saved id
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const toast = useToast();
  if (!mine.data) return mine.error ? <p className="bad">Couldn't load your Discord settings ({mine.error})</p> : null;
  const m = mine.data;
  const shown = id ?? m.discordUserId ?? "";

  const run = async (change: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setError(null);
    try {
      await change();
      setId(null);
      toast(done);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
      mine.reload();
    }
  };
  const saveId = () => {
    const value = (id ?? "").trim();
    void run(() => apiPut("/me/discord", { discordUserId: value }), value ? "Discord user ID saved." : "Discord user ID removed.");
  };

  return (
    <>
      <h2>Discord pings <InfoTip>Get @mentioned in a league's Discord channel when you're on the clock in its draft.</InfoTip></h2>
      <details className="how-to">
        <summary>How do I find my Discord user ID?</summary>
        <ol>
          <li>In Discord, open User Settings → Advanced and turn on Developer Mode.</li>
          <li>Right-click your name (or tap and hold it) and choose Copy User ID.</li>
          <li>Paste it below.</li>
        </ol>
      </details>
      <form className="input-row" onSubmit={(e) => { e.preventDefault(); saveId(); }}>
        <input value={shown} onChange={(e) => setId(e.target.value)} inputMode="numeric" placeholder="e.g. 284104569123456789"
               aria-label="Your Discord user ID" />
        <button type="submit" disabled={busy || id === null || id.trim() === (m.discordUserId ?? "")}>Save ID</button>
      </form>
      {m.leagues.length > 0 && (
        <>
          <h5>Ping me in</h5>
          <ul className="ping-list">
            {m.leagues.map((l) => (
              <li key={l.leagueId}>
                <label className="check">
                  <input type="checkbox" checked={l.ping} disabled={busy || !m.discordUserId}
                         onChange={(e) => void run(() => apiPut(`/leagues/${l.leagueId}/notifications/me`, { ping: e.target.checked }),
                           e.target.checked ? `You'll be pinged in ${l.name}.` : `No more pings in ${l.name}.`)} />{" "}
                  <Link to={`/leagues/${l.leagueId}`}>{l.name}</Link>
                  {!l.postsOnTheClock && <span className="muted small"> · doesn't post "on the clock" messages yet</span>}
                </label>
              </li>
            ))}
          </ul>
          {!m.discordUserId && <p className="muted small">Save your Discord user ID first.</p>}
        </>
      )}
      {error && <p className="bad">{error}</p>}
    </>
  );
}
