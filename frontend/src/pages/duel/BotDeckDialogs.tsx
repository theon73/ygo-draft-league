import { useCallback, useEffect, useState } from "react";
import { type ExploreSummary } from "../../api/client";
import { type BotPlanList, type DeckBot, botDeckApi } from "../../api/botDecks";
import { deckApi } from "../../api/decks";
import { useApi } from "../../hooks/useApi";
import Select from "../../components/Select";
import InfoTip from "../../components/InfoTip";
import { useToast } from "../../components/Feedback";
import { Modal } from "../decks/DeckDialogs";

/** The official ban lists as `Select` options, "No ban list" first. */
export function useBanListOptions() {
  const lists = useApi<ExploreSummary>("/explore/summary").data?.banLists ?? [];
  return [{ value: "", label: "No ban list" }, ...lists.map((b) => ({ value: String(b.id), label: b.name }))];
}

/**
 * A top-level folder's ban list (YGO-153): the format of every deck in it, subfolders included (the list, and its date
 * as the card cutoff). In [Bot Decks] it's also the duel lobby's default for the folder's bot decks.
 */
export function FolderBanListDialog({ folder, onClose, onDone }: {
  folder: { id: string; name: string; banListId: number | null }; onClose: () => void; onDone: () => void;
}) {
  const options = useBanListOptions();
  const [value, setValue] = useState(folder.banListId == null ? "" : String(folder.banListId));
  const [error, setError] = useState<string | null>(null);
  return (
    <Modal title={`${folder.name}: ban list`} onClose={onClose}>
      <form onSubmit={async (e) => {
        e.preventDefault();
        try { await deckApi.setFolderBanList(folder.id, value === "" ? null : Number(value)); onDone(); onClose(); }
        catch (err) { setError((err as Error).message); }
      }}>
        <p className="muted small">Every deck in this folder and its subfolders takes this format: the list, with its date as the card cutoff.</p>
        <Select ariaLabel="Ban list" value={value} onChange={setValue} options={options} />
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary">Save</button>
        </div>
      </form>
    </Modal>
  );
}

/**
 * A [Bot Decks] deck's bot settings on its editor page (site admins, YGO-153): whether the lobby offers it, its game
 * plan, and what keeps it out of duels. Nothing for a deck outside the library.
 */
export function BotDeckPanel({ deckId }: { deckId: string }) {
  const toast = useToast();
  const [bot, setBot] = useState<DeckBot | null>(null);
  const [planList, setPlanList] = useState<BotPlanList>({ plans: [], problem: null });
  const plans = planList.plans;
  const load = useCallback(() => { botDeckApi.deck(deckId).then(setBot).catch(() => setBot(null)); }, [deckId]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => { if (bot) botDeckApi.plans().then(setPlanList).catch((e: Error) => setPlanList({ plans: [], problem: e.message })); }, [bot !== null]); // eslint-disable-line react-hooks/exhaustive-deps
  if (!bot) return null;
  const s = bot.settings, n = bot.notes;
  const act = async (f: () => Promise<unknown>, done: string) => {
    try { await f(); toast(done, "good"); } catch (e) { toast((e as Error).message, "bad"); }
    load();
  };
  return (
    <section className="bot-deck-panel">
      <span className="bot-deck-panel-title">Bot deck</span>
      {s.folder === null ? (
        <span className="muted">Not in a format folder: move it into one (GOAT, Edison…) for the bot to play it.</span>
      ) : (
        <>
          <span className="muted">{s.folder}{s.banList && <> · {s.banList}</>}</span>
          <label className="check">
            <input type="checkbox" checked={s.hidden}
                   onChange={() => void act(() => botDeckApi.setHidden(deckId, !s.hidden), s.hidden ? "Shown in the lobby" : "Hidden from the lobby")} />
            Hidden
            <InfoTip label="What Hidden does">
              Keeps this bot deck out of the duel lobby (only admins still see it) and out of random draws.
            </InfoTip>
          </label>
          <span className="bot-deck-panel-plan">
            <span className="muted">Game plan</span>
          <Select ariaLabel="Game plan" className="sm" value={s.plan ?? ""}
                  onChange={(v) => void act(() => botDeckApi.setPlan(deckId, v === "" ? null : v), v === "" ? "No game plan" : `Game plan: ${plans.find((p) => p.id === v)?.name ?? v}`)}
                  options={[
                    { value: "", label: "None", hint: "the card rules alone" },
                    // General play styles for any deck, then decks' own plans (an older duel service doesn't say: its own).
                    ...plans.filter((p) => p.kind === "general").map((p) => ({ value: p.id, label: p.name, hint: p.description, group: "General" })),
                    ...plans.filter((p) => p.kind !== "general").map((p) => ({ value: p.id, label: p.name, hint: p.description, group: "Deck-specific" })),
                    ...(s.plan && !plans.some((p) => p.id === s.plan) ? [{ value: s.plan, label: s.plan, hint: "not in the duel service" }] : []),
                  ]} />
          </span>
          {planList.problem && <p className="muted">Game plans unavailable: {planList.problem}</p>}
          {n && n.banList.length > 0 && (
            <p className="danger-text">Breaks {s.banList ?? "the ban list"}, so random draws skip it: {n.banList.map((v) => `${v.card} (${v.copies})`).join(", ")}</p>
          )}
          {n?.unplayable && n.unplayable.length > 0 && <p className="danger-text">The duel engine can't play: {n.unplayable.join(", ")}</p>}
        </>
      )}
    </section>
  );
}
