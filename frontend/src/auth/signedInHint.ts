// Whether this browser was signed in last time, and as whom (YGO-216). Only for drawing the page before the session
// answers, so a returning player sees the outline of their own pages rather than the signed-out ones for a moment. Never
// for deciding anything: the session (auth/session.tsx) is the truth, and replaces this as soon as it loads.
//
// Kept in localStorage, so it lasts between visits; the session updates it on every load.

const KEY = "ygo.signedInAs";

export interface SignedInHint {
  /** The first word of the display name, for "Welcome back, …". */
  firstName: string;
}

export function signedInHint(): SignedInHint | null {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return null;
    const hint = JSON.parse(raw) as Partial<SignedInHint>;
    return typeof hint.firstName === "string" ? { firstName: hint.firstName } : null;
  } catch {
    return null;   // storage blocked (private mode) or an unreadable value: no hint
  }
}

/** Called with each session: the signed-in user's display name, or null when signed out. */
export function rememberSignedIn(displayName: string | null) {
  try {
    if (displayName === null) localStorage.removeItem(KEY);
    else localStorage.setItem(KEY, JSON.stringify({ firstName: firstName(displayName) } satisfies SignedInHint));
  } catch {
    // storage blocked: the page just won't have a hint next time
  }
}

export function firstName(displayName: string): string {
  return displayName.split(/\s+/)[0];
}
