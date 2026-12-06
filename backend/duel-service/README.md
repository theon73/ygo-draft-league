# Duel service

The duel engine's own Spring Boot app (YGO-106), next to the league app in the same Gradle build. Plan and decisions:
[docs/duel-sim-plan.md](../../docs/duel-sim-plan.md). For now it's the app with a health check (port 8090) plus the
engine binding from the YGO-105 spike; the engine host comes in YGO-108, sessions and its Railway service in YGO-110.

Run it: `./gradlew :duel-service:bootRun` from `backend/`. Its tests run with the rest (`./gradlew test`).

## The native core

Needs a C++17 compiler and git. From this folder:

1. `./fetch-vendor.sh`: the core, CardScripts and BabelCDB at pinned commits, into `vendor/` (gitignored; BabelCDB has
   no licence, so never commit it)
2. `./build-core.sh`: builds `build/native/libocgcore.dylib` (or `.so` on Linux) with the compiler alone, about 10 s

YGO-107 moves both into the build and CI.

## The spike runs

From `backend/`: `./gradlew :duel-service:engineSpike --args="200 src/spike/decks/pool-tcg-2008-03-01.tsv 500"`:
coverage of the pool, a determinism check, 200 duels between the Gauntlet decks in `src/spike/decks/`, then 500 duels
with random decks from the pool. `./gradlew :duel-service:engineDump` prints the raw messages of a duel's first steps,
for debugging the protocol.

Linux x64, as Railway runs it (from this folder, after `../gradlew :duel-service:spikeClasses`):

```sh
docker run --rm --platform linux/amd64 -v "$PWD":/svc -e OUT=/svc/build-linux -e CXX=g++ eclipse-temurin:25-jdk \
  bash -c 'apt-get update -qq && apt-get install -y -qq g++ && /svc/build-core.sh'
cp "$(find ~/.gradle/caches -name 'sqlite-jdbc-3.50.3.0.jar' | head -1)" build-linux/
docker run --rm --platform linux/amd64 -v "$PWD":/svc -w /svc eclipse-temurin:25-jdk \
  java --enable-native-access=ALL-UNNAMED -Docg.lib=build-linux/libocgcore.so \
  -cp build/classes/java/main:build/classes/java/spike:build-linux/sqlite-jdbc-3.50.3.0.jar \
  com.ygoleague.duel.engine.Spike 200
```

## What's here

| File | What |
|---|---|
| `build-core.sh` | The core and its Lua 5.4 as one shared library, same flags as the core's `meson.build`; no premake |
| `engine/Ocg.java` | Hand-written FFM binding: 13 functions, 6 structs (no jextract) |
| `engine/Duel.java` | One duel: options, callbacks for card data and scripts, adding decks, process / messages / respond |
| `engine/CardDb.java`, `engine/Scripts.java` | `cards.cdb` read into memory; script lookup in a CardScripts checkout |
| `engine/RandomPlayer.java`, `engine/Declarable.java` | Bot level 0: a legal random answer to each of the 21 prompt types |
| `src/spike/` | The spike's runners (`Spike`, `Dump`), kept out of the app's jar, and its decks: three finished Gauntlet decks from the dev database and the TCG pool up to 2008-03-01 |
