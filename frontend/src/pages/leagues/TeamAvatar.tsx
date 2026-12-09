import { apiPut, type LeagueDetail, type SeasonDetail } from "../../api/client";
import AvatarPicker, { type AvatarChoice, type AvatarScope } from "../../components/AvatarPicker";
import { useLeague } from "./LeagueLayout";
import { useSeason } from "./SeasonLayout";

// Choosing a player's avatar in a league (YGO-30; shared by the roster header and, since YGO-139, the Players tab).

/**
 * Where the viewer may set this member's avatar; empty when they can't. Since YGO-140 there's one choice, so no
 * "where" to pick: the league's avatar for yourself (and the owner, for a placeholder); a commissioner who isn't the owner
 * sets a placeholder's for the season, which is the only place they may (it needs the placeholder to be playing).
 */
export function avatarScopes(league: LeagueDetail, season: SeasonDetail, you: boolean, placeholder: boolean, plays = true): { scope: AvatarScope; label: string }[] {
  if (league.archivedAt) return [];
  if (you || (league.myRole === "OWNER" && placeholder)) return [{ scope: "default", label: league.name }];
  if (season.canManage && placeholder && plays) return [{ scope: "season", label: league.name }];
  return [];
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
                  // A season avatar set before YGO-140 outranks the league's, so that's the one to change.
                  initialScope={part?.ownAvatar ? "season" : scopes[0].scope}
                  onSave={save} onClose={onClose} />
  );
}
