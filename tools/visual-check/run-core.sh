#!/usr/bin/env bash
# Isolated compilation of specific visual/time model sources. Never invokes a game-client task.
set -euo pipefail
cd -- "$(dirname -- "$0")/../.."
compiler_cp="${KOTLIN_COMPILER_CLASSPATH:-$(cat build/music-worldlyrics/compiler-classpath)}"
stdlib=
while IFS= read -r piece; do
    if [[ $(basename -- "$piece") =~ ^kotlin-stdlib-[0-9].*\.jar$ ]]; then stdlib="$piece"; break; fi
done < <(printf '%s\n' "$compiler_cp" | tr ':' '\n')
test -f "$stdlib"
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
code="src/main/kotlin/net/ccbluex/liquidbounce"
case "${1:-music}" in
    music)
        sources=("$code/features/music/lyrics/LrcParser.kt"
                 "$code/features/music/lyrics/YrcParser.kt"
                 "$code/features/music/lyrics/LyricsEngine.kt"
                 "$code/features/music/lyrics/ScreenLyrics.kt"
                 tools/visual-check/ScreenLyricsChecks.kt)
        entry=net.ccbluex.liquidbounce.features.music.lyrics.ScreenLyricsChecksKt
        ;;
    *) printf 'Select music.\n' >&2; exit 2 ;;
esac
java -XX:ActiveProcessorCount=2 -cp "$compiler_cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "$stdlib" -jvm-target 25 -d "$out" "${sources[@]}"
java -cp "$out:$stdlib" "$entry" "${@:2}"
