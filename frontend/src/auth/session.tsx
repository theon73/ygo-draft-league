import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from "react";
import { type Session, setLibraryEditor } from "../api/client";
import { clearApiCache, fetchShared } from "../api/cache";
import { rememberSignedIn } from "./signedInHint";

// The signed-in user is needed all over the app (header, admin buttons, later league pages), so
// it's loaded once and shared through React context instead of each page fetching it.
// refresh() re-reads it after logging in or out.

interface SessionState {
  session: Session | null; // null while the first load is in flight
  error: string | null;
  refresh: () => Promise<void>;
}

const SessionContext = createContext<SessionState | null>(null);

export function SessionProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [error, setError] = useState<string | null>(null);

  // Who the kept API answers belong to (api/cache.ts): when that changes, they're dropped. Undefined until the first load.
  const identity = useRef<string | null | undefined>(undefined);

  // The first load joins the request main.tsx started before React (api/prefetch.ts); refresh() asks again.
  const load = useCallback(async (fresh: boolean) => {
    try {
      const s = await fetchShared<Session>("/auth/session", fresh);
      const who = s.user?.identity ?? null;
      if (identity.current !== undefined && identity.current !== who) clearApiCache();
      identity.current = who;
      rememberSignedIn(s.user?.displayName ?? null);
      setLibraryEditor(s.user?.admin ?? false);
      setSession(s);
      setError(null);
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);
  const refresh = useCallback(() => load(true), [load]);

  useEffect(() => {
    void load(false);
  }, [load]);

  return <SessionContext.Provider value={{ session, error, refresh }}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionState {
  const ctx = useContext(SessionContext);
  if (!ctx) throw new Error("useSession must be used inside <SessionProvider>");
  return ctx;
}
