import { apiDelete, apiGet, apiPost, apiPut } from "./client";
import type { BanViolation, BotFolder } from "./duel";

// The site's bot decks (YGO-150), site admins only: folders by format, each with a default ban list, and decks published
// as frozen copies of the admin's editor decks.

export interface BotDeck {
  id: string;
  name: string;
  folderId: string;
  folder: string;
  banListId: number | null;
  main: number;
  extra: number;
  publishedAt: string;
  publishedBy: string | null;
  sourceVariantId: string | null; // the editor deck it was copied from, while that exists
  sourceDeckId: string | null;
  plan: string | null;            // its game plan's id (YGO-152), or none
}

/** A bot game plan the duel service has (YGO-152): deck-specific play over the card rules. */
export interface BotPlan { id: string; name: string; description: string }

/** What keeps a bot deck out of duels: cards over its folder's ban list, cards the engine can't play (null: can't say). */
export interface BotDeckNotes { banList: BanViolation[]; unplayable: string[] | null }

export interface BotDeckOverview { folders: BotFolder[]; decks: BotDeck[]; notes: Record<string, BotDeckNotes>; plans: BotPlan[] }

export const botDeckApi = {
  overview: () => apiGet<BotDeckOverview>("/admin/bot-decks"),
  createFolder: (name: string, banListId: number | null) => apiPost<BotFolder>("/admin/bot-decks/folders", { name, banListId }),
  updateFolder: (id: string, name: string, banListId: number | null) => apiPut(`/admin/bot-decks/folders/${id}`, { name, banListId }),
  deleteFolder: (id: string) => apiDelete(`/admin/bot-decks/folders/${id}`),
  /** `variantId`: one of your editor decks' variants (the base's too); a blank name takes the deck's. */
  publish: (variantId: string, folderId: string, name: string) => apiPost<BotDeck>("/admin/bot-decks", { variantId, folderId, name }),
  update: (id: string, name: string, folderId: string) => apiPut(`/admin/bot-decks/${id}`, { name, folderId }),
  refresh: (id: string) => apiPost<BotDeck>(`/admin/bot-decks/${id}/refresh`),
  setPlan: (id: string, plan: string | null) => apiPut(`/admin/bot-decks/${id}/plan`, { plan }),
  remove: (id: string) => apiDelete(`/admin/bot-decks/${id}`),
};
