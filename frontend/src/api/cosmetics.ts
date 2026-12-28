import { apiDelete, apiGet, apiPatch, apiPost, apiPut, apiUpload } from "./client";

// Card sleeves and duel mats (YGO-279, docs/cosmetics.md): one of each per player, shown in every duel they play.

export type LookKind = "sleeve" | "mat";

/** A chosen look. No look (null) is the standard one: the site's card back, or the plain field. */
export interface LookView {
  kind: "upload" | "card" | "design";
  key?: string | null;       // an upload's
  url?: string | null;       // an upload's file
  passcode?: number | null;  // a card's art
  design?: string | null;    // one of the designs
  /** A card's art: which part fills it (null: the middle, as large as it fits). */
  frame?: Frame | null;
}

/**
 * Which part of a picture fills a sleeve or mat: the cut's top left corner (`x`, `y`) and its width (`w`), as fractions
 * of the picture's width and height. Its height follows from the shape (LOOK_SIZE).
 */
export interface Frame { x: number; y: number; w: number }

/** One of your uploads. `name`: what you called it, if anything; only you (and site admins) see it. */
export interface UploadView { key: string; url: string; name?: string | null; createdAt: string }

/** The longest an upload's name can be (the backend's Cosmetics.NAME_MAX). */
export const NAME_MAX = 40;

export interface MyLooks {
  sleeve: LookView | null;
  mat: LookView | null;
  sleeves: UploadView[];
  mats: UploadView[];
  uploadsEach: number;
  designs: string[];
  /** YGO-280: the sleeve's border, and the outlines and text of your half of the field: `#rrggbb`, absent for the site's own. */
  sleeveColour?: string | null;
  matColour?: string | null;
}

/** A seat's looks in a duel. A seat that isn't there is a bot's (or a duel from before YGO-279): the standard look. */
export interface SeatLooks { sleeve: LookView | null; mat: LookView | null; sleeveColour?: string | null; matColour?: string | null }
export type DuelLooks = Partial<Record<"0" | "1", SeatLooks>>;

export interface ReportedUpload {
  key: string; url: string; name?: string | null; kind: "SLEEVE" | "MAT"; ownerId: string; owner: string;
  reports: number; firstReported: string; inUse: boolean;
}

/** What to show: `null` puts back the standard look. */
export type LookChoice =
  | { kind: "standard" }
  | { kind: "upload"; key: string }
  | { kind: "card"; passcode: number; frame?: Frame }
  | { kind: "design"; design: string };

/**
 * The sizes an upload is stored at (the backend's CosmeticKind): the crop exports at these, and a picture smaller than
 * them is stretched (the upload screen says so).
 */
export const LOOK_SIZE: Record<LookKind, { w: number; h: number }> = { sleeve: { w: 240, h: 350 }, mat: { w: 1600, h: 450 } };

export const cosmeticsApi = {
  mine: () => apiGet<MyLooks>("/me/cosmetics"),
  upload: (kind: LookKind, picture: Blob, name: string) =>
    apiUpload<UploadView>(`/me/cosmetics/${kind}/uploads`, picture, `${kind}.jpg`, "file", { name }),
  rename: (key: string, name: string) => apiPatch<UploadView>(`/me/cosmetics/uploads/${key}`, { name }),
  deleteUpload: (key: string) => apiDelete(`/me/cosmetics/uploads/${key}`),
  /** `colour`: the sleeve's border or the mat's outlines and text (YGO-280); null for the site's own. */
  choose: (kind: LookKind, choice: LookChoice, colour: string | null) => apiPut<LookView | null>(`/me/cosmetics/${kind}`, { ...choice, colour }),
  duel: (duelId: string) => apiGet<DuelLooks>(`/duels/${duelId}/looks`),
  report: (key: string) => apiPost("/cosmetics/reports", { key }),
  reports: () => apiGet<ReportedUpload[]>("/admin/cosmetics/reports"),
  remove: (key: string) => apiPost(`/admin/cosmetics/reports/${key}/remove`),
  dismiss: (key: string) => apiPost(`/admin/cosmetics/reports/${key}/dismiss`),
};
