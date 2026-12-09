import { apiPut, type LeagueDetail, type SeasonDetail } from "../../api/client";
import AvatarPicker, { type AvatarChoice, type AvatarScope } from "../../components/AvatarPicker";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";

// Choosing a player's avatar in a season (YGO-30; shared by the roster header and, since YGO-139, the Players tab). It
// can be set for this season only or as their default for every season of the league: the player for themselves, a
// commissioner for a placeholder this season, the league owner for a placeholder's default.

/** Where the viewer may set this member's avatar; empty when they can't. */
export function avatarScopes(league: LeagueDetail, season: SeasonDetail, you: boolean, placeholder: boolean): { scope: AvatarScope; label: string }[] {
  const scopes: { scope: AvatarScope; label: string }[] = [];
  if (league.archivedAt) return scopes;
  if (you || (league.myRole === "OWNER" && placeholder)) scopes.push({ scope: "default", label: `Every ${league.name} season` });
  if (you || (season.canManage && placeholder)) scopes.push({ scope: "season", label: `${season.name} only` });
  return scopes;
}

export default function TeamAvatarPicker({ memberId, name, current, scopes, onClose, onChanged }: {
  memberId: string; name: string; current: number | null | undefined; scopes: { scope: AvatarScope; label: string }[];
  onClose: () => void; onChanged?: () => void;
}) {
  const { league, reload: reloadLeague } = useLeague();
  const { season, reload: reloadSeason } = useSeason();
  const part = season.participants.find((p) => p.memberId === memberId);
  const save = async (choice: AvatarChoice | null, scope: AvatarScope) => {
    const path = scope === "season"
      ? `/leagues/${league.id}/seasons/${season.id}/participants/${memberId}/avatar`
      : `/leagues/${league.id}/members/${memberId}/avatar`;
    await apiPut(path, choice ?? { cardId: null });
    onChanged?.();
    reloadSeason();
    reloadLeague();
  };
  return (
    <AvatarPicker name={name} current={current} scopes={scopes}
                  canRemove={!!part?.ownAvatar || !!league.members.find((m) => m.id === memberId)?.ownAvatar}
                  initialScope={part?.ownAvatar || !scopes.some((s) => s.scope === "default") ? "season" : "default"}
                  onSave={save} onClose={onClose} />
  );
}
