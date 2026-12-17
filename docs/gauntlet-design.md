# Gauntlet design

A running design doc for **Gauntlet**, the pick-one-of-three deck draft (YGO-43 onwards). PLANNING.md §4 "Other game modes" has the summary; this doc holds the detail, the findings from play-testing and the open questions. Update it as decisions are made.

Status (2026-11-29): Gauntlet v1 is committed as YGO-43, with card synergy as an experimental setting, off by default. Next (YGO-44): packages and card ratings for the ≤ March 2008 pool. See [Packages and ratings](#packages-and-ratings-proposal-2026-11-29) and [Open questions](#open-questions).

## Contents

1. [The mode](#the-mode)
2. [Decisions so far](#decisions-so-far)
3. [What v1 does](#what-v1-does)
4. [Card synergy](#card-synergy)
5. [Prior art: Hearthstone Arena](#prior-art-hearthstone-arena)
6. [Packages and ratings (proposal)](#packages-and-ratings-proposal-2026-11-29)
7. [Unlock rule criteria (YGO-60)](#unlock-rule-criteria-ygo-60-draft-for-theos-review-2026-12-02)
8. [Metrics and rating (goal)](#metrics-and-rating-goal-not-scheduled-theo-2026-11-30)
9. [Open questions](#open-questions)
10. [Log](#log)

## The mode

Each player makes a set number of picks (40 by default), choosing 1 card from an offer of 3 each time. The picks are their deck. Everyone drafts on their own, at their own pace, then they play each other on Dueling Nexus. No league is needed: anyone signed in creates a Gauntlet and invites people by link.

## Decisions so far

Decided with Theo, 2026-11-28.

| Topic | Decision |
|---|---|
| Name | **Gauntlet** |
| How offers are made | A setting: **balanced deck proportions** (default: each offer is 3 cards of one kind, following a shuffled monster / spell / trap schedule, 22 / 10 / 8 for 40) or **entirely random** (any Main Deck card). |
| Duplicates | A card can be offered again, up to the ban list's limit (3; 2 Semi-Limited; 1 Limited; never Forbidden). Never twice in one offer. |
| Extra Deck | Only inside bundles, free, into a separate Extra Deck of at most 15 (YGO-52). Extra Deck picks of their own (Synchros in later pools) may come later; the settings keep a pick count (0). |
| Offers per player | Each player gets their own sequence (a seed each). "Same offers for everyone" can be a setting later. |
| Deck size | 40 by default, 20 to 60. |
| Card source | A format: a TCG cutoff plus an official ban list. A league's pool or a cube later. |
| Where it lives | Standalone, by invite link. Inside a league later. |
| Pick visibility | A setting: **public** as made, or **private until the drafting ends** (default). |
| When the drafting ends | Once every player has finished, or earlier when the creator ends it. Then joining closes and private picks are revealed; unfinished decks stay as they are. (My recommendation; Theo didn't pick. One method in `GauntletService` to change.) |
| Afterwards | Export the deck as a `.ydk` for Dueling Nexus. Recording wins and losses later. |
| UI text | Explanations go behind ⓘ tips where reasonable; the page shows what you need to act. |

## What v1 does

**Backend**

- Migration V32: `gauntlet` (owner, name, cutoff, the ban list revision pinned at creation, `settings` JSON, join code, OPEN / ENDED), `gauntlet_player` (a random seed each, `finished_at`), `gauntlet_offer` (one row per pick: the offered cards, written when shown, and the one chosen). Offers never change once shown, and a draft can be replayed from the table.
- `gauntlet/OfferGenerator` (no Spring): the kind schedule and each offer, reproducible from the player's seed and pick number, skipping cards at their copy limit.
- `GauntletSettings`: every field optional; `{}` reads as the defaults.
- `GauntletService`: only players can see a Gauntlet (others get 404); a per-player row lock stops two tabs taking the same pick.
- API: `/api/gauntlets` (mine, create), `/{id}`, `/{id}/offer` (204 when done), `/{id}/picks`, `/{id}/end`, `/{id}/players/{playerId}/deck` and `deck.ydk`; `/api/gauntlet-invites/{code}` (preview, works signed out) and `/join`.

**Frontend** (the Gauntlet tab)

- The list of your Gauntlets, and New Gauntlet: choosing a ban list sets the cutoff to its date; the balanced checkbox with editable counts; private or public picks; card synergy.
- The draft page: three cards with art and text, and Take (or keys 1–3). Your deck by kind beside it. Players' progress, refreshed every 20 s.
- The finished view: `.ydk` download, the deck across the page, other players' decks once visible.
- `/gauntlet-invite/:code`. Google sign-in now returns you to any remembered page, not only league invites.

**Not yet:** live updates (SSE, like the draft room), Extra Deck picks, same offers for everyone, other card sources, recording results.

## Card synergy

### The goal

Theo, 2026-11-28: cards that depend on each other (a Ritual Spell and its monster, Exodia's pieces, Thunder Dragon and its copies, Doom Dozer and Insects) should be viable to draft. In the end, **players should choose at setup how connected their decks become**, with weights for different kinds of relationship.

### What's built (v1, experimental)

`gauntlet/SynergyIndex` reads links from card text automatically. `SynergyIndexCache` builds it once from the catalog and rebuilds it after a sync.

- **Follow-ups (guaranteed).** A card that names another in quotes, or names itself, makes that card guaranteed a place in a later offer of its kind.
  - Backwards: every card in the format that names it, when at most 2 do. Otherwise only the first one released, and the rest are made likelier instead.
  - Only the first copy of a card brings its partners. A partner you already have isn't owed again. Every copy of a self-referencing card brings another copy.
- **Weighting.** Archetype links, and Type / Attribute support in either direction, make cards `weight` times as likely (a setting, 1 to 10, default 3).
- **The cap.** At most one card per offer comes from synergy.
- **Chips.** Each offered card shows why it fits what you've drafted ("Goes with …", "Another copy", an archetype, "Insect support", "FIRE"), with the reasons behind one ⓘ.

### Defaults: decided (YGO-59, Theo 2026-12-01)

Measured on the March 2008 pool (40 simulated drafts, Balanced mix, best card taken): the share of a monster offer pool that synergy marked as related was archetype 3–6%, Type about 22% and **Attribute about 48%** by pick 30 (any link: 59%). Spells and traps stayed under 22%. With Attribute links on, about 80% of monster offers carried a synergy card, so the chips said nothing.

- **On by default** for new Gauntlets (the New Gauntlet form sends `synergy: true`; the checkbox stays). No longer marked Experimental.
- **Links:** archetypes, named cards (partner and copy follow-ups) and Type support. **Attribute links don't count** and show no chips (`synergyAttributes: false`). Missing reads as true, so Gauntlets created before keep them.
- **Weight ×3**, at most one synergy card per offer, as before. Top offers still ignore synergy.
- Unlock rules that raise an archetype card's tier stack with archetype weighting: the rule says the card got better, the weighting says you're in the archetype.

### Findings from play-testing

1. **Pairs looped.** Soitsu and Doitsu kept bringing each other back. Fixed: only the first copy brings partners.
2. **Black Luster Ritual ×2.** The Soldier brought back the Ritual already in the deck. Fixed: a partner you have isn't owed.
3. **The Right Leg didn't bring Exodia back.** Three cards name the leg (the head, Contract with Exodia, Exodia Necross), more than the limit of 2. Fixed: the first-released namer is guaranteed.
4. **Partial sets feel bad** (Theo). Picking up Exodia pieces with an unrealistic chance to complete them is worse than not seeing them. Rituals, Exodia and Dark Magician supports need different handling from Type / Attribute links. *Open.*
5. **A Legendary Ocean → Umi → Warrior of Atlantis.** Each step followed a quoted name, but none of it was a real synergy. Several misreadings:
   - Legendary Ocean's text is "This card's name is always treated as "Umi"". That's an **alias**, not a partner; it should inherit Umi's links rather than offer Umi.
   - 11 cards name "Umi" in the ≤2008 pool (Levia-Dragon - Daedalus, Torpedo Fish, The Legendary Fisherman, Mermaid Knight, …). Through the alias, those were what Theo wanted to see, or WATER monsters.
   - Umi's text lists "Fish, Sea Serpent, Thunder, and Aqua monsters". The matcher only reads the last Type in a list.
   - Warrior of Atlantis is a **searcher** for Legendary Ocean: related, but a weaker link than a dependency.

### Measurements (≤ March 2008, 2,605 Main Deck cards)

| Pattern | Cards |
|---|---|
| Special Summon a named card | 105 |
| Conditional on a named card ("If you control …", "Equip only to …") | 36 |
| Cards naming "Dark Magician" | 15 |
| Ritual monsters | 23 |
| Search a named card from the Deck | 22 |
| Type lists ("X, Y, and Z monsters") | 8 |
| Name aliases ("treated as") | 1 |

For April 2005 (1,574 cards): 182 name another card in the pool, 33 name themselves, 34 name an archetype, 95 mention a Type, 87 an Attribute. These are regex counts, so treat them as rough sizes.

### Kinds of relationship

| # | Kind | Example | Without its partner |
|---|---|---|---|
| 1 | **Pieces**: only work as a set | Ritual Spell ↔ monster, Exodia ×5, Gate Guardian ×4 | Dead |
| 2 | **Named support**: needs one specific card | "If you control "Dark Magician"", Umi supports, "Equip only to …" | The support is dead; the target is fine |
| 3 | **Searchers**: fetch a named card | Warrior of Atlantis → A Legendary Ocean | Weaker, still playable |
| 4 | **Aliases** | A Legendary Ocean = "Umi" | Merge identities |
| 5 | **Copies** | Thunder Dragon | Playable |
| 6 | **Archetype families** | Gravekeeper's, Dark Scorpion, Harpie | Playable |
| 7 | **Broad support** | Type / Attribute; field spells like Umi | Playable |

Kinds 1 and 2 cause the feel-bad case: cards that are dead unless something else arrives. Kinds 5–7 only shape a theme.

### Options for dead-without-partner cards (kinds 1 and 2)

- **a. Completion-aware chance.** Each piece you hold raises the chance of the rest, scaled by how many are missing versus picks left. A ritual pair at pick 10 is near certain; Exodia at pick 30 is a long shot. Tunable, and never a guarantee.
- **b. Gate the entry.** Don't offer a set's first piece, or a support whose target you lack, when it can't realistically be completed. For example, no Exodia limb after pick 25, and no "If you control Dark Magician" card unless you have Dark Magician or it's still likely to come.
- **c. Bundles.** Offer a small set as one option (Black Luster Soldier + Ritual, using 2 picks). Clean for pairs, wrong for Exodia.

Leaning: **a + b** for pieces and named support; maybe **c** later for ritual pairs.

### Curation

Automatic matching gets most of the way, but not aliases, type lists, or whether a link is a real synergy. Proposal: **override files in the repo**, like the ban list YAMLs:

- **sets** (Exodia's five pieces),
- **aliases** (Legendary Ocean = Umi),
- **families** (Umi + WATER / Fish / Sea Serpent / Thunder / Aqua monsters + the cards that name Umi),
- **exclusions** (false links).

To seed them: generate a **review sheet of every detected link in the ≤2008 pool**, grouped by kind, for Theo to mark keep, drop or recategorise. Staying at ≤2008 keeps the list reviewable and lets us learn the patterns before the game got more complicated.

### Setup controls (the end goal)

Per-relationship weights at setup, plus presets:

- Pieces & named support: Off / Low / High
- Archetypes: weight
- Type / Attribute: weight
- Presets "Loose", "Themed" and "Tight" set them all at once.

The settings JSON already reads missing fields as defaults, so adding these stays compatible with Gauntlets created before.

## Prior art: Hearthstone Arena

Researched 2026-11-29. Arena is the closest successful product to Gauntlet: 30 picks of 1-of-3 cards (after choosing 1 of 3 classes), and the picks are your deck. It has run since 2014, and Blizzard has published the reasoning behind its changes. Sources are at the end of this section; dates are from Blizzard's posts and the Hearthstone wiki.

### How its drafting evolved

| When | Change | Why (Blizzard's words where given) |
|---|---|---|
| Early | The 3 cards in an offer share a rarity. | — |
| 2016–2017 | Cards that can't work in a draft are **excluded**: C'Thun and its supports, then Quests. | Quests banned "due to their lack of sufficient synergy". |
| Aug–Sep/Oct 2017 | **"Synergy picks":** the first two offers were "more likely to include synergy-based cards". | Removed within about two months. Press at the time reported the community disliked it (we couldn't read those articles; the wiki gives no reason). |
| Mar 2018 (10.4) | **Buckets by power:** cards grouped by win rate and pick rate, and all 3 cards in an offer come from one bucket, of any rarity. Picks 1, 10, 20 and 30 guarantee Rare or better. | So the choice is about what fits your deck, not which card is strongest. |
| 2018 | **Weights:** class cards, spells and weapons offered more often; each card gets a multiplier of 0.7–1.3 to balance classes' win rates. Later cut back. | Big bonuses made "Arena matches feel repetitive". Main goal: "improving variety". |
| Oct 2019 | Buckets removed. | — |
| 2019 onward | **Curated, rotating card pools** (a selection of sets), with bans. | Keeps the pool fresh and workable. |
| Jun 2022 | Fewer Colossals, high-impact Legendaries and Discover effects. | "To improve deck consistency across the mode." |
| Jun 2025 | **Legendary Groups:** the first pick is a Legendary bundled with **3 hand-picked cards** that work with it (e.g. Fyrakk + Dragon Breeder, Future Emissary, Tormented Dreadwing). Runs shortened (5 wins or 2 losses); a harder mode (12 / 3) adds **5 new picks after each loss**. | "So your pick can better guide the rest of your deck"; "a stronger foundation of four cards with solid synergy". |

One rule stands out: apart from the opening group, **"Card selection is not affected by previous card selections, runs, or synergies."** Arena never adopted odds that adapt to your picks. The one experiment that nudged offers towards synergy was removed after about two months.

### Lessons for Gauntlet

1. **Hand-picked packages beat inferred links.** Blizzard's synergy that stuck is Legendary Groups: curated, offered once, at the start, as a whole. It's the opposite of reading links from card text and nudging odds all draft long. It supports Theo's instinct to curate (see [Curation](#curation)), and suggests an option we hadn't listed:
   - **d. Packages.** A hand-made bundle (Exodia's five pieces; Black Luster Soldier + Ritual + tribute fodder; Umi + Levia-Dragon - Daedalus + The Legendary Fisherman) offered as one early pick, a **build-around**. It solves the feel-bad case outright: you get the whole set or none of it.
2. **Never take the choice away.** The 2017 experiment shaped offers rather than adding options, and it was removed quickly. Our follow-ups only add one card to an offer of 3, which is milder, but that's the line not to cross.
3. **Cards that can't work in a draft get excluded.** Arena banned C'Thun and Quests for "lack of sufficient synergy". For Gauntlet that's the dead-without-partner cards: offer them only inside a package (or with their partner), not loose.
4. **Comparable power makes the choice about fit.** Arena's buckets made all 3 cards roughly equal in strength, so you pick for your deck. Our offers are uniformly random, so a strong card next to two weak ones is an easy pick. There's no win-rate data for old Yu-Gi-Oh cards, but there are proxies: being on that era's ban list (Limited or Semi-Limited means strong), or our own **pick rates**. `gauntlet_offer` already records every card offered and the one chosen.
5. **Pacing with special picks.** Arena guarantees something special at picks 1, 10, 20 and 30, and opens with a build-around. Gauntlet could open with a package pick, or guarantee a strong card every so often.
6. **Consistency is a goal.** Blizzard cut swingy cards "to improve deck consistency". Synergy weights are a consistency lever too, which is why players should set them.
7. **Curated pools.** Arena drafts from a chosen subset of sets, with bans. Our "format" (cutoff + list) is the same idea; a curated Gauntlet pool (bans, or a cube) fits naturally later.
8. **Later, around results:** short runs, and "redraft after a loss" (5 new picks). Relevant once Gauntlet records wins and losses.

### Sources

- [Developer Insights: Arena with Kris Zierhut](https://hearthstone.blizzard.com/en-us/news/21792955/developer-insights-arena-with-kris-zierhut) (Blizzard, May 2018)
- [Developer Insights: 12.0 Arena Update](https://hearthstone.blizzard.com/en-us/news/21964711) (Blizzard, Aug 2018)
- [Hearthstone Arena expands with new Underground mode](https://hearthstone.blizzard.com/en-us/news/24208800/hearthstone-arena-expands-with-new-underground-mode) and [32.4 patch notes](https://hearthstone.blizzard.com/en-us/news/24205006/32-4-patch-notes) (Blizzard, May–Jun 2025)
- [Arena, Hearthstone wiki](https://hearthstone.wiki.gg/wiki/Arena) (draft history and patch changes)
- [HSReplay: Arena Legendary Groups list](https://articles.hsreplay.net/2025/06/04/hearthstone-arena-new-legendary-groups-list/) (Jun 2025)
- [BlizzardWatch on the 2025 revamp](https://blizzardwatch.com/2025/05/30/hearthstone-revamps-arena/)

## Packages and ratings (proposal, 2026-11-29)

### Decided (Theo, 2026-11-29)

- **Scope:** cards up to the **March 2008** list (TCG cutoff 2008-03-01). Expand once the product is good.
- **Targets after the MVP** (Theo, 2026-11-29): once March 2008 is a good product, prioritise **Goat** (the April 2005 list) and then **Edison** (the March 2010 list), the two most-played classic formats. Each needs its own ratings and packages. Edison has Synchros, so it also needs **Extra Deck picks**.
- **Packages:** the draft starts with a choice of **packages of 5 cards**, and you pick 1. My generated drafts (rituals, sets, archetypes, support clusters) are the starting point. **Leave room for fusion packages** (Polymerization + materials + fusion), which arrive with Extra Deck picks.
- **Adaptive synergy stays as settings, default off.** The follow-up and weighting settings remain for people who want them.
- **Dead-without-partner cards are offered only inside packages.**
- **Ratings:** **6 tiers** (changed from 5, 2026-11-29, so unlimited cards get three tiers given how much filler there is), rated **within each kind** (monster, spell, trap, Extra Deck), so a tier-6 trap is among the best traps. 6 Forbidden, 5 Limited, 4 Semi-Limited, then 3 / 2 / 1 for strong / playable / filler. Shown as a coloured border, like rarity, on offered cards and in deck lists. Seeded from **the March 2008 list only**, since that's the pool and the state of the game we're rating (e.g. Sangan was Forbidden in 2004 but Limited in March 2008, so it seeds at 4). **Forbidden cards are the top tier**, since a Gauntlet with no ban list can still offer them. I generate the list; Theo goes through it. A rating page only if it's really faster than a spreadsheet.
- **Ratings balance the packages offered.**
- **Deck score:** a deck's **average tier**, shown **live during the draft** and on finished decks, as a rough strength score "for users to see (and cope against)". Every deck has the same size, so the average compares fairly.
- **3 packages to choose from** (like Arena). A package's cards are **subtracted from the proportions**: a package of 3 monsters and 2 spells leaves 19 / 8 / 8 for the remaining offers.

### The ratings list

`backend/src/main/resources/gauntlet/ratings/tcg-2008-03.csv`: every card released by 2008-03-01 (Main Deck and fusions, 2,715 cards), sorted by kind, then seed tier, then name. Edit the **`tier`** column only; the rest is context.

| Column | Meaning |
|---|---|
| `kind` | Monster, Spell, Trap or Extra Deck. Tiers compare cards within a kind. |
| `tier` | 1 (filler) to 6 (best). Pre-filled with the seed. |
| `seed` | Why the seed was given: Forbidden (6), Limited (5) or Semi-Limited (4) on the March 2008 list; weak vanilla monster (1: Normal Monsters, Level 4 or lower under 1500 ATK, or Level 5+ under 2000); otherwise Default (2). |
| `line`, `text` | Type, Attribute, Level, ATK/DEF and card text. |
| `passcode` | The card's id, so renames in the catalog don't break the file. |

Seed spread (tiers 6 to 1): Monsters 16 / 21 / 6 / 0 / 1,234 / 261, Spells 15 / 22 / 5 / 0 / 555 / 0, Traps 6 / 12 / 1 / 0 / 451 / 0, Extra Deck 1 / 0 / 0 / 0 / 109 / 0. Tier 3 starts empty: it's for the strong unlimited cards Theo promotes. Most cards start at tier 2, so that's where the review time goes. Community usage data (e.g. Goat format decklists) could pre-sort it further if available.

Theo likes **packages to open the draft** (from Arena's Legendary Groups), and offered two pieces of manual work: (1) sample packages covering a variety of strategies, alongside ones I draft; (2) a 1–10 value rating for every card in the pool, to do something like rarity.

### Packages

- **What a package is:** 3–5 cards that make a plan together, with a name and a strategy tag (e.g. "Exodia", "Gravekeeper's", "Black Luster Soldier ritual", "Umi", "Burn"). Copies are allowed (e.g. 2× a card).
- **Where they live:** YAML files in the repo, like the ban lists (`gauntlet/packages/*.yaml`). Import checks every name against the catalog and fails on a typo, the same way `importBanLists` does.
- **Which formats offer a package:** worked out automatically. A package is offered only where every card is released by the cutoff and within the ban list's limits, so one file serves many formats.
- **How they're offered:** the first pick is a choice of 3 packages. The package's cards count towards the deck size and the monster / spell / trap proportions, and the schedule shrinks to match.
- **Less typing for Theo:** I generate a first set from the data for him to edit, not write:
  - ritual monster + Ritual Spell pairs (23 ritual monsters ≤2008);
  - sets (Exodia, Gate Guardian);
  - archetype clusters (Gravekeeper's, Dark Scorpion, Harpie, Gadgets);
  - named-support clusters (Dark Magician + supports, Umi family, Insects + Doom Dozer).
  
  Theo adds strategy packages that text can't find (Burn, Control, Beatdown), and prunes or fixes the rest.
- **Variety:** tag each package with a strategy, so the 3 offered can be 3 different plans rather than 3 beatdown packages.

### Ratings

- **A coarser scale is faster:** 5 tiers (now 6) instead of 1–10, which is still enough for Arena-style buckets. Most of the ~2,600 ≤2008 cards are filler; give them a default tier, and only rate the ones that stand out (strong, or strong in a package).
- **Seeds, so rating starts from a draft:**
  - the era's ban lists: a card ever Forbidden, Limited or Semi-Limited by that date is strong;
  - community format data: classic-format sites have decklists per format, e.g. Goat 2005; worth checking for usage counts;
  - later, Gauntlet's own pick rates: `gauntlet_offer` records every card offered and the one taken.
- **A rating page in the app** (site admins only; built in YGO-46, see below): card art and text, keys 1–5 (now 1–6), filtered by format, skipping cards already rated. Much faster than a spreadsheet. Ratings are stored, and exportable to a file so they live in the repo. The same page could review synergy links later.
- **Ratings drift with time** (power creep, new answers). One set is enough while we stay at ≤2008; per-era ratings later if needed.

### What ratings make possible

- **Comparable-power offers:** all 3 cards in an offer from one tier, so the choice is about fit, not obvious power (Arena 2018).
- **Pacing:** a guaranteed higher-tier offer at fixed picks (Arena: 1, 10, 20, 30).
- **Fair package choices:** balance the 3 packages offered by total rating, so a weak package isn't next to a bomb.

### Other thoughts

- **Packages may replace most adaptive synergy.** With a build-around in hand, the rest of the draft can follow Arena: plain offers, maybe of comparable power. The chips still show what goes with your package. Synergy weights stay an option for people who want more connected decks.
- **Dead-without-partner cards** (Exodia pieces, "Equip only to …", Umi supports) are offered **only inside packages**, never loose. That's Arena's exclusion lesson, and it's also less work than tuning completion odds.
- **Suggested order:**
  1. Package file format + import check, and my generated drafts for ≤2008 for Theo to review.
  2. Package-first pick in the draft.
  3. The rating page, then ratings for the ≤2008 pool (stand-outs first).
  4. Power-tier offers and pacing.

## Packages: built (YGO-44, 2026-11-29)

*Since YGO-51 packages are **starter bundles** in the bundles file, edited in the workshop; see "Bundle workshop" below.*

- **Setting:** "Start with a package" on the New Gauntlet form, ticked by default. In the stored settings a missing field reads as off, so Gauntlets created before packages draft as they did.
- **The opening pick:** a choice of **3 packages** (keys 1–3). The 3 are drawn from the packages that fit this Gauntlet:
  - every card released by the cutoff;
  - within the ban list's copy limits;
  - kinds that fit the proportions (e.g. no 5-trap package in a 20-card deck with 4 trap picks).
  
  One package is chosen at random, then the closest in average tier among different strategies. The choice is stored when shown (`gauntlet_package_offer`), so editing the YAML never changes a choice someone has seen.
- **After choosing:** the package's 5 cards become **picks 1–5** (rows in `gauntlet_offer`, marked with `package_name`). The rest of the schedule is the proportions minus the package's kinds, so the deck still ends at 22 / 10 / 8 (checked end to end).
- **Exclusive cards:** with packages on, cards that are dead without their partners only ever come inside packages:
  - each package's `exclusive` list (e.g. Exodia's pieces, Thousand Knives, Toon monsters, Manju / Senju / Sonic Bird);
  - every Ritual Monster and Ritual Spell.
  
  With packages off, nothing is excluded.
- **Packages file:** `gauntlet/packages/tcg-2008-03.yaml`, 31 packages, read at startup (`GauntletPackages`); names are resolved against the catalog, and a package with an unknown card is logged and left out. Theo is editing the packages (by hand) and the ratings (on the rating page, YGO-46).

## Rating page: built (YGO-46, 2026-11-29)

- **Where:** Gauntlet → **Card ratings** (site admins only; `/gauntlets/ratings`). One card at a time, large, with its type line, text, seed and what the file says. Keys **1–6** rate it and move on (pressing its current tier confirms the seed), **←** goes back, **→** skips. Filters: kind, current tier, name, and "only cards not reviewed yet" (on by default). The queue is a snapshot taken when the filters change, so a card just rated stays reachable with Back; a "Just rated" list jumps back to recent ones. Progress per kind on top; the next three images are preloaded.
- **Storage:** the committed CSV stays the source. A rating made on the page goes to `gauntlet_card_rating` (V34: set, passcode, tier, who, when) and overrides that file's row straight away, in drafts too. **Undo my rating** deletes it, back to the file.
- **Export:** **Export CSV** downloads the file with the ratings written in: same rows, columns and order (untouched rows are byte for byte the same, so diffs are small), the `tier` column updated and a **`reviewed`** column (`yes` or blank; added after `tier` if missing). Replace `backend/src/main/resources/gauntlet/ratings/<set>.csv` with it and commit. At startup, stored ratings the file already has (same tier, reviewed) are dropped, so later hand edits aren't silently overridden; the rest stay. This is also how ratings move between machines: each machine's database is separate, the file is shared.
- **Sets:** each ratings file is a set, named after the file (`tcg-2008-03`). With one file the page goes straight to it.
- **API:** `GET /api/admin/card-ratings` (sets), `GET …/{set}` (every card), `PUT …/{set}/cards/{passcode}` `{tier}`, `DELETE …/{set}/cards/{passcode}`, `GET …/{set}/export.csv`.

### Bundles mid-draft: built (YGO-47, 2026-11-29)

Grew out of the duo-pack proposal (Theo's friend): Theo wants packages that come up **mid-draft** for cards that need other cards, **treated as one card**, with **their own value tier**, counting as **one pick per card**, and never offered when too few picks are left. Kept in a **separate list** from the opening packages (some overlap is fine). Called **bundles** in the code and on screen, to tell them apart from packages.

- **The list:** `gauntlet/bundles/tcg-2008-03.yaml` (61 bundles, all checked against the catalog and the March 2008 list): every ritual pair (23 monsters; End of the World twice, for Demise and Ruin), Theo's copies (Giant Germ, Nimble Momonga, Thunder Dragon, 3 each), and my suggestions for review: more copy cards (Hyena, Troop Dragon, Bubonic Vermin, Hero Kid, Hydrogeddon, Peten, Volcanic Shell, Batteryman AA, Don Turtle, T.A.D.P.O.L.E. + Des Frog, 3-Hump Lacooda, Grass Phantom, Chain Thrasher, Good Goblin Housekeeping), LV chains (Horus, Armed Dragon, Mystic and Silent Swordsman, Silent Magician, Ultimate Insect, Dark Lucius, Allure Queen, Dark Mimic), and named partners (Valkyrion and the Magnet Warriors, Ojama Delta Hurricane!!, Magical Labyrinth, Winged Kuriboh LV10, Harpie Lady Sisters, Gearfried the Swordmaster, Dark Sage, Thousand Knives, Ancient Lamp, Great Moth, Gate Guardian, Destiny Board). Fields: name, why, cards (2 to 5, repeats for copies), optional exclusive. Theo edits it by hand.
- **In an offer:** a setting (**Bundles mid-draft**, on by default for new Gauntlets; off for older ones) puts a bundle in one of the offer's places in about **1 in 8** offers (a setting, 2 to 20), chosen at random among the bundles that fit. A bundle fits when it has a card of the offer's kind, the picks after it still hold its other cards' kinds (just enough picks, in an entirely random Gauntlet), every card is released by the cutoff, and taking it stays within the copy limits. Stored with the offer (`bundle_name`, `bundle_card_ids`, V35), so it never changes once shown.
- **Taking it:** its card of the offer's kind fills this pick; each other card fills the next pick numbers and uses the next slot of its own kind still to come (`OfferGenerator.remaining`), so the deck still ends at its proportions (checked end to end: 22 / 10 / 8 with several bundles, with and without a package). Keys: the number after the cards.
- **Exclusive:** while bundles are on, Ritual Monsters and Ritual Spells and the cards a bundle marks exclusive are never offered loose (the opening packages' exclusive cards stay as before, with packages on).
- **Value:** each bundle has its own tier, rated on a **bundle rating page** (Gauntlet → Card ratings → Bundles) that works like the card one. Tiers live in `gauntlet/bundle-ratings/<set>.csv` (the YAML stays hand-edited), keyed by bundle name; until rated, a bundle starts at its cards' average tier, rounded. A deck counts a bundle's cards at the bundle's tier in its score.
- **Flag for package** (Theo, 2026-11-29): on the card rating page, a toggle (key **F**) marks a card that probably belongs with other cards, without saying which, to work out later. Separate from the tier (V36 `gauntlet_card_flag`), exported as a `package` column (`yes` or blank), with an "Only flagged" filter to review them later.
- **Open:** a bundle can be offered again after you've taken it (up to the copy limits); "once per deck" could be a setting if that feels repetitive.

### Power-tier offers: built (YGO-49, 2026-11-30)

After Theo's first full ratings pass, offers drawn from the whole pool were about 85% tiers 1–2: a 40-pick draft showed about 18 tier-3 cards and 5 premium ones, scattered.

- **Decided (Theo, 2026-11-30):** keep the monster / spell / trap proportions (tiers are rated within each kind, so one tier setting serves every kind); each offer's cards all come from **one tier group**, drawn by odds; a **guaranteed premium offer at picks 10, 20, 30 and 40**, with the natural premium odds cut to suit.
- **Groups:** filler (tier 1), playable (2), strong (3), premium (4–6, one group because each tier alone is too small: traps have 1 Semi-Limited card). Unrated cards count as playable. Under a ban list, Forbidden cards still never come and Limited ones come once.
- **Odds (a setting, New Gauntlet → Card power):** **Balanced** 15 / 45 / 30 / 10 (the default), **High power** 5 / 30 / 45 / 20, **Whole pool** (no tiers; how Gauntlets created before this draft, a missing `tierMix`), or **Custom** (adding up to 100). "Guaranteed premium offer every N picks" (default 10, 0 = never).
  - *YGO-58 (Theo, 2026-12-01):* **Balanced is now 5 / 45 / 40 / 10** (about 2 filler cards a deck instead of 5), and the guaranteed top offer comes **at most 3 times** (`tierMix.premiumTimes`): picks 10, 20 and 30, not 40; a bundle taken across one of them makes the next offer the top one. Mixes stored without `premiumTimes` have no limit, so older drafts keep their pick-40 offer.
- **Pacing with bundles:** the guaranteed offer is the first offer to reach the multiple of 10, so a bundle taken across pick 10 makes the next offer premium instead.
- **Short groups:** when a group has fewer than 3 cards left to offer, all of them go in and the rest come from the next group down (then up).
- **Checked end to end** (3 drafts on a copy of the dev DB, packages and bundles on): every offer one group, premium at 10 / 20 / 30 / 40 (or the next offer after a bundle), deck scores 2.2–2.5.
- **New Gauntlets default to the TCG March 2008 list** (its date as the cutoff), the MVP's format.
- **Deleting a Gauntlet** (Theo, 2026-11-30): the creator can delete it from its page (a Delete button and a confirm naming whose decks go with it); its players, offers and decks are deleted too. Other players get a 404 from then on.
- **Later:** tuning from pick data (how often each card is taken when offered, from `gauntlet_offer`) to adjust tiers or odds.

## Bundle workshop and variants (plan, 2026-11-30)

Theo's first ratings pass flagged 319 cards for a package (YGO-48): 77 are already in a bundle and 6 in an opening package, leaving 237 to review; 110 of the flags are Extra Deck cards (every fusion in the pool). Some cards need several versions of their bundle: Instant Fusion with a weak fusion is a different card from Instant Fusion with Thousand-Eyes Restrict.

### Decided (Theo, 2026-11-30)

- **Flag review builds mid-draft bundles.** Opening packages stay hand-made for now; managing them in the admin UI is a later, separate workflow.
- **Variants:** a bundle is a **family** with one or more **variants**, each with its own cards and tier. An offer shows a variant **only when its tier matches the offer's tier group** (no closest match). Family first, then variant, so a family with many variants isn't more likely to come up. Never two variants of one family in an offer.
  - Follows from it (my call, to confirm in play): with power-tier offers on, **every** bundle, single-variant ones included, only comes up in offers of its own tier group; with no tier mix (whole pool), any variant at random.
- **Extra Deck cards** come only inside bundles, go to a separate Extra Deck, and **don't use a pick**; the bundle's tier reflects their value.
- **Once per deck:** after taking any variant of a family, the family isn't offered again.

### The plan

1. **Variants in the bundle format and the draft (YGO-50).** In the YAML, a family has `variants` (each a name and cards); today's bundles read as one-variant families named like the family, so their ratings and stored offers still work. Variant ratings are keyed `family / variant`. Offers store the variant's full name.
2. **The bundle workshop (YGO-51),** for site admins under Card ratings: a queue of flagged cards no bundle covers (filters by kind and tier, a count left), each with the bundles it's already in; an editor to start a family from a card, search the catalog to add supporting cards and copies, set name, why and exclusive cards, add variants and rate each 1–6 (starting at its cards' average); live checks (released by the cutoff, copy limits, fits the proportions). A flag is resolved by putting the card in a saved bundle, or by "doesn't need one". Edits are stored and override the committed YAML; Export downloads the YAML and the ratings CSV to commit, and stored edits the committed files already have are dropped at startup (as for ratings).
   - API under `/api/admin/bundles/{set}`: `GET /flagged`, `GET /` (families, variants, tiers, problems), `POST /`, `PUT` / `DELETE /{family}`, `PUT /{family}/variants/{variant}/tier`, `GET /export.yaml`. Card search reuses the catalog search; "doesn't need one" reuses the flag endpoint.
3. **Extra Deck in bundles (YGO-52):** a deck's Extra Deck section in the draft, deck views and the `.ydk` export; fusion bundles (Polymerization, materials, the fusion; Instant Fusion and its targets).

YGO-51 lets Theo work through the ~160 Main Deck flags before fusions are offerable.

### Variants: built (YGO-50, 2026-11-30)

- **Format:** a bundle in the YAML has either `cards` (a family of one, as before) or `variants`, each with a name and its cards (2 to 7; raised from 5 in YGO-51 for Exodia Necross, the five pieces and Contract with Exodia), optionally its own `why` and `exclusive`. The family's `exclusive` cards apply to the variants that hold them. The file header has an example.
- **Superseded in the workshop (YGO-51):** bundles stand alone there, and the draft no longer groups by family (once per bundle instead). The YAML format below still reads.
- **Names:** each variant is a bundle named `Family / Variant`, so it's rated on its own on the bundle rating page and offers and decks store that name; renaming either part loses the rating. Bundles from before keep their names, ratings and stored offers.
- **In the draft:** the offer's tier group is chosen first; with power-tier offers on, only bundles whose tier is in that group can join the offer (no nearest match; unrated bundles seed from their cards' average). The draw is over families, then over the family's fitting variants. Once a player takes any bundle of a family, that family isn't offered to them again; this applies to families of one too (a ritual pair comes once per deck).
- **Checked:** unit and service tests (parsing, tier-matched variants, once per deck), and 3 drafts on a copy of the dev DB with bundles at 1 in 3: every bundle in its offer's group, no family twice; existing Gauntlets and decks still load.

### Bundle workshop: built (YGO-51, 2026-11-30)

- **Bundles stand alone** (Theo, 2026-11-30, after trying families: "what's important is what bundles is this card in?"). The workshop has no families or variants: each bundle has a name, why, cards and its own tier. Saved families with variants were split once, at startup, into one bundle per variant keeping its name ("Toon World / Gemini Elf") and tier. The YAML's `variants` (YGO-50) still read, for a hand-written file; the workshop shows such bundles but leaves them to the YAML.
- **Draft rules that changed with it:** each bundle comes **at most once per deck**; different bundles sharing cards can each come. A bundle that would take a card past its copy limit (3, or the ban list's) is offered **without the extra copies**, and uses picks only for the cards left (Theo: with 3 Toon World already, a Toon World bundle comes without it). The tier-group match is per bundle, as before.
- **Where:** Gauntlet → Card ratings → Bundle workshop (site admins), `/gauntlets/ratings/workshop/<set>`. A set is a bundles file and the ratings file of the same name; the ratings file is the card pool (search, kinds, tiers).
- **Starter bundles tab:** every starter bundle with its strategy and tier (changed first), **New starter bundle**, and each opens in an editor on the right.
- **Cards tab** (Theo: "all I care about is viewing the bundles associated with a given card"): flagged cards by default (untick "Only flagged cards" to search the whole pool), by default only those no bundle holds.
- **A card's page:** its art and text, then two lists, **Bundles** (mid-draft) and **Starter bundles**, each bundle edited in place (name, why, "Starter bundle only" with its strategy, cards with copies and "Only in bundles", the tier, problems, Save / Revert / Delete), with a new one at the bottom of each list (named after the card, numbered if taken). Card names in a bundle open that card's page; all names show the card on hover. **Doesn't need a bundle** clears a flagged card's flag.
- **Starter bundles** (Theo, 2026-11-30): the opening packages (YGO-44) are now bundles marked `starter: true` in the bundles file, moved there from `gauntlet/packages` (that file is gone). A starter bundle is exactly 5 cards with a strategy (picked from those in use, or a new one), offered only as one of the 3 opening choices, never mid-draft; its exclusive cards apply while the opening is on. It has its own tier like any bundle; the opening's "similar strength" matching uses it once rated, its cards' average until then. "Destiny Board" and "Gate Guardian" are also mid-draft bundles, so their starters are named "(starter)".
- **"Only in bundles" belongs to the card** (Theo, 2026-11-30): ticked wherever the card appears if any bundle marks it (a conflict reads as ticked); changing it updates every bundle holding it at once; new bundles pick it up. Ritual Monsters and Spells, and fusion (and other Extra Deck) monsters, are always only in bundles (locked). In the draft, these cards never come loose while starter or mid-draft bundles are on.
- **Undraftable** (Theo, 2026-11-30): a card flag on the card rating page (key **U**, also on a workshop card's page): the Gauntlet never offers the card, loose or in a bundle (Flame Ghost: a mediocre fusion nobody would spend picks on). A card a bundle holds can't be marked (the toggle is greyed out; take it out of its bundles first), and an undraftable card can't be added to a bundle. Stored in `gauntlet_card_undraftable` (V38), exported as an `undraftable` column in the ratings CSV; the rating page has an Undraftable tile and an "Only undraftable" filter, the central list. Undraftable cards are hidden by default, flagged or not, in the workshop's Cards list and the rating page's queue ("Hide undraftable", ticked; "Only undraftable" still lists them).
- **Checks:** cards outside the pool, fewer than 2 or more than 7 cards, and taken names block saving; Extra Deck cards, Forbidden cards and copies beyond the set month's official list (March 2008 for `tcg-2008-03`) are warnings. Renaming a bundle keeps its tier.
- **Storage:** saved bundles are stored (`gauntlet_bundle_draft`, V37) and override the file's bundle of that name at once, in the draft too; a deletion is stored for a bundle the file has. **Export YAML** rewrites the file: edited bundles replaced where they are, deleted ones removed, new ones appended under "Added in the bundle workshop", everything else byte for byte (tested on the committed file). Stored bundles the committed file already matches are dropped at startup; **Revert** drops one by hand. Tiers export from the bundle rating page.
- **API** (`/api/admin/bundle-workshop`): `GET /`, `GET /{set}`, `GET /{set}/cards?q=`, `PUT /{set}/bundles` (`previous`, `bundle` with `starter`, `strategy`), `DELETE /{set}/bundles?name=`, `POST /{set}/bundles/revert?name=`, `PUT /{set}/ratings` (`bundle`, `tier`, null clears), `GET /{set}/export.yaml`.

### Extra Deck cards in bundles: built (YGO-52, 2026-11-30)

- **Free:** a bundle's Extra Deck cards (fusion, Synchro, Xyz, Link) use no pick and go to a separate **Extra Deck**; the bundle uses one pick per Main Deck card. A bundle needs at least one Main Deck card (an all-Extra-Deck bundle is never offered).
- **Starter bundles** are exactly 5 **Main Deck** cards; Extra Deck cards ride along free (Theo).
- **Cap (Theo):** the Extra Deck holds at most **15**, the era's Fusion Deck limit: a bundle whose Extra Deck cards would go past it isn't offered. Copy limits count Extra Deck cards too (trimmed like any card).
- **Deck score:** Main Deck picks only (Theo); the bundle's tier on its Main Deck cards already carries the fusion's value.
- **Storage:** `gauntlet_extra_card` (V39): player, card, the bundle that brought it and the pick it was taken at. Not in `gauntlet_offer`, whose rows are the numbered picks.
- **Shown:** the bundle tile tags Extra Deck thumbnails "ED" and says "+N Extra Deck, free"; starter choices list them too; the deck panel has an Extra Deck group (not in the score); the `.ydk` lists them under `#extra`.
- **Workshop:** Extra Deck cards are no longer a warning; each shows "Extra Deck · free", and the count reads "N Main Deck cards (N picks) · M Extra Deck, free". The 7-card cap counts every card.
- **Smoke test (copy of the dev DB, March 2008):** 16 of Theo's 159 saved bundles hold Extra Deck cards; before this they were silently left out of drafts. A 40-card draft took "Ambulance Rescueroid / Premium - King of the Swamp" and "Blue-Eyes Shining Dragon" (2 picks + Blue-Eyes Ultimate Dragon): 40 Main Deck cards, 2 in the Extra Deck and the `.ydk`.

### No ban list, and premium tier odds: built (YGO-53, 2026-11-30)

- **No ban list (Theo):** a Gauntlet's format is just its cutoff. Up to 3 copies of any draftable card, Forbidden and Limited ones included; a card's power shows in its tier, which sets how often it comes. The New Gauntlet form's format list only sets the cutoff to that list's date. Gauntlets created before keep their stored list (`ban_list_revision_id`), but it's no longer read, and the API's ban list fields are null. The workshop checks only "more than 3 copies".
- **Tiers 4–6 renamed** Elite / Premium / Broken (were Semi-Limited / Limited / Forbidden, from the March 2008 list they were seeded from). Theo will re-rate the upper tiers by power, since some cards were banned for one combo but are only decent alone, and move some 3s up.
- **The tiers 4–6 offer group is called Top** in the app (Theo), so it isn't confused with tier 5, Premium; settings JSON and code keep `premium` / `premiumEvery`.
- **Top offers, weighted per card (YGO-56, Theo 2026-12-01):** tiers 4–6 are one pool and each card is drawn by its tier's weight, `tierMix.weight4 / weight5 / weight6` (default **6 / 3 / 2**, i.e. 1, ½, ⅓; editable under Custom), without repeats; a top bundle is drawn the same way. A Broken card is a third as likely as an Elite one whatever the tiers' sizes; under the YGO-53 split a big tier made each of its cards rarer (82 Elite monsters each came less often than a tier-3 one). Weight-0 cards only fill an offer when nothing else is left. Trade-off accepted: decks get about 1 Broken and 4 Premium-or-better cards instead of about 3 and 6.6. Synergy weighting doesn't apply inside top offers.
  - *Before (YGO-53):* each card's tier was drawn by `tierMix.tier4 / tier5 / tier6` (50 / 35 / 15), then a card of that tier. Gauntlets whose stored settings hold that split keep it (offers already shown are stored anyway); a stored mix with neither gets the weights.
- **Measured (copy of the dev DB, every offer premium, 12 drafts, 450 premium offers):** 44.6% Elite / 38.4% Premium / 17.0% Broken, short of 50 / 35 / 15 because tier 4 is tiny (6 monsters, 5 spells, 1 trap), so its odds pass on once those are in the offer; and those few repeat (Manticore of Darkness and Mask of Darkness in 16% of premium offers each). Expected to even out as Theo moves cards into tier 4.
- **Next (Theo):** premium offers will probably need to come more often overall; tune `premium` and `premiumEvery` after the re-rating.

## Conditional ratings and locked cards (built in YGO-54; planned by Theo, 2026-11-30)

Some cards get better once the deck holds the cards they need, and some shouldn't appear at all until then. A card's tier today is fixed, so these sit at filler all draft long: everyone sees Gladiator Beast support whether or not they have a Gladiator Beast, and Thousand Knives stays filler after Dark Magician is taken. One feature covers both: a card has a **starting state** and at most one **unlock rule** that moves it to a better state once the in-progress deck meets a condition.

- **Examples (Theo):**
  - Defensive Tactics (and the other Gladiator Beast support) shouldn't appear until the deck has Gladiator Beasts.
  - Contract with Exodia is worth more copies once the Exodia Necross bundle is taken.
  - The Legendary Ocean once Levia-Dragon - Daedalus is drafted.
  - Thousand Knives (filler) once a Dark Magician is drafted.
- **Starting states:**

  | State | Appears | An unlock rule can |
  |---|---|---|
  | Undraftable | never, not even in bundles | nothing (it stays absolute) |
  | **Locked** (new) | not at all until unlocked | let it appear, at its rating or a tier the rule names |
  | Only in bundles | inside its bundles | let it also appear on its own (Contract with Exodia) |
  | Tier 1–6 | normally | raise its tier (Thousand Knives 1 → 3) |

  - **Locked is its own label, not "only in bundles"** (Theo): a 7-card bundle should be filled with the robust cards (the monsters), not support like Defensive Tactics, so a locked card needs no bundle. A locked card's rating means what it's worth in a deck that can use it; that's the tier it unlocks to unless the rule names one.
- **Conditions** (one rule per card; a rule may list several options, any of which unlocks it):
  - **A card:** any one of a list (Dark Magician → Thousand Knives; Levia-Dragon - Daedalus → The Legendary Ocean).
  - **A bundle taken** (Exodia Necross → Contract with Exodia).
  - **At least N monsters of an archetype**, default **N = 2**, copies counting (3 Bestiari = 3). Only **monsters whose name contains the archetype name** count: the catalog's `archetype` tag also covers the support (Defensive Tactics, Disarm and Test Tiger are all tagged Gladiator Beast), so counting tagged cards would let support unlock more support.
  - **Later:** at least N monsters of a Type or Attribute (Zombie support; The Legendary Ocean has no archetype tag).
  - Conditions only ever become true as a deck grows, so a card never re-locks, and the unlocked state is derived from earlier picks, so offers still replay exactly with nothing new stored.
- **In offers:** an unlocked card joins its tier group for that player at that group's odds, with that tier's label and colour, but **at most one unlocked card per offer** (Theo), so a player who isn't pivoting into an archetype isn't crowded out. Measured on the March 2008 ratings: strong traps are only 35 cards, and 6 unlocked Gladiator Beast traps would show up in about 4 in 10 strong trap offers without the cap. Locking also takes about 25 Gladiator Beast cards out of everyone's filler.
- **What players see:**
  - On an offered card that would unlock something, a chip or ⓘ says so ("Unlocks Defensive Tactics, Disarm and 7 more").
  - Locked requirements in an archetype are shown only once the player has at least one of its monsters ("1 more Gladiator Beast unlocks 9 support cards").
  - An unlocked card's chip says what unlocked it.
- **Deck score:** during the draft, a pick counts at its tier when it was taken. When the draft ends, the score is worked out again from the whole deck, so a card whose prerequisite came later (Thousand Knives before Dark Magician) counts at its upgraded tier.
- **Authoring:** a workshop queue of **suggested rules** (cards whose text names an archetype or another card, from the synergy index, e.g. "Defensive Tactics: lock until 2 Gladiator Beasts?") to accept, edit or dismiss, plus adding any card by hand. Rules are edited on the card's page. Stored and exported like bundles (likely `gauntlet/unlocks/<set>.yaml`, a stored-draft table overriding it until committed).
- **Decided (Theo, 2026-11-30):** tier when taken, rescored at the end; an unlocked card is fully in its new tier (offers, odds, label, colour), except at most one unlocked card per offer; one rule per card; no downgrades; Locked is a separate label; monsters only with copies counting, default 2; locked requirements shown once the player has one of the archetype; conditional ratings and locked cards ship together.
- **Also decided (Theo, 2026-11-30):** a locked card can be in a bundle (the bundle offers it regardless of the lock); the rating page gets a Locked toggle on key **L**, like U for Undraftable.

### Built (YGO-54, 2026-11-30)

- **Locked:** a card mark like Undraftable: key **L** on the card rating page (Locked tile, "Only locked" filter), and a Lock button on a workshop card's page. Stored in `gauntlet_card_locked` (V40) and exported as a `locked` column of the ratings CSV. Bundles still offer a locked card.
- **Rules:** one per card, in `gauntlet/unlocks/<set>.yaml` (`card`, optional `tier`, and any of `cards`, `bundles`, `archetype` + `atLeast`). The workshop's edits are stored (`gauntlet_unlock_draft`) and override the file at once, in drafts too, until **Export unlocks** rewrites the file (header kept, rules in order, then `dismissed`). Stored rows the committed file matches are dropped at startup. Renaming a bundle renames it in rules.
- **Technical calls (mine):** an archetype counts **Main Deck** monsters only (a free Extra Deck fusion doesn't count); a card condition counts Main and Extra Deck cards; a bundle condition counts starter bundles too. Rules only apply to Main Deck cards released by the cutoff and not undraftable. "Only in bundles" as a starting state applies only when bundles or starters are on (otherwise the card is offered at its tier anyway).
- **The cap:** the offer is drawn as usual; if more than one unlocked card comes up, the first stays and the others leave the pool for a redraw (`OfferGenerator.capUnlocked`). With no rule met, the draw runs once, exactly as before.
- **Checks when saving:** the card is in the pool, isn't Extra Deck or undraftable, and a card offered normally needs a tier above its own ("lock it, or unlock it to a higher tier"); named cards must be in the pool and bundles must exist. The list shows the same problems later (e.g. a bundle deleted since).
- **Players see:** "Unlocked by Dark Magician" (green chip) on an unlocked card; "Unlocks Defensive Tactics, Disarm and 7 more" (dashed chip) on a card or bundle that would unlock others; under the progress bar, "1 more Gladiator Beast monster unlocks 9 cards" once they hold one; ▲ beside an unlocked card in the deck. Tiers in offers and borders are the unlocked ones.
- **Deck score:** while drafting, a pick counts at its tier given the picks before it; once the player finishes or the Gauntlet ends, from the whole deck. Nothing extra is stored; it's worked out from the picks.
- **Suggestions:** Main Deck cards whose text names an archetype in quotes (an archetype's own monsters excepted, since they're what gets counted) or other cards in the pool, with no rule and not dismissed. Prefilled one tier up for a card offered normally, at its own tier for a locked or bundled one. 468 on the March 2008 pool, mostly cards naming another card (LV chains, Exodia pieces); the Unlocks tab has search and kind filters.
- **Locked bundles (Theo, 2026-11-30):** a mid-draft bundle can be **locked until** the deck meets the same conditions as a card rule (cards, bundles, or N archetype monsters; any one is enough). Until then the draft doesn't offer it; after, it's offered like any bundle in its tier group. Example: Exodia Necross + Contract with Exodia, locked until any Exodia piece. Written as `lockedUntil:` under the bundle in the bundles YAML; bundles saved before it read as not locked. Starter bundles can't be locked (nothing is held when they're offered). Offered cards that would unlock it say "Unlocks the Exodia Necross bundle", the bundle says "Unlocked by …" once it comes, and archetype locks show in the progress line. Renaming a bundle renames it in other bundles' locks and in rules. Locked cards inside a bundle still don't hold the bundle back (decided earlier); the bundle's own lock does.
- **Decided (Theo):** a cards condition stays "any one card" (no "at least N of these cards").
- **Smoke test (copy of the dev DB):** existing Gauntlets, decks, workshop and rating pages load; with Defensive Tactics locked behind 2 Gladiator Beasts and Thousand Knives → tier 3 behind Dark Magician, a draft showed the "Unlocks" chips, the progress line after one Gladiator Beast, and Thousand Knives at tier 3 "Unlocked by Dark Magician".

### Reviewing Claude's pass: built (YGO-61, 2026-12-02)

Theo asked for a way to walk the YGO-60 decisions visually and give feedback on the site, without a database change.

- **Where:** Card review → **Review Claude's pass** (`?pass=1`). The queue is the rows of `docs/unlock-review.csv`, riskiest first (unsure, judgment, sure), then in file order; filters by confidence, decision, verdict and name.
- **Each card** shows Claude's call above it: the decision, the rule, the confidence, the reason and any bundle idea. **Agree** (A) saves the verdict, marks the card Done and moves on. **Disagree** (D) and **Question** (Q) stay on the card with a note box and leave it not done, so Claude can still change it (Done cards are off-limits to Claude). Enter / → move on without a verdict; the usual editors are still below the card.
- **Storage:** verdicts and notes go to `backend/data/review-feedback/<set>.json` (`app.gauntlet.review-feedback-dir`), gitignored like the image cache: throwaway review state for one person, not data. The review file is read from `app.gauntlet.unlock-review-file` (default `../docs/unlock-review.csv`, relative to `backend/`). Endpoints: `GET /api/admin/card-review/{set}/claude-pass`, `PUT …/claude-pass/feedback` (`UnlockReviewFeedback`).

## Card review: built (YGO-55, 2026-12-01)

Theo: walk the whole pool once, like the rating page, and get every card addressed, rather than working bundle-first in the workshop. Decided: queue grouped by related cards, every card in scope, a Done button (Done is only ever set by hand).

- **Where:** Gauntlet → Card ratings → Card review, `/gauntlets/ratings/review/<set>`. One card at a time: art and text, tier (1–6), Only in bundles (B), Lock (L), Undraftable (U), Flag (F), then its unlock rule and every bundle it's in, edited in place with the workshop's editors. **Done, next** (Enter) marks it done and moves on; ← → go back and skip.
- **Done** is a card mark like Locked (`gauntlet_card_done`, V41; `done` column in the ratings CSV), separate from `reviewed` (the tier review Theo already finished). Filters: not done (default), kind, card or group name, with a suggested rule, flagged.
- **Order** (`ReviewOrder`, pure): each card joins one archetype (catalog tag, else the first archetype its text names); cards that name each other or share a mid-draft bundle join each other; two archetypes never merge (bridging cards such as Toon Summoned Skull, tagged Archfiend, chained families into a group of 315). Hub cards link nothing: in 3+ mid-draft bundles (Polymerization, Toon World, Dark Magician) or named by more than 8 cards. Starter bundles don't link (a plan's cards aren't related). Groups first by label, monsters first within one; lone cards after, in file order. On the March 2008 pool: 153 groups holding 1,020 cards (largest Elemental HERO 85, Archfiend 33; Dark Magician 25 with its support; Exodia 7 = the pieces, Necross and Contract), then 1,695 lone cards.
- **The current card's group** is shown above it, with each card's tier and a ✓ when done; names jump to that card.
- **Export changes** downloads one zip with the ratings CSV, bundles YAML and unlocks YAML at their paths under `backend/src/main/resources`.
- **Guide (Theo, 2026-12-01):** the Card ratings home page has "How to rate a pool" on the left (which tool for what, the order of work, things to keep in mind), the sets on the right.
- **Offer odds panel** on the card rating page: per kind and tier, how many cards can come loose and one card's chance per offer of its kind and per 40-card draft, under the default power tiers; it updates as you rate. Approximate (`offerOdds.ts`): ignores bundles, the opening package, synergy weighting and unlocked cards. On the March 2008 ratings it shows tier 4 as the outlier (5 Elite monsters at about 73% a draft each; 1 Elite trap at 81%) and every tier above 3 as more frequent per card than tier 3.

## Unlock rule criteria (YGO-60, draft for Theo's review, 2026-12-02)

Theo asked Claude to write unlock rules and locks for the whole March 2008 pool, for consistency, flagging judgment calls for a closer review. These are the criteria the pass follows. Theo corrects them before they're applied at scale.

### Why rules matter: what synergy can't do

- **An offer picks its tier group first** (Balanced 5 / 45 / 40 / 10), then draws inside it. Synergy (archetype ×3, named follow-ups) only weights cards **inside the group already drawn**, and top offers ignore it. It never moves a card between groups.
- **So a tier 1 card is almost invisible**, synergy or not. Filler is 5% of offers and holds 574 monsters. A tier 1 archetype monster with ×3 comes up in roughly 1 draft in 60; at tier 2 with ×3, roughly 1 in 10. **A raise rule is the only way to move a card into a busier group for the players who can use it.**
- **At most one unlocked card per offer.** A rule on a card that doesn't need one competes with the ones that do: an unlocked Amazoness Fighter can push an unlocked Amazoness Tiger out of the same offer.
- **Locking** takes a card out of everyone else's offers. For a tier 1 card that changes little (filler is 5%), but it keeps the filler pool honest, matters under mixes that give filler more weight, and makes the card's rating mean its worth in a deck that can use it.

### The test, per card, in order

1. **Undraftable, an Extra Deck card or not in the pool:** skip (rules can't apply).
2. **Dead without its partners → Lock + rule.** The text needs a named card, an archetype's monster, or a mechanic only an archetype supplies ("Select 1 'Alien' monster", "Equip only to …", "If you control 'Dark Magician'", cards that use A-Counters), so in a deck without them it's a blank. The rule names the tier it unlocks to, always explicitly (see Tiers).
3. **Gets better itself, by at least a tier → raise rule.** The question: *in a deck that meets the condition, would I take this over a typical card of the next tier up?* Examples: Amazoness Tiger (+400 per Amazoness), Koitsu with Aitsu, union pairs.
4. **Otherwise → no rule; synergy handles it.** This includes:
   - archetype members whose effect has nothing to do with the archetype (Amazoness Fighter, Blowpiper);
   - cards that make **other** cards better rather than themselves (tribute fodder, cards that count towards a condition, counter placers whose own effect doesn't grow);
   - broad Type / Attribute support that's playable alone.

### Special cases

- **Enablers vs payoffs.** An enabler (a monster that counts towards "2 Gladiator Beasts", a counter placer) gets a rule only if its own effect also improves; the payoffs it turns on carry the rules.
- **Searchers.** If the search is most of the card's value and the body is weak, treat it as support (tests 2–3, condition on the targets). If the body stands on its own, no rule (Elemental HERO Stratos is already rated high).
- **Sets and pieces** (rituals, Exodia, union fusions, LV chains) belong in bundles first; a rule only adds loose copies once the set is held. Because a `cards` condition is "any one of", a card that needs **a whole set** uses a `bundles` condition (X-Head Cannon → the XYZ-Full Suite bundle), not a card list.
- **Only-in-bundles cards** get a rule only when loose extra copies are worth having once the bundle is taken (Allure Queen LV5 / LV7).
- **Locked with no rule** (found in the checkpoint batch): a card dead without something a player can't draft loose (an Extra Deck fusion; Extra Deck cards only come in bundles), or without two things at once (Neo Bubbleman needs Bubbleman *and* Metamorphosis). It never comes loose; a bundle can still offer it, and the review file suggests one.
- **Locked cards in bundles** still come in their bundles. Starter bundles holding locked support are fine (Ancient Gear Workshop in the Ancient Gears starter).
- **Rules that reach tier 4+** put the card in top offers, where synergy doesn't apply and per-card weights do. Only for cards that genuinely become Elite, and always flagged.

### Conditions: the narrowest one that captures the dependency

- **The text names a card →** `cards`, listing every card that satisfies the text (aliases included: Proto-Cyber Dragon counts as "Cyber Dragon").
- **The text says "'X' monster(s)" →** `archetype` with the default `atLeast: 2` (Theo's default, so a player is pivoting, not dabbling). Anything else is flagged.
- **The card needs a set →** `bundles`.
- **Archetype names match by substring, ignoring case**, on Main Deck monster names. Check every needle against the pool:
  - **Too broad:** "Cyber" also matches Cyber Jar, Cyber-Stein and the Cyberdarks (use "Cyber Dragon"); "HERO" matches Elemental and Destiny HEROes (use the one the text means); "Dark Magician" also matches Dark Magician Girl, Toon Dark Magician Girl and Skilled Dark Magician (when the text means the card named "Dark Magician", use `cards`); "Roid" catches Dark Jeroid; "Mask" is meaningless.
  - **Too narrow:** Exodia's limbs don't contain "Exodia" (use "Forbidden One"); Cosmic Horror Gangi'el and Flying Saucer Muusik'i don't count as Aliens.
  - A needle that only lets in a stray card or two, which doesn't matter in practice, is accepted with a note; otherwise use `cards`.
- **Type / Attribute support:** there's no Type condition yet. Playable alone → no rule (synergy's Type weighting covers it). Dead alone → a `cards` list of the main enablers if that's at most about 10 cards, otherwise no rule, flagged "needs a Type condition" (evidence for building that).

### Tiers

- **CSV tiers aren't touched.** The pass changes only the `locked` column and the unlock rules.
- **A locked card's rule always names its tier.** Its CSV tier was mostly rated stand-alone (usually 1), not as its worth in a deck that can use it. The unlocked tier is a judgment call, so it's flagged. (The six Ancient Gear spells locked earlier in YGO-60 unlock at their own tier; the pass revisits them.)
- **A raise is a judgment call** and is flagged unless it follows directly from the card (a stat that grows with the archetype).

### What the pass respects

- **Cards Theo marked Done** on the card review page are his decisions: left as they are; anything that looks off is listed for him instead.
- **His existing rules** are checked against these criteria; any change is listed, not made silently.
- **Workshop drafts in the DB** override the files, so the pass checks for them first.
- **Bundles and bundle locks** were Theo's to make; the pass suggested them in `docs/bundle-ideas.yaml`, and YGO-64 turned every suggestion into a real bundle for his review (the file is gone; `docs/bundle-review.csv` has them).

### The review file

`docs/unlock-review.csv`, committed with the changes: one row per card the pass considered, whether it changed it or deliberately left it alone. Columns:

| Column | Meaning |
|---|---|
| `card`, `kind`, `tier` | The card and its CSV tier |
| `group` | Its card review group (`ReviewOrder`), so the file follows the review page |
| `action` | `lock`, `raise`, `none`, `change` (an existing rule edited) or `remove` |
| `rule` | The rule as written (condition → tier) |
| `confidence` | `sure` (decided by the card's text), `judgment` (a tier, or whether a raise is worth it), `unsure` (Claude doesn't know the card's play well, or the rule format can't express it) |
| `reason` | One line |
| `bundle_idea` | The bundle behind the card (since YGO-64, `bundle: <name>` for a real bundle) |

**In scope:** the workshop's suggestion queue (cards whose text names an archetype or another card), every monster of an archetype that gets rules, and the existing rules.

### Order of work

1. These criteria (Theo reviews them).
2. A checkpoint batch: Gladiator Beast, Dark Magician, the HEROes (Elemental, Destiny, Neo-Spacian), Gravekeeper's. Theo reviews it.
3. The rest, by card review group, on one branch, as file diffs.
4. Afterwards, measure how often the one-unlocked-card-per-offer cap binds for the biggest archetypes.

### Results (full pass, 2026-12-02)

- **886 cards decided in the main pass** (every candidate except the cards Theo marked Done): 221 locked, 54 raised, 601 left with no rule (mostly bundle-only cards, rituals, and cards that only mention another card), plus the first pass's 7 removals and 2 changes. 663 `sure`, 214 `judgment`, 9 `unsure`. The unlocks file holds 268 rules.
- **The cap barely binds.** For a player who meets an archetype's rules, the chance a 3-card offer from one tier group holds 2+ unlocked cards is under 1% everywhere (worst: Six Samurai filler traps, 6 unlocked in a pool of 112, 0.7%), a few percent at most with synergy weighting. The cap is a safety net, not a constraint.
- **What the rule format couldn't express** (all `unsure`, all left without a rule):
  - **Type conditions:** Lost Guardian (banished Rocks); the Type support that works alone was left to synergy.
  - **Gemini and "LV" conditions:** Gemini Trap Hole; Level Up!, Level Down!?, Level Modulation, The Graveyard in the Fourth Dimension. An `archetype: "LV"` condition would also match names like Silver Fang, because matching ignores case and the needle is stripped of spaces.
  - **Two conditions at once:** D - Time (an Elemental HERO leaving and Destiny HEROes to search).
- **For Theo:** Future Fusion is rated tier 5 but needs an Extra Deck fusion, which only bundles give. Tyler the Great Warrior stays draftable (Theo).
- **Type and mechanic sweep** (the last part of the pass): the 322 remaining cards whose text supports a Type, an Attribute, Gemini, Spirit, Union, Spell Counters or Ritual Monsters, without naming a card. All get no rule: 294 work alone (synergy's Type weighting covers them), and 22 are `unsure` because they're dead without a whole Type or mechanic and no short card list covers it:
  - **A Type or Attribute in play or in the GY:** Cave Dragon, Goblin King, Megarock Dragon, Freya, Ultimate Baseball Kid, Big Evolution Pill, Sky Scourge Enrise and Norleras.
  - **Gemini, Spirit or Union:** Super Double Summon, Unleash Your Power!, Spiritual Energy Settle Machine, Spirit's Invitation, Formation Union, Roll Out!, Combination Attack, Frontline Base.
  - **Generic ritual support:** Advanced Ritual Art (rated tier 5), Contract with the Abyss, Earth Chant, Ritual Weapon, Ritual Foregone, Fulfillment of the Contract. Ritual Monsters only come in bundles, so these could already unlock on "any ritual bundle taken" with a long `bundles` list.
- **Totals:** 1,208 cards decided: 221 locked, 54 raised, 923 no rule, plus the first pass's 7 removals, 2 changes and 1 Undraftable. 958 `sure`, 220 `judgment`, 30 `unsure`.
- **16 bundle ideas** (made real bundles in YGO-64): HERO fusions and Neos contact fusions, H-E-R-O, Neo Bubbleman, Chrysalis, Evil HERO Dark Fusion, Super Vehicroid Jumbo Drill, Ojama King, Metalzoa.

### Theo's review and kinds of monster (YGO-62, 2026-12-02)

Theo reviewed all 30 `unsure` decisions and some `judgment` ones on the review page (60 verdicts: 32 agree, 23 disagree, 5 notes), recorded in the review file's `theo_verdict` / `theo_note` columns.

- **New condition: kinds of monster.** `monsters: "<kind>"` with `monstersAtLeast` (default 1) counts held monsters of a **Type** ("Dinosaur", Main Deck only, like archetypes), a **kind** of monster card (Gemini, Spirit, Union, Toon, Flip, Tuner, Ritual, Fusion; either deck, so Fusion counts the Extra Deck) or **"LV"** (a level in the name as a word and a number: Armed Dragon LV5 counts, Silver Fang doesn't). Works for card rules and bundle locks, round-trips through both files and the workshop editor; rules and locks written before read as before. Players see "Unlocked by 2 Dinosaur monsters".
- **Applied:** Gladiator Beast Dimacari, Hoplomus, Octavius and Spartacus raised to 3 with 2 Gladiator Beasts; Double Tag Team and Gladiator Proving Ground unlock at 3, Respite at 2. Ritual support (Advanced Ritual Art, Ritual Foregone, Fulfillment of the Contract) unlocks on any of the 42 bundles holding a Ritual Monster; Contract with the Abyss on the 26 with a DARK one, Earth Chant on the 5 with an EARTH one, Ritual Weapon on the 13 with one of Level 6 or lower (Claude's narrowing, as each card can only use those). Locked behind the new condition: Big Evolution Pill (2 Dinosaur, tier 2), Megarock Dragon (2 Rock, 3), the LV spells (2 LV, or 1 for Level Modulation, tier 2), Gemini, Spirit and Union support (1, tier 2), Future Fusion (a Fusion, own tier). Raised instead of locked where Theo said "can move": Lost Guardian (2 Rock), Gemini Trap Hole (a Gemini).
- **Read as Union:** Theo's notes on Formation Union and Roll Out! said "gemini monster"; both cards are Union support, so they need a Union monster.

### Guaranteed unlocks (YGO-63, 2026-12-02)

Theo: Rainbow Dragon should be a guaranteed card reward, only once its prerequisite 7 Crystal Beasts are held.

- **`guaranteed: true`** on a rule: once the rule is met, the card is put into the next offer of its kind (Monster, Spell or Trap, or any offer when offers have no kind), whatever the offer's tier group. It takes another unlocked card's place if the offer drew one (so the one-unlocked-card cap still holds), otherwise the last card's. It's owed until it has appeared in an offer made after the rule was met, the same "delivered once offered" rule as synergy follow-ups: a player who passes on it isn't shown it again by force. Not when the player already holds 3 copies.
- **`differentNames: true`** on an archetype condition (rules and bundle locks): each monster name counts once, as Rainbow Dragon's own summoning condition needs ("7 Crystal Beast cards with different names"). The progress line reads "1 more different Crystal Beast monster unlocks Rainbow Dragon".
- **Rainbow Dragon** was Undraftable (and an undraftable card can't be unlocked), so it's now Locked, with `archetype: "Crystal Beast"`, `atLeast: 7`, `differentNames`, `guaranteed`, unlocking at its own tier. The March 2008 pool has exactly 7 Crystal Beasts, so it needs every one of them.
- Both options read as false when missing, round-trip through the files and stored drafts, and are edited in the workshop (a "Guaranteed" box on the rule, "with different names" on the archetype row).

### Every locked card reachable, and reviewing bundles (YGO-64, 2026-12-02)

Theo noticed locked cards with no way to unlock them (the Neo Space cards). A reachability check (obtainable cards as a fixed point: loose cards, cards in bundles that can be offered, and locked cards whose rule can be met with obtainable cards; archetype counts at 3 copies each, or distinct names) found **26 locked cards that could never reach a deck**, all locked with no rule and in no bundle: support for fusions no bundle held (63 of 76 Extra Deck cards were in no bundle), the Chrysalis / Cocoon line, NEX, and Larvae Moth (wrongly marked as handled by the Great Moth bundles).

- **27 new bundles** (Claude's, following Theo's conventions: "X / Main" and "X / Premium", dead-alone pieces exclusive, fusions with their materials): the 16 ideas from the pass, a bundle per Chrysalis, the Cocoon cards and Contact, NEX and Larvae Moth; Reverse of Neos joined the Neos bundle ("Neos / Neo Space"). Each has a proposed tier in the bundle ratings file, not reviewed. Extra Deck cards in a bundle: 25 of 76.
- **Fusion Sage, Fusion Recovery and Revoke Fusion** unlock on a Fusion monster held (like Future Fusion).
- **Result:** 0 locked cards unreachable; all 275 bundles can be offered.
- **Every Extra Deck card in a bundle** (Theo asked next): 50 more bundles, one per fusion still in none, with its materials and Polymerization (Dark Fusion for Evil HEROes, none for contact fusions); Twinkle Moss joined NEX, and Marine Neos goes through NEX. Two use bundle locks: Dragon Master Knight (locked until a Blue-Eyes Ultimate Dragon bundle is taken, since seven cards can't hold both fusions) and Five-Headed Dragon (locked until the deck holds 3 Dragon monsters). Extra Deck cards in a bundle: 76 of 76; all 325 bundles can be offered.
- **Neos contact fusions dropped** (Theo: not a good fit for the format): the 10 Neo-Spacian fusions (Air, Aqua, Chaos, Dark, Flare, Glow, Grand, Magma, Marine and Storm Neos) are Undraftable and their 11 bundles are gone, along with Instant Neo Space, Contact Out and Reverse of Neos (Undraftable: they only work with those fusions). Neos and the Neo-Spacians stay draftable; Neo Space, the Chrysalis bundles, NEX and Rainbow Neos stay. Now 314 bundles; Extra Deck cards in a bundle: 66 of the 66 draftable.
- **Hover to see a card** in the bundle reviewer: card names and thumbnails open the full card (image and text), as in the workshop.
- **Reviewing bundles:** the bundle rating page has a **Review bundles** mode (`?pass=1`): every bundle, Claude's new ones first, then Claude's earlier drafts, then Theo's (workshop and starters), from `docs/bundle-review.csv` (source, tier, Claude's reason, and notes such as a tier far from its cards' average). Agree (A) confirms the bundle at its tier and moves on; disagree (D) and question (Q) stay with a note; 1–6 still rate; "Edit its cards" opens the card review page on the bundle's first card (`?q=`). Verdicts go to `backend/data/review-feedback/<set>-bundles.json`. The review store (`ClaudeReviews`) now serves both reviews (`unlocks`, `bundles`); the unlock verdict file keeps its name.

## Solo Gauntlet: the bot (YGO-212, Theo 2026-12-16)

A Gauntlet can have bots, so it can be played alone: the **Bot Gauntlet** preset on New Gauntlet (Standard's settings with a bot; it's not one of the presets stats group by, since a bot isn't a setting) starts with one, and any player adds more with **Add a bot** under Players, at any time until the Gauntlet is deleted, even after the drafting ended (a bot drafts only its own deck), up to 7.

- **Who they are:** system users, `Bot`, `Bot 2`, … (`app_user.system_key` `gauntlet-bot`, `gauntlet-bot-2`, …, made on first use), seated like any player; one per seat, since a Gauntlet seats a user once. They have no username, so they can't be found or befriended, and a seat stays a real `gauntlet_player` row (no nullable user id).
- **When one drafts:** all at once, as it's added, through the same offers as everyone (`GauntletService.addBot`), so its deck is finished from the start. Its picks follow the Gauntlet's visibility: private ones show when the drafting ends.
- **How it picks** (`gauntlet.GauntletBot`, pure and seeded by the Gauntlet):
  1. **Tier:** a card's tier, except that a card the card-power sim flagged (`gauntlet/card-power/<set>.csv`, from `duel-service/pools/card-power-2008.csv`; `MeasuredPower`) counts at the sim's suggested tier when both are 1 to 3. Ban-list tiers (Undraftable/locked) are never moved.
  2. **Synergy:** ties go to the card with more synergy chips with the deck so far.
  3. **Measured power:** then to the higher measured improvement when drawn (shrunk toward its tier).
  4. **A seeded coin flip.**
  - A bundle is taken when its tier beats the best card's. The opening package with the best average tier is taken.
  - A pool with no measurement falls back to tier, then synergy.
- **Facing them:** each bot's Duel button in Results starts a practice duel, your deck against its (`POST /api/gauntlets/{id}/bot-duel` with `botId`; `POST /api/gauntlets/{id}/bots` adds one). Each game records itself when the duel ends (`gauntlet_bot_duel`, settled when Results loads, by the match sweeper, and before the next bot duel) as a confirmed match with `gauntlet_match.against_bot`.
- **What it counts for:** nothing. Bot games are listed ("not counted") but left out of standings, "not played yet", the ladder, Gauntlet stats and card stats, and they don't keep a deleted Gauntlet archived. Bots can't be reported against or challenged.

## Metrics and rating (goal, not scheduled; Theo, 2026-11-30)

What the Gauntlet should keep and eventually show, in an ideal world. None of it is in a ticket yet; it's written down so earlier tickets don't throw away the data it needs.

- **Player rating:** an Elo-style rating from recorded results that takes **deck score** into account, so beating a stronger deck counts for more (and losing with a strong deck costs more). Built in YGO-78, by games.
- **Card metrics:** **pick rate when shown** (taken ÷ offered) and **win rate** of decks holding it.
- **Bundle metrics** (starter and mid-draft): the same, **pick rate when shown** and **win rate** of decks that took it.
- **What exists today:** every offer is stored with its cards, any bundle in it and what was chosen (`gauntlet_offer`, `gauntlet_package_offer`), so pick rates can already be computed. Results are recorded since YGO-76 (`gauntlet_match`, with both deck scores as they stood).
- **To keep in mind until then:**
  - ~~Deleting a Gauntlet deletes its offers~~ Since YGO-76 a Gauntlet with results is archived instead; one without results is still deleted with its offers.
  - ~~Tiers when shown~~ Stored with each offer since YGO-77 (`card_tiers`, `bundle_tier`), and each finished deck's score (`final_score`).
  - ~~Bundles identified by name~~ Stable ids in the bundles YAML since YGO-77.
  - These metrics are also how tiers could later be tuned from data (a card taken far more or less often than its tier suggests).

## Open questions

1. Does the list of kinds above match how Theo thinks about them, or should they be grouped differently?
2. ~~Dead-without-partner cards?~~ **Decided** (2026-11-29): offered only inside packages.
3. Will Theo review a link sheet (a few hundred rows for ≤2008) to seed the overrides?
4. ~~Commit v1?~~ **Done** (2026-11-29): committed as YGO-43 with synergy off by default (an "Experimental" checkbox; chips kept). Packages and ratings are YGO-44.
5. Which defaults for the per-kind weights and presets?
6. ~~Packages?~~ **Decided** (2026-11-29): 5-card packages open the draft, 3 to choose from; their cards are subtracted from the proportions; dead-without-partner cards only in packages.
7. From Arena: should offers aim for **comparable power** (from era ban-list status at first, later from Gauntlet pick rates), so choices are about fit?
8. ~~Deck score?~~ **Decided** (2026-11-29): the average tier, shown live during the draft.
9. ~~Duo packs?~~ **Decided** (Theo, 2026-11-29): bundles mid-draft, a separate list with their own tiers, one pick per card (built in YGO-47).
10. **Redrafts at the end** (Theo, 2026-11-29): some cards are only good given what you've drafted, so a configurable number of picks could be redrafted at the end to retcon earlier ones. Next (YGO-48); the shape is to be agreed.

## Log

- **2026-11-28:** Mode decisions (table above). v1 built and smoke-tested in Chrome. Synergy added: follow-ups, weighting (default ×3), chips, ⓘ tips.
- **2026-11-28:** Synergy fixes from Theo's first drafts: first copy only, partners already held aren't owed, the first-released namer is guaranteed, only in-format cards count.
- **2026-11-29:** Theo: partial sets feel bad; the Umi chain showed aliases, type lists and searchers being misread. Kinds of relationship, options and curation drafted (this doc). Decided to plan before building more.
- **2026-11-29:** Researched Hearthstone Arena (prior art section). Main takeaways: hand-picked packages over inferred links, never shape offers so choice is lost, exclude cards that can't work in a draft, comparable-power offers. Added option d (packages) and questions 6–7.
- **2026-11-29:** Theo: packages to open the draft; he can hand-make sample packages and rate cards for value. Proposal written (packages and ratings section): YAML packages with generated drafts to review, 5 tiers with seeds and a rating page, packages replacing most adaptive synergy.
- **2026-11-29:** Decided: scope ≤ March 2008; 5-card packages, pick 1; fusion packages noted for later; adaptive synergy kept as settings, default off; 5 tiers within each kind, Forbidden = top; a deck score. Generated the seeded ratings list (`gauntlet/ratings/tcg-2008-03.csv`, 2,715 cards) for Theo to review.
- **2026-11-29:** Decided: 3 packages to choose from, package cards subtracted from the proportions, deck score = average tier shown live, seeds from the March 2008 list only (reseeded). Synergy switched to off by default. YGO-43 committed.
- **2026-11-29:** YGO-44 started. Ratings moved to **6 tiers** (Theo: three tiers for unlimited cards, given how much filler there is): 6 Forbidden, 5 Limited, 4 Semi-Limited, then 3 / 2 / 1 for strong / playable / filler. Tiers show as coloured borders (gold, purple, blue, green, grey, dark) on offered cards and deck lists, and the deck score is their average. Drafted 31 packages (`gauntlet/packages/tcg-2008-03.yaml`), all checked against the catalog and the March 2008 list. Targets after the MVP: Goat, then Edison.
- **2026-11-29:** Packages built: 'Start with a package' (on by default for new Gauntlets), a choice of 3 fitting packages as picks 1–5, the rest of the proportions after them, exclusive cards only in packages. Theo's friend proposed mid-draft **duo packs** for rituals (counts as 2 picks); Theo wants it. Proposed rules written; question 9.
- **2026-11-29:** YGO-46: the rating page (keys 1–6, stored ratings override the file, Export CSV with a `reviewed` column to commit). Theo makes the packages by hand.
- **2026-11-29:** YGO-47: bundles mid-draft (61 drafted for review, a setting at 1 in 8 offers, one pick per card, never when too few picks are left) and a bundle rating page. Theo asked for redrafts at the end next.
- **2026-11-29:** Flag for package on the card rating page (key F, a `package` column in the CSV). Packages and bundles are each a per-Gauntlet setting (New Gauntlet → Opening).
- **2026-11-30:** Theo finished his first full ratings pass (YGO-48; tier mix bars on the rating page). YGO-49: power-tier offers (one group per offer, Balanced 15 / 45 / 30 / 10, premium guaranteed at picks 10 / 20 / 30 / 40), New Gauntlet defaults to the March 2008 list. Fixed: dropping already-committed ratings failed when the first tier lookup came from a read-only request (deck views returned 500 until the backend restarted).
- **2026-11-30:** Planned the bundle workshop and bundle variants (section above). Theo: flag review builds bundles; a variant only shows in offers of its tier group; Extra Deck cards are free and go to an Extra Deck; one variant per family per deck.
- **2026-11-30:** YGO-50: bundle families with variants, offered only in their tier group, once per family per deck.
- **2026-11-30:** YGO-51: the bundle workshop (flagged queue, family and variant editor, ratings, YAML export). Cards in opening packages count as covered.
- **2026-11-30:** Theo: cards that get better once their prerequisites are drafted (Contract with Exodia after Exodia Necross, The Legendary Ocean after Daedalus, Thousand Knives after Dark Magician, Gladiator Beast support). Planned as conditional ratings (section above), not built.
- **2026-11-30:** Conditional ratings decided: tier when taken during the draft, rescored from the whole deck at the end; an unlocked card is fully in its new tier (offers, odds, label, colour); one rule per card; no downgrades.
- **2026-11-30:** YGO-52: Extra Deck cards in bundles, free, into an Extra Deck of at most 15; starters are 5 Main Deck cards plus free Extra Deck cards; the score counts Main Deck picks only.
- **2026-11-30:** YGO-53: Gauntlet drops the ban list (3 of any card; tier sets frequency); tiers 4–6 renamed Elite / Premium / Broken; premium offers draw each card's tier 50 / 35 / 15 (configurable). Theo will re-rate the top tiers, then tune how often premium offers come.
- **2026-11-30:** Theo: the metrics to aim for (Elo with deck score, card and bundle pick rate when shown and win rate) noted in "Metrics and rating"; not scheduled.
- **2026-11-30:** Locked cards (Theo: Gladiator Beast support shouldn't appear without Gladiator Beasts) folded into conditional ratings as one feature: a separate Locked label, unlocked by a card, a bundle or N archetype monsters (default 2, monsters by name, copies counting); at most one unlocked card per offer; requirements shown once a player has one of the archetype; a suggestion queue in the workshop.
- **2026-11-30:** Theo dropped families from the workshop: bundles stand alone, a card's page lists every bundle it's in. Saved grouped bundles split, keeping names and tiers. Draft: each bundle once per deck; copies past the limit are left out of an offered bundle.
- **2026-11-30:** The workshop is cards only (no bundle list); opening packages became starter bundles (exactly 5 cards, a strategy, their own tier) in the bundles file, edited on the same card pages.
- **2026-11-30:** "Only in bundles" made a card-wide flag; fusions always only in bundles; an Undraftable card flag (key U) that keeps a card out of the Gauntlet entirely, not allowed on cards in bundles.
- **2026-12-02:** YGO-60: Theo had Claude do a first unlock pass (Alien and Amazoness support locked, rules dropped from Amazoness and Ancient Gear monsters whose effects ignore the archetype, Ancient Gear spells locked) and asked for a pass over the whole pool. Criteria drafted for his review ("Unlock rule criteria").
- **2026-12-02:** Theo approved the checkpoint batch (Gladiator Beast, Dark Magician, HEROes, Neo-Spacians, Gravekeeper's): 163 cards, 86 locked, 11 raised; locked-with-no-rule added to the criteria for cards that need an Extra Deck fusion or two cards at once. Get Your Game On! made Undraftable. Bundle ideas go in `docs/bundle-ideas.yaml` (12 so far: HERO fusions, Neos contact fusions, H-E-R-O).
- **2026-12-02:** YGO-60 full pass: every remaining candidate (Archfiend through the untagged named partners) decided by the criteria, 886 cards in all; the one-unlocked-per-offer cap measured at under 1%. Open: Type, Gemini and "LV" conditions; Future Fusion and Tyler the Great Warrior for Theo.
- **2026-12-02:** YGO-60 Type and mechanic sweep: the last 322 candidates, all left without a rule (22 flagged as needing a Type, Gemini, Spirit, Union or Ritual condition). The pass is complete: 1,208 cards. Theo keeps Tyler the Great Warrior draftable.
- **2026-12-02:** YGO-61: Review Claude's pass on the card review page (agree / disagree / question with notes, saved to a gitignored file for Claude to read back).
- **2026-12-02:** YGO-62: kinds of monster (Type, Gemini/Spirit/Union/Fusion..., LV) as an unlock condition; Theo's 60 review verdicts applied.
- **2026-12-02:** YGO-63: guaranteed unlocks and different-names archetype counts; Rainbow Dragon guaranteed once 7 different Crystal Beasts are held.
- **2026-12-02:** YGO-64: every locked card reachable (27 new bundles, 3 Fusion-support rules); Review bundles mode on the bundle rating page.
- **2026-12-02:** YGO-64: Theo dropped the Neos contact fusions (Undraftable, bundles removed).
- **2026-12-03:** YGO-64: Archlord Zerato's two bundles held Zera the Mant instead of Warrior of Zera (its tribute); fixed, and they left the ritual support cards' "any ritual bundle" conditions (now 40 ritual bundles, 24 with a DARK ritual).
- **2026-12-03:** YGO-65 (Theo): fusions are extras in bundles. Starters already took 5 Main Deck cards plus free Extra Deck cards (YGO-52), but the 7-card bundle limit counted Extra Deck cards, so a starter could hold only 2 fusions. The limit now counts Main Deck cards only; Extra Deck cards are free up to 15.
- **2026-12-03:** YGO-66: custom archetypes (`gauntlet/archetypes/<set>.yaml`), starting with Coin toss (Theo will build bundles and unlock rules on it); synergy and archetype conditions read them.
- **2026-12-03:** YGO-67: "Other" is always a starter strategy choice, and doesn't count as a plan when the opening picks 3 different ones.
- **2026-12-03:** YGO-68: the list of work before hosting (quick start, presets, starter fairness, bundle text, stats and Elo, friends; redrafts after) is tracked in [hosting-readiness.md](hosting-readiness.md).
- **2026-12-03:** YGO-76: results. Any two players whose decks are done record matches (free-form, best of 3 by default, 1 / 3 / 5 a setting); one reports, the other confirms or disputes, unanswered reports count after 3 days, the creator corrects. Each match keeps both deck scores; a Gauntlet with results is archived, not deleted. Details in [hosting-readiness.md](hosting-readiness.md#7-results-stats-and-an-elo-ladder).
- **2026-12-03:** YGO-77: stats for everyone signed in (cards, bundles, players, pick rate by tier), filterable by preset, with surfaced / picked counts and each rate over its latest 10 uses. Offers now keep their tiers and bundle ids; bundles have stable ids in the YAML. Details in [hosting-readiness.md](hosting-readiness.md#7-results-stats-and-an-elo-ladder).
- **2026-12-03:** YGO-78: results are sittings of any number of games (Theo: play as many as you like, no best-of); an Elo ladder by games (K 20, deck gap 100 points per tier), replayed from results, shown on the Stats page, beside each result and in each Gauntlet's player list.
- **2026-12-03:** YGO-79: a player's rating history from the Ladder (rating line, every result with its change). Theo's next idea, tabs for Your Gauntlets and keeping deleted drafts for stats, is item 11 in hosting-readiness.md.
- **2026-12-04:** YGO-96 (Theo): a draft counts in Gauntlet stats only once its drafting has ended **and** that player has a confirmed result, judged per player (a player in the Gauntlet who never plays is left out; reported but unconfirmed results don't count). A test draft nobody plays never counts. Deleting now keeps (archives) a Gauntlet only once it has a recorded result; one with none is deleted outright even after its drafting ended (YGO-80 kept those). Applies to existing Gauntlets at once, since stats are worked out on each request.
- **2026-12-10:** YGO-149 (Theo): Gauntlet games are played in the app. A player challenges another from the Results section; both play their Gauntlet decks under standard rules (no ban list, default LP, hand and draws), best of 1 unless the challenger ticks "Match format: best of 3", and "Play again" challenges the same opponent for as many games as they like. Each game is recorded as it ends, as a confirmed one-game sitting. A game won because the opponent left, or given up by forfeiting a match (the opponent gets the games they still needed), is a **walkover**: it counts for standings and the ladder, so nobody dodges a loss, but not for card stats. Reporting by hand stays behind "Report a result from elsewhere" (Dueling Nexus, another sim). The mutual void from the first idea was dropped: everything counts.
