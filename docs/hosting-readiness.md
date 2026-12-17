# Ready to host: Gauntlet tracking plan

Theo's list (2026-12-03) of what to finish before the site is hosted for other people. Card ratings, bundles, synergy and unlock rules have had a first full pass (YGO-43 to YGO-67, see [gauntlet-design.md](gauntlet-design.md)); this is the work around them. Each item gets its own `YGO-<n>` ticket when it starts; the numbers below are proposed, in the suggested order (moved up by two on 2026-12-03, when YGO-69 and YGO-70 went to tribute marks and a data export).

## Status

| # | Item | Before hosting? | Ticket | Status |
|---|------|-----------------|--------|--------|
| 1 | [Theo's primary account as a site admin](#1-theos-primary-account-as-a-site-admin) | Yes | (config, no ticket) | Done (2026-12-04) |
| 2 | [Starter and mid-draft bundle cleanup](#2-starter-and-mid-draft-bundle-cleanup) | Yes | YGO-71 | Done |
| 3 | [Starter fairness and a rating range](#3-starter-fairness-and-a-rating-range) | Yes | YGO-72 | Done |
| 4 | [Gauntlet presets](#4-gauntlet-presets) | Yes | YGO-73 | Done |
| 4b | [Core pool](#4b-core-pool) | Yes | YGO-85 | Flagging built; drafting from it later |
| 5 | [Configuration menu cleanup](#5-configuration-menu-cleanup) | Yes | YGO-74 | Done |
| 6 | [Quick start page](#6-quick-start-page) | Yes | YGO-75 | Done |
| 7 | [Results, stats and an Elo ladder](#7-results-stats-and-an-elo-ladder) | Yes | YGO-76 to 78 | Done (YGO-76 to 78) |
| 7d | [Rating history](#7d-rating-history-ygo-79) | Yes | YGO-79 | Done |
| 8 | [Friends, invites and notifications](#8-friends-invites-and-notifications) | Yes | YGO-81 to 82 | Done (YGO-81, 82); email later |
| 9 | [Redrafts](#9-redrafts-after-hosting) | No, tracking only | later | Not started |
| 10 | [Play Gauntlet without an account](#10-play-gauntlet-without-an-account) | No (Theo, 2026-12-05) | | Dropped |
| 11 | [Your Gauntlets: tabs, and keeping deleted drafts](#11-your-gauntlets-tabs-and-keeping-deleted-drafts) | Yes | YGO-80 | Done |
| 12 | [A profile page for players](#12-a-profile-page-for-players) | Yes | YGO-83 to 84 | Done (YGO-83, 84) |

**Why this order:** the admin change is a config step. Bundle content and fairness change what a draft offers, so they come before presets are defined on top of them. Presets come before the quick start page and the config cleanup, because both pages are built around them. Stats need results, which Gauntlets don't record yet, so that's its own run of tickets. Friends come last before hosting because the ladder's "friends only" view depends on them.

---

## 1. Theo's primary account as a site admin

Admins aren't stored in the database: `AdminAllowlist` reads `APP_ADMINS` (`provider:subject`, comma-separated), so this needs no code.

- [ ] Sign in to the hosted site with Theo's primary Google account and read the identity from `GET /api/auth/session` (`google:<subject>`).
- [ ] Add it to `APP_ADMINS` in the host's environment (and in the local `backend/.env` if wanted for local work).
- [ ] Note in the deploy docs (when written) that `APP_ADMINS` must be set, or there is no admin.

The email address is kept out of the repo on purpose; the subject id is what the allowlist matches. If matching by verified email turns out to be easier to operate, that's a small change to `AdminAllowlist`, but subject ids can't be reassigned and emails can, so subject stays the default.

## 2. Starter and mid-draft bundle cleanup

Where things stand (`gauntlet/bundles/tcg-2008-03.yaml`): 333 bundles, 44 of them starters, and only 95 with a `why`. Starter strategies are mostly `Archetype` (21), then `Type support` (7), `Named support` (4), `Ritual`, `Burn` (3 each), `Control`, `Alternate win` (2 each), and 2 with none. Nothing uses `Other` yet (added in YGO-67), and 15 of Theo's newer starters have no `why`.

**Done in YGO-71** (Theo chose plain suffixes for bigger versions, more strategies rather than fewer, and no review pass):
- [x] Every starter's strategy reviewed. Named support stays apart from Archetype. New strategies: **Attribute support** (Dark Armed Dragon), **Beatdown** (Skill Drain), **Flip** (Face-Down Flips, Sphinx Rocks), **Gimmick** (Coin Toss, Uria and Trap Monsters) and **Deck out** (Needle Worm Deck-Out). Tribute Fodder moved to **Other**, since it fits beside any plan.
- [x] A `why` for every starter: what the deck does, then "Look for ..." for later in the draft.
- [x] Starter names say what the deck is: FHD is now Dragons, Flip Flop is Face-Down Flips, Green Baboon is Beasts, Burn is Lava Golem Burn, and so on.
- [x] A `why` for every mid-draft bundle: one line on what the cards do together.
- [x] 145 renames. `X / Main` became `X`, `X / Premium` became `X (plus)` (or `(plus <card>)` when there are several), and named alternatives became plain names (`Contract with the Abyss: Demise`, `Toon Gemini Elf`, `Gatling Dragon (Hex-Sealed Fusion)`). The bundle ratings CSV, the unlock rules and `lockedUntil` follow the renames.
- [x] Tests: every bundle has a non-empty `why`, a unique name and no `/ Main` or `/ Premium` workshop name; every starter has a strategy. The workshop won't save a bundle without a `why`.

Past Gauntlets keep the bundle names they were offered under. An unfinished Gauntlet that took a renamed bundle no longer counts it toward unlock rules that name the bundle (dev data only, before hosting).

## 3. Starter fairness and a rating range

**Today:** each player's 3 starters are close in tier to *each other* (one at random, then the closest of other strategies, `GauntletService.choosePackages`), but each player's first pick is drawn from their own seed. Two players in the same Gauntlet can get very different strength levels.

**Done in YGO-72** (Theo, 2026-12-03: on by default; fixed odds rather than odds weighted by how many starters each tier has, so adding bundles doesn't shift them; tiers 5 and 6 as one group; one starter guaranteed at the shared tier, the rest allowed one tier either side):
- [x] **Fair across players** (`starterFairness`, on in the New Gauntlet form): the Gauntlet draws one tier group from its own seed (new `gauntlet.seed` column, V42) by fixed odds, standard tier 1 5%, 2 25%, 3 40%, 4 20%, 5–6 10%, or the creator's own (`starterOdds`, Custom on the form; Theo asked for it in this ticket), among groups with a starter that fits. Odds of 0% for every tier that has a starter in range are refused at create. Every player gets at least one starter of that group. The rest have different strategies, from the same group where possible, else the nearest (one either side first). Players get different starters of about the same strength. The logic is `gauntlet/StarterChoice` (no Spring). Mirrored starters, the same three for everyone, aren't built.
- [x] **Rating range** (`starterTierMin` / `starterTierMax`, 1 to 6, either open): starters outside it are left out before anything is drawn. Creating a Gauntlet whose range leaves fewer than 3 starters is refused with a message saying how many fit, shown on the form.
- [x] Each starter choice already showed its tier. The Gauntlet page's settings pill adds "same tier for everyone" and the range.

**Compatibility:** the four fields are boxed and missing reads as today's behaviour (per player, no range), so stored Gauntlets don't change. Starter offers already made are stored in `gauntlet_package_offer` and don't change. The per-player rule is unchanged, just moved into `StarterChoice`.

## 4. Gauntlet presets

**Done in YGO-73** (Theo, 2026-12-03: a fixed list, and players can save their own; Quick dropped, since a Yu-Gi-Oh! deck is 40 cards at least; No packages also turns synergy off; Core pool is its own item, 4b):

| Preset | Deck | Opening | Bundles | Card power | Synergy |
|---|---|---|---|---|---|
| **Standard** | 40 (22 / 10 / 8) | Package, same tier for everyone | 1 in 8 | Balanced, top offer at 10, 20, 30 | ×3 |
| **High power** | 40 | Package, same tier, tiers 3 and up | 1 in 6 | High power (5 / 30 / 45 / 20) | ×3 |
| **No packages** | 40 | None | Off | Balanced | Off |
| **Pure random** | 40, or any kind in any offer (a switch on the page) | None | Off | Whole pool, no tiers | Off |

- [x] Built-ins are defined once on the backend (`gauntlet/GauntletPresets`) and served with the player's own by `GET /api/gauntlet-presets`. Built-ins keep the card pool the player chose; saved presets include it.
- [x] Saved presets (`gauntlet_preset`, V43): name (unique per player, ignoring case, not a built-in's), card pool and settings; save, rename, save changes and delete from the New Gauntlet page. Private to their owner; up to 50 each.
- [x] New Gauntlet page: preset cards at the top (Standard chosen), a name to start from (`Theo - 4821`), the card pool, and everything else under **Customize**. Changing a setting shows "Changed from …" with Save changes (your own presets), Save as my preset and Undo changes.
- [x] Bundle-only cards (Ritual Spells, Gate Guardian pieces and the like) no longer come loose when packages and bundles are off: they'd be dead cards. Locked cards already never did.

## 4b. Core pool

A smaller card pool for simpler drafts (Theo, 2026-12-03): a pure random draft from it should still make decks that work, without synergy or bundles.

**YGO-85** (Theo, 2026-12-04: "all I need is the ability to go through the list and flag things for inclusion"):
- [x] A per-card **core** mark, like `done` (`gauntlet_card_core`, V50; a `core` column in the ratings CSV, added on export), **starting from an empty list**.
- [x] **C** toggles it on the card rating page and the card review page (the card stays on screen); a **Core pool** tile with the count; a **Core pool: any / in it / not in it** filter on the rating page.
- [x] The ratings home has a **Core pool** entry: the link opens the rating page on every card not in the pool yet (reviewed ones included, undraftable hidden), so the pass is **C** or **→** per card; "see them" lists the pool.

Later, when Theo wants drafts from it:
- [ ] A Gauntlet setting for the pool it draws from (`pool: "full" | "core"`, missing reads as `full`), and a **Core pool** preset.
- [ ] The New Gauntlet page says how many cards the core pool has for the chosen cutoff, and refuses one too small for the deck.

## 5. Configuration menu cleanup

The New Gauntlet page (`NewGauntletPage.tsx`) has grown a section per ticket: Card pool, Deck, Picks, Opening, Card power, Card synergy.

**Done in YGO-74** (with YGO-73's presets):
- [x] Start from a preset: preset cards at the top (YGO-73), everything else folded under **Customize**.
- [x] Removed what isn't used: the separate format dropdown and date became one **Cards released up to** list (the official lists' dates, or "Another date…"); `extraDeckPicks` and synergy Attributes were never on the form; the Elite / Premium / Broken weights and the starting tier odds only show for Custom.
- [x] Plain labels and one ⓘ per section, each explaining the whole section.
- [x] Sections by what a player cares about: **Card pool**, **Deck** (40 to 60 picks, one kind per offer or any kind), **Opening**, **Card power** (with unlock rules), **Bundles and synergy**, **Picks**.
- [x] The rules in short phrases from one helper (`settingsSummary.ts`): pills on the Gauntlet page, a sentence on the invite page, and saved presets' cards.

## 6. Quick start page

What `/gauntlets` opens on, for players who just want to draft. **Done in YGO-75:**

- [x] One main button, **Start a Gauntlet**: the Standard preset, cards up to March 2008, and a name like `Theo - 4821` (a short random number). One click creates it and opens the first offer.
- [x] **Rename** on the Gauntlet page, for its creator (`PATCH /api/gauntlets/{id}`).
- [x] **Or start with** the other built-in presets and the player's own (with their card pool), each one click; **Custom…** opens the full form.
- [x] **Your Gauntlets** below, as before.
- [x] After creating, while nobody else has joined, an **Invite players** prompt with the link at the top of the Gauntlet page (friends once item 8 lands).
- [x] The admins' **Card ratings** link moved from the page header to an "Admin" row at the bottom, shown to site admins only (Theo, 2026-12-03).

## 7. Results, stats and an Elo ladder

The goals are already written down in [gauntlet-design.md, "Metrics and rating"](gauntlet-design.md#metrics-and-rating-goal-not-scheduled-theo-2026-11-30). Pick rates can be computed today; win rates and Elo need results first.

**7a. Recording results: done in YGO-76** (results became sittings of games in YGO-78, see 7c) (Theo, 2026-12-03: once both decks are done; free-form, rematches allowed; a disputed result doesn't count, unanswered reports count after 3 days; best of 3 by default, the creator picks 1, 3 or 5; confirming must be one press and easy to find):
- [x] Any two players whose decks are done record a match, even while others are still drafting (after the drafting ends, any deck with picks counts). Opponent and games won each, with the league's score rules (no more games than the best-of, nobody past a majority, not 0-0; a level score is a draw). Free-form: any pair, any number of times; the page lists pairs who haven't played as a hint.
- [x] `gauntlet_match` + `gauntlet_match_report` (V44), modelled on league results: reports are append-only history (PENDING, CONFIRMED, DISPUTED, SUPERSEDED, VOIDED). One player reports, the other confirms or disputes (with a note); a report nobody answers confirms itself after 72 hours (`app.gauntlet.results.confirm-hours`). A disputed result doesn't count until either player reports again or the creator settles it. The reporter can withdraw a pending report. The creator can correct any result (final at once) or remove a match. A player can't record a new match against someone whose report is waiting for them (it'd count twice).
- [x] `settings.bestOf` (1, 3 or 5; missing reads as 3), on the New Gauntlet form under **Matches** and in the rules pills.
- [x] Each match stores both decks' scores when first reported (`score_a`/`score_b`, as the deck page shows them).
- [x] Confirming is one press from three places: a callout at the top of the Gauntlet page, the Results list, and Home's **Needs you** (Confirm, or Review to open it). The Gauntlets list shows "A result to confirm". The creator sees disputes to settle on Home, and whoever reported a disputed result gets "X disputed your result" there, with the note and a Report again link (Theo, 2026-12-03). A creator whose own report is disputed gets the Settle item only.
- [x] Deleting a Gauntlet with any match archives it (`gauntlet.archived_at`): gone from lists, its page and its invite link for everyone; offers, decks and results kept. One without matches is still deleted outright. The confirm dialog says which.
- [x] A Results section on the Gauntlet page once your deck is done: the record form, a table (W / D / L, games) once a result counts, and the matches with their status and buttons.

**For 7b and 7c:** a match's players are `gauntlet_player` rows (so users and decks); its result is its live report's games when CONFIRMED; `reported_at` orders matches for Elo replays; the deck scores are on the match.

**7b. Stats: done in YGO-77** (Theo, 2026-12-03: everyone signed in sees them; win rate counts games; a rate shows after 20 offers or 10 matches; every Gauntlet counts, with a preset filter and sorting; also how often each card is surfaced and picked, and each rate over its latest 10 uses next to all-time, to see whether a re-rated card plays differently):
- [x] Each offer stores its cards' tiers as shown, its bundle's id and tier (`card_tiers`, `bundle_id`, `bundle_tier`, V45); starter options store their id and tier in `gauntlet_package_offer.options`. Older offers count with tiers as they are now.
- [x] A stable bundle id: `id:` on every bundle in `gauntlet/bundles/*.yaml` (1 to 335), unique across files (a data test checks). The workshop keeps it on rename and gives a new bundle the next free one; the export writes it. Older offers that stored only a name are matched by the bundle's current name; names renamed before ids (YGO-71's, dev data only) show as "removed".
- [x] `gauntlet.preset` (V45): the built-in whose settings a Gauntlet was made with (Pure random with or without its any-kind switch), else `custom`; older Gauntlets are classified from their settings the same way (`GauntletPresets.classify`).
- [x] `gauntlet_player.final_score` (V45): a deck's score when finished, as it stood; older decks count with their score now.
- [x] `/gauntlets/stats` (`GET /api/gauntlet-stats?preset=`), linked from the Gauntlet page: **Cards** and **Bundles** (offered, picked, pick rate, last 10, decks, games won–lost, win rate, last 10; tier now), **Players** (Gauntlets, decks, matches W–D–L, games, win rate, last 10, average deck score) and **By tier** (pick rate by tier when offered). Sortable columns, search, kind / starter filters, "only with a pick rate". A recent rate 10 points or more off all-time gets an arrow.
- [x] A draft counts once it has concluded (YGO-80; it was: once ended or with public picks, YGO-77): a Gauntlet still drafting adds nothing to card, bundle or by-tier stats, the preset counts and totals, or a player's Gauntlets, decks and average score, so nothing counted can later be deleted outright (Theo, 2026-12-03: "drafts aren't real until they've concluded"). Confirmed results count wherever they were played, as on the ladder.
- [x] Arithmetic in `gauntlet/StatsTally` (no Spring).
- [x] Cards whose pick rate is far from their tier (YGO-219), as input to re-rating: `gauntlet/PickRateModel` (no Spring) weighs each answered offer by the tiers shown in it (a first-choice model fitted from every offer), so a card's picks are compared with what its tier would get in the same offers. Most offers show one tier, so in practice a card is measured against its tier-mates; the picks can't say which other tier it belongs in. Each card gets its **share** (picks over expected: ×2 is twice as often) and, from 20 offers, an up or down arrow when it's two standard deviations or more off. Shown on the Stats page's Cards tab (a Share column and an "Only picked off their tier" filter) and on the card rating page (an "In drafts" line under the card and the same filter).

**7c. Elo ladder: done in YGO-78** (Theo, 2026-12-03: players play as many games as they like and report them as games, not best-of matches; deck gap 1 tier = 100 points; every confirmed result counts equally; ratings shown everywhere):
- [x] **Results are sittings:** a report is the games each player won, 1 to 20 in all, no best-of and no drawn games (`GauntletResults.MAX_GAMES`; V46 lets `best_of` be null and widens the games check). Best of 1/3/5 left the New Gauntlet form and the rules pills (`settings.bestOf` still reads, unused). YGO-76 matches read the same: games won each.
- [x] **Elo by games** (`gauntlet/Elo`, no Spring): start 1500, K = 20 per game, so a sitting moves A by `K × (games A won − games × expected)` and B the opposite. `expected` is the Elo expectation on `ratingA − ratingB + 100 × (deckA − deckB)`, deck scores as stored with the result (missing counts as level). Every confirmed result in every Gauntlet, archived included, in the order first reported; replayed on each read (`GauntletLadder`), never stored, so K and the deck weight can change. Provisional under 10 games.
- [x] **Where:** a Ladder tab first on the Stats page (rank, rating, games won–lost, ? for provisional); the rating change on each confirmed result; each player's rating in a Gauntlet's player list and results table, and on the Stats Players tab.
- [x] **Stats by games:** a win rate shows after 20 games; "Last" for win rates covers the latest 20 games (whole sittings); player records are games won–lost; the totals count games.
- [x] Friends-only ladder view (YGO-81).

**7d. Rating history: done in YGO-79** (Theo, 2026-12-03, before friends):
- [x] Choosing a name on the Ladder opens their history (`/gauntlets/players/:userId`, `GET /api/gauntlet-ladder/players/{userId}`): rating now, rank, games won–lost, best rating; a line of their rating after each result (hover or tap a point for it); and every confirmed result, newest first, with opponent (linked to their history), games, both deck scores, the change and the rating after.
- [x] A Gauntlet is named and linked only for viewers who play in it (and not once archived); others see "another Gauntlet".
- [x] `Elo.replay` keeps each sitting's ratings after it and the replay order; users get a public id (`PublicIdType.USER`).

## 8. Friends, invites and notifications

There's a league-level notification system today (Discord webhooks per league, `notify/`), but nothing per user, and no friends.

**8a. Friends: done in YGO-81** (Theo, 2026-12-03: no search by name, since display names aren't unique and it invites spam; a request needs accepting)
- [x] A personal **friend link** (`/friend/<code>`, `app_user.friend_code`, V47; made the first time the Friends page opens): whoever opens it and signs in becomes your friend at once, since you shared it (a pending request either way is accepted). **New link** replaces it; friends made through the old one stay. The preview works signed out, like invite links.
- [x] **Requests** only to people you share a Gauntlet or league with (others get a 403 and need your link). Asking someone who already asked you accepts theirs. They accept or decline; you can cancel; either side can remove a friend. Declining, cancelling and removing delete the pair's row, so either may ask again. `friendship` table (requester, addressee, PENDING / ACCEPTED, one row per pair either way round; an advisory lock on the pair stops two simultaneous adds both inserting). Logic in `friend/Friends`.
- [x] A **Friends** page (header link, signed in): requests to you (Accept / Decline), your friend link (Copy / New link), your friends (Remove), requests you sent (Cancel), and **People you've played with** (one-click Add, with how many Gauntlets and leagues you share; up to 50).
- [x] Home's **Needs you** lists each request to you, with a one-press Accept. Home's Needs you is now in sections, **Leagues**, **Gauntlet** and **Friends**, each shown only when it has something (Theo, 2026-12-03: headings rather than colour coding, to keep to the one accent).
- [x] A player's ladder history page has Add friend (when you've played together), Asked, Accept friend request, or a Friends badge.
- [x] The Ladder has **Everyone / Friends** (you and your friends, keeping overall ranks), and marks friends in the full list.
- [ ] Friends shown first when inviting to a Gauntlet or league: moves to 8b, since inviting from the site is built there.

**8b. In-site notifications and invites: done in YGO-82** (Theo, 2026-12-03: the bell carries friends and invites, results, and trades and messages, not league draft turns; invites from the site go to friends only; any player of a Gauntlet may invite, a league's owner for a league)
- [x] **The bell** in the header (signed in): an unread count (polled once a minute, on focus and on each page change) and a panel of the latest 40, newest first; opening one marks it read and goes to it; Mark all read. `notification` table (V48): text written when sent, a link, the actor for their avatar, and a `group_key` so unread messages in one conversation fold into one entry with a count. Logic in `inbox/Inbox`; senders call `Inbox.send` in their own transaction, and nobody is told of their own doing.
- [x] **What rings it:** friend requests and acceptances (also someone using your friend link); invites, and the inviter hears when they join; Gauntlet results reported against you, disputed, confirmed, set by the creator or auto-confirmed (both players); the same for league results (and a commissioner's entry, forfeits included); trade offers and counter-offers, accepted / declined / withdrawn, approved / rejected (both), and messages.
- [x] **Invite friends** from the site: a button beside the Gauntlet's invite link (any player, while joining is open) and on a league's Members page (owner). A dialog lists your friends with who's already in or invited; anyone else still gets the link. `site_invite` table (V48), one pending per person per Gauntlet or league; `inbox/SiteInvites`.
- [x] The invite shows in the bell and on Home's Needs you (Gauntlet or Leagues section) with **Join** / **Decline**. Joining adds them as a player or member (league display names made unique as with links) and opens it; declining tells nobody. An invite to a Gauntlet whose drafting has ended shows as no longer open.
- [ ] Optional email for notifications later (needs a mail provider when hosted).
- [ ] Later, if wanted: league draft turns in the bell (Theo left them out; Discord and Needs you cover them); clearing old notifications (none expire today).

**To decide:** "messaging" is ambiguous: notifications and invites cover sending invites through the site. Direct messages between friends are a bigger feature (moderation, abuse reports) and are suggested for after hosting unless Theo wants them first.

## 9. Redrafts (after hosting)

Agreed earlier (gauntlet-design.md, open question 10), not needed before hosting.

- [ ] After finishing the Gauntlet, re-open up to **N** past picks (configurable; off by default until playtesting says otherwise) and choose again.
- [ ] Two modes, a setting: **Same offer** (choose again from the cards originally offered) or **Reroll** (a fresh offer from the same tier group and kind, then choose one to replace the old pick).
- [ ] Bundles: a bundle pick is redrafted as a whole or not at all; unlocked cards whose unlock is redrafted away keep their pick but are rescored (conditional ratings already rescore at the end).
- [ ] Stored as new events, so the original picks stay visible in history and stats count both.
- [ ] Existing Gauntlets get no redrafts (setting missing reads as 0).

## 10. Play Gauntlet without an account

**Dropped** (Theo, 2026-12-05): not wanted; signing in with Google stays required for everything but the invite preview.
Raised 2026-12-03 as a way to try Gauntlet mode signed out (a server-made guest `app_user` in a cookie, merged into the
real account on sign-in); see this file's history if it ever comes back.

## 11. Your Gauntlets: tabs, and keeping deleted drafts

Theo (2026-12-03): the **Your Gauntlets** list on the quick start page showed every Gauntlet in one list, but most players don't care about finished ones.

**Done in YGO-80** (Theo, 2026-12-03: past = quiet for 3 days; a Gauntlet whose drafting hasn't finished is deleted outright (unless it has results, which the ladder needs); deleted ones stay readable for their players):
- [x] Tabs with counts: **Active** (you can still draft), **Drafted** (your deck is done: waiting for others, or playing), **To confirm** (a result waits on you; its count is highlighted) and **Past**. Active opens first; when it's empty, To confirm, then Drafted. The backend gives each row its tab (`GauntletSummary.tab`, rule in `GauntletService.tab`).
- [x] **Past** = deleted (archived), or the drafting has ended and no result has been reported for 3 days (`app.gauntlet.past-after-days`), counted from the last report or, with none, from the end of the drafting. A new result brings it back to Drafted. Nothing is stored: it's worked out on each read.
- [x] **Deleting:** a Gauntlet is kept (archived) once its drafting has ended or once any result is recorded (results count on the ladder); one still drafting with no result is deleted outright, picks and all (`keptOnDelete`, on the list and the page, so the confirm dialog says which).
- [x] Stats count a draft on the same condition: only once its drafting has ended (see 7b).
- [x] Archived Gauntlets show under their players' **Past**, marked Deleted, and open **read-only**: a note says who deleted it and when; decks, `.ydk`s and results can be read; no buttons, no invite link, no record form. Every change still gets a 404 (`GauntletService.require`), reads go through `requireReadable`. Outsiders still get a 404. Rating history now names and links an archived Gauntlet for its players.

## 12. A profile page for players

Theo (2026-12-03): a profile page per player, after YGO-82. Decided the same day:
- **Widgets**, not one long page: **Gauntlet stats** (rating, rank, games, the rating chart and results from today's history page) and their **top 3 most-picked Gauntlet cards**; **Leagues** they're in, with an overview of how they're doing, their **form**, and your **head to head**. No showcase deck.
- **Who sees it:** everyone signed in, like the ladder. **Leagues:** only ones you share with them (your own profile shows all of yours), since leagues are private.
- **Names link to it everywhere** a player is named.
- **Usernames:** players pick their own, unique ignoring case; changeable any time; plus an optional first and last name shown only to friends.

**YGO-83, usernames: built.**
- [x] `app_user.display_name` is the username: unique ignoring case (index on `lower`, V49), 3 to 24 letters (any alphabet), numbers, spaces, `_ - .`, no double spaces, starting with a letter or number (`user/Usernames`, no Spring). Checked when set, so existing names stay as they are.
- [x] **Existing accounts** keep their name; where two share one, the oldest keeps it and later ones become "Name 2", "Name 3" (V49). They count as having chosen.
- [x] **New players** pick a username before anything else (Theo chose this over keeping the Google name): the account starts with their sign-in name made unique and `username_chosen = false`, and the app shows **Pick a username** (live "taken" / format check) until they save. Invite links they came from resume afterwards.
- [x] **Your account** (`/account`, from your name in the header): change your username (checked as you type), and an optional first and last name (40 characters each, V49), labelled as visible to friends only. A rename takes effect at once, without signing in again (the session's principal is replaced).
- [x] League display names stay per league, as before; a new member whose username clashes with a league name still gets a number there.

**YGO-84, the profile page: built.**
- [x] `/players/:userId` (`GET /api/players/{userId}`, `profile/PlayerProfiles`); `/gauntlets/players/:userId` redirects there. Your name in the header opens your own.
- [x] On your own profile the avatar, username and name are edited in place (Theo, 2026-12-04, instead of an Edit button): the avatar opens the picker; the username becomes a checked input and a change asks to confirm (everyone sees it; the old name becomes free); the name line edits first and last name ("Add your name" when empty). `/account` redirects to your profile.
- [x] **Header:** avatar, username, first and last name (friends and you only), "Playing since", and the friend button.
- [x] **Gauntlet:** rating, rank, games won–lost, decks drafted and average deck score (concluded drafts only; older decks with their score now), and the rating chart.
- [x] **Most picked:** their top 3 cards, counted as single-card choices in concluded drafts (not inside a bundle or starter).
- [x] **You v them:** Gauntlet games, and league matches across the leagues you share. Not on your own profile.
- [x] **Leagues you share** (all of yours on your own): per league, its latest season where they have a result (else their newest): place of how many, W–L (W–D–L when there are draws), form as the Standings page shows it (latest five, newest first), and your head to head in that league across seasons. Links to the season's standings.
- [x] **Gauntlet results:** the latest five, or all.
- [x] Names link to profiles on the Ladder and the Stats Players tab, a Gauntlet's player list and results table, the Friends page, the ladder history table, and a league's Members page. Standings keep linking to the roster (more useful inside a league); rosters, the draft board and the bell don't link to profiles yet.

## Not on this list, but needed to host

Noted so they aren't forgotten; not part of this plan unless Theo adds them: a host and deploy pipeline, production Postgres and backups, the card catalog and images synced on the host, Google OAuth redirect URIs for the real domain, and a privacy note for sign-in.
