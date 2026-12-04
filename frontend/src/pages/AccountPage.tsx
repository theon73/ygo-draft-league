import { useEffect, useState } from "react";
import { apiGet, apiPut, type MyProfile } from "../api/client";
import { useSession } from "../auth/session";
import { Loading, useToast } from "../components/Feedback";
import { useApi } from "../hooks/useApi";

// Usernames (YGO-83, Theo 2026-12-03): every player picks a username, unique ignoring case, 3 to 24 letters, numbers,
// spaces, _ - and .; a new player picks theirs before anything else (ChooseUsername). The Account page changes it, and
// an optional first and last name that only friends see. League display names stay per league.

const RULES = "3 to 24 letters, numbers, spaces, _ - and .";

/** A username box that checks as you type (after a short pause) whether it can be yours. */
function UsernameField({ value, current, onChange, onValid }: {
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

/** Your account: username, and an optional first and last name for friends. */
export default function AccountPage() {
  const { session, refresh } = useSession();
  const user = session?.user;
  const profile = useApi<MyProfile>(user ? "/me/profile" : null, user?.identity);
  const toast = useToast();
  const [name, setName] = useState<string | null>(null);
  const [first, setFirst] = useState("");
  const [last, setLast] = useState("");
  const [valid, setValid] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!profile.data) return;
    setName(profile.data.username);
    setFirst(profile.data.firstName ?? "");
    setLast(profile.data.lastName ?? "");
  }, [profile.data]);

  if (!session) return <Loading />;
  if (!user) return <section><h1>Your account</h1><p>Sign in to see your account.</p></section>;
  if (profile.error) return <p className="bad">Couldn't load your account ({profile.error})</p>;
  const p = profile.data;
  if (!p || name === null) return <Loading />;

  const nameChanged = name.trim() !== p.username;
  const changed = nameChanged || first.trim() !== (p.firstName ?? "") || last.trim() !== (p.lastName ?? "");
  const save = async () => {
    setBusy(true);
    try {
      await apiPut<MyProfile>("/me/profile", { ...(nameChanged ? { username: name } : {}), firstName: first, lastName: last });
      profile.reload();
      if (nameChanged) await refresh();
      toast("Saved.", "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="account-page">
      <h1>Your account</h1>
      <form className="panel account-form" onSubmit={(e) => { e.preventDefault(); if (changed && (!nameChanged || valid)) void save(); }}>
        <UsernameField value={name} current={p.username} onChange={setName} onValid={setValid} />
        <div className="account-names">
          <label className="field">
            <span>First name <span className="muted">(optional)</span></span>
            <input value={first} maxLength={40} autoComplete="given-name" onChange={(e) => setFirst(e.target.value)} />
          </label>
          <label className="field">
            <span>Last name <span className="muted">(optional)</span></span>
            <input value={last} maxLength={40} autoComplete="family-name" onChange={(e) => setLast(e.target.value)} />
          </label>
        </div>
        <p className="muted small">Only your friends see your first and last name, on your profile. Everyone sees your username.</p>
        <div className="account-actions">
          <button className="primary" type="submit" disabled={!changed || busy || (nameChanged && !valid)}>{busy ? "Saving…" : "Save"}</button>
        </div>
      </form>
    </section>
  );
}
