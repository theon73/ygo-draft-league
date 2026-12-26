import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { useLocation, useNavigate } from "react-router-dom";
import { apiGet, apiPost, type InboxItem, type InboxView } from "../api/client";
import { matchApi, type MatchView } from "../api/duel";
import { openEventStream } from "../hooks/eventStream";
import { useInDuel } from "../pages/duel/duelFocus";
import { useToast } from "./Feedback";
import PlayerAvatar from "./PlayerAvatar";

// A challenge pops up with Accept and Decline (YGO-260), wherever you are on the site. The inbox stream
// (/api/inbox/events) says when a notification reaches you; this then looks at the inbox for challenges that arrived
// since the page opened (older ones are in the bell) and at each one's match, so it only offers what can still be done:
//  - a challenge reserved for you (Gauntlet, or "Play again"): your deck is already set, so Accept joins it and opens
//    the match, and Decline turns it down;
//  - your league match, started by your opponent: you pick a deck for it, so Open takes you there; Later just closes
//    this (it still has to be played);
//  - an invite to someone's lobby: anyone with the link may join, so Join takes you there; Not now closes this.
// While you're playing a duel they wait (useInDuel), and they're shown once each (per tab).

interface Challenge { item: InboxItem; match: MatchView }

const SHOWN_KEY = "challenge-toasts.shown";
/** Challenges a little older than the page still pop up: one sent as you arrived. */
const GRACE_MS = 60_000;

function shown(): Set<string> {
  try { return new Set(JSON.parse(sessionStorage.getItem(SHOWN_KEY) ?? "[]") as string[]); } catch { return new Set(); }
}
function remember(id: string) {
  try { sessionStorage.setItem(SHOWN_KEY, JSON.stringify([...shown(), id].slice(-50))); } catch { /* fine: it may pop up again */ }
}
const codeOf = (link: string | null) => link?.match(/^\/duels\/match\/([^/?#]+)$/)?.[1];

export default function ChallengeToasts({ identity }: { identity: string }) {
  const [list, setList] = useState<Challenge[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const inDuel = useInDuel();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const toast = useToast();
  const since = useRef(Date.now() - GRACE_MS);

  const look = useCallback(async () => {
    const view = await apiGet<InboxView>("/inbox").catch(() => null);
    if (!view) return;
    const seen = shown();
    const fresh = view.items.filter((i) => i.kind === "DUEL_INVITE" && !i.read && !seen.has(i.id) && codeOf(i.link)
      && Date.parse(i.at) >= since.current);
    for (const item of fresh) {
      remember(item.id);
      const match = await matchApi.get(codeOf(item.link)!).catch(() => null);
      // Only what's still open and not yours: a lobby, or a challenge for you.
      if (!match || match.status !== "OPEN" || match.you === 0 || (match.challenge && match.you !== 1)) continue;
      setList((l) => (l.some((c) => c.item.id === item.id) ? l : [...l, { item, match }]));
    }
  }, []);

  useEffect(() => {
    since.current = Date.now() - GRACE_MS;
    setList([]);
    return openEventStream("/api/inbox/events", {
      inbox: () => {
        window.dispatchEvent(new Event("inbox-changed"));   // the bell's count, at once
        void look();
      },
    });
  }, [identity, look]);

  // Already on the match's page: that page asks, so this goes.
  useEffect(() => {
    setList((l) => l.filter((c) => c.item.link !== pathname));
  }, [pathname]);

  const done = (c: Challenge) => {
    setList((l) => l.filter((x) => x.item.id !== c.item.id));
    void apiPost(`/inbox/${c.item.id}/read`).catch(() => undefined);
  };
  const run = async (c: Challenge, what: () => Promise<unknown>, go: boolean) => {
    setBusy(c.item.id);
    try {
      await what();
      done(c);
      if (go) navigate(c.item.link!);
    } catch (e) {
      toast((e as Error).message, "bad");
      done(c);
    } finally {
      setBusy(null);
    }
  };

  if (inDuel || list.length === 0) return null;
  // Into the body: the header (where this mounts) is a containing block for fixed boxes, so on a phone a box fixed to
  // the screen's bottom would sit above the header instead.
  return createPortal(
    <div className="challenge-toasts" role="region" aria-label="Challenges">
      {list.slice(0, 3).map((c) => {
        const m = c.match;
        const code = m.code;
        const reserved = m.challenge && m.you === 1;
        const wait = busy === c.item.id;
        return (
          <div key={c.item.id} className="challenge-toast" role="alertdialog" aria-label={c.item.title}>
            <PlayerAvatar name={m.host.name} passcode={m.host.avatarPasscode} />
            <div className="challenge-toast-text">
              <strong>{c.item.title}</strong>
              {c.item.detail && <span className="muted small">{c.item.detail}</span>}
            </div>
            <div className="challenge-toast-actions">
              {reserved && !m.league ? (
                <>
                  <button type="button" className="primary sm" disabled={wait} onClick={() => void run(c, () => matchApi.join(code), true)}>
                    {wait ? "Accepting…" : "Accept"}
                  </button>
                  <button type="button" className="ghost sm" disabled={wait} onClick={() => void run(c, () => matchApi.decline(code), false)}>Decline</button>
                </>
              ) : (
                <>
                  <button type="button" className="primary sm" onClick={() => { done(c); navigate(c.item.link!); }}>{m.league ? "Open" : "Join"}</button>
                  <button type="button" className="ghost sm" onClick={() => done(c)}>{m.league ? "Later" : "Not now"}</button>
                </>
              )}
            </div>
          </div>
        );
      })}
    </div>,
    document.body,
  );
}
