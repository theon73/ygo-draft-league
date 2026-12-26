import { useCallback, useEffect, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { apiGet, apiPost, joinedPath, type InboxItem, type InboxView, type InviteJoined } from "../api/client";
import { useToast } from "./Feedback";
import PlayerAvatar from "./PlayerAvatar";

// The bell in the header (YGO-82): an unread count, and a panel of what happened, newest first. Home's Needs you is the
// to-do list; this is the record. The count is polled (once a minute, when the tab regains focus, and on each page
// change), and at once when the inbox stream says something arrived (YGO-260). Opening an entry marks it read.

const POLL_MS = 60_000;

function ago(iso: string): string {
  const s = Math.max(0, (Date.now() - new Date(iso).getTime()) / 1000);
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.floor(s / 60)} min ago`;
  if (s < 86400) return `${Math.floor(s / 3600)} h ago`;
  if (s < 7 * 86400) return `${Math.floor(s / 86400)} d ago`;
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric" });
}

export default function Bell({ identity }: { identity: string }) {
  const [unread, setUnread] = useState(0);
  const [open, setOpen] = useState(false);
  const [view, setView] = useState<InboxView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const location = useLocation();
  const navigate = useNavigate();
  const toast = useToast();
  const box = useRef<HTMLDivElement>(null);

  const poll = useCallback(() => {
    apiGet<{ unread: number }>("/inbox/unread").then((r) => setUnread(r.unread)).catch(() => { /* keep the last count */ });
  }, []);
  const load = useCallback(() => {
    apiGet<InboxView>("/inbox").then((v) => { setView(v); setUnread(v.unread); setError(null); }).catch((e: Error) => setError(e.message));
  }, []);

  useEffect(() => {
    poll();
    const timer = window.setInterval(poll, POLL_MS);
    window.addEventListener("focus", poll);
    window.addEventListener("inbox-changed", poll);   // the inbox stream (ChallengeToasts, YGO-260): something new, now
    return () => { window.clearInterval(timer); window.removeEventListener("focus", poll); window.removeEventListener("inbox-changed", poll); };
  }, [poll, identity]);
  useEffect(() => { poll(); setOpen(false); }, [location.pathname, location.search, poll]);
  useEffect(() => { if (open) load(); }, [open, load]);

  // Close on a click outside or Escape.
  useEffect(() => {
    if (!open) return;
    const click = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false); };
    const key = (e: KeyboardEvent) => { if (e.key === "Escape") setOpen(false); };
    document.addEventListener("mousedown", click);
    document.addEventListener("keydown", key);
    return () => { document.removeEventListener("mousedown", click); document.removeEventListener("keydown", key); };
  }, [open]);

  const openItem = async (i: InboxItem) => {
    if (!i.read) await apiPost(`/inbox/${i.id}/read`).catch(() => undefined);
    setOpen(false);
    if (i.link) navigate(i.link);
    else load();
  };
  const readAll = async () => {
    await apiPost("/inbox/read").catch(() => undefined);
    load();
  };
  const answer = async (i: InboxItem, join: boolean) => {
    if (!i.invite) return;
    setBusy(i.id);
    try {
      if (join) {
        const joined = await apiPost<InviteJoined>(`/site-invites/${i.invite.id}/accept`);
        setOpen(false);
        navigate(joinedPath(joined));
      } else {
        await apiPost(`/site-invites/${i.invite.id}/decline`);
        load();
      }
    } catch (e) {
      toast((e as Error).message, "bad");
      load();
    } finally {
      setBusy(null);
    }
  };

  return (
    <div className="bell" ref={box}>
      <button className={`bell-button${unread > 0 ? " has-unread" : ""}`} onClick={() => setOpen((o) => !o)}
              aria-label={unread > 0 ? `Notifications, ${unread} unread` : "Notifications"} aria-expanded={open}>
        <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
          <path d="M12 3a6 6 0 0 0-6 6v3.6L4.3 15.4A1 1 0 0 0 5.2 17h13.6a1 1 0 0 0 .9-1.6L18 12.6V9a6 6 0 0 0-6-6Zm0 18a2.5 2.5 0 0 0 2.4-2h-4.8a2.5 2.5 0 0 0 2.4 2Z"
                fill="currentColor" />
        </svg>
        {unread > 0 && <span className="bell-count">{unread > 99 ? "99+" : unread}</span>}
      </button>
      {open && (
        <div className="bell-panel" role="dialog" aria-label="Notifications">
          <div className="bell-head">
            <strong>Notifications</strong>
            {(view?.unread ?? 0) > 0 && <button className="link small" onClick={() => void readAll()}>Mark all read</button>}
          </div>
          {error ? <p className="bad small bell-empty">Couldn't load them ({error})</p>
            : !view ? <p className="muted small bell-empty">Loading…</p>
            : view.items.length === 0 ? <p className="muted small bell-empty">Nothing yet. Friend requests, invites, results and trades show up here.</p>
            : (
              <ul className="bell-list">
                {view.items.map((i) => (
                  <li key={i.id} className={i.read ? "read" : "unread"}>
                    <button className="bell-item" onClick={() => void openItem(i)}>
                      {i.actor ? <PlayerAvatar name={i.actor} passcode={i.actorAvatar} size="sm" /> : <span className="bell-avatar-blank" aria-hidden="true" />}
                      <span className="bell-text">
                        <span className="bell-title">{i.title}{i.count > 1 && <span className="muted"> ({i.count})</span>}</span>
                        {i.detail && <span className="bell-detail">{i.detail}</span>}
                        <span className="bell-when">{ago(i.at)}</span>
                      </span>
                      {!i.read && <span className="bell-dot" aria-label="unread" />}
                    </button>
                    {i.invite && (
                      <div className="bell-invite">
                        {i.invite.status === "PENDING" ? (
                          <>
                            <button className="primary sm" disabled={busy !== null} onClick={() => void answer(i, true)}>Join</button>
                            <button className="ghost sm" disabled={busy !== null} onClick={() => void answer(i, false)}>Decline</button>
                          </>
                        ) : (
                          <span className="muted small">{i.invite.status === "ACCEPTED" ? "Joined" : i.invite.status === "DECLINED" ? "Declined" : "No longer open"}</span>
                        )}
                      </div>
                    )}
                  </li>
                ))}
              </ul>
            )}
        </div>
      )}
    </div>
  );
}
