import { apiGet, apiPut } from "./client";
import type { BanViolation } from "./duel";

// The site's bot decks, site admins only. Since YGO-153 they're the shared [Bot Decks] library's decks (Decks page):
// every deck inside a top-level library folder, which is its format with a default ban list. These calls take the deck
// editor's ids and set only what the bot needs.

/** A bot game plan the duel service has (YGO-152): deck-specific play over the card rules. */
export interface BotPlan { id: string; name: string; description: string; kind: "general" | "deck" | null }

/** `problem`: why `plans` is empty when the duel service couldn't be asked. */
export interface BotPlanList { plans: BotPlan[]; problem: string | null }

/** What keeps a bot deck out of duels: cards over its folder's ban list, cards the engine can't play (null: can't say). */
export interface BotDeckNotes { banList: BanViolation[]; unplayable: string[] | null }

/** A library deck's bot settings. `folder` null: not in a format folder, so the bot doesn't play it. */
export interface BotSettings { folder: string | null; banList: string | null; plan: string | null; hidden: boolean; botDeckId: string | null }

export interface DeckBot { settings: BotSettings; notes: BotDeckNotes | null }

export const botDeckApi = {
  plans: () => apiGet<BotPlanList>("/admin/bot-decks/plans"),
  deck: (deckId: string) => apiGet<DeckBot>(`/admin/bot-decks/decks/${deckId}`),
  setPlan: (deckId: string, plan: string | null) => apiPut(`/admin/bot-decks/decks/${deckId}/plan`, { plan }),
  setHidden: (deckId: string, hidden: boolean) => apiPut(`/admin/bot-decks/decks/${deckId}/hidden`, { hidden }),
};
