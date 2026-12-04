import { Link } from "react-router-dom";
import { profilePath } from "../api/client";

// A player's name, linking to their profile (YGO-84) when they have an account; plain text for a placeholder seat.
export default function PlayerLink({ userId, name, className }: { userId?: string | null; name: string; className?: string }) {
  if (!userId) return <span className={className}>{name}</span>;
  return <Link className={className ? `player-link ${className}` : "player-link"} to={profilePath(userId)}>{name}</Link>;
}
