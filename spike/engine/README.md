# Duel engine spike (YGO-105)

Throwaway proof that the EDOPro core runs from Java 25 through FFM. Results and the decision are in
[docs/duel-sim-plan.md](../../docs/duel-sim-plan.md#engine-spike-results-ygo-105). YGO-106 turns this into the
`duel-service` subproject; until then it's a standalone Gradle build, outside the app and CI.

## Run it

From this folder (needs a C++17 compiler, git and Docker only for the Linux check):

1. `./fetch-vendor.sh`: the core, CardScripts and BabelCDB at pinned commits, into `vendor/` (gitignored)
2. `./build-core.sh`: builds `build/libocgcore.dylib` (or `.so` on Linux) with the compiler alone, about 10 s
3. `../../backend/gradlew run --args="200 decks/pool-tcg-2008-03-01.tsv 500"`: coverage of the pool, a determinism
   check, 200 duels between the Gauntlet decks in `decks/`, then 500 duels with random decks from the pool

Linux x64, as Railway runs it:

```sh
docker run --rm --platform linux/amd64 -v "$PWD":/spike -e OUT=/spike/build-linux -e CXX=g++ eclipse-temurin:25-jdk \
  bash -c 'apt-get update -qq && apt-get install -y -qq g++ && /spike/build-core.sh'
cp "$(find ~/.gradle/caches -name 'sqlite-jdbc-3.50.3.0.jar' | head -1)" build-linux/
docker run --rm --platform linux/amd64 -v "$PWD":/spike -w /spike eclipse-temurin:25-jdk \
  java --enable-native-access=ALL-UNNAMED -Docg.lib=build-linux/libocgcore.so \
  -cp build/classes/java/main:build-linux/sqlite-jdbc-3.50.3.0.jar com.ygoleague.duelspike.Spike 200
```

`Dump` prints the raw messages of a duel's first steps, for debugging the protocol.

## What's here

| File | What |
|---|---|
| `build-core.sh` | The core and its Lua 5.4 as one shared library, same flags as the core's `meson.build`; no premake |
| `Ocg.java` | Hand-written FFM binding: 13 functions, 6 structs (no jextract) |
| `Duel.java` | One duel: options, callbacks for card data and scripts, adding decks, process / messages / respond |
| `CardDb.java`, `Scripts.java` | `cards.cdb` read into memory; script lookup in a CardScripts checkout |
| `RandomPlayer.java`, `Declarable.java` | Bot level 0: a legal random answer to each of the 21 prompt types |
| `Spike.java` | The runs above |
| `decks/` | Three finished Gauntlet decks from the dev database, and the TCG pool up to 2008-03-01 from the catalog |
