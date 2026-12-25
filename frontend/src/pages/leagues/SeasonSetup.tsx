import PlayerAvatar from "../../components/PlayerAvatar";
import InfoTip from "../../components/InfoTip";
import { useState } from "react";
import { apiDelete, apiPatch, apiPost, apiPut } from "../../api/client";
import PlayerLink from "../../components/PlayerLink";
import InvitePanel, { useInvites } from "./InvitePanel";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";
import { useConfirm } from "../../components/Feedback";
import TeamAvatarPicker, { avatarScopes } from "./TeamAvatar";
import Select from "../../components/Select";

// A member's role. Commissioner and player are independent, so a person can be both; "none" means they're in the
// league and just follow along. (Underneath, roles belong to the league's season.)
type SeasonRole = "none" | "player" | "commissioner" | "both";

const ROLE_LABEL: Record<SeasonRole, string> = {
  none: "—",
  player: "Player",
  commissioner: "Commissioner",
  both: "Commissioner & player",
};

const roleOf = (commissioner: boolean, player: boolean): SeasonRole =>
  commissioner && player ? "both" : commissioner ? "commissioner" : player ? "player" : "none";

interface Row {
  memberId: string;
  displayName: string;
  placeholder: boolean;
  owner: boolean;
  you: boolean;
  userId: string | null;
  commissioner: boolean;
  seat: number | null; // null if not playing
  teamName: string | null;
}

/**
 * The Players tab: everyone in the league, with their role, seat and team name. Since YGO-140 it's also where the
 * league's people are managed (the Members page merged into it): the owner invites people, adds placeholders, hands
 * out claim links and removes members, and anyone changes their own avatar here. In the setup wizard (YGO-32,
 * `wizard`) the seat order is left out: drawing it is its own moment on the Overview.
 */
export default function SeasonSetup({ wizard = false }: { wizard?: boolean } = {}) {
  const { league } = useLeague();
  const { season, reload, reloadLeague } = useSeason();
  const [error, setError] = useState<string | null>(null);
  const [picking, setPicking] = useState<Row | null>(null);
  const [renaming, setRenaming] = useState<string | null>(null);   // the member whose name is being edited
  const confirm = useConfirm();
  const base = `/leagues/${league.id}/seasons/${season.id}`;
  const manage = season.canManage;
  const isOwner = league.myRole === "OWNER" && !league.archivedAt;   // a deleted league is read-only (YGO-103)
  const { invites, claimFor, copyClaimLink } = useInvites(league.id, isOwner);

  const act = async (change: () => Promise<unknown>) => {
    setError(null);
    try {
      await change();
      reload();
      reloadLeague();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  // One row per member: players in seat order, then commissioners who don't play, then everyone else in the league,
  // by name.
  const players = season.participants;
  const commissionerIds = new Set(season.commissioners.map((c) => c.memberId));
  const ownerId = season.commissioners.find((c) => c.owner)?.memberId;
  const memberInfo = new Map(league.members.map((m) => [m.id, m]));
  const row = (memberId: string, displayName: string, placeholder: boolean): Row => {
    const p = players.find((x) => x.memberId === memberId);
    return {
      memberId, displayName, placeholder,
      owner: memberId === ownerId,
      you: memberInfo.get(memberId)?.you ?? false,
      userId: memberInfo.get(memberId)?.userId ?? null,
      commissioner: commissionerIds.has(memberId),
      seat: p?.seat ?? null,
      teamName: p?.teamName ?? null,
    };
  };
  const rows: Row[] = [
    ...players.map((p) => row(p.memberId, p.displayName, p.placeholder)),
    ...season.commissioners.filter((c) => !players.some((p) => p.memberId === c.memberId))
      .map((c) => row(c.memberId, c.displayName, false)),
    ...league.members
      .filter((m) => !players.some((p) => p.memberId === m.id) && !commissionerIds.has(m.id))
      .map((m) => row(m.id, m.displayName, m.placeholder)),
  ];
  const me = league.members.find((m) => m.you);
  const avatarOf = (memberId: string) =>
    players.find((p) => p.memberId === memberId)?.avatar ?? league.members.find((m) => m.id === memberId)?.avatar;
  // After the draft (YGO-139): your team's name and avatar, if you haven't given it them yet (the overview links here).
  const mine = players.find((p) => p.you);
  const meMember = league.members.find((m) => m.you);
  const noAvatar = !!mine && !mine.ownAvatar && !meMember?.ownAvatar;
  const needsLook = !!mine && !wizard && (season.status === "DRAFTING" || season.status === "ACTIVE") && !league.archivedAt && (mine.teamName === null || noAvatar);
  const following = !!me && !season.youPlay && !commissionerIds.has(me.id) && me.id !== ownerId;

  const seats = manage && season.editable && !wizard;
  const actions = seats || isOwner;
  const remove = async (r: Row) => {
    if (!(await confirm({ title: `Remove ${r.displayName} from ${league.name}?`, confirmLabel: "Remove", danger: true }))) return;
    void act(async () => { await apiDelete(`/leagues/${league.id}/members/${r.memberId}`); invites.reload(); });
  };

  // Your own name in the league, or anyone's as a commissioner (YGO-172), like team names. A claimed placeholder keeps
  // the name the owner gave its seat until its member changes it here.
  const canRename = (r: Row) => !league.archivedAt && (r.you || manage);
  const rename = async (r: Row, displayName: string) => {
    setError(null);
    try {
      await apiPatch(`/leagues/${league.id}/members/${r.memberId}`, { displayName });
      setRenaming(null);
      reload();
      reloadLeague();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const setRole = (r: Row, role: SeasonRole) =>
    act(() => apiPut(`${base}/members/${r.memberId}`, {
      commissioner: role === "commissioner" || role === "both",
      player: role === "player" || role === "both",
    }));

  const move = (seatIndex: number, delta: number) => {
    const order = players.map((p) => p.memberId);
    const [moved] = order.splice(seatIndex, 1);
    order.splice(seatIndex + delta, 0, moved);
    void act(() => apiPut(`${base}/seats`, { memberIds: order }));
  };

  const randomize = async () => {
    const again = season.lastDraw ? " This replaces the current order." : "";
    if (!(await confirm({
      title: "Draw the seat order at random?",
      message: `A random order for ${players.length} players.${again} Every draw is recorded and visible to the league.`,
      confirmLabel: "Draw seats",
    }))) return;
    void act(() => apiPost(`${base}/seats/randomize`));
  };

  // The owner always commissions; placeholders can't (no account). Once the season has started,
  // who plays is fixed, so only options that keep the player status are offered.
  const optionsFor = (r: Row): SeasonRole[] => {
    let options: SeasonRole[] = r.owner ? ["commissioner", "both"] : r.placeholder ? ["none", "player"] : ["none", "player", "commissioner", "both"];
    if (!season.editable) {
      const plays = r.seat !== null;
      options = options.filter((o) => (o === "player" || o === "both") === plays);
    }
    return options;
  };

  return (
    <>
      {!season.editable && <p className="muted">The draft has started, so who plays and the seat order are fixed. Commissioners can still change.</p>}
      {error && <p className="bad">{error}</p>}
      {needsLook && mine && (
        <div className="callout">
          <span className="grow">
            <strong>Make your team yours.</strong>{" "}
            {mine.teamName === null && noAvatar ? "Give it a name (edit, in your row) and pick a card's art as its avatar."
              : mine.teamName === null ? "Give it a name: edit, in your row below." : "Pick a card's art as its avatar."}
          </span>
          {noAvatar && (
            <button className="primary sm" onClick={() => setPicking(rows.find((r) => r.memberId === mine.memberId) ?? null)}>Choose an avatar</button>
          )}
        </div>
      )}

      <div className="section-head members-head">
        <h4>People</h4>
        <span className="pill">{players.length} {players.length === 1 ? "player" : "players"}</span>
        {league.members.length > players.length && <span className="pill">{league.members.length} in the league</span>}
        <InfoTip>
          {manage
            ? "Give each member their role. Commissioners run the league (you don't have to play to be one); the league owner always is one. Anyone left at — still follows along."
            : "Who's running and playing the league. Everyone else in it can follow along."}
        </InfoTip>
        {isOwner && <a className="button sm primary members-jump" href="#invite">Invite</a>}
      </div>
      {following && (
        <p className="muted">
          You're not playing; you can follow along. Ask {season.commissioners.length === 1 ? "the commissioner" : "a commissioner"} if
          you should be.
        </p>
      )}
      {rows.length === 0 ? (
        <p className="muted">No one is in the league yet.</p>
      ) : (
        <div className="table-scroll">
        <table>
          <thead>
            <tr>{!wizard && <th>Seat</th>}<th>Member</th><th>Role</th><th>Team name</th>{actions && <th />}</tr>
          </thead>
          <tbody>
            {rows.map((r) => {
              const seatIndex = r.seat === null ? -1 : r.seat - 1;
              const current = roleOf(r.commissioner || r.owner, r.seat !== null);
              return (
                <tr key={r.memberId} className={current === "none" ? "dim" : undefined}>
                  {!wizard && <td>{r.seat ?? ""}</td>}
                  <td className="player-cell">
                    {/* Click your avatar (the owner or a commissioner: a placeholder's) to change it (YGO-139). */}
                    {avatarScopes(league, season, r.you, r.placeholder, r.seat !== null).length > 0 ? (
                      <button type="button" className="avatar-button" onClick={() => setPicking(r)}
                              title="Change avatar" aria-label={`Change ${r.you ? "your" : `${r.displayName}'s`} avatar`}>
                        <PlayerAvatar name={r.displayName} size="sm" passcode={avatarOf(r.memberId)} />
                        <span className="avatar-edit" aria-hidden="true">✎</span>
                      </button>
                    ) : <PlayerAvatar name={r.displayName} size="sm" passcode={avatarOf(r.memberId)} />}
                    {renaming === r.memberId ? (
                      <InlineName value={r.displayName} required placeholder="Name in this league" ariaLabel={`New name for ${r.displayName}`}
                                  onSave={(displayName) => rename(r, displayName)} onCancel={() => setRenaming(null)} />
                    ) : (
                      <>
                        <PlayerLink userId={r.userId} name={r.displayName} />
                        {canRename(r) && (
                          <button className="link" onClick={() => setRenaming(r.memberId)}
                                  aria-label={`Change ${r.you ? "your" : `${r.displayName}'s`} name`}>edit</button>
                        )}
                      </>
                    )}
                    {r.you && <span className="badge you">you</span>}
                    {r.owner && <span className="muted"> · league owner</span>}
                    {r.placeholder && <span className="muted"> · no account yet{claimFor(r.memberId) ? " · claim link out" : ""}</span>}
                  </td>
                  <td>
                    {manage ? (
                      <Select value={current} onChange={(v) => void setRole(r, v as SeasonRole)} ariaLabel={`Role of ${r.displayName}`}
                              options={optionsFor(r).map((o) => ({ value: o, label: ROLE_LABEL[o] }))} />
                    ) : (
                      ROLE_LABEL[current]
                    )}
                  </td>
                  <td>
                    {r.seat !== null && (
                      <TeamName name={r.teamName} canEdit={manage || r.you}
                                onSave={(teamName) => act(() => apiPatch(`${base}/participants/${r.memberId}`, { teamName }))} />
                    )}
                  </td>
                  {actions && (
                    <td className="actions">
                      {seats && r.seat !== null && (
                        <>
                          <button onClick={() => move(seatIndex, -1)} disabled={seatIndex === 0} aria-label={`Move ${r.displayName} up`}>↑</button>
                          <button onClick={() => move(seatIndex, 1)} disabled={seatIndex === players.length - 1} aria-label={`Move ${r.displayName} down`}>↓</button>
                        </>
                      )}
                      {isOwner && r.placeholder && (
                        <button className="sm" onClick={() => void act(() => copyClaimLink(r.memberId, r.displayName))}
                                title="A link that hands this seat to whoever opens it">
                          {claimFor(r.memberId) ? "Copy claim link" : "Claim link"}
                        </button>
                      )}
                      {isOwner && !r.owner && (
                        <button className="ghost sm danger-text" onClick={() => void remove(r)}>Remove</button>
                      )}
                    </td>
                  )}
                </tr>
              );
            })}
          </tbody>
        </table>
        </div>
      )}

      {manage && season.editable && !wizard && (
        <p><button onClick={() => void randomize()} disabled={players.length < 2}>Randomize seats</button></p>
      )}
      {!wizard && season.lastDraw && (
        <p className="muted">
          {season.lastDraw.method === "REVERSE_STANDINGS"
            ? `Seats last set from the reverse of ${season.lastDraw.basedOn}'s standings by ${season.lastDraw.drawnBy}`
            : `Seats last drawn at random by ${season.lastDraw.drawnBy}`} on {new Date(season.lastDraw.drawnAt).toLocaleString()}:{" "}
          {season.lastDraw.order.map((name, i) => `${i + 1}. ${name}`).join(", ")}
        </p>
      )}
      {!wizard && <p className="muted">The calendar, format and ban list are on the Rules tab; the card pool is on the Pool tab.</p>}
      {/* Below the table rather than beside it: the table needs the width (YGO-140). */}
      {isOwner && <InvitePanel leagueId={league.id} leagueName={league.name} invites={invites} onMembersChanged={() => { reloadLeague(); reload(); }} />}
      {picking && (
        <TeamAvatarPicker memberId={picking.memberId} name={picking.displayName} current={avatarOf(picking.memberId)}
                          scopes={avatarScopes(league, season, picking.you, picking.placeholder, picking.seat !== null)}
                          onClose={() => setPicking(null)} />
      )}
    </>
  );
}

function TeamName({ name, canEdit, onSave }: { name: string | null; canEdit: boolean; onSave: (name: string) => Promise<void> }) {
  const [editing, setEditing] = useState(false);
  if (!editing) {
    return (
      <>
        {name ?? <span className="muted">—</span>}
        {canEdit && <button className="link" onClick={() => setEditing(true)}>edit</button>}
      </>
    );
  }
  return (
    <InlineName value={name ?? ""} placeholder="Team name (blank to clear)" ariaLabel="Team name"
                onSave={(v) => onSave(v).then(() => setEditing(false))} onCancel={() => setEditing(false)} />
  );
}

/** A name edited in place: Save or Cancel (Escape cancels too). The caller closes it once the save worked. */
function InlineName({ value: initial, required = false, placeholder, ariaLabel, onSave, onCancel }: {
  value: string; required?: boolean; placeholder: string; ariaLabel: string;
  onSave: (value: string) => Promise<void>; onCancel: () => void;
}) {
  const [value, setValue] = useState(initial);
  return (
    <form className="inline" onSubmit={(e) => { e.preventDefault(); void onSave(value); }}>
      <input value={value} onChange={(e) => setValue(e.target.value)} maxLength={40} placeholder={placeholder}
             aria-label={ariaLabel} required={required} autoFocus onKeyDown={(e) => { if (e.key === "Escape") onCancel(); }} />
      <button type="submit" className="primary sm">Save</button>
      <button type="button" className="ghost sm" onClick={onCancel}>Cancel</button>
    </form>
  );
}
