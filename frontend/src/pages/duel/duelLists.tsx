import { Fragment, type ReactNode, useState } from "react";
import { type DuelSummary, type MatchView, duelApi, matchApi } from "../../api/duel";
import { useConfirm, useToast } from "../../components/Feedback";

/**
 * Pieces the duel lists share (YGO-203): the open duels and matches on Bot Duel and Player Duel, and the finished ones
 * with their replays on your profile. Rows stay small (the duel pages' column is narrow): a name, one short line, then the
 * time and the buttons.
 */

/** "Today", "Yesterday", "Dec 12", or "Dec 12, 2025" in another year: a day's divider in a list. */
export function dayLabel(iso: string, now = new Date()): string {
  const d = new Date(iso);
  const day = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const diff = Math.round((day(now) - day(d)) / 86_400_000);
  if (diff === 0) return "Today";
  if (diff === 1) return "Yesterday";
  return d.toLocaleDateString(undefined, d.getFullYear() === now.getFullYear()
    ? { month: "short", day: "numeric" } : { month: "short", day: "numeric", year: "numeric" });
}

/** The time of day, for a row under its day's divider: "2:12 AM". */
export function timeOfDay(iso: string): string {
  return new Date(iso).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
}

/** A list newest first, a small divider before each day's first item. */
export function ByDay<T>({ items, when, keyOf, render, label }: {
  items: T[]; when: (t: T) => string; keyOf: (t: T) => string; render: (t: T) => ReactNode; label: string;
}) {
  let last = "";
  return (
    <ul className="duel-list" aria-label={label}>
      {items.map((t) => {
        const day = dayLabel(when(t));
        const divider = day !== last;
        last = day;
        return (
          <Fragment key={keyOf(t)}>
            {divider && <li className="duel-list-day" role="presentation">{day}</li>}
            {render(t)}
          </Fragment>
        );
      })}
    </ul>
  );
}

/** A league or Gauntlet match's small badge, its league (and week) or Gauntlet named on hover; none for a Player Duel. */
export function MatchKind({ m }: { m: MatchView }) {
  if (m.league) return <span className="pill kind-pill" title={`${m.league.league} · ${m.league.where}`}>League</span>;
  if (m.gauntlet) return <span className="pill kind-pill" title={m.gauntlet.name}>Gauntlet</span>;
  return null;
}

/** The other player in a match you play in, or null before anyone has joined. */
export function opponentOf(m: MatchView) {
  return m.you === 0 ? m.guest : m.you === 1 ? m.host : null;
}

/**
 * An open match in a few words, saying whose move it is: "Your move: rock-paper-scissors", "Waiting for Bob",
 * "Game 2 in progress". `yours`: it's waiting on you (its row's button is the gold one).
 */
export function openMatchState(m: MatchView): { text: string; yours: boolean } {
  const other = opponentOf(m)?.name ?? "an opponent";
  const waiting = { text: `Waiting for ${other}`, yours: false };
  switch (m.status) {
    case "OPEN":
      if (!m.challenge) return { text: "Lobby open: waiting for someone to join", yours: false };
      return m.you === 1 ? { text: "Challenges you", yours: true } : { text: `Waiting for ${other} to accept`, yours: false };
    case "DECIDING": {
      const d = m.decision;
      if (!d) return { text: "Deciding who goes first", yours: false };
      if (d.chooser !== null && d.first === null) return d.chooser === m.you ? { text: "Your move: go first or second?", yours: true } : waiting;
      if (d.method === "COIN") return m.you === 0 ? { text: "Your move: call the coin toss", yours: true } : waiting;
      return d.yours === null ? { text: "Your move: rock-paper-scissors", yours: true } : waiting;
    }
    case "PLAYING":
      return { text: `Game ${m.games.length} in progress`, yours: true };
    default:
      return { text: "", yours: false };
  }
}

/** Unfinished matches you play in: open lobbies and challenges, deciding who goes first, or playing. */
export function isOpenMatch(m: MatchView): boolean {
  return m.you !== null && (m.status === "OPEN" || m.status === "DECIDING" || m.status === "PLAYING");
}

/** A casual match's unfinished game can be deleted (YGO-269); not a Gauntlet's or a league's, where every game counts. */
export function canDeleteGame(m: MatchView): boolean {
  return m.you !== null && m.status === "PLAYING" && !m.gauntlet && !m.league;
}

/**
 * Deleting a casual match's unfinished game, after asking (YGO-269): it goes for both players and counts for nothing.
 * {@code onDone} gets the match, closed, or null when it had no other game and went too: the delete's own answer, so a
 * list can drop the row at once rather than after fetching itself again (YGO-271). {@code deleting} while it runs.
 */
export function useDeleteGame(m: MatchView, onDone: (left: MatchView | null) => void) {
  const confirm = useConfirm();
  const toast = useToast();
  const [deleting, setDeleting] = useState(false);
  const remove = async () => {
    const other = opponentOf(m)?.name ?? "your opponent";
    if (!(await confirm({
      title: `Delete game ${m.games.length}?`,
      message: <>It goes for {other} too: it doesn&apos;t count, and its moves are erased.{" "}
        {m.games.length > 1 ? "The match closes with no winner; the games before it stay." : "The match goes with it."}{" "}
        It can&apos;t be undone.</>,
      confirmLabel: "Delete game", danger: true,
    }))) return;
    setDeleting(true);
    try {
      const { match } = await matchApi.deleteGame(m.code);
      toast("Game deleted", "good");
      onDone(match);
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setDeleting(false);
    }
  };
  return { remove, deleting };
}

/**
 * Deleting a duel, after asking (YGO-113): an unfinished one ends, and either way its moves are erased. {@code onDone}
 * once it's gone, to drop its row at once (YGO-271); {@code deleting} while it runs.
 */
export function useDeleteDuel(duel: DuelSummary, onDone: (id: string) => void) {
  const confirm = useConfirm();
  const toast = useToast();
  const [deleting, setDeleting] = useState(false);
  const remove = async () => {
    if (!(await confirm({
      title: "Delete this duel?",
      message: duel.status === "ACTIVE"
        ? <>It isn&apos;t finished: deleting it ends it, and its moves are erased. It can&apos;t be undone.</>
        : <>It&apos;s removed from your duels and its moves are erased. It can&apos;t be undone.</>,
      confirmLabel: "Delete duel", danger: true,
    }))) return;
    setDeleting(true);
    try {
      await duelApi.remove(duel.id);
      toast("Duel deleted", "good");
      onDone(duel.id);
    } catch (e) {
      toast((e as Error).message, "bad");
    } finally {
      setDeleting(false);
    }
  };
  return { remove, deleting };
}

/**
 * A list after deleting (YGO-271): without the deleted item at once, then fetched again quietly in case anything else
 * changed meanwhile.
 */
export function without<T>(list: T[] | null, gone: (item: T) => boolean): T[] | null {
  return list && list.filter((item) => !gone(item));
}
