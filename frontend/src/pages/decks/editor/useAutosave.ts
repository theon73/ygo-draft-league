import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "../../../api/client";
import { deckApi } from "../../../api/decks";
import type { DeckList } from "./deckState";

// Saves the editor's list a moment after each change (YGO-129). There's no Save button: the header shows "Saving…" and
// "Saved". Saves go one at a time; changes made during a save are saved right after it.
//
// Each save sends the deck's `version`. If the deck was saved somewhere else since (another tab or device), the server
// answers 409 and saving stops until the person chooses: reload the other copy, or keep theirs (`overwrite`).

export type SaveStatus =
  | { kind: "saved" }
  | { kind: "pending" }                      // changed, waiting for the debounce or the save in flight
  | { kind: "error"; message: string }
  | { kind: "conflict" };

const DEBOUNCE_MS = 700;

export function useAutosave(deckId: string, initialVersion: number, list: DeckList, rev: number) {
  const [status, setStatus] = useState<SaveStatus>({ kind: "saved" });
  const latest = useRef({ list, rev });
  latest.current = { list, rev };
  const version = useRef(initialVersion);
  const savedRev = useRef(rev);
  const inFlight = useRef<Promise<void> | null>(null);
  const blocked = useRef(false);

  /** Saves now if anything is unsaved; resolves once it's saved (or failed). */
  const flush = useCallback(async (): Promise<void> => {
    while (inFlight.current) await inFlight.current;
    if (blocked.current) return;
    const { list, rev } = latest.current;
    if (rev === savedRev.current) return;
    setStatus({ kind: "pending" });
    const run = deckApi.saveCards(deckId, version.current, list)
      .then((s) => {
        version.current = s.version;
        savedRev.current = rev;
        setStatus(latest.current.rev === rev ? { kind: "saved" } : { kind: "pending" });
      })
      .catch((e: Error) => {
        if (e instanceof ApiError && e.status === 409) {
          blocked.current = true;
          setStatus({ kind: "conflict" });
        } else {
          setStatus({ kind: "error", message: e.message });
        }
      })
      .finally(() => { inFlight.current = null; });
    inFlight.current = run;
    await run;
  }, [deckId]);

  useEffect(() => {
    if (rev === savedRev.current) return;
    if (!blocked.current) setStatus({ kind: "pending" });
    const t = window.setTimeout(() => void flush(), DEBOUNCE_MS);
    return () => window.clearTimeout(t);
  }, [rev, flush]);

  // Leaving the page: save what's left. Closing the tab sends the last change with `keepalive`, so the browser finishes
  // the request after the page is gone; only while an earlier save is still on its way (the last one has to wait for its
  // version) does the browser ask first.
  useEffect(() => {
    const onBeforeUnload = (e: BeforeUnloadEvent) => {
      if (blocked.current) return;
      if (inFlight.current) { e.preventDefault(); return; }
      const { list, rev } = latest.current;
      if (rev === savedRev.current) return;
      savedRev.current = rev;
      void deckApi.saveCards(deckId, version.current, list, true)
        .then((s) => { version.current = s.version; })   // if the page stays after all
        .catch(() => { savedRev.current = -1; });
    };
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => {
      window.removeEventListener("beforeunload", onBeforeUnload);
      void flush();   // navigating within the site
    };
  }, [deckId, flush]);

  /** After loading a fresh copy from the server (its list's rev starts again at 0). */
  const reset = useCallback((freshVersion: number, freshRev = 0) => {
    version.current = freshVersion;
    savedRev.current = freshRev;
    blocked.current = false;
    setStatus({ kind: "saved" });
  }, []);

  /** Keep this tab's list over the other copy: save it on top of the server's current version. */
  const overwrite = useCallback(async () => {
    const fresh = await deckApi.get(deckId);
    version.current = fresh.version;
    blocked.current = false;
    savedRev.current = -1;   // unsaved, whatever rev the list is at
    await flush();
  }, [deckId, flush]);

  return { status, flush, reset, overwrite };
}
