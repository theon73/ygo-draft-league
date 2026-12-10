import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { type ExploreSummary } from "../../api/client";
import { type BotDeckOverview, botDeckApi } from "../../api/botDecks";
import { useApi } from "../../hooks/useApi";
import Select from "../../components/Select";
import { Modal } from "../decks/DeckDialogs";

const NEW_FOLDER = "__new";

/** The official ban lists as `Select` options, "No ban list" first. */
export function useBanListOptions() {
  const lists = useApi<ExploreSummary>("/explore/summary").data?.banLists ?? [];
  return [{ value: "", label: "No ban list" }, ...lists.map((b) => ({ value: String(b.id), label: b.name }))];
}

/**
 * Publish a deck as a bot deck (YGO-150, site admins): a frozen copy of the deck (or the variant on screen) filed in a
 * folder, a new one if need be, with its default ban list. If this deck was published before, its copies can be updated
 * from it instead (Theo keeps the lineup current by editing the league decklists).
 */
export function PublishBotDeckDialog({ variantId, name, onClose, onDone }: {
  variantId: string; name: string; onClose: () => void; onDone: (message: string) => void;
}) {
  const [overview, setOverview] = useState<BotDeckOverview | null>(null);
  const [folder, setFolder] = useState("");
  const [newFolder, setNewFolder] = useState("");
  const [banList, setBanList] = useState("");
  const [deckName, setDeckName] = useState(name);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const banLists = useBanListOptions();

  useEffect(() => {
    botDeckApi.overview().then((o) => {
      setOverview(o);
      setFolder(o.folders[0]?.id ?? NEW_FOLDER);
    }).catch((e: Error) => setError(e.message));
  }, []);

  const published = overview?.decks.filter((d) => d.sourceVariantId === variantId) ?? [];
  const creating = folder === NEW_FOLDER;
  const ready = !busy && overview !== null && deckName.trim() !== "" && (!creating || newFolder.trim() !== "");

  const run = async (action: () => Promise<string>) => {
    setBusy(true);
    setError(null);
    try {
      onDone(await action());
      onClose();
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const publish = () => run(async () => {
    const folderId = creating ? (await botDeckApi.createFolder(newFolder.trim(), banList === "" ? null : Number(banList))).id : folder;
    const d = await botDeckApi.publish(variantId, folderId, deckName.trim());
    return `Published ${d.name} in ${d.folder}`;
  });

  return (
    <Modal title="Publish as a bot deck" onClose={onClose}>
      <form className="dialog-form" onSubmit={(e) => { e.preventDefault(); if (ready) void publish(); }}>
        <p className="muted small">
          Everyone can have the bot play it in Bot Duel. It's a copy: later edits here change it only when you update it.
        </p>
        {published.length > 0 && (
          <div className="bot-deck-published small">
            <p>Already a bot deck:</p>
            <ul>
              {published.map((d) => (
                <li key={d.id}>
                  {d.name} <span className="muted">({d.folder})</span>{" "}
                  <button type="button" className="link" disabled={busy}
                          onClick={() => void run(async () => { await botDeckApi.refresh(d.id); return `Updated ${d.name}`; })}>
                    Update it from this deck
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}
        <label className="field">
          <span>Folder</span>
          <Select ariaLabel="Folder" value={folder} onChange={setFolder} options={[
            ...(overview?.folders ?? []).map((f) => ({ value: f.id, label: f.name, hint: f.banList ?? "no ban list" })),
            { value: NEW_FOLDER, label: "New folder…" },
          ]} />
        </label>
        {creating && (
          <>
            <label className="field">
              <span>Folder name</span>
              <input value={newFolder} maxLength={60} placeholder="e.g. GOAT" autoFocus onChange={(e) => setNewFolder(e.target.value)} />
            </label>
            <label className="field">
              <span>Its ban list (the lobby's default for its decks)</span>
              <Select ariaLabel="Ban list" value={banList} onChange={setBanList} options={banLists} />
            </label>
          </>
        )}
        <label className="field">
          <span>Name</span>
          <input value={deckName} maxLength={60} onChange={(e) => setDeckName(e.target.value)} />
        </label>
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <Link className="small dialog-aside" to="/duels/bot-decks">Manage bot decks</Link>
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={!ready}>{busy ? "Publishing…" : "Publish"}</button>
        </div>
      </form>
    </Modal>
  );
}
