import { apiDelete } from "../../api/client";
import { useConfirm, useToast } from "../../components/Feedback";

/**
 * Deleting a Gauntlet (YGO-49), shared by its page and its row in the list: a confirm that says whose
 * decks go with it, then the delete and a toast. Resolves true once it's deleted. One with results is
 * archived instead (YGO-76): gone from everyone's lists, its decks and results kept for stats.
 */
export function useDeleteGauntlet() {
  const confirm = useConfirm();
  const toast = useToast();
  return async (g: { id: string; name: string; players: number; hasResults: boolean }): Promise<boolean> => {
    const others = g.players - 1;
    if (!(await confirm({
      title: `Delete ${g.name}?`,
      message: g.hasResults
        ? <>It disappears for everyone{others > 0 && <>, including {others} other {others === 1 ? "player" : "players"}</>}, and its invite link stops working. Its decks and results are kept for card and player stats. It can't be undone; download any <code>.ydk</code> you want to keep first.</>
        : <>This deletes the Gauntlet and every deck drafted in it{others > 0 && <>, including {others} other {others === 1 ? "player's" : "players'"}</>}. It can't be undone; download any <code>.ydk</code> you want to keep first.</>,
      confirmLabel: "Delete Gauntlet", danger: true,
    }))) return false;
    try {
      await apiDelete(`/gauntlets/${g.id}`);
      toast(`Deleted ${g.name}`, "good");
      return true;
    } catch (e) {
      toast((e as Error).message, "bad");
      return false;
    }
  };
}
