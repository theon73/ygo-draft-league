import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { type BotDeck, type BotDeckOverview, type BotPlan, botDeckApi } from "../../api/botDecks";
import type { BotFolder } from "../../api/duel";
import { useSession } from "../../auth/session";
import { Loading, useConfirm, useToast } from "../../components/Feedback";
import Select from "../../components/Select";
import { Menu, Modal, NameDialog } from "../decks/DeckDialogs";
import { useBanListOptions } from "./BotDeckDialogs";

/**
 * The site's bot decks (YGO-150), site admins only. Decks are published from the deck editor (Play › Publish as a bot
 * deck); here they're renamed, moved between folders, updated from the deck they came from, or deleted. Each folder is a
 * format with a default ban list, which the duel lobby takes when the bot plays one of its decks.
 */
export default function BotDecksPage() {
  const { session } = useSession();
  const admin = !!session?.user?.admin;
  const [data, setData] = useState<BotDeckOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [dialog, setDialog] = useState<React.ReactNode>(null);
  const confirm = useConfirm();
  const toast = useToast();
  const banLists = useBanListOptions();

  const reload = useCallback(() => {
    botDeckApi.overview().then(setData).catch((e: Error) => setError(e.message));
  }, []);
  useEffect(() => { if (admin) reload(); }, [admin, reload]);

  if (session && !admin) {
    return <div className="page"><h1>Bot Decks</h1><p>Only site admins manage bot decks.</p></div>;
  }

  /** Runs a change, reports a failure as a toast, and reloads. */
  const act = async (action: () => Promise<unknown>, done?: string) => {
    try {
      await action();
      if (done) toast(done, "good");
    } catch (e) {
      toast((e as Error).message, "bad");
    }
    reload();
  };
  const close = () => setDialog(null);

  const newFolder = () => setDialog(
    <NameDialog title="New folder" label="Folder name (a format, e.g. GOAT)" saveLabel="Create" onClose={close}
                onSave={async (name) => { await botDeckApi.createFolder(name, null); reload(); }} />);

  return (
    <div className="page bot-decks-page">
      <p className="crumbs"><Link to="/duels">Bot Duel</Link></p>
      <div className="section-head page-head">
        <h1>Bot Decks</h1>
        <button type="button" onClick={newFolder}>New folder</button>
      </div>
      <p className="muted small">
        Decks everyone can have the bot play, filed by format. Publish one from the deck editor: open a deck, then
        Play › Publish as a bot deck. A folder's ban list is the duel lobby's default for its decks.
      </p>
      {error && <p className="bad">{error}</p>}
      {!data && !error && <Loading />}
      {data && data.folders.length === 0 && <p className="muted">No folders yet.</p>}
      {data?.folders.map((f) => (
        <FolderSection key={f.id} folder={f} folders={data.folders} plans={data.plans ?? []} decks={data.decks.filter((d) => d.folderId === f.id)}
                       notes={data.notes} banLists={banLists} setDialog={setDialog} close={close} act={act} confirm={confirm} reload={reload} />
      ))}
      {dialog}
    </div>
  );
}

function FolderSection({ folder: f, folders, plans, decks, notes, banLists, setDialog, close, act, confirm, reload }: {
  folder: BotFolder; folders: BotFolder[]; plans: BotPlan[]; decks: BotDeck[]; notes: BotDeckOverview["notes"];
  banLists: { value: string; label: string }[];
  setDialog: (d: React.ReactNode) => void; close: () => void;
  act: (action: () => Promise<unknown>, done?: string) => Promise<void>;
  confirm: ReturnType<typeof useConfirm>; reload: () => void;
}) {
  const navigate = useNavigate();
  return (
    <section className="panel bot-deck-folder">
      <div className="section-head">
        <h2>{f.name} <span className="muted small">{f.decks} deck{f.decks === 1 ? "" : "s"}</span></h2>
        <div className="bot-deck-folder-actions">
          <Select ariaLabel={`${f.name}'s ban list`} className="sm" value={f.banListId == null ? "" : String(f.banListId)}
                  options={banLists}
                  onChange={(v) => void act(() => botDeckApi.updateFolder(f.id, f.name, v === "" ? null : Number(v)))} />
          <Menu label={`More actions for ${f.name}`} items={[
            { label: "Rename", onClick: () => setDialog(
              <NameDialog title="Rename folder" label="Folder name" initial={f.name} onClose={close}
                          onSave={async (name) => { await botDeckApi.updateFolder(f.id, name, f.banListId); reload(); }} />) },
            "divider",
            { label: "Delete", danger: true, onClick: async () => {
              if (f.decks > 0) { await act(() => botDeckApi.deleteFolder(f.id)); return; }   // the backend says why not
              if (await confirm({ title: `Delete ${f.name}?`, message: "The folder is empty.", confirmLabel: "Delete", danger: true })) {
                await act(() => botDeckApi.deleteFolder(f.id), `Deleted ${f.name}`);
              }
            } },
          ]} />
        </div>
      </div>
      {decks.length === 0 ? <p className="muted small">No decks in this folder.</p> : (
        <table className="bot-deck-table">
          <thead><tr><th>Deck</th><th>Game plan</th><th>Cards</th><th>Published</th><th aria-label="Actions" /></tr></thead>
          <tbody>
            {decks.map((d) => {
              const n = notes[d.id];
              return (
                <tr key={d.id}>
                  <td>
                    {d.name}
                    {n && n.banList.length > 0 && (
                      <p className="small danger-text">
                        Breaks {f.banList ?? "the ban list"}: {n.banList.map((v) => `${v.card} (${v.copies})`).join(", ")}
                      </p>
                    )}
                    {n?.unplayable && n.unplayable.length > 0 && (
                      <p className="small danger-text">The duel engine can't play: {n.unplayable.join(", ")}</p>
                    )}
                  </td>
                  <td>
                    {/* YGO-152: deck-specific play from the duel service, over the card rules. A plan it no longer has stays listed. */}
                    <Select ariaLabel={`${d.name}'s game plan`} className="sm" value={d.plan ?? ""}
                            onChange={(v) => void act(() => botDeckApi.setPlan(d.id, v === "" ? null : v), v === "" ? `${d.name}: no game plan` : `${d.name}: ${plans.find((p) => p.id === v)?.name ?? v}`)}
                            options={[
                              { value: "", label: "None", hint: "the card rules alone" },
                              ...plans.map((p) => ({ value: p.id, label: p.name, hint: p.description })),
                              ...(d.plan && !plans.some((p) => p.id === d.plan) ? [{ value: d.plan, label: d.plan, hint: "not in the duel service" }] : []),
                            ]} />
                  </td>
                  <td>{d.main}{d.extra > 0 && <span className="muted"> + {d.extra}</span>}</td>
                  <td className="muted small">
                    {new Date(d.publishedAt).toLocaleDateString(undefined, { weekday: "short", month: "short", day: "numeric", year: "numeric" })}
                    {d.publishedBy && <> · {d.publishedBy}</>}
                  </td>
                  <td>
                    <Menu label={`Actions for ${d.name}`} items={[
                      ...(d.sourceDeckId ? [{ label: "Open the deck it came from", onClick: () => navigate(`/decks/${d.sourceDeckId}`) }] : []),
                      ...(d.sourceVariantId ? [{ label: "Update from that deck", hint: "Copy its cards again",
                        onClick: () => void act(() => botDeckApi.refresh(d.id), `Updated ${d.name}`) }] : []),
                      { label: "Rename", onClick: () => setDialog(
                        <NameDialog title="Rename bot deck" label="Name" initial={d.name} onClose={close}
                                    onSave={async (name) => { await botDeckApi.update(d.id, name, d.folderId); reload(); }} />) },
                      { label: "Move to…", onClick: () => setDialog(<MoveDialog deck={d} folders={folders} onClose={close} reload={reload} />) },
                      "divider",
                      { label: "Delete", danger: true, onClick: async () => {
                        if (await confirm({ title: `Delete ${d.name}?`, message: "The bot stops playing it. The deck it came from stays.",
                                            confirmLabel: "Delete", danger: true })) {
                          await act(() => botDeckApi.remove(d.id), `Deleted ${d.name}`);
                        }
                      } },
                    ]} />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
    </section>
  );
}

function MoveDialog({ deck, folders, onClose, reload }: { deck: BotDeck; folders: BotFolder[]; onClose: () => void; reload: () => void }) {
  const [folder, setFolder] = useState(deck.folderId);
  const [error, setError] = useState<string | null>(null);
  return (
    <Modal title={`Move ${deck.name}`} onClose={onClose}>
      <form className="dialog-form" onSubmit={async (e) => {
        e.preventDefault();
        try { await botDeckApi.update(deck.id, deck.name, folder); reload(); onClose(); } catch (err) { setError((err as Error).message); }
      }}>
        <label className="field">
          <span>Folder</span>
          <Select ariaLabel="Folder" value={folder} onChange={setFolder} options={folders.map((f) => ({ value: f.id, label: f.name }))} />
        </label>
        {error && <p className="bad small">{error}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="primary" disabled={folder === deck.folderId}>Move here</button>
        </div>
      </form>
    </Modal>
  );
}
