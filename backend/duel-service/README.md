# Duel service

The duel engine's own Spring Boot app (YGO-106), next to the league app in the same Gradle build. Plan and decisions:
[docs/duel-sim-plan.md](../../docs/duel-sim-plan.md). For now it's the app with a health check (port 8090) plus the
engine host (YGO-108), the bots with their headless runner (YGO-109), and sessions: players' sockets, the answer log and
resume by replay (YGO-110). Its Railway service comes in YGO-111.

Run it: `./gradlew :duel-service:bootRun` from `backend/` (port 8090), with `DUEL_SERVICE_SECRET=<anything>` in
`backend/.env`: both apps read that file, so the league app (restart it after adding the line) and the duel service
share the secret. It uses the
league's database (`docker compose up -d`), in its own schema `duel`, and loads the engine at the first duel. Its tests
run with the rest (`./gradlew test`).

## Starting a duel

A duel is a `DuelSpec` (in `duel-api`): a seed, two players with decks of catalog passcodes, and optional rules,
per-player overrides (LP, hand, draws) and a starting board. The smallest one in JSON:

```json
{ "seed": 42, "players": [ { "deck": { "main": [15025844, …] } }, { "deck": { "main": […] } } ] }
```

```java
DuelEngine engine = DuelEngine.load(library, babelCdb, cardScripts);   // once
try (EngineDuel duel = engine.start(spec)) {                         // checks the spec, seats the players
    duel.advance();                                                  // runs to the first prompt
    while (!duel.finished()) duel.answer(answerTo(duel.prompt().orElseThrow()));   // Answers encodes one
}
```

- **Seats:** the core always starts with its first player, so the spec's players are seated: seat 0 takes the first
  turn (`firstPlayer`, or a coin toss from the seed). Messages name seats; `seatOf` / `playerAt` map them back.
- **Messages** (`Message`): every prompt is parsed in full; `Win`, `NewTurn`, `NewPhase` and `Retry` too; the rest
  arrive as `Other` (type and raw bytes) until the duel screen needs them.
- **A refused answer** gives a `Retry` and the same prompt waits again.
- **Replay contract:** the same spec and answers give the same duel, byte for byte, on any machine. How a spec becomes a
  duel (coin toss, shuffle, the order cards are added in) can't change once duels are saved (YGO-110).
- **Not yet:** effects from the effects library (a spec with any is refused), and the Master Rule's forbidden card
  types (an Xyz in an MR1 duel isn't refused; classic pools have none).

Tests: `./gradlew :duel-service:test` (no engine needed) and `./gradlew :duel-service:engineTest` (the tests tagged
`engine`, which play real duels; builds the core first).

## Sessions: playing a saved duel

For duels with a human. Everything a duel is lives in the database (schema `duel`, migrations in
`src/main/resources/db/duel`): the spec, and every answer given, bots' included. A duel is in memory while a player is
connected (and `DUEL_IDLE`, 10 minutes, after); the next connection replays it from the log. Bot-only duels aren't
saved (the headless runner plays those).

**The league app's side** (`session.InternalApi`), with `Authorization: Bearer $DUEL_SERVICE_SECRET`:

| Call | What |
|---|---|
| `POST /internal/duels` with a DuelSpec | Starts it (bots play until a human must answer): `201 {"id": ...}`. 400 if the spec can't be played or has no human. |
| `POST /internal/duels/{id}/tokens` with `{"player": 0}` | A token for that human's socket: `{"token", "expiresAt"}` (10 minutes to connect). |
| `GET /internal/duels/{id}/replay?player=0&turn=3` | One turn of a finished duel as that player saw it (YGO-125): `{"turns", "turn", "steps": [state...]}`, rebuilt from the log; 409 while it's being played. |
| `GET /internal/duels/{id}` | `{"id", "status": ACTIVE / FINISHED / VOID, "result", "answers"}`; the result is a `DuelResult` (duel-api). |

**A player's socket:** `ws://localhost:8090/duel-socket?token=...` (origins in `DUEL_ALLOWED_ORIGINS`). The service
sends a `state` after connecting and after every change: the duel as the player's seat sees it (`board`), their `prompt`
if one waits for them (cards they can't see have code 0), `waitingFor` (`you` / `opponent`), `seq`, `status` and
`result`. Every card a player can see carries its `name`, with `code` in the catalog's numbering (what the league app's
images and card pages use); effect descriptions carry their `descriptionText` and SelectOption its `optionTexts`
(the card's own strings; the core's system strings aren't loaded yet). The duel screen is `frontend/src/pages/duel/`. The player sends `{"type": "answer", "seq": <state's seq>, "answer": {...}}` (shapes per prompt in
`AnswerCodec`'s Javadoc, e.g. `{"action": 7}` to end the turn, `{"cards": [0, 2]}`, `{"pass": true}`) or
`{"type": "concede"}`. A bad answer gets `{"type": "error", "message"}` and the prompt stands. Before a state that
follows the opponent's moves, the service sends `{"type": "steps", "steps": [state, ...]}`: your view after each move
that changed something you can see, for the screen to play back. A "respond?" prompt with nothing you can respond with
is passed for you (and logged). For "declare a card name", `{"type": "declarable", "query": "pot"}` returns the
allowed cards matching the text. Players in `board` and
prompts are seats (0 went first); `seat` says which is yours. Cards on the field also carry (YGO-123) their `counters`
(`type`, `count`), `equippedTo` (the Equip Card's monster), `targets` (continuing targets: Call of the Haunted's monster)
and `turnCounter` (Wave-Motion Cannon's turns, kept by `EngineDuel` from the core's card hints); chain links carry
their `targets`, from the core's target messages; your side carries your Extra Deck's cards in `extra`. These are
places (code 0): the screen finds the cards on the board. Your side also carries what's left of your Main Deck in
`deckCards` (YGO-305): every card, sorted by code and numbered in that order, so it never says where one lies. It
tells you nothing you couldn't work out (every card leaving your Deck lands where you see it, your own face-down
banished cards included), and it isn't in `Board`, so bots don't see it; nor in `steps`, a replay's states (they have
`deck`, the order) or a spectator's.

| Variable | Default | What |
|---|---|---|
| `DUEL_SERVICE_SECRET` | none: internal API refuses everything | Shared with the league app; also signs tokens |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | the local docker-compose database | The league's database |
| `DUEL_ENGINE_LIBRARY`, `DUEL_ENGINE_VENDOR` | `build/native/libocgcore.*`, `vendor` | The native core and its data |
| `DUEL_ENGINE_PRELOAD` | false | Load the engine at startup rather than at the first duel |
| `DUEL_IDLE` | 10m | How long a duel no one is connected to stays in memory |
| `DUEL_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed to open a socket |
| `APP_SESSIONS_HEARTBEAT` | 15s | How often each socket is pinged; one silent for three of them is closed (YGO-148) |
| `APP_SESSIONS_CLAIM_AFTER` | 5m | How long a person must be away before their opponent can claim the win (YGO-148) |

### Duels between two people (YGO-148)

Both of a spec's players can be `HUMAN`: each gets a token for their own seat, and sees the other's moves as `steps`
like a bot's. Nothing else changes in the protocol; these are added:

- **The turn clock:** `rules.turnSeconds` (30 to 3600, absent for none) is how long each human may spend deciding in
  each turn, counted only while the duel waits for them; both start afresh at a new turn. Running out loses the duel
  (`result.reason` TIMEOUT). Paused while both people are away (spectators don't count; Theo, 2026-12-15), so nobody
  loses on time with no one there. Kept in memory: a duel replayed from its log starts the turn's time again. The state
  carries `clock`: `limit` (seconds), `me` and `opponent` (ms left this turn, as sent) and `running` (you / opponent / null).
- **Away and claiming the win:** a human with no socket open is away; the opponent's state carries `opponentAway` (ms,
  null while connected) and `claimAfter` (seconds). After `APP_SESSIONS_CLAIM_AFTER` they may send `{"type": "claim"}`:
  the absent player loses (ABANDONED). A socket that stops answering pings (a laptop asleep, a dropped network) counts as
  closed after three heartbeats; the duel screen also closes its socket when the browser freezes the page in its
  back/forward cache, which would otherwise keep answering pings.
- **Respond modes** (YGO-148, YGO-235; every duel): `{"type": "respond", "mode": "every"}` (or `&respond=every` on the
  socket's address) asks the player every "respond?", even those Automatic passes; `passable: true` in the state marks
  those (the screen's Bluff setting passes them after a random pause; Always shows them). `"never"` passes every one
  that isn't mandatory; `"auto"` goes back to Automatic. The older `{"type": "respond", "every": true}` still works. Not
  saved: the screen sends it. In any mode, a mandatory effect with no choice to make is chained for the player, and
  logged like any answer: the only one offered (YGO-303: at a phase the engine asks even then, as for Venom Swamp's
  End Phase counters), or one of several that are all one card's one effect (three Robbin' Goblins). Different
  mandatory effects at once are still the player's to order.
  On replay, a pass the player gave by hand to a passable prompt keeps its "what happened" as a pass given for them would
  (views only; the duel is the same).
- **The state** carries `player` (your player in the spec, for the result; a person's opponent may be player 0) and
  `opponentHuman`.

### Spectators (YGO-193)

`POST /internal/duels/{id}/tokens` with `{"spectator": true}` gives a spectator's token (the league app hands one to
anyone signed in with a match's link). A spectator's socket gets the same `state` and `steps` messages as a player's,
from player 0's side of the table (`seat` is theirs, `player` 0), marked `spectator: true`, but knowing only what's
public: neither hand (only its size, or the cards an effect keeps public), no Set or face-down card, the Extra Decks'
face-up cards only. Its `board.recent` holds the events of the turn so far (nobody answers for a spectator, so the list
starts again at each new turn). Never a `prompt`; `waitingFor` is "you" for player 0 and "opponent" for player 1, as
is `clock`'s `me`/`opponent`/`running`; `away` gives, by player, how long each has been away (ms, null while connected).
Anything a spectator sends gets an `error`. Spectators don't count as players: one leaving changes nothing, and they
don't make a player "back".

## Bots and bot duels

A bot (`bot.Bot`) answers one player's prompts from what that seat may see: `EngineDuel.board(seat)` gives a `Board`
with both sides' field, Graveyard and banished cards (stats after effects), LP, the phase, the chain, and what happened
since the seat last answered; the opponent's hand and face-down cards are hidden. Asking for the board never changes the
duel, so replays are unaffected. Bots take their randomness from a seed (`Bots.seed(spec, player)`), so duels replay.

| Profile (`DuelSpec` `bot`) | Class | How it plays |
|---|---|---|
| `generic` (default) | `GenericBot` | Level 1: rules of thumb from ATK/DEF and position, for any deck (its Javadoc lists them), and since YGO-119 the card rules of docs/bot-card-rules.md (`CardRules`, by the value model `Values`) on what card effects do (`CardTags`). The fallback under smarter bots. |
| `generic-plain` | `GenericBot` without card tags | Level 1 as before YGO-119, judging by the board alone: for measuring the card rules in simulations. |
| `passive` | `PassiveBot` | Does nothing: ends every turn, never chains, says no. The opponent of a hand-test duel (YGO-137), with a deck of a vanilla it never plays. Forced choices (a discard, the hand-size limit) get a level-0 answer. |
| `random` | `RandomBot` | Level 0: a random legal answer to everything. |

**Card tags** (YGO-119): `src/main/resources/bot/card-tags.jsonl` says what each pool card's effects do (destroy, banish,
equip +1000 ATK...; whose cards, which zone, all or a target or a card-picked one, filters, timing, costs), read from the
card scripts by `tools/card_tags.py`, with the pool's next-turn baseline (the ATK that beats 95% of its Level 1-4
monsters). Regenerate after a pool or script change, from `backend/duel-service`: `python3 tools/card_tags.py`
(`--card "Dark Hole"` prints one card). Effects it can't fully follow are listed in `pools/tags-review.md`; corrections
go in `pools/tag-overrides.jsonl` (they replace a card's generated tags and survive regeneration). The tag audit
(YGO-199, docs/bot-card-rules.md) checks them against the real engine: from `backend/`,
`./gradlew :duel-service:tagAudit --args="out=pools/tag-audit.md"` (also `pool=pools/tcg-2017-03-31.tsv` with `out=pools/tag-audit-2017.md`, `cards=<code,code>`, `threads=`);
`TagAuditEngineTest` runs it in `engineTest`. The rules that use them
(docs/bot-card-rules.md) are `CardRules`, judged by `Values`; `Memory` is what the bot remembers of the duel (cards it
saw before they were turned face-down, Wave-Motion Cannon's charge, which monsters attacked this turn).

Smarter play comes as `Layer`s over level 1 (`LayeredBot`). Each answers the prompts it knows and leaves the rest to the
next; it may also ask the bot below a narrower question (`Narrow`: the same prompt without the options it forbids).

**Game plans** (YGO-152) are such layers for one deck archetype, in `bot/plans/` (registered in `Plans`, listed to the
league app at `GET /internal/plans`). A bot deck picks one on the league app's Bot Decks page; the duel spec's bot player
names it as `plan` (an id the service doesn't know plays without a plan, so old duels replay). Each plan's spec is a doc
under `docs/deck-plans/` (the first: `demise-koa`, Theo's Demise, King of Armageddon notes).

**The headless runner** plays two decks against each other many times; from `backend/`:

```sh
./gradlew :duel-service:duelSim --args="src/spike/decks/gauntlet-player-19.ydk src/spike/decks/gauntlet-player-20.ydk duels=400"
```

Options: `duels=200`, `botA=generic`, `botB=generic`, `planA=<id>`, `planB=<id>` (a game plan over the bot), `seed=1`,
`threads=<cores>`, `ruleset=MR5`. Duel `i` has seed
`seed + i` and the decks alternate going first, so a run is reproducible and the same with any number of threads. It
prints A's win rate with a 95% interval, wins going first and second, turns, how duels ended, and refused answers (a bot
bug; a refused answer is replaced by a random legal one so the duel goes on). About 20 ms a duel on one core.
`Simulation.run` does the same from code.

`paired=true` (YGO-166) plays duplicate duels: each seed twice, with who goes first swapped. The shuffles are dealt by
seat, so in a mirror match each side gets exactly the draws the other had, and the report adds each pair's result
(A won both, split, B won both) with A's rate and a narrower interval. `botA=search` is the search spike (YGO-165,
`docs/search-bot-spike.md`); `-PsearchTrace` prints each pick it changed.

**The branch-point test** (YGO-166) shows where the search bot's picks win or lose games: both sides play as the
generic bot while the search watches, and every Main Phase where it would have picked differently is played out both
ways from the same spot, with the same draws after it:

```sh
./gradlew :duel-service:branchBench --args="src/spike/decks/demise-koa.ydk duels=1000 plan=demise-koa out=report.md"
```

A second deck and `planB=` make it a cross match. The report ranks the changes (by kind, and by card) by how often the
search's pick won where the generic bot's lost, minus the reverse.

YGO-167: `pool=pools/tcg-2008-03-01.tsv` in place of the decks plays random 40-card decks from that pool, a new pair
every duel (stand-ins for drafted decks). `show=<text>` prints the board of every decisive branch point whose pattern
contains the text (no spaces: `--args` splits on them, so `show=Blast`, not `show=Magical Blast`); several separated by `|` (`show=Heavy|Lei`, YGO-171). Branch points where
either pick plays a card that rolls a die, tosses a coin, draws or picks at random get their own table: the copy rolls
as the real duel does, so the search saw the outcome. Read the "Leaving out chance" line, not the headline rate.

## The native core

Needs git and a C++17 compiler (clang++ on a Mac, g++ on Linux). From `backend/`:

- `./gradlew :duel-service:buildEngineCore`: fetches the core, CardScripts and BabelCDB at the commits pinned in
  `fetch-vendor.sh` into `vendor/` (gitignored; BabelCDB has no licence, so never commit it), then builds
  `build/native/libocgcore.dylib` (or `.so`) with the compiler alone, about 10 s. Both steps skip when already done.
- `./gradlew :duel-service:checkEngineCoverage`: the coverage gate. Every card of every pool in `pools/` must have
  engine data, a script (or be a Normal Monster) and load with no Lua error; it exits 1 and lists the cards otherwise.
  CI runs it on Linux x64 for every pull request and merge (the Duel engine job). macOS arm64 has its own workflow,
  `engine-macos.yml`, Mondays and by hand (GitHub → Actions → Duel engine on macOS → Run workflow): GitHub's Mac
  runners are scarce, and a queued one in CI held both deploys (YGO-250, YGO-253).

Duels load `cards.cdb` and then `cards-unofficial.cdb`, which has the World Championship prize cards our TCG pools
include (Ulevo, Meteo the Matchless, …), with their scripts from CardScripts' `unofficial/`.

**Pools.** `pools/*.tsv` are the card pools duels must support, one card per line (catalog passcode, frame type,
name), from the league's catalog. To add one, e.g. a later cutoff, from the repo root with the dev database up:

```sh
docker compose exec -T db psql -U ygoleague -At -F $'\t' -c "select passcodes[1], frame_type, name from card
  where tcg_date <= '2008-03-01' and card_type <> 'Token' order by name" > backend/duel-service/pools/tcg-2008-03-01.tsv
```

then run `checkEngineCoverage`, and `poolCheck` (YGO-187: thousands of bot duels with random decks from the new pool,
reporting crashes, refused answers and script errors; `docs/newer-cards.md`). A card it reports with no engine data is usually a prize or promo card that
YGOPRODeck numbers differently from BabelCDB: map it in `src/main/resources/engine/passcodes.tsv`.

**Our own card scripts** (YGO-168): `src/main/resources/card-scripts/c<code>.lua` load ahead of CardScripts'
(`engine/Scripts.java`), and ship in the jar. They're for scripts that crash the core; each starts with a header saying
what changed and when to drop it. A native crash takes down the whole duel service, every live duel with it.

| Card | Change | Why |
|---|---|---|
| Last Turn (28566710) | can't be activated during the Battle Phase | its forced battle in the middle of an attack crashed the core (`field::process(BattleCommand)`, core e7f3e9b, the latest upstream) |

**Bumping a pin** (a newer core, more scripts): change the commit in `fetch-vendor.sh`, then run
`checkEngineCoverage` and the spike below; a new core API version may need changes in `Ocg.java`. Check whether each
of our own card scripts is still needed: diff it against the new upstream script, and drop it once the core is fixed.

**Memory:** `./gradlew :duel-service:engineMemory --args="500 6"` opens 500 duels, plays each 6 turns and reports
the memory per open duel, then opens and closes duels in a loop to check for leaks. Measure on Linux (the README's
Docker commands below, with `com.ygoleague.duel.engine.Memory`): macOS compresses idle memory, so its numbers wander.

## The spike runs

From `backend/`: `./gradlew :duel-service:engineSpike --args="200 pools/tcg-2008-03-01.tsv 500"`:
coverage of the pool, a determinism check, 200 duels between the Gauntlet decks in `src/spike/decks/`, then 500 duels
with random decks from the pool. `./gradlew :duel-service:engineDump` prints the raw messages of a duel's first steps,
for debugging the protocol.

Linux x64, as Railway runs it (from this folder, after `../gradlew :duel-service:spikeClasses :duel-api:classes`):

```sh
docker run --rm --platform linux/amd64 -v "$PWD":/svc -e OUT=/svc/build-linux ubuntu:24.04 \
  bash -c 'apt-get update -qq && apt-get install -y -qq g++ && /svc/build-core.sh'
cp "$(find ~/.gradle/caches -name 'sqlite-jdbc-3.50.3.0.jar' | head -1)" build-linux/
docker run --rm --platform linux/amd64 -v "$PWD":/svc -v "$PWD/../duel-api":/api -w /svc eclipse-temurin:25-jdk \
  java --enable-native-access=ALL-UNNAMED -Docg.lib=build-linux/libocgcore.so \
  -cp build/classes/java/main:build/resources/main:build/classes/java/spike:/api/build/classes/java/main:build-linux/sqlite-jdbc-3.50.3.0.jar \
  com.ygoleague.duel.engine.Spike 200
```

For `Memory`, add `-Xms256m -Xmx256m -XX:+AlwaysPreTouch` (a fixed Java heap, so only the core's memory moves) and
run `com.ygoleague.duel.engine.Memory 300 6 16`.

## What's here

| File | What |
|---|---|
| `fetch-vendor.sh` | The pinned commits of the core, CardScripts and BabelCDB |
| `build-core.sh` | The core and its Lua 5.4 as one shared library, same flags as the core's `meson.build`; no premake |
| `engine/DuelEngine.java`, `engine/EngineDuel.java` | The host: a spec in, a running duel out |
| `engine/Message.java`, `engine/MessageParser.java`, `engine/Answers.java` | Parsed messages, and answers encoded for the core |
| `engine/Ocg.java` | Hand-written FFM binding: 15 functions, 7 structs (no jextract) |
| `engine/Duel.java` | One duel at the C API's level: options, callbacks for card data and scripts, adding cards, process / messages / respond |
| `engine/CardDb.java`, `engine/Scripts.java` | The card databases read into memory; script lookup in a CardScripts checkout |
| `engine/Passcodes.java`, `resources/engine/passcodes.tsv` | Catalog passcode to engine code, for the few cards they differ on |
| `engine/PoolCoverage.java`, `pools/` | The coverage gate and the pools it checks |
| `engine/Board.java` | What one seat sees of a duel, for bots (and later the duel screen) |
| `engine/Declarable.java` | Which cards an announce-card prompt allows |
| `session/` | `LiveDuel` (a duel with its bots and log, no Spring), `DuelSessions` (duels in memory, replay, saving), `DuelSocket`, `InternalApi`, `AnswerCodec` (answer checks), `Views` (what a player is sent), `DuelTokens`, `DuelStore` |
| `bot/` | `Bot`, `Layer`, `LayeredBot`; level 0 `RandomBot` and level 1 `GenericBot`; `BotDuel` (one bot-vs-bot duel) and `Simulation` (the headless runner) |
| `src/spike/` | The spike's runners (`Spike`, `Dump`, `Memory`), kept out of the app's jar, and its decks: three finished Gauntlet decks from the dev database |
