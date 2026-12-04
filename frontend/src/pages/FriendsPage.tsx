import { useState } from "react";
import { Link, Navigate, useNavigate, useParams } from "react-router-dom";
import {
  apiDelete, apiPost, friendLink, type FriendLinkPreview, type FriendPerson, type FriendRelation, type FriendsView,
} from "../api/client";
import { useSession } from "../auth/session";
import { Loading, useConfirm, useToast } from "../components/Feedback";
import PlayerAvatar from "../components/PlayerAvatar";
import { useApi } from "../hooks/useApi";
import { copyText } from "./leagues/InviteList";
import { rememberPendingPath } from "./InvitePage";

// Friends (YGO-81). No search by name (Theo, 2026-12-03): display names aren't unique, and strangers could send requests.
// Instead you share your friend link (whoever opens it becomes your friend at once, since you gave it to them), or press
// Add beside someone you've shared a Gauntlet or league with (they accept or decline). Names link to the ladder history.

function since(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

/** Runs a friends call with a toast; resolves true when it worked. */
function useFriendAction() {
  const toast = useToast();
  return async (call: () => Promise<unknown>, done?: string) => {
    try {
      await call();
      if (done) toast(done, "good");
      return true;
    } catch (e) {
      toast((e as Error).message, "bad");
      return false;
    }
  };
}

export default function FriendsPage() {
  const { session } = useSession();
  const user = session?.user;
  const view = useApi<FriendsView>(user ? "/friends" : null, user?.identity);
  const act = useFriendAction();
  const confirm = useConfirm();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);

  if (!session) return <Loading />;
  if (!user) return <section><h1>Friends</h1><p>Sign in to see your friends.</p></section>;
  if (view.error) return <p className="bad">Couldn't load your friends ({view.error})</p>;
  const v = view.data;
  if (!v) return <Loading />;

  const run = async (key: string, call: () => Promise<unknown>, done?: string) => {
    setBusy(key);
    if (await act(call, done)) view.reload();
    setBusy(null);
  };
  const remove = async (p: FriendPerson) => {
    if (!(await confirm({ title: `Remove ${p.name}?`, message: <>You'll stop being friends. Either of you can add the other again later.</>,
      confirmLabel: "Remove", danger: true }))) return;
    await run(p.userId, () => apiDelete(`/friends/${p.userId}`), `Removed ${p.name}.`);
  };
  const newLink = async () => {
    if (!(await confirm({ title: "Make a new friend link?", message: <>Your current link stops working. Friends you made with it stay friends.</>,
      confirmLabel: "Make a new link" }))) return;
    await run("link", () => apiPost("/friends/link"), "New link made.");
  };
  const name = (p: { userId: string; name: string; avatarPasscode: number | null }) => (
    <span className="friend-who">
      <PlayerAvatar name={p.name} passcode={p.avatarPasscode} size="sm" />
      <Link to={`/gauntlets/players/${p.userId}`} title="Their Gauntlet results and rating">{p.name}</Link>
    </span>
  );

  return (
    <section className="friends">
      <h1>Friends</h1>

      {v.incoming.length > 0 && (
        <div className="panel friends-section friends-incoming">
          <h2>Asked to be your friend <span className="muted">{v.incoming.length}</span></h2>
          <ul className="friend-list">
            {v.incoming.map((p) => (
              <li key={p.userId}>
                {name(p)}
                <span className="muted small friend-when">asked {since(p.since)}</span>
                <span className="friend-actions">
                  <button className="primary sm" disabled={busy !== null} onClick={() => void run(p.userId, () => apiPost(`/friends/${p.userId}/accept`), `You and ${p.name} are friends.`)}>Accept</button>
                  <button className="ghost sm" disabled={busy !== null} onClick={() => void run(p.userId, () => apiDelete(`/friends/${p.userId}`))}>Decline</button>
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}

      <div className="panel friends-section friend-link">
        <div>
          <h2>Your friend link</h2>
          <p className="muted small">Send it to someone: when they open it and sign in, you're friends. Only share it with people you want to add.</p>
        </div>
        <div className="friend-link-actions">
          <button className="primary sm" onClick={() => void copyText(friendLink(v.linkCode)).then(() => toast("Friend link copied."))}>Copy friend link</button>
          <button className="ghost sm" disabled={busy !== null} onClick={() => void newLink()}>New link</button>
        </div>
      </div>

      <div className="panel friends-section">
        <h2>Your friends <span className="muted">{v.friends.length}</span></h2>
        {v.friends.length === 0 ? <p className="muted">None yet. Share your link, or add someone you've played with below.</p> : (
          <ul className="friend-list">
            {v.friends.map((p) => (
              <li key={p.userId}>
                {name(p)}
                <span className="muted small friend-when">since {since(p.since)}</span>
                <span className="friend-actions">
                  <button className="ghost sm danger-text" disabled={busy !== null} onClick={() => void remove(p)}>Remove</button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>

      {v.outgoing.length > 0 && (
        <div className="panel friends-section">
          <h2>Waiting for them <span className="muted">{v.outgoing.length}</span></h2>
          <ul className="friend-list">
            {v.outgoing.map((p) => (
              <li key={p.userId}>
                {name(p)}
                <span className="muted small friend-when">asked {since(p.since)}</span>
                <span className="friend-actions">
                  <button className="ghost sm" disabled={busy !== null} onClick={() => void run(p.userId, () => apiDelete(`/friends/${p.userId}`), "Request cancelled.")}>Cancel</button>
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}

      <div className="panel friends-section">
        <h2>People you've played with</h2>
        {v.suggestions.length === 0 ? <p className="muted">Nobody else yet: people you share a Gauntlet or league with show up here.</p> : (
          <ul className="friend-list">
            {v.suggestions.map((p) => (
              <li key={p.userId}>
                {name(p)}
                <span className="muted small">{[
                  p.gauntlets > 0 && `${p.gauntlets} ${p.gauntlets === 1 ? "Gauntlet" : "Gauntlets"}`,
                  p.leagues > 0 && `${p.leagues} ${p.leagues === 1 ? "league" : "leagues"}`,
                ].filter(Boolean).join(" and ")} together</span>
                <span className="friend-actions">
                  <button className="sm" disabled={busy !== null} onClick={() => void run(p.userId, () => apiPost(`/friends/${p.userId}/request`), `Asked ${p.name}.`)}>Add</button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}

/**
 * Add, Requested, Accept or "Friends" for someone on their ladder history page: a request only to someone you've played
 * with (`canRequest`); anyone else needs your link.
 */
export function FriendButton({ userId, name, relation, canRequest, onChanged }: {
  userId: string; name: string; relation: FriendRelation; canRequest: boolean; onChanged: () => void;
}) {
  const act = useFriendAction();
  const [busy, setBusy] = useState(false);
  const run = async (call: () => Promise<unknown>, done: string) => {
    setBusy(true);
    if (await act(call, done)) onChanged();
    setBusy(false);
  };
  if (relation === "YOU") return null;
  if (relation === "FRIENDS") return <Link className="badge friend-badge" to="/friends">Friends</Link>;
  if (relation === "OUTGOING") return <span className="badge neutral" title={`Waiting for ${name} to accept`}>Asked</span>;
  if (relation === "INCOMING") {
    return <button className="primary sm" disabled={busy} onClick={() => void run(() => apiPost(`/friends/${userId}/accept`), `You and ${name} are friends.`)}>Accept friend request</button>;
  }
  if (!canRequest) return null;
  return <button className="sm" disabled={busy} onClick={() => void run(() => apiPost(`/friends/${userId}/request`), `Asked ${name}.`)}>Add friend</button>;
}

/** Someone's friend link (`/friend/<code>`): the preview works signed out; adding needs an account. */
export function FriendLinkPage() {
  const { code = "" } = useParams();
  const { session } = useSession();
  const user = session?.user;
  const navigate = useNavigate();
  const preview = useApi<FriendLinkPreview>(`/friend-links/${encodeURIComponent(code)}`, user?.identity ?? "signed-out");
  const act = useFriendAction();
  const [busy, setBusy] = useState(false);

  if (preview.status === 404) {
    return <section><h2>Friend link not found</h2><p>This link isn't valid any more. Ask for a new one.</p></section>;
  }
  if (preview.error) return <p className="bad">Couldn't load the link ({preview.error})</p>;
  if (!preview.data || !session) return <Loading />;
  const p = preview.data;
  if (p.relation === "YOU") return <Navigate to="/friends" replace />;

  const add = async () => {
    setBusy(true);
    if (await act(() => apiPost(`/friend-links/${encodeURIComponent(code)}/accept`), `You and ${p.name} are friends.`)) navigate("/friends");
    else setBusy(false);
  };

  return (
    <section className="friend-invite">
      <PlayerAvatar name={p.name} passcode={p.avatarPasscode} size="lg" />
      <h2>{p.name} wants to be friends</h2>
      {p.relation === "FRIENDS" ? (
        <p>You're already friends. <Link to="/friends">See your friends</Link></p>
      ) : !user ? (
        <>
          <p>Sign in to add them. Friends show on each other's Gauntlet ladder.</p>
          {session.providers.includes("google") && (
            <a className="button" href="/api/oauth2/authorization/google" onClick={() => rememberPendingPath(`/friend/${code}`)}>
              Sign in with Google
            </a>
          )}
          {session.devLogin && <p className="muted">Or use "Dev: log in as…" in the header.</p>}
        </>
      ) : (
        <>
          <p className="muted">They sent you this link, so you'll be friends straight away.</p>
          <button className="primary" disabled={busy} onClick={() => void add()}>Add {p.name} as a friend</button>
        </>
      )}
    </section>
  );
}
