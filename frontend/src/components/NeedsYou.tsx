import { useState } from "react";
import { Link } from "react-router-dom";
import { apiPost, type NeedsYouItem } from "../api/client";
import { useToast } from "./Feedback";

// "Needs you" (YGO-31): what's waiting on the viewer, as a list of banners, each with its action.
// On Home it spans every league (so each says which league and season); on a season's Overview
// it's that season's only. Since YGO-76 Home also lists Gauntlet results to confirm (with a one-press Confirm) and,
// for a Gauntlet's creator, disputes to settle; whoever reported a disputed result is told too.

const ACTION: Record<NeedsYouItem["kind"], string> = {
  PICK: "Pick now", REPORT: "Report", CONFIRM: "Review", TRADE_OFFER: "Open it", MESSAGE: "Read", DISPUTE: "Settle",
  TRADE_APPROVAL: "Review", START_DRAFT: "Go to the draft", FINISH_SETUP: "Continue setup", START_PLAYOFFS: "Start them",
  COMPLETE_SEASON: "Complete it", GAUNTLET_CONFIRM: "Review", GAUNTLET_SETTLE: "Settle",
  GAUNTLET_DISPUTED: "Report again", FRIEND_REQUEST: "Review",
};

/** Where an item's main button goes. */
function target(i: NeedsYouItem): string {
  if (i.kind === "FRIEND_REQUEST") return "/friends";
  return i.gauntletId ? `/gauntlets/${i.gauntletId}` : `/leagues/${i.leagueId}/seasons/${i.seasonId}/${i.tab}`;
}

export default function NeedsYou({ items, showWhere = false, onChanged }: { items: NeedsYouItem[]; showWhere?: boolean; onChanged?: () => void }) {
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  if (items.length === 0) return null;
  const confirmResult = async (i: NeedsYouItem) => {
    setBusy(i.matchId);
    try {
      await apiPost(`/gauntlets/${i.gauntletId}/matches/${i.matchId}/confirm`);
      toast("Result confirmed.", "good");
      onChanged?.();
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(null);
    }
  };
  // A friend request (YGO-81): one press to accept, like confirming a result.
  const acceptFriend = async (i: NeedsYouItem) => {
    setBusy(i.matchId);
    try {
      await apiPost(`/friends/${i.matchId}/accept`);
      toast("You're friends now.", "good");
      onChanged?.();
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setBusy(null);
    }
  };
  return (
    <ul className="needs-you" aria-label="Needs you">
      {items.map((i, n) => (
        <li key={`${i.seasonId}-${i.kind}-${i.matchId ?? n}`} className={`needs-${i.kind.toLowerCase()}${i.commissioner ? " commish" : ""}`}>
          <span className="needs-dot" aria-hidden="true" />
          <span className="needs-text">
            <strong>{i.title}</strong>
            <span className="needs-detail">
              {i.detail}
              {i.due && <> · {i.kind === "START_DRAFT" ? "planned for" : i.gauntletId ? "counts from" : "due"} {when(i.due)}</>}
              {showWhere && i.kind !== "FRIEND_REQUEST" && (i.gauntletId ? <> · Gauntlet: {i.league}</> : <> · {i.league}, {i.season}</>)}
            </span>
          </span>
          {i.commissioner && <span className="badge neutral">{i.gauntletId ? "creator" : "commissioner"}</span>}
          {i.kind === "GAUNTLET_CONFIRM" && (
            <button className="button sm primary" disabled={busy !== null} onClick={() => void confirmResult(i)}>Confirm</button>
          )}
          {i.kind === "FRIEND_REQUEST" && (
            <button className="button sm primary" disabled={busy !== null} onClick={() => void acceptFriend(i)}>Accept</button>
          )}
          <Link className={`button sm${i.kind === "GAUNTLET_CONFIRM" || i.kind === "FRIEND_REQUEST" ? " ghost" : i.kind === "PICK" || !i.commissioner ? " primary" : ""}`}
                to={target(i)}>
            {ACTION[i.kind]}
          </Link>
        </li>
      ))}
    </ul>
  );
}

function when(iso: string): string {
  return new Date(iso).toLocaleString(undefined, { weekday: "short", month: "short", day: "numeric", hour: "numeric", minute: "2-digit" });
}
