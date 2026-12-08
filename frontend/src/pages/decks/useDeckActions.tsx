import { useState, type ReactNode } from "react";
import { deckApi, type DeckFolder } from "../../api/decks";
import { useToast } from "../../components/Feedback";
import { CoverPicker, FolderPicker, NameDialog, TextListDialog } from "./DeckDialogs";

// What you can do to a deck, shared by the library and the deck page (YGO-128): each action opens its dialog or acts at
// once, then calls `changed` so the page reloads. Render `dialog` somewhere on the page.

export interface DeckRef { id: string; name: string; folderId: string | null }

export function useDeckActions({ folders, changed, onOpenCopy }: {
  folders: DeckFolder[];
  changed: () => void;
  onOpenCopy?: (id: string) => void; // after duplicating: offered as the toast's action
}) {
  const toast = useToast();
  const [dialog, setDialog] = useState<ReactNode>(null);
  const close = () => setDialog(null);
  const fail = (e: unknown) => toast((e as Error).message, "bad");

  const rename = (deck: DeckRef) => setDialog(
    <NameDialog title="Rename deck" label="Deck name" initial={deck.name} onClose={close}
                onSave={async (name) => { await deckApi.rename(deck.id, name); changed(); }} />);

  const duplicate = async (deck: DeckRef) => {
    try {
      const c = await deckApi.duplicate(deck.id);
      changed();
      toast(`Duplicated ${deck.name}`, "good", onOpenCopy ? { label: "Open", onClick: () => onOpenCopy(c.id) } : undefined);
    } catch (e) { fail(e); }
  };

  const move = (decks: DeckRef[]) => setDialog(
    <FolderPicker title={decks.length === 1 ? `Move ${decks[0].name}` : `Move ${decks.length} decks`} folders={folders}
                  current={decks.every((d) => d.folderId === decks[0].folderId) ? decks[0].folderId : undefined}
                  onClose={close}
                  onPick={async (folderId) => { await deckApi.move(decks.map((d) => d.id), folderId); changed(); }} />);

  const cover = async (deck: DeckRef) => {
    try {
      const d = await deckApi.get(deck.id);
      setDialog(
        <CoverPicker deckName={d.name} entries={[...d.main, ...d.extra, ...d.side]} current={d.cover} onClose={close}
                     onSave={async (c) => { await deckApi.cover(deck.id, c); changed(); }} />);
    } catch (e) { fail(e); }
  };

  /** `variant` (YGO-131): a variant's list, titled "Deck - Variant". */
  const textList = (deck: DeckRef, variant: { id: string; name: string } | null = null) => setDialog(
    <TextListDialog deckId={deck.id} variant={variant?.id ?? null} name={variant ? `${deck.name} - ${variant.name}` : deck.name} onClose={close} />);

  /** To Recently deleted, with Undo on the toast. */
  const remove = async (decks: DeckRef[], after?: () => void) => {
    const ids = decks.map((d) => d.id);
    try {
      await deckApi.remove(ids);
      changed();
      after?.();
      toast(decks.length === 1 ? `Deleted ${decks[0].name}` : `Deleted ${decks.length} decks`, "good", {
        label: "Undo",
        onClick: () => { deckApi.restore(ids).then(changed).catch(fail); },
      });
    } catch (e) { fail(e); }
  };

  const download = (deck: DeckRef, variant: string | null = null) => {
    const a = document.createElement("a");
    a.href = deckApi.ydkUrl(deck.id, variant);
    a.download = "";
    a.click();
  };

  return { rename, duplicate, move, cover, textList, remove, download, dialog, setDialog, close };
}
