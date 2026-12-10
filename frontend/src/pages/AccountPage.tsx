import { useEffect, useState } from "react";
import { Navigate } from "react-router-dom";
import { apiGet, apiPut } from "../api/client";
import { useSession } from "../auth/session";
import { Loading, useToast } from "../components/Feedback";

// Usernames (YGO-83, Theo 2026-12-03): every player picks a username, unique ignoring case, 3 to 24 letters, numbers,
// spaces, _ - and .; a new player picks theirs before anything else (ChooseUsername). Since YGO-84 you change it, your
// first and last name (friends only) and your avatar in place on your own profile. League display names stay per league.

const RULES = "3 to 24 letters, numbers, spaces, _ - and .";

/** A username box that checks as you type (after a short pause) whether it can be yours. */
export function UsernameField({ value, current, onChange, onValid }: {
  value: string; current?: string; onChange: (v: string) => void; onValid: (ok: boolean) => void;
}) {
  const [problem, setProblem] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);
  useEffect(() => {
    const name = value.trim();
    if (!name) { setProblem(null); onValid(false); return; }
    setChecking(true);
    onValid(false);
    // Debounced: wait for a pause in typing before asking the server.
    const t = window.setTimeout(() => {
      apiGet<{ username: string; problem: string | null }>(`/me/username-check?name=${encodeURIComponent(name)}`)
        .then((r) => { setProblem(r.problem); onValid(r.problem === null); })
        .catch((e: Error) => setProblem(e.message))
        .finally(() => setChecking(false));
    }, 350);
    return () => window.clearTimeout(t);
  }, [value, onValid]);
  return (
    <label className="field">
      <span>Username</span>
      <input value={value} maxLength={24} autoFocus autoComplete="username" spellCheck={false} onChange={(e) => onChange(e.target.value)} />
      <span className={`small ${problem ? "bad" : "muted"}`}>
        {problem ?? (checking ? "Checking…" : value.trim() === current ? "Your username" : value.trim() ? "Available" : RULES)}
      </span>
    </label>
  );
}

/** The first thing a new player sees after signing in: pick a username (their sign-in name is suggested). */
export function ChooseUsername({ suggested }: { suggested: string }) {
  const { refresh } = useSession();
  const toast = useToast();
  const [name, setName] = useState(suggested.replace(/ \d+$/, ""));
  const [valid, setValid] = useState(false);
  const [busy, setBusy] = useState(false);
  const save = async () => {
    setBusy(true);
    try {
      await apiPut("/me/profile", { username: name });
      await refresh();
    } catch (e) {
      toast((e as Error).message, "bad");
      setBusy(false);
    }
  };
  return (
    <section className="choose-username panel">
      <h1>Pick a username</h1>
      <p className="muted">It's how other players see you: on the ladder, in Gauntlets and leagues. It must be unique; you can change it later.</p>
      <form onSubmit={(e) => { e.preventDefault(); if (valid) void save(); }}>
        <UsernameField value={name} onChange={setName} onValid={setValid} />
        <button className="primary" type="submit" disabled={!valid || busy}>{busy ? "Saving…" : "Continue"}</button>
      </form>
    </section>
  );
}

/** The old account page (YGO-83): since YGO-84 you edit your username, name and avatar on your own profile. */
export default function AccountPage() {
  const { session } = useSession();
  if (!session) return <Loading />;
  const id = session.user?.userId;
  return id ? <Navigate to={`/players/${id}`} replace /> : <section><h1>Your Account</h1><p>Sign in to see your account.</p></section>;
}
