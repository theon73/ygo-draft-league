import { useEffect, useState } from "react";
import { apiGet, apiPost, apiPut, type DevUser } from "../api/client";
import AvatarPicker from "../components/AvatarPicker";
import PlayerAvatar from "../components/PlayerAvatar";
import { useSession } from "./session";
import { Skeleton } from "../components/Feedback";
import { signedInHint } from "./signedInHint";
import HeaderMenu, { type HeaderMenuItem } from "../components/HeaderMenu";
import { THEME_OPTIONS, useTheme } from "../theme";

// Header widget: signed in, your avatar opens the account menu; signed out, sign in. Under the dev profile, both offer
// "log in as…".
export default function AccountMenu() {
  const { session, refresh } = useSession();
  const [devUsers, setDevUsers] = useState<DevUser[]>([]);
  const [busy, setBusy] = useState(false);
  const [picking, setPicking] = useState(false);
  const [theme, setTheme] = useTheme();   // dark or light, for the whole site (YGO-246)

  useEffect(() => {
    if (session?.devLogin) apiGet<DevUser[]>("/dev/users").then(setDevUsers).catch(() => setDevUsers([]));
  }, [session?.devLogin]);

  // Before the session answers: the avatar's place, for a browser that was signed in last time (YGO-216).
  if (!session) return signedInHint() ? <div className="account"><Skeleton className="skeleton-avatar" /></div> : null;

  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    try {
      await action();
      await refresh();
    } finally {
      setBusy(false);
    }
  };

  /**
   * Dev "log in as": a full reload once signed in as them, so the whole page starts again as the new user. Refreshing
   * only the session left pages showing what they had loaded for the last user (their data, their open duel socket).
   */
  const switchTo = async (subject: string) => {
    setBusy(true);
    try {
      await apiPost("/dev/login", { subject });
      window.location.reload();
    } catch {
      setBusy(false);
    }
  };

  const user = session.user;
  const devItems: HeaderMenuItem[] = session.devLogin && devUsers.length > 0 ? [
    { kind: "divider" },
    { kind: "heading", label: "Dev: log in as" },
    ...devUsers.filter((u) => u.subject !== user?.identity?.replace(/^dev:/, ""))
      .map((u): HeaderMenuItem => ({ kind: "button", label: u.displayName, hint: u.admin ? "admin" : undefined, disabled: busy,
        onClick: () => void switchTo(u.subject) })),
  ] : [];
  return (
    <div className="account">
      {user ? (
        <>
          {/* Your avatar opens the account menu (YGO-144): profile, friends, settings, avatar, sign out. The profile
              avatar (card art, YGO-30) if chosen, else the sign-in photo, else initials. */}
          <HeaderMenu className="account-menu" align="right" label="Your account"
                      trigger={<>
                        {!user.avatar && user.avatarUrl
                          ? <img className="player-avatar md" src={user.avatarUrl} alt="" referrerPolicy="no-referrer" />
                          : <PlayerAvatar name={user.displayName} passcode={user.avatar} size="md" />}
                        {/* YGO-225 (player feedback): your name beside it, and a bigger avatar. */}
                        <span className="account-name">{user.displayName}</span>
                        <span className="menu-caret" aria-hidden="true" />
                      </>}
                      items={[
                        { kind: "heading", label: <>{user.displayName}{user.admin && <span className="badge neutral">admin</span>}</> },
                        { kind: "link", to: user.userId ? `/players/${user.userId}` : "/account", label: "Your Profile" },
                        { kind: "link", to: "/friends", label: "Friends" },
                        { kind: "button", label: "Change avatar", onClick: () => setPicking(true) },
                        { kind: "divider" },
                        { kind: "heading", label: "Theme" },
                        ...THEME_OPTIONS.map((o): HeaderMenuItem => ({ kind: "button",
                          label: o.value === theme ? `${o.label} ✓` : o.label, onClick: () => setTheme(o.value) })),
                        ...devItems,
                        { kind: "divider" },
                        { kind: "button", label: "Sign out", disabled: busy, onClick: () => void run(() => apiPost("/auth/logout")) },
                      ]} />
          {picking && (
            <AvatarPicker name={user.displayName} current={user.avatar} onClose={() => setPicking(false)}
                          scopes={[{ scope: "profile", label: "Everywhere (your profile)" }]}
                          note="Your profile avatar shows in the header and in every league where you haven't picked a different one."
                          onSave={async (choice) => {
                            await apiPut("/me/avatar", choice ?? { cardId: null });
                            await refresh();
                          }} />
          )}
        </>
      ) : (
        <>
          {session.providers.includes("google") ? (
            // A full-page navigation, not fetch: the OAuth flow redirects through Google and back.
            <a className="button primary sm" href="/api/oauth2/authorization/google">Sign in with Google</a>
          ) : (
            !session.devLogin && <span className="muted">Sign-in isn't configured</span>
          )}
          {/* Signed out under the dev profile: the same "log in as" list, from a plain menu. */}
          {devItems.length > 0 && (
            <HeaderMenu align="right" label="Dev: log in as" trigger={<>Dev: log in as <span className="menu-caret" aria-hidden="true" /></>}
                        className="dev-login" items={devItems.slice(2)} />
          )}
        </>
      )}
    </div>
  );
}
