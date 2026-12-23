# Single-player duel sim: plan

The plan for playing duels **inside the app against bots**, as a **foundation for single-player PvE game modes**. Scheduled since 2026-12-05: see [Tickets](#tickets). PLANNING.md's non-goals link here. Since YGO-148 two people can also duel each other in the app ([multiplayer-spike.md](multiplayer-spike.md)).

Status (2026-12-06): engine spike done (YGO-105): the EDOPro core runs from Java 25 through FFM, see [Engine spike results](#engine-spike-results-ygo-105). Tickets cut through the first practice duel. Approach agreed with Theo: design the **shared capabilities** first, then decide which modes to build on them. Mode details (what a loss costs, pacing, rewards per node) wait until we pick a mode.

## Contents

1. [Why](#why)
2. [Decisions so far](#decisions-so-far)
3. [The foundation](#the-foundation)
4. [How a mode plugs in](#how-a-mode-plugs-in)
5. [What the foundation enables](#what-the-foundation-enables)
6. [What exists to build on](#what-exists-to-build-on)
7. [Where the engine runs](#where-the-engine-runs)
8. [Bots](#bots)
9. [What it will take](#what-it-will-take)
10. [Risks](#risks)
11. [Staging](#staging)
12. [Tickets](#tickets)
13. [Engine spike results (YGO-105)](#engine-spike-results-ygo-105)
14. [Open questions](#open-questions)
15. [Sources](#sources)

## Why

Dueling Nexus is good for player-vs-player duels, but it is closed: we can't add our own bots, set up custom boards or rules, or get results back. That rules out PvE and single-player modes, which would give the app something to do between league matches and give drafted decks a use when no opponent is around.

## Decisions so far

Decided with Theo, 2026-12-05.

| Topic | Decision |
|---|---|
| Players | One human against bots; since YGO-148 also two humans (Player Duel: a lobby by link, see [multiplayer-spike.md](multiplayer-spike.md)). |
| Approach | Foundation first: shared capabilities any PvE mode can use. Modes are chosen and designed afterwards. |
| Trust | Rewards are likely, so results must be trustworthy: the server runs the duel (see [Where the engine runs](#where-the-engine-runs)). |
| Saving and resuming | Runs persist on the server and can be paused and resumed, both between duels and mid-duel. |
| Rewards (later) | Keep room for two kinds: **unlocks within a mode** and **XP towards a site-wide battle pass** (cosmetics, titles). Not needed for the foundation's first version. |
| Rulings | Classic cards play by modern rulings and Master Rules (whatever the card scripts do). |
| Card data for the engine | A copy we hold locally: a pinned snapshot of EDOPro's card database (see [Card data and scripts](#card-data-and-scripts)). |
| Duel service language | **Java** (2026-12-05), not Node: the bot and duel logic are most of the code and sit best beside the rest of the domain code, in Theo's strongest language. A separate Spring Boot app in the same Gradle build. See [Where the engine runs](#where-the-engine-runs). |
| Licence | The repository is public and now **AGPL-3.0** (`LICENSE` at the root, added 2026-12-05), matching the engine. |
| Mode direction | Roguelikes over story or long campaigns. Inspirations: Slay the Spire, Pokémon, Battle City (win a duelist's signature card). In-run currency for card packs and duplicators. |
| Run decks | Cards gained go into the run's **collection**; the player builds a **40-card deck** from it (copies owned, up to 3 of a card), editing it between duels. Runs start from a fixed starter deck. |
| Later | Card pool per mode, Extra Deck, the cost of a loss, and other mode rules. |

## The foundation

Four layers. Each is useful without the ones above it, and none of them knows about any particular mode.

```
 ┌───────────────────────────────────────────────────────────────┐
 │ 4. Meta layer (Spring)      reward ledger → unlocks, XP       │
 ├───────────────────────────────────────────────────────────────┤
 │ 3. Run layer (Spring)       runs, seeded randomness,          │
 │                             collection + deck, card sources,  │
 │                             content catalog, the Mode API     │
 ├───────────────────────────────────────────────────────────────┤
 │ 2. Duel client (React)      the duel screen, deck editor      │
 ├───────────────────────────────────────────────────────────────┤
 │ 1. Duel layer (Java)        engine, card data and scripts,    │
 │                             DuelSpec, bots, sessions, logs,   │
 │                             headless runner                   │
 └───────────────────────────────────────────────────────────────┘
```

### 1. Duel layer (the duel service)

A separate Spring Boot app (its own process and Railway service, built from the same Gradle build) that runs duels. Engine binding, bots and duel logic are plain Java, free of Spring, tested with JUnit. It knows nothing about runs, modes or users beyond "this token may answer for player 0 of duel X".

| Capability | What it does |
|---|---|
| **Engine host** | Runs the EDOPro core through its small C API (create a duel, add cards, step it, read messages, send answers, callbacks for card data and scripts), behind a Java interface so the binding can change. |
| **Card data and scripts** | The pinned card database and card scripts, plus **our own Lua** (boss rules, relic effects, custom setups) in a folder of its own. |
| **DuelSpec** | Every duel is described by data, so modes never touch the engine. See below. |
| **Effects library** | Reusable Lua effects that a DuelSpec can attach to either side: "+N LP", "draw an extra card each turn", "this Field Spell can't be destroyed", and the like. Written as Skills or as cards placed outside the game. New effects are added here, not in modes. |
| **Bots** | Pluggable **bot profiles** (generic heuristic, plus optional per-deck tuning), chosen by name in the DuelSpec. Deterministic: their randomness comes from the duel's seed. |
| **Sessions** | A WebSocket per player. Sends each player only what they may see; checks every answer is legal for the current prompt. |
| **Answer log** | Every answer saved to Postgres as it happens. Spec plus log is the whole duel: **resume = replay**, so duels survive closed tabs, other devices and deploys, and idle duels needn't stay in memory. |
| **Results** | When a duel ends, it reports to Spring: winner, reason, turns, LP left, and simple stats (cards used, damage dealt). Signed, so only the duel service can report. |
| **Replays** | Any finished duel can be played back from its log. |
| **Headless runner** | Bot vs bot with no UI, in bulk: balance data, and testing content ("does the starter deck beat this boss about half the time?"). |

**DuelSpec**, the one interface everything above uses (a sketch; the real one, from YGO-108, is
`backend/duel-api/.../DuelSpec.java`):

```jsonc
{
  "seed": "…",
  "rules": { "masterRule": 3, "startingLp": 8000, "startingHand": 5, "drawPerTurn": 1 },
  "players": [
    { "kind": "human", "deck": { "main": [/* passcodes */], "extra": [] },
      "lp": 8000, "effects": ["relic.extra-draw-turn-1"] },
    { "kind": "bot", "bot": "generic", "difficulty": 2,
      "deck": { "main": [], "extra": [] },
      "lp": 16000, "effects": ["boss.field-lock"],
      "startingBoard": [{ "card": 89631139, "zone": "monster", "position": "attack" }] }
  ],
  "firstPlayer": "human"                       // or "coin"
}
```

New fields are optional with defaults, like the app's other stored JSON, so old duels still replay.

### Card data and scripts

The engine asks for card data by passcode: type, attribute, race, level, ATK and DEF as bit flags and numbers, plus **setcodes** (numeric archetype codes the scripts check, such as "is this a HERO?") and aliases (alternative artworks).

- Our catalog has most of this, but as text, and not the setcodes in the engine's numbering. Getting those right for every archetype is fiddly.
- EDOPro's card database (`cards.cdb`, SQLite, from ProjectIgnis's BabelCDB repository) has exactly what the engine wants.

**Plan:** a pinned snapshot of `cards.cdb` and of CardScripts inside the duel service, updated deliberately like a dependency. Our catalog stays the source for display, images and formats; the passcode joins the two. A check (like `importBanLists`) fails if a card in a pool has no engine data or no script.

### 2. Duel client (frontend)

| Capability | What it does |
|---|---|
| **Duel screen** | Field, hands, Graveyard and banished, chain, LP and phase, a card detail panel (reusing the app's card images and detail view), and **every prompt type** the engine can ask (select cards, zone, position, attribute, type, number, yes/no, chain or not, battle commands, sums, ordering…). |
| **Mode-agnostic, with slots** | The screen takes a duel id and a token; a mode can add a header (run info, the opponent's name and portrait) and decide what happens when the duel ends. |
| **Deck editor** | A 40-card deck from a limited collection: copies owned, copy cap, validity shown live. Reusable outside runs (practice, a league roster check). |
| **Replay viewer** | The duel screen driven by a log instead of a live session. |

### 3. Run layer (Spring)

Generic run machinery. Domain logic stays free of Spring (like `draft/SnakeOrder`), so modes are unit-testable.

| Capability | What it does |
|---|---|
| **Runs** | A table for all modes: user, mode key, **mode version**, seed, status (active / won / lost / abandoned), state as JSON, the open duel if any. One API to list, resume and abandon runs. Paused **between duels** = the run's state; paused **mid-duel** = its open duel. Both wait indefinitely. |
| **Seeded randomness** | Named random streams from the run seed plus a counter (the way Gauntlet offers come from a player's seed and pick number). Reloading can't reroll a shop or a reward. |
| **Collection and deck** | A run's collection (cards and copy counts) and current deck, with configurable deck rules: size, copy cap, a ban list if the pool has one. Checked before each duel. |
| **Card sources** | "Give me N cards from this pool, weighted like this", generalized from Gauntlet's `OfferGenerator`: pick-1-of-3 rewards, packs, shop stock. Pools from a format (cutoff plus ban list), a card list, or tiers from the ratings work. |
| **Content catalog** | Duelists (name, portrait, deck, signature cards, bot profile, effects), starter decks, bosses, relics, packs: **versioned YAML** in resources, imported and checked at startup like the ban lists. New content is data, not code. |
| **Duel bridge** | Turns a run's situation into a DuelSpec, starts the duel on the duel service, hands the browser its token, and receives the result. |
| **Mode API** | The interface a mode implements. See [How a mode plugs in](#how-a-mode-plugs-in). |

### 4. Meta layer (later)

| Capability | What it does |
|---|---|
| **Reward ledger** | Append-only events (`user, source (mode, run), kind, amount, details`), like the app's other events. Written when a run ends. |
| **Unlocks** | Per-mode unlocks derived from the ledger: more starter decks, packs, duelists, harder difficulty levels. |
| **XP and battle pass** | Site-wide XP derived from the ledger; a battle pass added later still counts XP earned before it existed. |
| **Cosmetics and titles** | Where XP leads: avatar frames, card sleeves in the duel screen, profile titles. |

Nothing from PvE carries into league play.

## How a mode plugs in

A mode is a Java class plus a frontend screen for its between-duel view (map, shop, rewards). The foundation handles saving, randomness, duels, decks and rewards. A sketch:

```java
interface PveMode<S> {                       // S: the mode's own run state (a record, stored as JSON)
    String key();                            // "climb", "circuit", …
    int version();                           // bump when S changes shape; old runs still load
    S start(RunContext ctx, ModeConfig cfg);              // starter deck, first choices
    View view(S state);                                   // what the between-duel screen shows
    S act(RunContext ctx, S state, Action action);        // pick a node, buy a pack, take a card
    DuelSpec duelFor(RunContext ctx, S state);            // when the run enters a fight
    S onDuelResult(RunContext ctx, S state, DuelResult r);// rewards, progress, maybe the end
    List<RewardEvent> onRunEnd(S state);                  // for the meta layer
}
```

`RunContext` gives the mode its random streams, its collection and deck, card sources and the content catalog. A new mode is mostly this class, its content YAML and its screen.

## What the foundation enables

Uses that need **no mode at all**, available as soon as layers 1–2 exist:

- **Practice duels:** any of your decks (a Gauntlet deck, a league roster, a pasted `.ydk`) against a bot playing another deck.
- **Puzzles:** a DuelSpec with a starting board and a goal.
- **Balance data:** the headless runner on Gauntlet decks and packages, for the YGO-99 balance work and the Gauntlet metrics goal.

**Mode ideas** for later, each mostly content plus a `PveMode` class:

- **Roguelike climb** (Slay the Spire-like): a map of fights, elites and bosses; card rewards, a shop with packs and duplicators, relics as effects.
- **Duelist circuit** (Pokémon gyms meet Battle City): named duelists with themed decks; beat them to take their signature cards.
- **Daily run:** one shared seed a day, one attempt, a small leaderboard.
- **Boss rush, survival, sealed against bots.**

We borrow mechanics, not other games' names, characters or art. Mode rules are Theo's to decide when we pick one.

## What exists to build on

The rule is: reuse the engine, the card scripts and (as a start) a bot's ideas; build the duel service, the web UI, the run layer and the bridge to our app.

| Piece | What it is | Licence | Use to us |
|---|---|---|---|
| **EDOPro core** (`edo9300/ygopro-core`, "ocgcore") | The rules engine: C++ with a Lua 5.4 interpreter. A deterministic state machine: create a duel (seed, rule flags, LP, starting cards), then loop "process → read messages → send the player's answer". | AGPL-3.0+ | The core of everything. Not rebuilt. |
| **CardScripts** (ProjectIgnis) | One Lua script per card, plus shared helpers. Maintained against current rulings. | AGPL-3.0 | Card effects for free. Our effects library is written the same way. |
| **ocgcore-wasm** (`@n1xx1/ocgcore-wasm`, npm and JSR) | The EDOPro core compiled to WebAssembly with TypeScript types. Runs in browsers, Node and Deno. The async variant needs JSPI (JS Promise Integration). | To check | Not our main path now (it needs a JavaScript runtime). Useful as a reference for building the core to WASM, if we take the WASM-in-the-JVM fallback. |
| **koishipro-core.js** | A TypeScript WASM wrapper around the *YGOPro* core (the MyCard line), with replay playback and loaders. | To check | An alternative, but the YGOPro and EDOPro lines aren't compatible (scripts differ). Prefer the EDOPro line. |
| **CardScripts "Extra Rules"** | Built-in alternative modes (Sealed, Booster Draft, Battle City, Turbo Duel and others) and the "Skill" mechanism from Speed Duels. | AGPL-3.0 | Ready examples of rule changes; Skills are a ready-made shape for boss powers and relics. |
| **Puzzles** (ProjectIgnis) | Lua scripts that set up a board and a goal; EDOPro's puzzle mode. | AGPL-3.0 | A model for starting boards in the DuelSpec. |
| **WindBot Ignite** (ProjectIgnis) | EDOPro's bot: C#, one hand-written "executor" per deck plus generic default logic. | AGPL-3.0+ | Prototyping in desktop EDOPro; its decision logic is a reference for our bot. We won't run C#. |
| **ygo-agent** (`sbl1996/ygo-agent`) | A reinforcement-learning Yu-Gi-Oh AI on ygopro-core, with published checkpoints. Training needs a lot of hardware. | To check | Maybe later, for a stronger bot. |
| **EDOpro-server-ts** (`diangogav`) | An EDOPro-compatible server in TypeScript. | To check | Reference for driving the core and for the message protocol. |
| **Java FFM API and `jextract`** | Java's Foreign Function & Memory API (final since Java 22) calls C libraries directly; `jextract` generates the Java bindings from a C header. | JDK (GPL with Classpath Exception) | The main way to call the engine from Java. Needs Java 22+; we're on 21, so move to Java 25 (current LTS, supported by Spring Boot 4). |
| **Chicory** | A pure-Java WebAssembly runtime: no native code. | Apache-2.0 (to check) | The fallback: run a WASM build of the core inside the JVM, sandboxed, with no native builds. Unproven with this engine. |
| **EDOPro desktop** | The full client, with bots and puzzles. | AGPL-3.0 | No-code prototyping. |
| **Our app** | Card catalog and images, ban lists and formats, Gauntlet (seeded offers, packages, ratings), rosters, `.ydk` export, accounts. | AGPL-3.0 | Decks, card display, card sources, and where runs and rewards live. |

"To check" means I haven't read the licence file yet. Confirm the ProjectIgnis licences from their LICENSE files too.

## Where the engine runs

Considered: (A) engine and bot in the browser, (B) engine on a server, (C) play in the browser and verify on the server by replaying the log.

**Chosen: B, server-authoritative.** With rewards, A can be tampered with, and C can't stop peeking (the browser would hold the bot's hand and the deck order). Saving and resuming need server calls anyway.

- **Browser:** a thin client. It shows what the duel service sends and sends back answers. No engine or scripts in the browser.
- **Duel service:** a separate Spring Boot app in the same Gradle build: the engine, the bots, the answer log. One more Railway service.
- **Spring:** accounts, runs, content, rewards. Starts duels through the duel bridge and issues the browser a short-lived token for the duel service's WebSocket.

```
 Browser ──REST──▶ Spring ──"start duel (DuelSpec)"──▶ Duel service
    │                ▲                                   │
    └──WebSocket (token)─────────────────────────────────┘
                     └──────── signed result ────────────┘
```

### Why Java, and why a separate process

Node was considered because `ocgcore-wasm` gives a first duel within days. Java won (2026-12-05):

- **The engine binding is thin;** the bot, DuelSpec handling, answer log and headless runner are the bulk, and they're Theo's to maintain. In Java they follow the app's conventions (plain domain classes, JUnit).
- **Less new infrastructure:** Postgres access, Flyway, configuration, logging and CI already exist for Spring. A Node server would duplicate them.

**How Java calls the engine** (the engine spike decides):

| Option | How | Trade-off |
|---|---|---|
| **FFM, native build** (try first) | The FFM API calls the native core; `jextract` generates bindings from its header. | Most mature: EDOPro's own native core. Needs Java 22+ (move to 25), and a native build per platform: Linux x64 for Docker and Railway, macOS arm64 for local work, built in CI. A crash in C++ or Lua code kills the process. |
| **WASM inside the JVM** (fallback) | Chicory runs a WASM build of the core. | No native builds; crashes become Java exceptions. We'd probably build the core to standalone WASM ourselves (without the JavaScript glue), and the combination is unproven. |

**Why a separate process:** with a native engine, a bug in the core or in one card's script could crash the JVM. In its own process that ends a few duels (which resume by replay) instead of taking the league site down. It costs one Gradle subproject and one Railway service. Shared code (for example DuelSpec and result types) lives in a small common module both apps use.

## Bots

Bot strength and difficulty are separate. A boss can be an ordinary bot with an unfair DuelSpec.

| Level | How | Good for |
|---|---|---|
| 0. Random legal | A random legal answer to every prompt | Engine tests, smoke runs |
| 1. Generic heuristics | Rules of thumb: summon the strongest monster, attack when favourable, remove the biggest threat, chain when targeted. Ideas from WindBot's default logic. | Any deck, including drafted ones: the fallback under everything smarter (alone it's too weak to be much fun, Theo, 2026-12-06) |
| 1½. Card knowledge | Rules for individual cards ("Dark Hole only when behind on board"), as a layer over level 1; the common staples of a pool first | Every deck that runs the card, drafted ones included: better balance sims and practice duels |
| 2. Per-deck tuning | Priorities and combos for a known deck (WindBot's executor idea), as an optional layer over level 1 | Bosses with hand-built decks |
| 3. Search | Look ahead by replaying from the log | Later, if level 1 is too weak |
| 4. Learned | ygo-agent's checkpoints or our own training | Probably never needed |

Difficulty dials that need no AI work, all in the DuelSpec: LP, starting hand, starting board, effects, deck quality, extra draws.

## What it will take

Rough sizes for one developer, assuming the FFM binding works without surprises.

| Layer | Work | Size |
|---|---|---|
| 1 | Java 25 upgrade, native build of the core in CI, FFM binding, card data and scripts, DuelSpec, message parsing | 2–3 weeks |
| 1 | Splitting the Gradle build into subprojects (app, duel service, shared types) | days |
| 1 | Bots, levels 0–1 | 1–3 weeks |
| 1 | Sessions, answer log, resume, hidden information, results, headless runner, Railway setup | 2–3 weeks |
| 1 | Effects library (first handful) | days, then ongoing |
| 2 | **Duel screen, every prompt type** | **the bulk: 1–3 months** |
| 2 | Deck editor, replay viewer | 1–2 weeks |
| 3 | Runs, seeded streams, collection and deck rules, card sources, content catalog, duel bridge, Mode API | 3–4 weeks |
| 4 | Reward ledger and unlocks (XP and battle pass later still) | 1–2 weeks |
| Modes | Each mode: its class, content and screen | 1–3 weeks each, mostly content |

## Risks

- **AGPL.** Settled: the repository is AGPL-3.0, matching the engine. Remaining step when the duel service ships: a "source code" link in the site footer pointing to the public repo, as AGPL asks of network services. Not legal advice.
- **Konami's rights.** A playable simulator draws more attention than an organizer. We already serve card images; this adds card text in a playable game. Low risk for a small invite-only site, but a real step up.
- **Script coverage.** Modern rulings are fine; check in the engine spike that every card in the pool has data and a working script.
- **Native builds.** Building the core (C++ plus Lua) for Linux and macOS in CI is new to this repo. EDOPro builds it routinely, so it's known work; the WASM-in-the-JVM fallback avoids it.
- **Engine crashes.** A native crash ends the duel service process; duels resume by replay. Keep the service separate so the league site stays up.
- **Java 25 upgrade.** Needed for FFM. Small, but it touches the build, the Docker image and CI.
- **The duel screen.** The prompt surface is easy to underestimate; this is where scope creeps.
- **Bot quality.** A weak generic bot makes modes dull. DuelSpec dials and per-deck tuning compensate.
- **Building a platform with no game.** Foundation-first can drift. Each milestone below ends in something usable, and the run layer is proved by a deliberately tiny test mode.

## Staging

Each milestone ends in something usable.

0. **Optional: prototype in desktop EDOPro** (days, no code here): a boss deck with a WindBot executor and a puzzle-style board, to get a feel for bot play.
1. **Engine spike** (about a week). In Java 25: build the core natively, bind it with FFM, load the pinned data and scripts and two of our decks, and play a duel to the end with random answers. Proves the binding, the native build and card coverage. If the native build fights back, try the WASM-in-the-JVM fallback.
2. **Duel layer.** DuelSpec, bot level 1, sessions, answer log, resume, results, headless runner. *Usable:* balance sims of Gauntlet decks.
3. **Duel client.** The duel screen and deck editor. *Usable:* **practice duels** against a bot, and puzzles. The first user-facing feature, needing no mode design.
4. **Run layer**, proved with a tiny test mode (a ladder of three fixed duelists, a card reward after each win). *Usable:* the foundation is ready for a real mode.
5. **Meta layer** when the first real mode wants rewards.
6. **Pick and design the first real mode** with Theo.

## Tickets

Agreed with Theo, 2026-12-05: milestones 1–3 cut into tickets. Milestones 4–6 get theirs once practice duels work.
Update the Status column as tickets land; numbers after YGO-104 are provisional (whatever is next when each starts).

**Before code:** check the licences of BabelCDB (`cards.cdb`) and CardScripts in the spike's first hour; if either
can't be vendored, fetch a pinned version at build time instead. Milestone 0 (desktop EDOPro prototype) is optional,
Theo's call. A second Railway service is needed from YGO-111 (split from YGO-110 on 2026-12-06: sessions first, hosting second).

| Ticket | Milestone | What | Ends in | Status |
|---|---|---|---|---|
| YGO-104 | prerequisite | Java 21 → 25 (Gradle toolchain, Dockerfile, CI). FFM needs 22+. | The league app on 25, deployed, nothing else changed | Done (PR #97) |
| YGO-105 | 1. Engine spike | Build the EDOPro core on macOS, bind it with FFM, load the pinned data and scripts, play two Gauntlet decks to the end with random answers; report March 2008 pool coverage. Fallback: Chicory (WASM in the JVM). | A yes/no on the binding, a coverage report | Done: yes, see [results](#engine-spike-results-ygo-105) |
| YGO-106 | 1 | Split the Gradle build: the league app stays the root of `backend/`, plus `backend/duel-service` and `backend/duel-api` (see the spike results) | Two apps, one build, CI green | Done: `backend/duel-service` (the spike's binding, a health check on 8090) and `backend/duel-api` (empty until YGO-108) |
| YGO-107 | 1 | Native core built in CI (Linux x64, macOS arm64); data and scripts pinned; a check task that fails if a pool card has no data or script (like `importBanLists`) | Reproducible builds and the coverage gate | Done: `buildEngineCore`, `checkEngineCoverage`, CI job Duel engine (Linux x64, macOS arm64); prize cards from `cards-unofficial.cdb` |
| YGO-108 | 2. Duel layer | DuelSpec and the engine host: start a duel from a spec, step it, parse messages | A duel from data alone | Done: see [Duel host results](#duel-host-results-ygo-108) |
| YGO-109 | 2 | Bots level 0 (random) and 1 (generic heuristics); headless bot-vs-bot runner | Balance sims of Gauntlet decks | Done: see [Bot results](#bot-results-ygo-109) |
| YGO-110 | 2 | Sessions (WebSocket per player, hidden information, answer checks), answer log in Postgres, resume by replay, results over the internal API | Duels that survive closed tabs and restarts (locally) | Done: see [Session results](#session-results-ygo-110) |
| YGO-111 | 2 | The duel service on Railway (Dockerfile with the native core, private networking, variables), and the league app's side: start a duel, get tokens, read results | Duels that survive deploys, in production | Built: deploy steps in docs/deploy.md §9 (Theo's dashboard part pending) |
| YGO-112 | 3. Duel client | The duel screen with every prompt type answerable, and practice duels: one of your finished Gauntlet decks against the generic bot playing a random finished Gauntlet deck of the same pool (Theo, 2026-12-06; other players' decks only from ended Gauntlets) | Practice duels against a bot: the first player-facing feature | Done: see [Duel screen results](#duel-screen-results-ygo-112) |
| YGO-113 | 3 | Delete and archive duels: delete any of yours (an unfinished one ends; its saved moves are erased on the duel service once no other player has it), archive finished ones (hidden under Archived, kept); no automatic clean-up yet. The list checks duels last seen in progress with the duel service. Duels stay site admins only. | Tidy duel lists | Done |
| YGO-114 | 3 | Theo's duel UX list (2026-12-07): act on the board, not a side panel: a card's actions in a menu where you click it (right click, Esc or Cancel closes it), attacking by clicking the target, "N cards can be chained, respond?" then the cards flashing, mandatory effects chained one by one, other questions in a dialog over the board, the phases in a bar between the sides, a hover-only card panel (the last card hovered stays), Set cards drawn as backs even for you, a playback speed slider | Duels played on the board | Built: see [Duel board results](#duel-board-results-ygo-114) |
| YGO-115 | 3 | Animations, part 1 (Theo, 2026-12-07), all scaled by the speed slider: cards drawn, summoned, Set, sent to the GY, banished and returned fly between places; Set cards flip; position changes rotate; attacks lunge at the target (or the LP); a monster destroyed by battle shakes before it goes; LP count down or up with a floating "−1800"; chain links get a numbered badge on the card that pulses as it resolves and is struck through when negated. The playback of the opponent's moves waits for them, and a new turn's moves and prompts wait for the turn banner (Theo, after the first try); your own actions animate a little faster; the Animations switch in Settings turns them off (it starts off when the device asks for reduced motion; your choice wins). Needs the duel service to pass on moves, draws, position changes, LP changes and chain resolution, hidden cards blanked per player | Actions with weight | Built |
| YGO-116 | 3 | Animations, part 2: the phase bar's light slides between phases; a Victory / Defeat overlay before the result; coin toss and dice results shown briefly above the board before the effect carries out, and written to the log (Theo, 2026-12-07: Blowback Dragon's three coins destroyed a monster with no results shown); LP changes in the log, battle and effect damage alike ("You took 1800 damage"); the deck wiggles when shuffled; ATK/DEF glow green or red when they change. (The turn banner stays as it is: Theo, good enough.) Also: calling a coin offers Heads / Tails (it read "Option 1 / Option 2": the core's system strings 60 and 61) | Results you can see | Built |
| YGO-117 | 3 | Sound and screen shake, each with its own setting (a volume slider, a switch to turn shaking off) | Sound and shake | Built: sounds made in the browser (Web Audio: no files, nothing to license) on the animations' timeline, for draws, summons, Sets, flips, attacks and hits, damage and gains, chain links, negations, coins, dice, shuffles, the turn banner and the duel's end; the board shakes on 2000+ damage (harder for more). Settings: Sound volume (50% by default, 0 is off), Shake (off by default when the device asks for reduced motion); both need the animations on. Also (Theo: Ominous Fortunetelling offered "Option 1 / 2 / 3"): every system string the pool's scripts offer as an option or description, worded as EDOPro's strings.conf has them (Monster / Spell / Trap Cards, summon methods, "cannot ..." notes). |
| YGO-118 | 3 | Bot soft locks (Theo, 2026-12-07: after Soul Exchange the opponent stayed on "Waiting for your opponent"; most likely on the live site, not reproduced locally: 50 seeds of Soul Exchange setups and replays of his stuck local duels all played on). Harden the bot loop whatever the card: `LiveDuel.runBots` retries a refused bot answer with the random fallback without limit, so a prompt no random answer satisfies spins forever; a bot that throws escapes `DuelSessions.withLive` with the live duel ahead of its saved log and no reply to the player. Cap the retries, then cancel the prompt if it can be cancelled; catch bot errors (log the duel, the prompt and the card), fall back, and if nothing works tell the player and drop the live duel back to its log. A regression test with a prompt the bots can't answer. | No silent hangs | Built: `LiveDuel.botAnswer` (the bot, then up to 500 random answers, then no answer, else `BotStuck`; every failure logged with the prompt), replays survive a bot that throws, `DuelSessions.failed` (any failed round: logged, the duel dropped back to its saved log, players told and reconnected), server errors stay on screen across the reconnect. The Soul Exchange round's cause (Theo's log): `NoClassDefFoundError: Message$TributeCard`, the service's classes recompiled under his running `bootRun` by a test run of mine; not the card. The safety net catches `LinkageError` too, and builds run in a separate worktree while his servers are up. |
| YGO-119 | 3 | Bot card rules, part 1 (decided with Theo 2026-12-07, docs/bot-card-rules.md): card tags read from the scripts (`tools/card_tags.py`), the value model (by position, a card's floor, threats, the next-turn baseline from the pool), and rules 1-8 and 20 in `GenericBot` (wipes, one-sided wipes, targeted and Spell/Trap removal, equips, battle tricks, draw and search, turn order), each with its scenario tests | A bot that weighs its cards | Built: see the rules doc's build notes |
| YGO-120 | 3 | Bot card rules, part 2: rules 9-19 (revival, steals, burn and the Wave-Motion Cannon scale, LP gain and costs, attack traps, summon responses, Solemn Judgment, position tricks, flip monsters, Tributes); the bot's memory of cards it has seen (Acid Trap Hole, Book of Moon); Theo's review of the doubtful tags | | Done (PR #115); Theo's tag review still open |
| YGO-121 | 3 | Duel screen clarity and bot fixes from play: declarations in the log, current vs printed stats, one battle-aware "No", pick titles, rules 21-22 | | Done (PR #116) |
| YGO-122 | 3 | Bot summon rules (docs/bot-card-rules.md rules 23-26): summon effects in the summon choice (Gilford, Monarchs), floaters, Card Trooper and Cyber Valley, effects instead of attacking; also dodges that read the chain's targets | A bot that summons for effect | Built: see the rules doc's build notes |
| YGO-123 | 3 | Duel screen polish (Theo 2026-12-07): counters on cards, Wave-Motion Cannon's turn count, equips and continuing targets lit up with the card under the pointer, chain links' targets on the board and in the chain list, your Extra Deck as a pile. Also (Theo, from play): Reckless Greed waits for the bot's own Main Phase; Fairy Box and other standing Traps go on when they work (the opponent's Battle Phase, or Main Phase 1 against Mirage Dragon), not at the end of the opponent's turn | Cards that say what's on them | Built |
| YGO-124 | 3 | Duels for everyone, started from the Gauntlet (Theo, 2026-12-07): a "Duel a bot" button on your finished Gauntlet deck starts a practice duel (opponent as before: a random finished deck of the same pool, others' only from ended Gauntlets); the Duels page loses its practice-deck list (decks by name and id, confusing) and keeps your duels; duels open to everyone signed in, with a cap on active duels per user and a memory check of the duel service | Anyone can duel a bot from their Gauntlet | Built: at most 3 unfinished duels each (`Duels.MAX_UNFINISHED`; test duels exempt). Memory: the first live duel costs about 40 MB (the card scripts), each further one about 1.8 MB (40 open duels: +112 MB). Archiving dropped (Theo: redundant with Finished; replays come instead): the Duels page has Ongoing and Finished, duels archived before show again (`archived_at` stays, unused) |
| YGO-125 | 3 | Replays of the duels you played (the answer log replays a duel exactly): step through it, from your seat, from Finished. (A take-back of a misclicked action was considered and dropped: Theo, 2026-12-07) | Replays | Built: "Watch replay" on a finished duel opens the duel screen in replay mode (`/duels/{id}/replay`): play / pause, step back and forward (arrow keys, space), a turn to jump to; the service rebuilds the duel from its log and sends one turn at a time, as you saw it (50-75 ms and up to about 200 KB a turn for a 21-turn duel) |
| YGO-127 | 4 | A duel lobby on the Duels page: your deck, the opponent's (a button for a Gauntlet deck matching yours; deck lists get a source flag: Gauntlet vs the deck editor), LP, ban list and other rules | Configurable duels | Built (Theo's choices, 2026-12-07): a New duel panel on the Duels page. The bot's deck: a random one of your deck's pool (as before) or one you choose from the pool's public decks and yours; decks carry a source (Gauntlet; the editor's later). A ban list (none, or any official one; default your deck's Gauntlet's list, which since YGO-53 is none: Theo agreed): your deck and a chosen bot deck must keep to it (Start is off, the server refuses with 400), and a random bot deck is drawn only from decks that do (failing that, a copy of yours). Your LP and the bot's (a handicap), starting hand, draws per turn, who goes first (coin toss, you, the bot). Ruleset and bot level not offered (Theo). The Gauntlet's "Duel a bot with this deck" opens the lobby with that deck. Old requests (only `deck`) start the same duel as before |
| YGO-128 to 135 | 4 | The deck editor: library with folders, editor, checks, variants, duels, season pool, stats, artworks. Planned with Theo 2026-12-07 in [deck-editor-plan.md](deck-editor-plan.md) §Tickets | Custom decks | Planned |
| After the editor | 4 | Sample bot decks to pick from (or a random one), each with a power rating and a time period (a TCG cutoff such as March 2008), for calibrating matchups as the pools grow; built as site-owned editor decks | Matchups to choose | |
| Later | 4+ | Theo, 2026-12-07: solo Gauntlets: a bot drafts from the same pool (draft rules written with Theo, like the card rules), so a player can play a Gauntlet alone and face it; never counts towards Elo or card win rates. Also: more system strings as they come up; keeping the duel log across reloads (not needed yet) | | |
| Later (spike) | 4+ | Theo, 2026-12-07: **multiplayer duels**, once the bot-scoped duel sim is strong and polished, before new game modes build on it. Spike how complex and resource-hungry two humans in one live duel would be (both seats on sockets, turn timers, disconnects, hosting cost). Why: Gauntlet matches played in-house, the result recorded by the app, so nobody reports scores; a recorded match can be voided if both players agree (a technical problem decided it). Alongside: a deck editor (Gauntlet decks stay fixed after the draft; the editor is for new modes and standard dueling on the site). Short term the focus stays on honing the bot duel sim. With multiplayer (Theo, 2026-12-07): rock-paper-scissors to decide who goes first in the lobby (each player picks, or a Random button picks for you), beside the coin toss; and the coin toss shown to both players as an animation, not just its result. | A cost/complexity report and a go/no-go | YGO-148 (2026-12-09): **go**, see [multiplayer-spike.md](multiplayer-spike.md) |

## Engine spike results (YGO-105)

Run 2026-12-06. Code in `spike/engine/`, moved to `backend/duel-service` in YGO-106 (its README says how to rerun it). **Verdict: yes.** The native core through FFM
works on macOS arm64 and Linux x64, so the WASM fallback (Chicory) isn't needed.

| Question | Answer |
|---|---|
| Native build | `build-core.sh`: the compiler alone, no premake or meson. 2.2 MB shared library, about 10 s on a Mac, 47 s for Linux x64 under emulation (g++ 15). No warnings. |
| Binding | Hand-written FFM (`Ocg.java`, about 100 lines): the C API is 13 functions and 6 structs, so `jextract` would add a build tool for nothing. Upcalls (card data, scripts, log) work, including calling back into the core from inside a callback. |
| Playing duels | 1,000 random duels between three finished Gauntlet decks (one with a Fusion Extra Deck): all ended (63% LP, 36% deck-out, 0.6% draws). **0 answers rejected** by the core. 49 turns and about 900 answers on average. |
| Speed | 26 ms per random duel on the Mac, 36 ms on emulated Linux. The engine's CPU cost is negligible next to a human's think time. |
| Determinism | The same seed and answers give the **byte-identical message stream**: 20 of 20 seeds replayed, and one digest over 200 duels is identical on macOS arm64 (clang) and Linux x64 (g++). Resume by replay works across machines and deploys. The host shuffles the starting deck (the core doesn't), from the duel's seed. |
| Prompt types | All 21 decoded and answered legally by bot level 0. 20 came up in play; the core's own rock-paper-scissors never did. |
| Card coverage, TCG pool to 2008-03-01 (2,715 cards from our catalog) | 2,707 have data in `cards.cdb` and a script (or are Normal Monsters), and every one loads with no Lua error. 2,000 duels with random 40-card decks from the whole pool used all 2,707 with no rejected answers. |
| The 8 without data | World Championship 2004/2007 prize cards (Ulevo, Meteo the Matchless, Chimaera, the Master of Beasts, …). They're in `cards-unofficial.cdb` with scripts in `unofficial/`; Get Your Game On! is there as 511000561, not our 111000561. Decided (Theo, YGO-107): load `cards-unofficial.cdb` too, with a passcode map (`engine/passcodes.tsv`) for the ones numbered differently; pools stay what the league app shows. |
| Script bugs | One in 2,000 random duels: Rivalry of Warlords (90846359) logs a Lua error in a corner case; Serial Spell (49398568) another, seen in YGO-107's 400 pool duels. The core logs it and the duel continues; errors don't crash it. Worth reporting upstream. |
| Licences | Core: AGPL-3.0-or-later. CardScripts: AGPL-3.0. **BabelCDB: no licence file**, so we fetch it at a pinned commit instead of committing it (`fetch-vendor.sh`); same for the other two for now, to keep the repo small (CardScripts is 115 MB). |

Learned on the way:

- The core's message buffer is a list of `[u32 length][u8 type][body]`; prompt layouts and answer formats are in its `playerop.cpp`, and the answer checks there are what our session layer (YGO-110) must mirror.
- `OCG_NewCardInfo.duelist` is the tag partner's index, so it's 0 for both players. Getting it wrong silently gave player 1 an empty deck.
- Cards can be put straight onto the field at setup (`OCG_DuelNewCard` with a zone and position), which is what the DuelSpec's `startingBoard` needs.
- The core has rule presets beside Master Rule 5, including `DUEL_MODE_GOAT` (the 2005 GOAT format's rulings). The spike used MR5 (modern rules, as decided).
- An exception thrown in an upcall kills the JVM, so every callback catches everything. A native crash still ends the process (the reason for a separate duel service, unchanged).
- Memory per open duel: measured in YGO-108, about 2 MB (see [Duel host results](#duel-host-results-ygo-108)).

**Layout for YGO-106** (decided here): the league app stays the root project in `backend/` (Railway, the Dockerfile and CI keep their paths), with two subprojects included from `backend/settings.gradle`: `backend/duel-service` (the Spring Boot duel service, with the engine binding) and `backend/duel-api` (DuelSpec, result types, shared by both apps).

## Duel host results (YGO-108)

Run 2026-12-06. `DuelEngine.start(spec)` gives a running `EngineDuel`; the duel-service README shows the API.

| Question | Answer |
|---|---|
| A duel from data alone | Yes: a JSON DuelSpec (seed and two decks; everything else defaults) plays to the end with random answers (`EngineDuelTest`, run in CI on both platforms). |
| Message parsing | All 21 prompt types parsed into records, plus win, new turn, new phase and retry; the rest kept raw. Proof: the spike's random bot, rewritten over the parsed prompts, gives a **byte-identical digest** over 40 Gauntlet and 40 random-pool duels (every message and answer). |
| Who goes first | The core always starts with its first player, so the host seats the spec's players: seat 0 goes first (`firstPlayer`, or a coin toss from the seed). Messages name seats. |
| Rules in the spec | The core's presets (MR1 to MR5, GOAT; MR5 by default), LP, starting hand and draws per turn, each overridable per player; starting board in any zone. |
| **Memory per open duel** | **About 2 MB** on Linux x64 (the core's Lua state with every card's script loaded; the Java side is 6 KB). 300 open duels: 416 MB to 1,032 MB. No leak: 4,800 duels opened and closed in a row level off (glibc keeps freed memory, so the process doesn't shrink back). macOS numbers are unreliable (memory compression). |
| What that means for YGO-110 | A Railway service with 1 GB holds a few hundred open duels. Idle duels (a player away) should be closed and **resumed by replay** when the player returns, as planned; how long "idle" is gets decided there. |

## Bot results (YGO-109)

Run 2026-12-06 on the three Gauntlet decks in `src/spike/decks/`. Code in `backend/duel-service/.../bot/`; the README shows the runner.

| Question | Answer |
|---|---|
| What a bot sees | `Board`: both fields with current stats, Graveyards, banished cards, LP, phase, the chain, and the events since the seat last answered (summons, activations, attacks). The opponent's hand and face-down cards are hidden. Read through two more core calls (`OCG_DuelQueryLocation`, `OCG_DuelQueryField`) that never change the duel. |
| Level 1 rules | The list in `GenericBot`'s Javadoc (proposed in YGO-109; Theo agreed to level 1 as the fallback, not the product): activate everything, summon the strongest, Set when outclassed, attack only what it beats, Spells and Traps only in answer to the opponent, costs from its least valuable cards, targets the opponent's most valuable. |
| Level 1 vs level 0 | Level 1 wins **89% and 98%** (200 duels each, each bot on each deck). Game length drops from about 49 turns to 13. |
| Level 1 vs itself | 400 duels per pair of Gauntlet decks: 55/45, 51/49 and 42/58; going first wins 45-52%. All end by LP (deck-outs under 0.5%), none unfinished. |
| Robustness | 0 refused answers in every run, including 60 duels of random 40-card decks from the whole March 2008 pool (an engine test). |
| Speed | About 20 ms a duel on one core; 400 duels take 1.8 s on a 10-core Mac. Results are identical whatever the thread count. |
| Determinism | Unchanged for level 0: the spike's digest over its 80 duels is still `60856f98…`. A bot's randomness comes from the duel's seed. |
| Layering | Smarter knowledge plugs in as `Layer`s over level 1 (`LayeredBot`): next, per-card rules (Theo's to decide) that help every deck, drafted ones included; then NPC deck plans. |

## Session results (YGO-110)

Built 2026-12-06. Code in `backend/duel-service/.../session/`; the duel-service README shows the API and the socket protocol.

| Question | Answer |
|---|---|
| Where duels are saved | The league's database, in a schema of its own (`duel`, own Flyway history): one row per duel (spec, status, result) and every answer in order (`duel_answer`, append-only). Covered by the nightly backups with everything else. Bot-vs-bot duels aren't saved: their spec alone replays them. |
| What's logged | Every answer, the bots' too, so a replay never runs a bot: a duel resumes exactly even after the bot code changes. |
| Resume | A duel stays in memory while a player is connected, plus 10 minutes (`DUEL_IDLE`); then it's closed, and the next connection replays it (a few ms for a typical duel). Tested: replayed duels match the original board for board and play on to the same result. If a log can't be replayed (a pin bump changed the engine under it), the duel becomes VOID. |
| How the league app talks to it | `/internal/**` with a shared secret (`DUEL_SERVICE_SECRET`): start a duel from a DuelSpec, get a player's token, read status and result. Results are trusted because only the duel service answers that call, so no separate result signature. |
| How a browser joins | `wss://…/duel-socket?token=…`: the token (HMAC, 10 minutes to connect) names the duel and the player; the league app gets one from the internal API when the player opens the duel. |
| Hidden information | A player is sent only their seat's `Board` and their own prompts, with the code of any card they can't see blanked. |
| Answer checks | Shape checks before the core sees an answer (indices in range, counts within min and max, allowed positions, free zones, declarable cards); the core's rule checks catch the rest and the client is asked again. Each answer echoes the state's `seq`, so a resent or stale answer is refused. |
| Saving | An answer and the bot answers it triggers are saved in one transaction before anyone is told. If saving fails, the duel is dropped from memory and players reconnect to the last saved state. |
| Limits | One instance: duels in memory aren't shared (the log's primary key stops two instances writing one duel). No turn timer yet: a duel waits for its player indefinitely, as planned for runs. |

## Duel screen results (YGO-112)

Built 2026-12-06. Frontend in `frontend/src/pages/duel/`; the league app's practice duels in `duels.Practice`.

| Question | Answer |
|---|---|
| How a duel starts | **Duels** in the top bar: pick one of your finished Gauntlet decks, "Duel the bot". The bot (generic, level 1) plays a random finished deck of the same TCG cutoff: yours, or another player's from an *ended* Gauntlet (a running one's picks are private). No other deck: a mirror match. Who goes first is a coin toss. |
| The screen | Both fields (the opponent's mirrored, as across a table), hands, Graveyards and banished cards, LP and Deck counts, the phase, a log of what happened, and the card you're looking at with its text. Cards you can act with have a gold outline; click one for its actions. On a phone the prompt sits above the field. |
| Prompts | All 21 answerable. Effects and options show the card's own text (BabelCDB `str1..str16`, added by the duel service with each card's name). Tributes count by value (some monsters count as two) and sum selections (Ritual Levels) show a running total and only confirm when they add up. "Declare a card name" searches only the cards the effect allows (the duel service filters). |
| The opponent's turn | Played back, not jumped over (Theo, after first play): the duel service records your view after each bot move that changes something you can see (a card, LP, the chain, a summon, an attack; not a phase change alone) and sends them as `steps` before the state that waits for you; the screen shows each for 0.55 s, with a Skip button. A "respond?" prompt when you have nothing that can respond is passed for you on the server (logged like any answer), as EDOPro's client does, so the bot's turn isn't split into a round trip per moment. A bot that goes first plays its turn when you connect, so you see it. |
| Tested | Scripted clicking through 25+ practice duels on the dev data to the end: summons, tributes (double tributes included), Ritual sums, zones, positions, battles, chains, effects, number, card-name and Monster Type declarations; no refused answers. The duel service restarted mid-duel: the page reconnected by itself to the same state and played on. |
| Not yet | The core's own system strings (some yes/no questions show a generic "Yes or no?"), chain and equip display, your Extra Deck's contents, reordering cards (only "keep this order"), animations. |

## Duel board results (YGO-114)

Built 2026-12-07, frontend only (`frontend/src/pages/duel/`: `DuelPage`, `Field`, `ActionMenu`, `PromptDialog`, `prompts`).

| Question | Answer |
|---|---|
| Acting | A card with a gold outline opens a menu of its actions where you clicked it (`ActionMenu`): Summon, Set, Activate, Attack… It closes without acting on a right click, Esc, a click elsewhere, or its Cancel item (trackpads, keyboards). Graveyard and banished cards with actions light up their pile; clicking it opens the pile over the board. Cards that show nowhere (Deck, Extra Deck) get a button in the middle bar. |
| The middle bar | Between the two sides: what's asked, its buttons (Confirm, Cancel, Don't respond) and the six phases, the current one lit; on your turn the ones you can move to are buttons (BP, M2, EP = end your turn). |
| Choosing cards | When every card to choose is on the field or in your hand, they light up where they are; with one to choose the click is the answer. Otherwise (a Graveyard, the Deck) a dialog over the board. Questions (yes/no, options, positions, declarations, ordering) are dialogs too, with no backdrop so the board can still be hovered, and a Hide button; on phones they sit at the bottom of the screen. Hidden, a dialog is a "Show" button; a question that can be refused without looking (respond with a card, use an optional effect) keeps "Don't respond" / "Don't use it" beside it (YGO-237, from Lance's playtest: hiding the chain prompt meant opening it again just to say no). |
| Attacking | Attack in the menu, then the monsters you can attack get a red outline (the attacker stays lit) and a click on one attacks; Cancel goes back. "Attack directly?" (the core's system string 31) and the End Phase discard ("Discard down to 6") are labelled on the client, since the duel service doesn't pass the core's hints. |
| Responding | "N cards can be chained" with Yes / No (the chain so far, or the last thing that happened, as the reason). Yes makes the cards that can respond flash; clicking one opens its effects; Back returns to the question. The core asks again after each link. Simultaneous mandatory effects skip the question: you click them one by one, each the next Chain Link. No question when nothing can respond, **or when nothing's timing fits** (Theo: Mask of Weakness asked again and again): the core's `specialCount` counts optional triggers, effects whose hint timing matches now, and everything during a chain or at an attack declaration; the duel service (`LiveDuel.notWorthAsking`) and the screen pass the rest, as EDOPro's client does by default. A free-chain card hinted for the Damage Step is still offered at the declaration and at each Damage Step window, so the question has **No, not this attack**: quiet until the next attack, unless something is chained. |
| Turns | "Your turn" / "Opponent's turn" across the board for 1.6 s when the turn changes; in the log, each turn starts with a divider (gold for yours). A pass the duel service gives on your behalf no longer clears your "what happened" (`EngineDuel.answer(answer, keepRecent)`, also on replay): it used to drop the start of your own turn, which came between such passes. |
| The side panel | Three tabs, one shown at a time so the card's text never shifts (Theo): **Card**, **Log** (a count of lines you haven't seen) and **Settings**. Card is hover only and sticky (Theo: like Dueling Nexus): the last card hovered or tapped stays; switching tabs is yours, hovering never does it. Face-down cards are card backs on the field for both players; hovering your own shows its face here with "Set", the opponent's stay a back. |
| Positions | "Choose a position" shows the monster itself in each allowed position (upright for Attack, sideways for Defense, a card back for face-down), not words (Theo). |
| Finished duels | Can't be opened from the list any more (no View button, Theo): only a duel in progress has Resume. Finished ones can be archived or deleted; viewing one may come back as a replay. |
| Speed | In the Settings tab: a slider from 25% to 400% (100% default, double-click resets), remembered per browser; it scales the opponent's playback (0.55 s a step at 100%). |
| Tested | Clicking through practice duels on a copy of the dev data (desktop and phone): summons, Sets, zones, a Deck search, the hand-size discard, chaining a Set Trap and a Graveyard effect (Necro Gardna) to the bot's attacks, attacking with a cancel first, right click and Esc closing the menu, the end of a duel. Not seen in play: simultaneous mandatory effects and sorting cards. |

## Open questions

- Which mode first, and its rules (later, after the foundation).
- BabelCDB has no licence file (checked 2026-12-06): fetch it at a pinned commit, don't commit it. Asking ProjectIgnis is optional.

## Sources

- EDOPro core: https://github.com/edo9300/ygopro-core
- ProjectIgnis (CardScripts, Puzzles, WindBot Ignite, BabelCDB): https://github.com/ProjectIgnis
- CardScripts Extra Rules: https://github.com/ProjectIgnis/CardScripts/wiki/Extra-Rules
- ocgcore-wasm: https://github.com/n1xx1/ocgcore-wasm
- JEP 454, Foreign Function & Memory API (final in Java 22): https://openjdk.org/jeps/454
- jextract: https://github.com/openjdk/jextract
- Chicory: https://github.com/dylibso/chicory
- koishipro-core.js: https://www.pkgstats.com/pkg:koishipro-core.js
- WindBot Ignite: https://github.com/ProjectIgnis/WindBot-Ignite
- ygo-agent: https://github.com/sbl1996/ygo-agent
- EDOpro-server-ts: https://github.com/diangogav/EDOpro-server-ts
- ProjectIgnis FAQ: https://projectignis.github.io/faq.html
- AGPL-3.0 text: https://www.gnu.org/licenses/agpl-3.0.txt
