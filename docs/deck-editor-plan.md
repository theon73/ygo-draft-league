# Deck editor plan

Started 2026-12-07 from Theo's brief, after YGO-127 (duel lobby). This replaces the single "deck editor" row (YGO-128)
in [duel-sim-plan.md](duel-sim-plan.md) §Tickets, and it reverses PLANNING.md §0 "Decks: out of scope" (2026-11-25):
the site now stores decks, because practice duels need them, future modes (pack opening) need them, and Dueling
Nexus does them badly.

A running doc, like [gauntlet-design.md](gauntlet-design.md): record decisions under their ticket as they land.

## 1. Goals

The editor is a core part of the site now, not a bridge. Two bars, in Theo's words: **comprehensive**, and it
**has to feel good**.

What Theo asked for (2026-12-07):

1. **Folders** for decks (Dueling Nexus has none, and it's the thing that irritates him most).
2. **Edit, duplicate, rename, delete, change the cover card** of a deck.
3. **Variants**: one deck holds a base list and the changes he makes per opponent, instead of N loose copies.
4. **Export** a `.ydk`, and **view the list as text** in this shape:
   ```
   Main Deck:
   3x Des Frog
   …
   ---------
   Extra Deck:
   3x D.3.S. Frog
   ---------
   Side Deck:
   1x Slime Toad
   ---------
   ```
5. **Your league pool at hand**: in a season, the cards you own one click away.
6. **Quick add and remove**: another copy, one fewer, gone, without hunting.
7. **Limited card libraries**: for future modes where you open packs and build only from what you opened, the
   editor draws from that library *with its counts*.
8. **Ban list checks** against any list, not just one.
9. **Alternate artworks** when we have them (polish).
10. **Later: AI help** with edits and tuning, possibly as templated prompts.

## 2. What already exists

| Piece | Where | What the editor gets from it |
|---|---|---|
| Card catalog | `catalog.Card`, table `card` | Every TCG card; `passcodes` holds **every artwork's passcode** (ascending), so alternate arts are already known |
| Card images | `image.*`, `CardImage.tsx`, `CardPreview.tsx` | Thumbnails and full images by passcode; alternate arts are fetched on demand (the warmer only does the first art) |
| Card search | `GET /api/explore/cards`, `/api/explore/catalog/facets`, `PoolFilters.tsx` | Name and filter search with paging, reusable for the editor's search panel |
| Ban lists | `banlist.*` (official + league custom, revisioned) | Every TCG list from 2002 on, and leagues' own lists; `Practice.check` already counts violations |
| `.ydk` export | `GauntletService.ydk` | The file format, file-name rules (no characters Windows refuses) |
| Deck breakdown | `DeckBreakdown.tsx` (YGO-126) | Type and Attribute histograms |
| Duel lobby | `duels.Practice` (YGO-127) | `Practice.Source` has `GAUNTLET`; the editor adds `EDITOR`. Settings check decks against a ban list |
| Season rosters | `season.roster.RosterService`, `season.pool.PoolOwnership` | Which cards a player owns in a season, how many |
| Art crops | `AvatarPicker.tsx` (YGO-98) | Picking a card's art crop, reused for deck covers |

## 3. Concepts

Kept flat and card-centric where possible (Theo found extra layers confusing in the bundle workshop).

- **Folder**: a user's own way of grouping decks. Folders can nest. A deck is in at most one folder, or none
  (shown as "Unfiled" at the top level).
- **Deck**: has a name, a cover (a card and which art), optional notes, a **format** (see below), and one or more
  **variants**. The first variant is the **base**.
- **Variant**: a named version of the deck ("vs Chaos", "Side for Frogs"). Each variant is a full list as far as the
  player is concerned (export it, duel with it, check it), but it's stored as **changes to the base** (decision 1), so
  when the base changes, every variant follows. A deck with one variant looks like any plain deck: variants don't
  appear in the UI until you make one.
  - **A variant's own ban list (YGO-222, Theo):** a variant can be built for another ban list than the deck's
    (`deck_variant.format_ban_list_id`, its cutoff the list's date; null: the deck's format, the base always). Its
    tab's checks and card search follow it, duels default to it, "Make its own deck" and copies keep it. Edited
    freely like any variant: the check shows what breaks under the list, nothing is adjusted for you. In the
    [Bot Decks] library, such a variant is also a bot deck in every format folder of its list ("Deck › Variant",
    `BOT_DECK_VARIANT` ids; the base keeps its deck's id).
  - **Decks by ban list (YGO-223, Theo):** the library's side switches between Folders and Ban lists (remembered in
    the browser; `?list=<key>` links straight to one). Ban lists shows one group per list your decks are built for,
    newest first, then league formats (named after the league), then "No ban list"; All decks shows them all in that
    order, each under its own heading. A deck shows under its own
    format, and again under each list one of its variants is built for, opening that variant (`DeckSummary.formats`,
    `Library.formats`). A list you can't see any more counts as no list.
- **Sections**: Main (40-60), Extra (0-15), Side (0-15). Defaults from the format; a card goes to Extra automatically
  if it's a Fusion / Synchro / Xyz / Link monster.
- **Entry**: a card, the art (passcode) for it, and copies. The same card in two arts is two entries; copy limits
  count the card, not the entry.
- **Format** (optional): what the deck is meant for, which decides the default checks and the default search scope:
  - a **TCG cutoff** and **ban list** (e.g. "March 2008 list"), or
  - a **season** (the league's rules: its pool, its ban list, your roster, its copy rules), or
  - a **collection** (a library of cards with counts: pack modes, later), or
  - none: any card, checked against the current list by default.
- **Card source**: where the search panel draws cards from, with counts where they matter. One interface,
  several implementations: the whole catalog (optionally to a cutoff), a season's pool, *your* season roster (owned
  copies), a Gauntlet deck, a collection. The editor shows "in deck / available" on each card from a counted source.
- **Check**: a list of problems for one variant under one set of rules: section sizes, copies over 3, ban list status,
  cards released after the format's cutoff, cards you don't own enough of (counted sources), the season's extra rules,
  and cards the duel engine can't play. Problems are advice, not blocks: you can always save a deck that breaks rules
  (you might be building ahead of a list change). Only the duel lobby refuses, as it does now.

## 4. The screens

### 4.1 Deck library (`/decks`, "Decks" in the top bar)

- **Left: folder tree.** All decks, Unfiled, your folders (nest, rename, delete; drag to reorder or re-parent). On a
  phone the tree is a drop-down above the grid.
- **Right: decks** as tiles: the cover art crop, name, format, variant count ("Base + 3"), main/extra/side counts, a
  check badge (✓ or "2 problems" under its own format), last edited. A list view toggle for many decks.
- **Actions** (a ⋯ menu on the tile, and right-click): Open, Rename, Duplicate, Move to folder, Change cover,
  Export `.ydk`, Copy as text, Delete. Drag a tile onto a folder to move it. Multi-select (shift/ctrl click) for moving
  or deleting several.
- **Delete** is soft: the deck disappears at once with an **Undo** toast, and stays in "Recently deleted" for 30 days.
- **Search** decks by name, and **by card** ("which of my decks play Sangan?").
- **New deck**: empty, or **Import**: paste or drop a `.ydk`, paste a text list (the shape above, or "3 Des Frog",
  "Des Frog x3"; unmatched lines listed for fixing), or copy one of your Gauntlet decks.

### 4.2 Deck editor (`/decks/:id`, `?variant=` for a variant)

Desktop, three columns:

```
┌ Header: name (click to rename) · format ▾ · variant tabs [Base] [vs Chaos] [+] · Saved ✓ · ⋯ ────────────┐
│ Search / sources        │ Deck                                              │ Card panel          │
│ [Catalog][My pool][…]   │ Main 40  (22 M · 11 S · 7 T)       sort ▾ view ▾ │ big image, text,    │
│ name…  filters ▾        │ ▣▣▣ ▣▣ ▣ …  cards stacked, ×N badge             │ status on the       │
│ results: image, name,   │ Extra 3                                           │ checked list, "in   │
│ "2 in deck · own 3"     │ Side 1                                            │ deck 3/3 · own 3",  │
│                         │ Check: March 2008 ▾  ✓ legal  │ Stats ▸           │ arts ▸              │
└─────────────────────────┴───────────────────────────────────────────────────┴─────────────────────┘
```

Phone: two tabs, Deck and Add cards, with the card panel as a bottom sheet.

**Feel** (what makes it fast):

- **Adding**: click a search result to add one copy to Main (Extra for Extra Deck monsters); shift-click (or the
  "to Side" button) for the Side Deck. Drag from results into any section.
- **In the deck**: hover a card for `+` / `−` buttons on it; click to select it, then `+` / `-` / `Delete` keys, `S`
  to move one copy to or from the Side Deck. Drag between sections, or out of the deck to remove.
- **Counts everywhere**: results show how many you have in the deck and, from a counted source, how many you own;
  adding past the limit is refused with a reason ("you own 2").
- **Undo / redo** (Ctrl+Z / Ctrl+Shift+Z) for every change in the session.
- **Autosave**: a short debounce after each change, a "Saving… / Saved" note, never a Save button. Two tabs on one
  deck don't overwrite each other silently (a version number; the second gets "changed elsewhere, reload").
- **Sort**: by kind (monsters, spells, traps; the default), then level, then name; or your own order by dragging.
- **Card panel**: the last card hovered stays (as on the duel screen), with its text, its status on the checked list,
  and its artworks.
- **Live check**: the problems list under the deck, and the offending cards marked on the grid (the ban list's
  Forbidden / Limited / Semi-Limited badges, red count when over).

**Variants in the editor**: a drop-down above the deck (tabs until YGO-222). "+ Variant" makes a variant from the one on screen. On a variant, the
grid shows the full list with changes marked (green "+2", struck-through "−1") and a "Changes from base" summary
("+2 Kycoo, −2 Sakuretsu Armor"). Rename, reorder, delete a variant; "Make its own deck" copies it out as a new deck.

**Header ⋯ menu**: Export `.ydk` (this variant), Copy text list / View text list (a dialog with the text and a Copy
button), Duplicate, Change cover, Move to folder, Delete, Duel a bot with this deck (opens the lobby).

### 4.3 Elsewhere

- **Duel lobby** (YGO-127): your deck list includes editor decks, as "Deck › Variant", with folders.
- **Gauntlet**: "Copy to my decks" on a finished deck.
- **Season roster page**: "New deck from my roster" opens the editor with the season as the format.
- **Card page** (`/cards/:id`): "Add to deck…" and "In your decks: …".

## 5. Checks

One function: a variant's list + a rule set → problems. Rule sets are assembled from the format:

| Rule | Source | Notes |
|---|---|---|
| Section sizes | format (defaults 40-60 / 0-15 / 0-15) | Older formats may differ; the defaults are configurable per format, not hardcoded |
| Copies per card | 3, lowered by the ban list | Counted across Main, Extra and Side together, and across arts |
| Ban list | the chosen list's revision | Any official list or a league's custom list you can see |
| Release date | the format's cutoff (a ban list's date counts as one) | A card released after the list's date isn't legal in that format |
| Ownership | a counted source | Copies in the deck (all sections) ≤ copies owned |
| Season rules | season config | The "Deck check" backlog item in PLANNING §4 (soft bans, ownership-required cards, "own 1, play up to N"), read from the season's rules version in effect |
| Playable | the duel engine's card data | Only matters for duels; shown as a note, not a problem |

"Check against" is a picker on the editor (default: the deck's format), and a **"Legal in"** view lists every official
list the variant passes (83 lists × 60 cards is trivial to compute), e.g. "Legal: 2008-03 to 2008-09".

## 6. Data model (sketch)

New tables, one Flyway migration per ticket that needs them. Public ids through `PublicIds` as elsewhere. All of it is
user-scoped (decks are personal), so access is "owner only" until sharing exists; season-format decks still go through
`SeasonAccess.member` when they read the season.

```sql
deck_folder  (id, user_id, parent_id null, name, position, created_at)
deck         (id, user_id, folder_id null, name, notes null,
              cover_card_id null, cover_passcode null,
              format jsonb null,           -- {"kind":"cutoff","tcgCutoff":…,"banListId":…} | {"kind":"season",…} | {"kind":"collection",…}
              version int,                 -- optimistic concurrency for autosave
              deleted_at null, created_at, updated_at)
deck_variant (id, deck_id, name, position, is_base, created_at, updated_at)
deck_entry   (variant_id, section MAIN|EXTRA|SIDE, card_id, passcode, copies, position,
              primary key (variant_id, section, card_id, passcode))
```

- The base variant's entries are its list. A non-base variant's entries are **deltas** (`copies` can be negative)
  applied to the base and clamped at 0 (decision 1). The service always returns resolved lists; only the editor's
  "changes" view uses deltas.
- `passcode` must be one of the card's `passcodes`; the default is the card's first.
- Collections (later): `collection (id, user_id, kind, source_ref)` and `collection_card (collection_id, card_id,
  copies)` with an append-only event log behind it, like rosters, when pack opening is built. The `format` JSON
  already has room for it.
- History (later): a snapshot of a variant's resolved list per editing session, for "restore yesterday's version".

**Saving**: the editor sends a variant's whole list with the deck's `version` (`PUT /api/decks/{id}/variants/{v}`);
the server diffs it, bumps `version`, and answers 409 with the current deck if `version` is stale. Whole-list saves
keep the API simple and make undo purely client-side.

**API (sketch)**: `GET/POST /api/decks`, `GET/PATCH/DELETE /api/decks/{id}` (rename, move, cover, format, notes),
`POST /api/decks/{id}/duplicate`, `POST /api/decks/{id}/restore`, variants under `/api/decks/{id}/variants`,
`GET /api/decks/{id}/variants/{v}/ydk` and `/text`, `POST /api/decks/import` (ydk / text / gauntlet), `GET
/api/decks/{id}/variants/{v}/check?banList=…`, `GET /api/decks/{id}/variants/{v}/legal-in`, folders under
`/api/deck-folders`, sources under `/api/card-sources/{kind}/{ref}/cards`.

**Exports**:
- `.ydk`: `#main`, `#extra`, `!side`, one passcode per copy (the chosen art's passcode). File name = deck name, or
  "Deck - Variant" for a variant, same filename rules as Gauntlet decks.
- Text: Theo's shape above (sections with `Nx Name`, `---------` between, the editor's order). Empty sections are left
  out.
- Maybe later: `ydke://` URLs (EDOPro's paste format), one line to copy.

**Duels**: `Practice.Source.EDITOR`; a deck id in lobby settings names a variant. The DuelSpec gets each entry's
card passcode as the engine knows it (an alternate art maps to the card's main passcode if the engine lacks it).
The lobby's existing ban-list check runs on the resolved list. The bot's random opponent deck for an editor deck:
a deck of the same cutoff, as for Gauntlet decks (decided in the lobby ticket).

**Frontend notes** (for Theo): the editor's state is one reducer (deck + undo stack) so undo/redo and autosave fall
out of it; drag and drop uses the browser's own drag events on desktop and the tap controls on phones, since HTML5
drag doesn't work on touch screens (a library such as dnd-kit is the alternative if that feels poor); the search
results list is paged from the server, so 12k cards never load at once.

## 7. Decisions

Gameplay and product calls are Theo's; the recommendation comes first. Technical calls are recorded as made.

| # | Question | Recommendation | Status |
|---|---|---|---|
| 1 | Variants: **changes on top of the base** (base edits flow into every variant) or **independent copies** (each variant frozen once made)? | Changes on top of the base: it's how Theo describes his own workflow ("a base list, then modifications per opponent"), and it keeps "fix a card in the base" one edit. A variant whose change no longer applies (it removed a card the base dropped) is clamped and flagged. | Decided (Theo, 2026-12-08): changes on top of the base |
| 2 | Folders: nested, or one level? | Nested: costs nothing extra in the schema, and it's the thing Dueling Nexus lacks. | Decided (Theo, 2026-12-08): nested |
| 3 | Can a deck break its format's rules and still be saved? | Yes, problems are advice; only the duel lobby (and later league play) refuses. | Decided (Theo, 2026-12-08): yes, saved with problems shown |
| 4 | Decks private only in v1? Sharing (a read-only link, "copy this deck"), public decks, and league deck registration later. | Private in v1. | Decided (Theo, 2026-12-08): private in v1, sharing later |
| 5 | Art choice per card entry (all copies of an entry share an art; two arts = two entries) | Per entry. | Technical: decided |
| 6 | Delete: soft delete, Undo toast, "Recently deleted" for 30 days | | Technical: decided |
| 7 | Whole-list saves with an optimistic `version`; client-side undo | | Technical: decided |
| 8 | Gauntlet decks stay fixed; "Copy to my decks" makes an editor deck from one | Matches the duel plan (Gauntlet decks are fixed after the draft) | Technical: decided |
| 10 | A variant's change that no longer applies (it takes out a card the base no longer has) | Keep it and flag it in the changes summary with "Drop this change"; it takes effect again if the base gets the card back | Decided (Theo, 2026-12-08): keep and flag |
| 11 | Edits on a variant's tab go to | That variant only; each change can be applied to the base from the changes summary | Decided (Theo, 2026-12-08): the variant only |
| 12 | What differs per variant | Only the card list (Main, Extra, Side); name, cover, folder and format are the deck's | Decided (Theo, 2026-12-08): only the list |
| 13 | Which season a league deck uses, and what happens when the league starts a new one | Follow the league's current season | Decided (Theo, 2026-12-08): **pinned to one season**, chosen per deck; seasons have their own rules and drafts, and leagues are only groups of people, so a deck never links to a league as such. The editor says when a newer season is current and offers to move it |
| 14 | Which cards a league deck may play | Yours or unowned; must-own cards only if yours | Decided (Theo, 2026-12-08): the search offers **your roster and the free agents** (for planning and visualizing); the check **flags every card not on your roster** like a ban list problem, since league matches take only cards you own (claim a free agent to clear it). Cards on other rosters aren't offered |
| 9 | Deck sort: YGO-129 has one Sort button (monsters by Level, highest first, then spells, then traps, each by name). Dueling Nexus sorts slightly differently. Match its order, offer several sorts (a Sort ▾ menu), or keep one? | Compare with Dueling Nexus side by side first, then decide; a menu is cheap since sorting is one function in `editor/deckState.ts` | **Open: revisit (Theo, 2026-12-08)** |

## 8. Tickets

Numbers are provisional (whatever is next when each starts), in build order. Each ends in something Theo can use.
Sample bot decks (was YGO-129 in the duel plan) move after these, and become editor decks owned by the site, built
with this editor.

| Ticket | What | Ends in | Status |
|---|---|---|---|
| YGO-128 | **Deck library.** Schema (folders, decks, variants, entries), the deck service and API, the `/decks` page: folder tree, deck tiles with cover art, rename, duplicate, move (menu and drag), change cover (art crop picker), soft delete with Undo and Recently deleted, search by name and by card. Import from `.ydk`, pasted text, and Gauntlet decks ("Copy to my decks"). Export `.ydk` and the text list (view and copy). | Theo's Dueling Nexus decks imported and organized in folders, exportable | Built: see [YGO-128 build notes](#ygo-128-build-notes) |
| YGO-129 | **The editor.** Three-column editor (phone: tabs): catalog search with the Explore filters and paging, click / shift-click / drag to add, `+` / `−` on cards, keyboard shortcuts, Main / Extra / Side with auto-Extra, stacked cards with counts, sort and manual order, card panel, autosave with version conflict handling, undo / redo, section size and 3-copy checks. | Decks built and edited on the site | Built: see [YGO-129 build notes](#ygo-129-build-notes) |
| YGO-130 | **Checks and ban lists.** The check function and endpoint; "Check against" any official or league list; release-date check from the list's date; problems list and badges on cards; the "Legal in" view; a format on the deck (cutoff + ban list) that sets the default check and limits the search. | Any deck checked against any list | Built: see [YGO-130 build notes](#ygo-130-build-notes) |
| YGO-131 | **Variants.** Variant tabs, make / rename / reorder / delete, deltas over the base (decision 1), the changes view and summary, "Make its own deck", export and check per variant. | Theo's base list with per-opponent variants under one deck | Built: see [YGO-131 build notes](#ygo-131-build-notes) |
| YGO-132 | **Editor decks in duels.** `Practice.Source.EDITOR`, the lobby lists editor decks by folder and variant, the engine-playable check, art passcodes mapped for the engine, the bot's opponent deck for an editor deck, "Duel a bot with this deck" in the editor. | Duel the bot with any deck you've built | Built: see [YGO-132 build notes](#ygo-132-build-notes) |
| YGO-133 | **Season pool as a source.** A deck's format can be a league season, pinned (decision 13). Its search draws from that season's pool (with the commissioners' exceptions, without removed cards): your roster and the free agents, yours first; the check uses the season's pool, ban list, soft bans and league limits, and flags every card that isn't on your roster (decision 14). "New deck from my roster" on the roster page. Replaces the PLANNING §4 "Deck check" item. | League decks built from your roster, checked against the season | Built: see [YGO-133 build notes](#ygo-133-build-notes) |
| YGO-134 | **Deck stats and test hands.** Counts by kind, level curve, Type / Attribute (reusing `DeckBreakdown`), a test hand (draw 5 or 6, redraw, draw the next card), opening odds for a card ("at least one Des Frog in 5 cards: 33.8%"). | Decks you can judge before playing them | |
| YGO-135 | **Combo odds.** Combos as slots of cards (extras optional), their chance in the first 5 to 10 cards by simulation, draw cards marked to draw and discard. See the YGO-135 build notes. | How often your deck does its thing | |
| YGO-136 | **Alternate artworks.** The card panel's arts strip, choosing an art per entry, the art in images and `.ydk`, the cover's art. Alternate arts fetched on demand as now. | Your choice of art | Built: see [YGO-136 build notes](#ygo-136-build-notes) |
| YGO-137 | **Hand test duels** (Theo, 2026-12-08). A duel mode for trying a deck's starts: the opponent does nothing and lets you play. You get a random opening hand; a button on the duel page deals a new random hand, clearing the board and resetting the duel, so you can try another start without making a new duel. Or choose up to 5 cards for the opening hand to practise a specific start. Started from the editor and the lobby, for any of your decks or variants. Builds on the duel engine and YGO-132's editor decks; YGO-134's test hand (draw 5 or 6, no duel) stays the quick look in the editor. | Combos practised against a board that waits | Built: see [YGO-137 build notes](#ygo-137-build-notes) |
| Low priority | **Sharper deck covers.** Covers use the `art` image size, which is cached at 200×200 for round avatars (YGO-30) and looks grainy on the square library tiles (YGO-129) on high-density screens. Add a cover size: YGOPRODeck's crop (`cards_cropped`, ~620px) cached at ~480px (~40 KB), fetched on first view like full images (not warmed); used by library tiles, the editor's cover and the cover picker; avatars stay on `art`. Check the production bucket and Worker serve a new size like the others. | Covers as sharp as the cards | |
| Later | **Collections** (with the pack-opening mode): a card library with counts as a source and a format; built when that mode is designed. **Sharing**: read-only links, copy a deck, public decks, league deck registration. **History**: restore an earlier version of a variant. **`ydke://`** import and export. **Custom bot instructions** for a player-made deck, alone or in a matchup (Theo, YGO-132). **Matchup sims**: run the headless bot runner (YGO-109) between two of your variants, or a variant against sample decks, for a win rate. **AI help** (§9). | | |

## YGO-128 build notes

Built 2026-12-08 on `ygo-128-deck-editor`.

- **Schema (V56):** `deck_folder` (nesting by `parent_id`), `deck` (name, folder, cover card and passcode, `deleted_at`),
  `deck_variant` (one base variant per deck for now; how other variants are stored is still open, decision 1),
  `deck_entry` (variant, section, card, passcode, copies, position). Public ids `DECK` (13) and `DECK_FOLDER` (14).
  The format and the optimistic `version` from §6 come with the tickets that use them (YGO-129/130).
- **Import** (`deck.DeckLists`, no Spring): a `.ydk` (markers, or every line a passcode) or a text list: section
  headers ("Main Deck:", "Extra Deck (3)", "Side", "Fusion Deck"), counts as "3x", "3 ", "x3", separators, "//"
  comments and bullets; "Monsters (20)"-style headers are skipped. Names match like the ban list import
  (`CardNameIndex`: case, quotes, dashes, accents), and a line that is a whole card name wins over a count ("7 Colored
  Fish"). Extra Deck monsters listed in the Main Deck move to the Extra Deck; each section is ordered monsters, spells,
  traps, keeping the list's order within. Lines that don't match come back with the three closest names; the dialog
  previews as you type and a suggestion fixes the line in place. Theo's Frog list from the brief round-trips exactly
  (import, then the text export, is the same text).
- **Exports:** `.ydk` named after the deck (one passcode per copy, the entry's artwork); text in Theo's shape, artworks
  of one card counted together.
- **Library (`/decks`):** folder tree with counts (a drop-down on phones), All decks / Unfiled / Recently deleted,
  tiles or a list, sort by last edited or name, search by deck name or by a card in the deck, select with the tick or
  shift-click then move or delete, drag decks or folders onto a folder. Deleting a folder moves its contents up a level
  (nothing is deleted). Deleted decks: Undo on the toast, restore for 30 days; past that they're purged when their owner
  opens the library (no scheduler: scheduling only runs with the catalog sync).
- **Deck page (`/decks/:id`):** cover (click to change), rename, Download .ydk, View as text (copy), duplicate, move,
  delete, the Main Deck by kind, Extra and Side, Type / Attribute bars.
- **Elsewhere:** "Copy to my decks" on a finished Gauntlet deck (and the import dialog's Gauntlet tab); Decks in the
  top bar for signed-in users.
- **Not yet:** a "New deck" button for an empty deck (the endpoint exists; it arrives with the editor, YGO-129, since an
  empty deck can't be filled before then). Done in YGO-129.

## YGO-129 build notes

Built 2026-12-08 on `ygo-129-deck-editor`.

- **Schema (V57):** `deck.version` (existing decks start at 0). It counts saves of the list only; renaming, moving and
  the cover don't change it, so they never conflict with an open editor.
- **Saving:** `PUT /api/decks/{id}/cards` with `{version, main, extra, side}` replaces the list, adds up repeated rows,
  checks each card exists and each artwork is the card's, and answers 409 when the deck was saved since `version`. The
  game's rules aren't enforced on the server (decision 3); sanity limits only (200 rows, 60 copies a row).
- **Editor (`/decks/:id`, replaces YGO-128's read-only page):** search on the left (the Cards page's filters, searched
  as you type, 40 a page, the search in the URL), the deck in the middle, the card panel on the right. Under 1180px the
  card panel becomes a bottom sheet opened by tapping a card; under 760px the search and the deck are two tabs.
- **Adding and removing:** click a result to add a copy (Extra Deck monsters go to the Extra Deck on their own),
  shift-click or "Side" for the Side Deck, drag onto a section or onto a card (to put it before that card). On a deck
  card: hover for `−` / `+`, click to select it, then `+`, `−`, Delete, `S` (one copy to or from the Side Deck), Escape.
  Drag deck cards between sections or within one (your own order), or onto the search panel to take one out.
- **Refused while editing** (a toast says why): a 4th copy, a 61st Main Deck card, a 16th Extra or Side Deck card, a
  non-Extra card dropped on the Extra Deck. Everything else is a listed problem under the deck (section sizes, copies,
  cards in the wrong section, as from an old import) and the deck still saves. The limits live in one place
  (`editor/deckState.ts` `DEFAULT_LIMITS`) for the format to set in YGO-130.
- **Order:** a new card goes at the end of its kind (monsters, spells, traps); Sort orders monsters by Level (or Rank, or
  Link rating) highest first, then spells, then traps, each by name. Sort is one undoable change, not a mode.
- **Stacked or Spread:** a toolbar switch. Stacked (the default) shows a card once with its count (×3); Spread lays every
  copy out side by side, as Dueling Nexus does. Remembered per browser. In Spread, `−` / `+` and selection act on the card
  (all its copies), and dragging a copy moves one copy.
- **Folding the sidebars:** on wide screens the card search and the card panel each fold to a slim rail (« / », the rail
  opens it again), remembered per browser. With the card panel folded, clicking a card opens the bottom sheet instead.
- **Undo / redo:** Ctrl+Z / Ctrl+Shift+Z (or Ctrl+Y; ⌘ on a Mac) and toolbar buttons, 300 steps, for the session.
- **Autosave:** 0.7 s after the last change, one save at a time, "Saving… / Saved ✓". A failed save offers Try again
  (and the next change retries). A 409 stops saving and offers "Load that version" or "Keep this one" (saves on top).
  Leaving the page saves what's left: closing the tab sends the last change with `keepalive` (the browser finishes it
  after the page is gone), and only asks first while an earlier save is still on its way. Download, View as text,
  Duplicate, Change cover and Delete save first, so they see what's on screen.
- **Elsewhere:** "New deck" in the library (name it, then the editor opens). Inline rename (click the name). "Clear the
  deck" in the ⋯ menu (undoable).
- **Fixed on the way:** a YGO-128 bug where a deck with no Main Deck cards and no chosen cover failed to open (500), so
  an empty deck from "New deck" couldn't be opened.

## YGO-130 build notes

Built 2026-12-08 on `ygo-130-deck-checks` (stacked on `ygo-129-deck-editor`).

- **Schema (V58):** the format is two nullable columns on `deck`, `format_ban_list_id` (references `ban_list`) and
  `format_tcg_cutoff`, rather than §6's JSON sketch: typed, and the database keeps the link to the list. Later kinds of
  format (a season, YGO-133; a collection) add their own columns. Existing decks have no format.
  V59 makes the link `on delete set null`: decks are personal, so deleting a league (and its lists) leaves the decks and
  drops their format instead of blocking the delete (`LeagueDeletionTest`'s guard skips such links).
- **The check (`deck.DeckCheck`, no Spring):** section sizes (40-60 / 15 / 15), copies per card across sections and
  artworks (3, lowered by the list: Forbidden 0, Limited 1, Semi-Limited 2), release dates against the cutoff (a card
  never released in the TCG fails any cutoff), and cards in the wrong section. The editor runs the same rules in the
  browser (`editor/deckState.ts` `check`) on every change; the server's copy backs `GET /api/decks/{id}/check` (for the
  lobby and league play later) and "Legal in".
- **Release cutoff:** a list's own date, unless the deck's format sets one (decided in the plan, §5: cards released after
  the list's date aren't in its format). A league's own list has no date, so no release check unless the format sets one.
- **Lists you can use:** every official list, and the lists of leagues you're a member of (`GET /api/decks/ban-lists`;
  a list's statuses at `/api/decks/ban-lists/{id}`, its latest revision). Leave the league and a deck whose format uses
  its list shows "A league list you can't see any more" (the format isn't deleted).
- **Editor:** a format chip under the deck's name opens the format dialog (a list, an optional cutoff, Clear). The checks
  panel has "Check against" (the deck's format by default, no list, or any list) and "Legal in…". Deck cards on the
  checked list carry a round mark with their allowed copies (0, 1, 2); cards with a problem get the red count. Search
  rows show the list's badge and "n/allowed"; the card panel shows the card's status and a late release.
- **Search:** with a format cutoff the search shows only cards released by it ("Only cards released by …", on by
  default, can be unticked). When the checked list is official the server adds statuses and the Ban list filter works.
- **Legal in:** every official list (oldest first) the saved deck passes on copies and release dates (sizes don't
  count), shown as runs: "TCG March 2017 to TCG October 2026 (38 lists)".
- **Not yet:** the library tile's check badge (§4.1) needs a check per deck in the library listing; left for later.

## YGO-131 build notes

Built 2026-12-08 on `ygo-131-deck-variants`, after decisions 1 and 10-12.

- **Schema (V60):** `deck_entry.copies` may be negative (never zero): a non-base variant's rows are its changes. Public
  ids `DECK_VARIANT` (15).
- **Resolving (`deck.DeckVariants`, no Spring; `editor/variants.ts` the same in the browser):** the base's entries in the
  base's order with each change applied; added cards at the end of their kind, in the order added. A section the base
  keeps in the Sort order is shown in that order, added cards in their places (YGO-268; the backend orders names as the
  browser's `localeCompare` does, `deck.CardNameOrder`, so both agree on what's sorted). A change taking out
  more than the base has is stale: kept, flagged in the summary, applied again if the base gets the card back.
- **Editing:** the editor holds the whole deck (the base's list and every variant's changes) in one undo history. On a
  variant's tab, edits go to that variant; the list on screen is turned back into changes (`diff`), keeping stale
  removals. One save (`PUT /api/decks/{id}/cards` with `variants`) writes the base and every variant at one version;
  a save without `variants` (an old client) leaves the variants' changes alone.
- **Order:** a variant follows the base's order, so drag-to-reorder is only on the Base tab (moving cards between
  sections works on any tab). Sort works on any tab: on a variant's it sorts the base (YGO-268, Theo).
- **On screen:** a drop-down above the deck (Base, then each variant, with its own ban list beside it if it has one),
  a ⋯ menu and "+ Variant"; with no variants, only "+ Variant". YGO-222 replaced the first build's tabs, which
  scrolled sideways once names got long. The ⋯ menu: Rename, Duplicate ("vs Chaos (copy)", then "(copy 2)"),
  Move up/down, Make its own deck, Delete variant. "Changes from Base" lists each change
  ("−3 Sakuretsu Armor", "+1 Sangan (Side)") with To base and ✕ (drop). Changed cards carry a green +n or red −n mark;
  base cards the variant takes out entirely show dimmed and struck through, with + to put one back. The tab is in the
  URL (`?variant=`).
- **Per variant:** Download .ydk ("Deck - Variant.ydk"), View as text, the checks, and Legal in (`?variant=` on the
  endpoints). "Make its own deck" makes "Deck - Variant" with the variant's list as its base.
- **Server-side actions** (make, delete; rename and reorder don't touch lists) save what's pending first; making or
  deleting a variant starts a fresh undo history.
- **Elsewhere:** Duplicate keeps the variants; library tiles show "+2 variants".
- **Not yet:** duels with a variant (YGO-132).

## YGO-132 build notes

Built 2026-12-08 on `ygo-132-editor-duels`, after Theo's calls:

- **Deck categories** (Theo's long-term picture): Gauntlet decks, player-made decks (the editor), and later **bot decks**:
  decklists Theo makes for the bot, each possibly with its own play built on the generic bot. The bot's deck is one you
  choose (anything: Gauntlet decks, your decks and variants) or a random one of a category. The default follows your
  deck: a Gauntlet deck defaults to a random Gauntlet deck (the same pool, as before); an editor deck defaults to a random
  **bot deck**, which doesn't exist yet, so for now it defaults to a random Gauntlet deck (any pool) and the lobby shows
  "A random bot deck (coming later)". Your editor decks are choosable against Gauntlet decks too.
- **Cards outside the tested pools are allowed, with a note** that names the tested pools as the duel service reports
  them, never a list kept in the league app: the duel service packs `pools/*.tsv` into its jar (`TestedPools`) and
  answers `POST /internal/cards/support` per card (`playable`: engine data and a script or a Normal Monster;
  `tested`: in a pool). Add a pool file and the note follows. Cards the engine can't play stop the duel.
- **Lobby (`Practice`):** a deck id is a Gauntlet player's or a deck variant's (the base has one too). `Source.EDITOR`;
  `Settings.random` (the category); `Check` gains each deck's card notes and the tested pools. The ban list counts an
  editor deck's Side Deck too; the duel gets Main and Extra. Each card goes in as its chosen artwork's passcode when the
  engine plays it, else the card's first. With an older duel service that can't answer, duels start as before.
- **Editor:** "Duel a bot" saves, then opens the lobby with the deck (or the variant on screen) chosen.
- **Deck picker** (Theo: the drop-down would get huge): both of the lobby's deck lists are a `DeckPicker`, a button that
  opens a search box over a folder tree. Your decks follow your deck folders, each deck with its variants under it (its
  row is the base); Gauntlet decks are one folder, closed until opened (the folder of the current choice opens), and in the
  bot's list split by owner (Yours, then each player). Search covers deck, variant, Gauntlet, owner and folder names and
  lists matches with their path. Up/Down, Enter (pick, or open a folder), Left/Right on folders, Escape. Counts are decks
  (variants don't add). `Practice.Deck` carries `deckId`, `variant` and `folders` (a list) for it.
- **When a Gauntlet deck was drafted** (Theo: easier to recognise than its id): the time its last pick was made, in your
  own time ("Dec 3, 4:19 PM", the year when it isn't this year), on the picker's rows and button and on the Gauntlet page
  (beside your deck's name, and for each player in place of "✓ done"). `PlayerView.finishedAt`, `Practice.Deck.draftedAt`.
- **Fixed on the way:** the Gauntlet page called a hook (`useDeleteGauntlet`) after its early returns, which React warned
  about whenever the page finished loading.
- **Later:** bot decks (their own ticket, with the per-deck bot logic), and **custom bot instructions for player-made
  decks**, alone or for a matchup (Theo: "really cool", design unknown, pushed to later).

## YGO-133 build notes

Built 2026-12-08 on `ygo-133-season-decks` (stacked on `ygo-132-editor-duels`), after decisions 13 and 14.

- **Schema (V61):** `deck.format_season_id` (references `season`, `on delete set null` like the list link, V59), and a check
  that a deck has a season or a list and cutoff, not both. Existing decks have none.
- **Format:** `DeckView.format.season` (league, season, status, whether you play, and the newer current season if any).
  Chosen in the format dialog (Ban list | League season; every season of your leagues, grouped by league), or made with
  the deck: "New deck from my roster" on your roster page names it "Team - Season" and opens the editor. Leave the league
  and the deck keeps the link but shows "A league list or season you can't see any more". Duplicate and "Make its own
  deck" keep the season.
- **Rules (`deck.SeasonDecks`, `GET /api/leagues/{l}/seasons/{s}/deck-rules`, any member):** the pool now (card ids), the
  limits other than 3 (soft-banned 0, a league limit, the season's list), the list's statuses, your roster, and other
  players' cards with their names. ~22 KB for a March 2008 pool. The editor reloads it when the window regains focus, so
  a claim or trade on the league's pages shows on return.
- **Check (`DeckCheck.SeasonRules`, `editor/deckState.ts` the same):** the season replaces the list and release cutoff:
  copies from the limits ("Card is soft-banned in S1", "2 copies of X; the league allows 1", Forbidden / Limited /
  Semi-Limited as before), "X isn't in the S1 pool", "X is on Bob's roster", and "Not on your roster: … (free agents:
  claim them to play them in league matches)". Someone who doesn't play in the season (a commissioner) isn't checked for
  ownership, and the editor says so. "Check against" another list still works as before. `GET /api/decks/{id}/check`
  uses the season for a season deck.
- **Search:** the season's pool (`…/pool/cards?holder=`, new: `MINE`, `FREE`, `MINE_OR_FREE`, the last with yours
  first): "Mine + free agents" (default), "My roster", "Free agents"; for a non-player "Whole pool" and "Free agents".
  Rows carry "Yours" or "FA" and the season's list badge; "n/max" uses the season's limit. On the deck, free agents carry
  an amber FA mark; other problem cards the red mark. The card panel says where the card stands ("On your roster", "A
  free agent…", "On Bob's roster", "Not in the S1 pool"). A Rosters link sits beside the format chip.
- **Newer season:** when the league's current season is newer than the deck's, a note offers "Build it for <season>"
  (it never moves on its own).
- **Duels:** a season deck's lobby defaults are its season's cutoff and its list when that's an official one.

## YGO-134 build notes

Built 2026-12-08 on `ygo-134-deck-stats` (stacked on `ygo-133-season-decks`). Frontend only: no schema or API change.

- **Stats panel** under the checks (`editor/StatsPanel.tsx`, pure functions in `editor/stats.ts`), replacing the old
  "Monster Types and Attributes" fold-out. Three tabs; clicking the open one (or Hide) folds it; the open tab is
  remembered in the browser. Everything reads the list on screen, so a variant's tab shows the variant.
- **Breakdown:** monsters, spells and traps with their sorts ("20 Effect"; "7 Normal · 4 Quick-Play · 2 Equip"; the
  catalog keeps a spell's or trap's sort in `race`), the Extra Deck by frame, the Side Deck's size (not counted). A Level
  curve of Main Deck monsters (1 to the highest held, gaps kept) shaded by Tributes, with "No Tribute: 12 · One: 7 ·
  Two: 1". Then `DeckBreakdown` (Types and Attributes) as before.
- **Test hand:** 5 or 6 cards (remembered), New hand, Draw a card (drawn cards outlined and named "Draw 1: …"), and
  what's left in the deck. A shuffle of the Main Deck's copies; a new hand whenever the Main Deck changes, since the old
  one could hold a card that's gone. Hover or click a card for the card panel.
- **Opening odds:** every Main Deck card (arts together, most copies first) with its chance of at least one in the first
  5 to 10 cards (hypergeometric: 3 in 40, 5 seen = 33.8%). Tick several for the chance of any of them ("at least one
  of the 3 ticked (6 cards): 57.7%"), e.g. a deck's starters.
- **Left for later:** the Hand test duels row below (a real duel from a chosen or random hand).
- **Test hand is temporary** (Theo, 2026-12-08): Hand test duels will take its place. Keep it until then in case its
  logic (`stats.ts`: `copiesOf`, `shuffled`) is reused there, then delete the tab. Deleted in YGO-138 (2026-12-09), with those two helpers.
- **Next (Theo, 2026-12-08): combo odds.** Single-card odds are useful, but what a player wants is how often they hit
  *their combos* by a given turn, and how often they open a dead hand. Example: the Demise combo is Demise + Advanced
  Ritual Art, or either one with Manju (a searcher for both); Senju searches the Ritual Monster too; Doom Dozer and
  Megamorph are extra pieces on top. Theo's calls so far, for **YGO-135** (its own ticket; YGO-134 ships as is):
  - **Slots:** a combo is a few slots, each listing the cards that fill it (one card fills one slot, so two Manju fill
    both); optional slots are extras, shown as a second number ("with an extra").
  - **Dead hands:** dropped for now (Theo, 2026-12-08). A later idea: titled groups of combos with the chance of
    hitting none of them.
  - **Turns:** cards seen (5 to 10), as now.
  - **Draw and discard cards** (Theo: yes, discards included): mark a card as "draws N, then discards M" (Pot of Greed
    2/0, Graceful Charity 3/2). Worked out by simulation (about 100,000 shuffles, so numbers read "about"); a draw card
    among the cards seen adds N more (chaining), and its discards go to the cards that fill no slot first, a combo
    piece only when nothing else is left. Off unless marked. Costs, timing and once-per-turn limits are ignored, so the
    numbers are an upper bound. Cards that swap the whole hand (Card Destruction) aren't modelled.

## YGO-135 build notes

Built 2026-12-08 on `ygo-135-combo-odds`, per Theo's calls in the YGO-134 notes above.

- **Storage:** one JSON document per deck (`deck.combo_odds`, V62; `deck.DeckCombos`, `GET`/`PUT /api/decks/{id}/combos`),
  shared by the deck's variants and copied by Duplicate and "Make its own deck". Cards by id (arts together); they needn't
  be in the deck, so a variant's card can sit in a slot (shown dashed, "Not in this list"). Saved as you go (0.7 s
  debounce, `keepalive` on leaving). Limits: 20 combos, 8 slots, 30 cards a slot, 30 draw cards drawing 1-5, discarding 0-5.
- **Combos tab** in the Stats panel (`editor/CombosTab.tsx`): a table of every combo by cards seen (5 to 10), with a
  "with an extra" row when it has extras, then each combo's slots (cards joined by "or", picked from the Main Deck), then
  the draw cards. Known draw cards the deck holds are offered with one click (Pot of Greed 2/0, Graceful Charity 3/2,
  Upstart Goblin, Jar of Greed, Reckless Greed, Trade-In, Common Charity, Allure of Darkness, Destiny Draw); nothing is
  marked unless chosen.
- **Conditional draw cards** (Theo, 2026-12-08: Trade-In needs a Level 8 monster, Common Charity a Normal Monster): a
  draw card can "need one of" a list of cards. It's played only while the hand holds one it can spare (spending it
  mustn't lose a combo piece in use: nobody discards their only Demise to Trade-In), and that card is used up (discarded
  or banished). The one-click suggestions fill the list from the deck: Level 8 monsters (Trade-In), Normal Monsters
  (Common Charity), DARK monsters (Allure of Darkness), Destiny HEROes (Destiny Draw). `needs` is missing from
  documents saved before it and reads as none. "then discards" reads "then also discards" when there's a need: the
  needed card is the cost, discards are on top (Theo set both to 1 at first, paying twice).
- **Before or after drawing** (Theo, 2026-12-08, for parity between Trade-In and Common Charity): `needsAfterDraw`
  (missing: before). Before: a cost paid up front (Trade-In, Destiny Draw). After (Common Charity, Allure; the
  suggestions set it): paid with the cheapest needed card once the draws are in, so a drawn card can pay and the held
  spare stays. Either way the card waits until you hold a spare: a first version that played "after" cards holding only
  a combo piece lowered the odds below leaving the card unmarked (9.7% vs 9.8%), so it was dropped.
- **Order:** ↑/↓ on each combo (Theo, 2026-12-08); the table follows. Results are kept by a combo's slots, not its
  place, so moving or renaming a combo keeps its numbers without a rerun.
- **Normal Summon** (Theo, 2026-12-08: Senju isn't useful without a Normal Summon): a per-deck list of monsters that
  use your Normal Summon (`normalSummons` in the document; missing reads as none). A combo can fill at most one slot
  with them, extras included, since a combo is one turn: Manju and Senju together fill one slot, not two. They carry an
  NS tag in the slots. Checked against the exact number (22.5% for the Demise example with Manju and Senju marked).
  Theo chose this over per-slot marks and one Normal Summon per turn seen.
- **Tribute costs** (Theo, 2026-12-08: End of the World couldn't be modelled): `levelCosts`, a per-deck list of cards
  that tribute Levels N or more from hand or field to fill a slot (missing: none). The slot search only accepts a
  filling whose costs are paid by the monsters it leaves in hand plus the one Normal Summoned card it used; nothing else
  counts on the field (Theo: pessimistic beats optimistic). So Doom Dozer can pay for the base number but not "with an
  extra" (it's in the extra slot then), and Demise never pays for itself. With costs, every Main Deck card gets its own
  number so its Level is known. Several cost cards in one filling are checked against the sum of their costs (slightly
  generous when one tribute could only pay one of them). Suggested for the deck's Ritual Spells except Advanced Ritual
  Art, at the highest Ritual Monster's Level (End of the World: 8). Checked against the exact number (9.67%; the mean
  of 4 seeds 9.62%). General on purpose; Theo tests the ritual case only.
- **Duplicate and "Any of" groups** (Theo, 2026-12-08): Duplicate puts a copy of a combo right below it. A group
  (`groups`: name and combo ids) shows the chance of hitting at least one of its combos, worked out in the same
  shuffles (`simulateAll`: a per-shuffle bit mask per combo, ORed per group), so overlaps aren't counted twice. Combos
  now carry an `id` for groups to name; combos saved before have none and the editor gives them one (saved with the
  next change). Deleting a combo takes it out of its groups. With draw cards a group is slightly generous, since each
  combo picks its own discards. Checked against exact numbers (8-seed mean 15.00% vs 15.02%), and a group of "Demise +
  ARA" and "Demise + EotW" matches the single combo with "ARA or EotW" in one slot (32.7%). This also covers the later
  dead-hands idea above: a group's "none of them" is 100% minus its number.
- **Simulation** (`editor/combos.ts`, run in a Web Worker, `comboWorker.ts`): 100,000 shuffles with a fixed seed, so the
  same deck shows the same numbers. One card fills one slot (a small search over the slots). Without draw cards, only the
  top 10 cards are shuffled and each shuffle stops at its first hit; checked against the exact hypergeometric numbers
  (33.8% for 3 in 40 in 5; 21.0% for the two-slot Demise example). With draw cards, each count of cards is played out:
  cards with no need first, then by fewest discards; a need and each discard is the card whose loss hurts the combo least (a card it doesn't use,
  then an unplayed draw card, then a combo piece). A marked draw card is always played, so it never fills a slot. About
  0.05 s per combo without draw cards, 0.2 s with them.
- **Left for later:** dead hands / groups of combos (Theo's later idea above); timing (a draw card seen on turn 3
  playing on turn 3) and costs.

## YGO-136 build notes

Built 2026-12-08 on `ygo-136-alt-arts`. Frontend only: entries already kept their art's passcode (decision 5), and the
grid, `.ydk`, text export, duels (YGO-132's engine mapping) and the cover picker already used it.

- **Artworks strip** in the card panel, under the + / − buttons, when a card has more than one art (taken from the
  card's details, since a search result's card carries only its first). The art on show is outlined.
- **Picking an art:** on a card picked from the deck, the entry (all its copies) switches to it in place; if the section
  already holds the card in that art, the two entries merge (`deckState.setArt`). Undo works as for any edit; on a
  variant it becomes that variant's changes. On a search result the panel just shows that art, so + adds it in it.
- **Use as cover** in the panel sets the deck's cover to the card in the art on show ("The cover" when it is).

## YGO-137 build notes

Built 2026-12-08 on `ygo-137-hand-test-duels`, then reworked with Theo's feedback (same day) before commit.

- **The opponent:** the duel service's new `passive` bot (`PassiveBot`): it ends every turn and phase, never chains,
  says no, picks the first option; a forced choice (discarding for your Hand Destruction, the hand-size limit) gets a
  level-0 (random legal) answer. Its deck is 40 Mokey Mokey (a vanilla it never plays), with a hand and a draw as usual,
  so your cards that hit the opponent's hand or deck have something to hit (Theo: an empty-handed bot made Hand
  Destruction do nothing). Life Points 8000, so an OTK ends the duel as a win. Engine tests: a deck plays it to a Life
  Points win with no refused answer; chosen cards start in the hand; your Hand Destruction makes it discard 2.
- **Straight in** (Theo): "Test hands" in the editor and "Hand test" in the lobby start the duel at once with a random
  hand, going first. No settings dialog.
- **The duel page's Hand test tab** (opened by "Choose hand" in the top bar): the opening hand's slots, filled by
  clicking the deck's Main Deck cards (a card once per copy; click a filled slot to empty it), Going first (5) or second
  (6), and "Deal this hand": a new duel with that hand, empty slots drawn at random. "New hand" in the top bar (and the
  result dialog) deals the same settings again.
- **Going second is 6 cards on turn 1** (Theo: no waiting through the opponent's turn). The engine still counts it as
  the first turn, so no attacks that turn.
- **League app:** purpose `HAND_TEST`; `POST /api/duels/hand-test` (deck, hand, second), `POST /api/duels/{id}/new-hand`
  (optionally a new hand or turn order) and `GET /api/duels/{id}/hand-test` (the settings and the deck's Main Deck
  cards). Settings stay with the duel (V63 `player_duel.hand_test`). One hand test at a time: starting one deletes your
  earlier ones, finished or not, so they never pile up in Duels or count against the 3 unfinished duels. No ban list
  check (it's for trying starts); cards the engine can't play are refused as for practice duels.
- **Duel page:** a "Hand test" badge; "Choose hand" and "New hand" where Concede would be; the page is keyed by duel,
  so a new deal starts on a clean screen.
- **Deleted in YGO-138** (Theo, 2026-12-09): YGO-134's Test hand tab, now that hand-test duels exist.

## 9. AI help (later, exploratory)

Staged so each step is useful on its own and cost stays controlled:

1. **Templated prompts, no API**: "Copy prompt" buttons that put the deck, its format, the card pool or roster, the
   ban list and a task ("suggest 3 side deck cards against this list", "what would you cut to get to 40", "explain
   the deck's game plan") on the clipboard, to paste into any assistant. No cost, no keys, ships fast.
2. **In-app suggestions**: the same templates through the Claude API from the backend, with the deck's legal card
   source in the prompt so suggestions are cards you can actually use, answers as structured edits ("+1 X, −1 Y")
   that apply as a new variant. Needs per-user limits and a cost check first.
3. **Measured suggestions**: a suggested variant played against the original by the duel sim's bots (the matchup sims
   above), so a suggestion comes with a win rate, not just an argument. The bots are still level 1 plus card rules, so
   numbers are a signal, not a verdict.

Open for later: which model, the limits per user, and whether suggestions see other players' decks (no, by default).
