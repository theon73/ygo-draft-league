import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { apiGet, apiPost, type Invitable } from "../api/client";
import { useToast } from "./Feedback";
import PlayerAvatar from "./PlayerAvatar";

// Invite friends from the site (YGO-82): a button that opens a list of your friends to tick, for a Gauntlet (any player,
// while joining is open) or a league (its owner). Friends only (Theo, 2026-12-03); anyone else still gets the link.
// `base` is the Gauntlet's or league's API path, e.g. "/gauntlets/abc" or "/leagues/xyz".
export default function InviteFriends({ base, what, className = "sm" }: { base: string; what: string; className?: string }) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button className={className} onClick={() => setOpen(true)}>Invite friends</button>
      {open && <InviteDialog base={base} what={what} onClose={() => setOpen(false)} />}
    </>
  );
}

function InviteDialog({ base, what, onClose }: { base: string; what: string; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const toast = useToast();
  const [friends, setFriends] = useState<Invitable[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [chosen, setChosen] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
    apiGet<Invitable[]>(`${base}/invitable`).then(setFriends).catch((e: Error) => setError(e.message));
  }, [base]);

  const toggle = (id: string) => setChosen((c) => {
    const next = new Set(c);
    if (next.has(id)) next.delete(id); else next.add(id);
    return next;
  });
  const send = async () => {
    setBusy(true);
    try {
      const { sent } = await apiPost<{ sent: number }>(`${base}/site-invites`, { userIds: [...chosen] });
      toast(sent === 1 ? "Invite sent." : `${sent} invites sent.`, "good");
      onClose();
    } catch (e) {
      toast((e as Error).message, "bad");
      setBusy(false);
    }
  };

  return (
    <dialog ref={ref} className="confirm invite-friends" aria-labelledby="invite-friends-title"
            onCancel={(e) => { e.preventDefault(); onClose(); }}
            onClick={(e) => { if (e.target === ref.current) onClose(); }}>
      <div className="dialog-body">
        <h4 id="invite-friends-title">Invite friends to {what}</h4>
        {error ? <p className="bad">{error}</p>
          : !friends ? <p className="muted">Loading…</p>
          : friends.length === 0 ? (
            <p className="muted">You have no friends to invite yet. <Link to="/friends" onClick={onClose}>Add friends</Link>, or send the invite link.</p>
          ) : (
            <ul className="invite-friend-list">
              {friends.map((f) => (
                <li key={f.userId}>
                  <label className={f.state !== "CAN_INVITE" ? "muted" : undefined}>
                    <input type="checkbox" disabled={f.state !== "CAN_INVITE"} checked={chosen.has(f.userId)} onChange={() => toggle(f.userId)} />
                    <PlayerAvatar name={f.name} passcode={f.avatarPasscode} size="sm" />
                    <span>{f.name}</span>
                    {f.state === "IN" && <span className="badge neutral">already in</span>}
                    {f.state === "INVITED" && <span className="badge neutral">invited</span>}
                  </label>
                </li>
              ))}
            </ul>
          )}
        <p className="muted small">They'll see it in their notifications and on Home, with Join and Decline.</p>
        <div className="dialog-actions">
          <button className="ghost" onClick={onClose}>Cancel</button>
          <button className="primary" disabled={busy || chosen.size === 0} onClick={() => void send()}>
            {chosen.size > 1 ? `Invite ${chosen.size}` : "Invite"}
          </button>
        </div>
      </div>
    </dialog>
  );
}
