#!/usr/bin/env bash
# Builds the EDOPro core (vendor/ygopro-core) as a shared library (./gradlew buildEngineCore) with no build tool but the compiler,
# the same steps as its meson.build: Lua compiled as C++ with luaconf-customize.h prepended.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
core="$here/vendor/ygopro-core"
out="${OUT:-$here/build/native}"; obj="$out/obj"; mkdir -p "$obj/lua" "$obj/core"
CXX="${CXX:-$([ "$(uname -s)" = Darwin ] && echo clang++ || echo g++)}"   # what the spike verified
case "$(uname -s)" in Darwin) lib=libocgcore.dylib; shared="-dynamiclib -install_name @rpath/$lib"; extra="-D_LIBCPP_NO_EXCEPTIONS" ;;
                     *)      lib=libocgcore.so;    shared="-shared -Wl,--no-undefined"; extra="" ;; esac
flags="-std=c++17 -O2 -fPIC -fno-rtti -DNDEBUG"
pids=()
for f in lapi lauxlib lbaselib lcode lctype ldebug ldo ldump lfunc lgc liolib llex lmathlib lmem lobject lopcodes \
         lparser lstate lstring lstrlib ltable ltablib ltm lundump lvm lzio; do
  ( cat "$core/lua/luaconf-customize.h" "$core/lua/src/$f.c" > "$obj/lua/$f.cpp"
    $CXX $flags -w -I"$core/lua/src" -c "$obj/lua/$f.cpp" -o "$obj/lua/$f.o" ) & pids+=($!)
done
for f in card duel effect field interpreter libcard libdebug libduel libeffect libgroup ocgapi operations playerop \
         processor processor_visit scriptlib; do
  $CXX $flags $extra -DOCGCORE_EXPORT_FUNCTIONS -fvisibility=hidden -Wno-unused-parameter -I"$core/lua/src" \
       -c "$core/$f.cpp" -o "$obj/core/$f.o" & pids+=($!)
done
for p in "${pids[@]}"; do wait "$p"; done
$CXX $shared -o "$out/$lib" "$obj"/core/*.o "$obj"/lua/*.o
echo "built $out/$lib"
