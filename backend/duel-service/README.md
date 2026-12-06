# Duel service

The duel engine's own Spring Boot app (YGO-106), next to the league app in the same Gradle build. Plan and decisions:
[docs/duel-sim-plan.md](../../docs/duel-sim-plan.md). For now it's the app with a health check (port 8090) plus the
engine binding from the YGO-105 spike; the engine host comes in YGO-108, sessions and its Railway service in YGO-110.

Run it: `./gradlew :duel-service:bootRun` from `backend/`. Its tests run with the rest (`./gradlew test`).

## The native core

Needs git and a C++17 compiler (clang++ on a Mac, g++ on Linux). From `backend/`:

- `./gradlew :duel-service:buildEngineCore`: fetches the core, CardScripts and BabelCDB at the commits pinned in
  `fetch-vendor.sh` into `vendor/` (gitignored; BabelCDB has no licence, so never commit it), then builds
  `build/native/libocgcore.dylib` (or `.so`) with the compiler alone, about 10 s. Both steps skip when already done.
- `./gradlew :duel-service:checkEngineCoverage`: the coverage gate. Every card of every pool in `pools/` must have
  engine data, a script (or be a Normal Monster) and load with no Lua error; it exits 1 and lists the cards otherwise.
  CI runs it on Linux x64 and macOS arm64 (the Duel engine job).

Duels load `cards.cdb` and then `cards-unofficial.cdb`, which has the World Championship prize cards our TCG pools
include (Ulevo, Meteo the Matchless, …), with their scripts from CardScripts' `unofficial/`.

**Pools.** `pools/*.tsv` are the card pools duels must support, one card per line (catalog passcode, frame type,
name), from the league's catalog. To add one, e.g. a later cutoff, from the repo root with the dev database up:

```sh
docker compose exec -T db psql -U ygoleague -At -F $'\t' -c "select passcodes[1], frame_type, name from card
  where tcg_date <= '2008-03-01' and card_type <> 'Token' order by name" > backend/duel-service/pools/tcg-2008-03-01.tsv
```

then run `checkEngineCoverage`. A card it reports with no engine data is usually a prize or promo card that
YGOPRODeck numbers differently from BabelCDB: map it in `src/main/resources/engine/passcodes.tsv`.

**Bumping a pin** (a newer core, more scripts): change the commit in `fetch-vendor.sh`, then run
`checkEngineCoverage` and the spike below; a new core API version may need changes in `Ocg.java`.

## The spike runs

From `backend/`: `./gradlew :duel-service:engineSpike --args="200 pools/tcg-2008-03-01.tsv 500"`:
coverage of the pool, a determinism check, 200 duels between the Gauntlet decks in `src/spike/decks/`, then 500 duels
with random decks from the pool. `./gradlew :duel-service:engineDump` prints the raw messages of a duel's first steps,
for debugging the protocol.

Linux x64, as Railway runs it (from this folder, after `../gradlew :duel-service:spikeClasses`):

```sh
docker run --rm --platform linux/amd64 -v "$PWD":/svc -e OUT=/svc/build-linux ubuntu:24.04 \
  bash -c 'apt-get update -qq && apt-get install -y -qq g++ && /svc/build-core.sh'
cp "$(find ~/.gradle/caches -name 'sqlite-jdbc-3.50.3.0.jar' | head -1)" build-linux/
docker run --rm --platform linux/amd64 -v "$PWD":/svc -w /svc eclipse-temurin:25-jdk \
  java --enable-native-access=ALL-UNNAMED -Docg.lib=build-linux/libocgcore.so \
  -cp build/classes/java/main:build/resources/main:build/classes/java/spike:build-linux/sqlite-jdbc-3.50.3.0.jar \
  com.ygoleague.duel.engine.Spike 200
```

## What's here

| File | What |
|---|---|
| `fetch-vendor.sh` | The pinned commits of the core, CardScripts and BabelCDB |
| `build-core.sh` | The core and its Lua 5.4 as one shared library, same flags as the core's `meson.build`; no premake |
| `engine/Ocg.java` | Hand-written FFM binding: 13 functions, 6 structs (no jextract) |
| `engine/Duel.java` | One duel: options, callbacks for card data and scripts, adding decks, process / messages / respond |
| `engine/CardDb.java`, `engine/Scripts.java` | The card databases read into memory; script lookup in a CardScripts checkout |
| `engine/Passcodes.java`, `resources/engine/passcodes.tsv` | Catalog passcode to engine code, for the few cards they differ on |
| `engine/PoolCoverage.java`, `pools/` | The coverage gate and the pools it checks |
| `engine/RandomPlayer.java`, `engine/Declarable.java` | Bot level 0: a legal random answer to each of the 21 prompt types |
| `src/spike/` | The spike's runners (`Spike`, `Dump`), kept out of the app's jar, and its decks: three finished Gauntlet decks from the dev database |
