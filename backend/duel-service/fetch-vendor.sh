#!/usr/bin/env bash
# Fetches the engine, card scripts and card databases at pinned commits into vendor/ (./gradlew fetchEngineSources).
# Not vendored in git: BabelCDB has no licence file (see docs/duel-sim-plan.md, "Engine spike results").
# Bumping a pin: change the commit here, then run checkEngineCoverage; a new core may need Ocg.java changes.
set -euo pipefail
cd "$(dirname "$0")"; mkdir -p vendor; cd vendor
pin() {   # repo, commit
  local dir; dir="$(basename "$1")"
  [ -d "$dir/.git" ] || git clone -q --filter=blob:none --no-checkout "https://github.com/$1.git" "$dir"
  [ "$(git -C "$dir" rev-parse -q --verify HEAD || true)" = "$2" ] && return   # already there: no network
  git -C "$dir" fetch -q --depth 1 origin "$2" && git -C "$dir" checkout -q "$2"
}
pin edo9300/ygopro-core e7f3e9b461c09c1aca63a291883bb33ac21d6f58   # core API 11.0
git -C ygopro-core submodule update -q --init --depth 1             # Lua 5.4 (lua/src)
pin ProjectIgnis/CardScripts 8071a13edfefa20069e61a01154a6e63e73c574f
pin ProjectIgnis/BabelCDB 3db6346d0e56aca4b3b9e123b625710e7423357d
echo "vendor/ ready"
