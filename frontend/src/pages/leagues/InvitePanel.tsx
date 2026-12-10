import { useState, type FormEvent } from "react";
import { apiDelete, apiPost, inviteLink, type InviteView } from "../../api/client";
import InfoTip from "../../components/InfoTip";
import InviteFriends from "../../components/InviteFriends";
import { useToast } from "../../components/Feedback";
import { useApi } from "../../hooks/useApi";
import InviteList, { copyText } from "./InviteList";
import Select from "../../components/Select";

// Inviting people into a league (YGO-38 on the Members page; on the Players tab since YGO-140, when Members merged
// into it): invite friends, make a link for anyone, the links out, and placeholders for people without an account.
// Each placeholder's row offers its own claim link (useInvites().copyClaimLink).

/** The league's invites (owner only: null for everyone else), and a placeholder's claim link, made if needed and copied. */
export function useInvites(leagueId: string, owner: boolean) {
  const invites = useApi<InviteView[]>(owner ? `/leagues/${leagueId}/invites` : null);
  const toast = useToast();
  const claimFor = (memberId: string) => invites.data?.find((i) => i.kind === "CLAIM" && i.seatId === memberId) ?? null;
  const copyClaimLink = async (memberId: string, name: string) => {
    const code = claimFor(memberId)?.code
      ?? (await apiPost<InviteView>(`/leagues/${leagueId}/invites`, { placeholderId: memberId, expiresInDays: 30 })).code;
    invites.reload();
    await copyText(inviteLink(code));
    toast(`Claim link for ${name} copied. Whoever opens it takes over this seat.`);
  };
  return { invites, claimFor, copyClaimLink };
}

export default function InvitePanel({ leagueId, leagueName, invites, onMembersChanged }: {
  leagueId: string; leagueName: string; invites: ReturnType<typeof useInvites>["invites"]; onMembersChanged: () => void;
}) {
  const [error, setError] = useState<string | null>(null);
  const revoke = async (code: string) => {
    setError(null);
    try {
      await apiDelete(`/leagues/${leagueId}/invites/${code}`);
      invites.reload();
    } catch (e) {
      setError((e as Error).message);
    }
  };
  return (
    <aside className="panel invite-panel" id="invite">
      <h4>Invite people <InfoTip>
        Anyone with the link can join while it's valid. To hand a placeholder's seat to someone, use the claim link on their row instead.
      </InfoTip></h4>
      <p className="invite-friends-line">
        <InviteFriends base={`/leagues/${leagueId}`} what={leagueName} />
        <span className="muted small">or make a link for anyone:</span>
      </p>
      <CreateInvite leagueId={leagueId} onCreated={invites.reload} />
      {invites.error && <p className="bad">Couldn't load invites ({invites.error})</p>}
      {invites.data && <InviteList invites={invites.data} onRevoke={(code) => void revoke(code)} />}
      {error && <p className="bad">{error}</p>}
      <AddPlaceholder leagueId={leagueId} onAdded={onMembersChanged} />
    </aside>
  );
}

function AddPlaceholder({ leagueId, onAdded }: { leagueId: string; onAdded: () => void }) {
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await apiPost(`/leagues/${leagueId}/members/placeholders`, { displayName: name });
      setName("");
      onAdded();
    } catch (err) {
      setError((err as Error).message);
    }
  };
  return (
    <div className="invite-block">
      <h5>Add a placeholder <InfoTip>
        A named seat for someone without an account yet, so you can set up the league now. Send them its claim link later.
      </InfoTip></h5>
      <form onSubmit={submit} className="stack-form">
        <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Name" maxLength={40} required aria-label="Placeholder name" />
        <button type="submit" disabled={!name.trim()}>Add</button>
      </form>
      {error && <p className="bad">{error}</p>}
    </div>
  );
}

function CreateInvite({ leagueId, onCreated }: { leagueId: string; onCreated: () => void }) {
  const [days, setDays] = useState("7");
  const [maxUses, setMaxUses] = useState("");
  const [error, setError] = useState<string | null>(null);
  const toast = useToast();
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      const created = await apiPost<InviteView>(`/leagues/${leagueId}/invites`, {
        expiresInDays: days === "never" ? null : Number(days),
        maxUses: maxUses.trim() === "" ? null : Number(maxUses),
      });
      setMaxUses("");
      onCreated();
      await copyText(inviteLink(created.code));
      toast("Invite link created and copied.");
    } catch (err) {
      setError((err as Error).message);
    }
  };
  return (
    <>
      <form onSubmit={submit} className="stack-form">
        <Select value={days} onChange={setDays} ariaLabel="Expires" options={[
          { value: "1", label: "Expires in 1 day" },
          { value: "7", label: "Expires in 7 days" },
          { value: "30", label: "Expires in 30 days" },
          { value: "never", label: "Never expires" },
        ]} />
        <input
          value={maxUses}
          onChange={(e) => setMaxUses(e.target.value.replace(/\D/g, ""))}
          placeholder="Max uses (blank = any)"
          inputMode="numeric"
          aria-label="Max uses"
        />
        <button type="submit" className="primary">Create link</button>
      </form>
      {error && <p className="bad">{error}</p>}
    </>
  );
}
