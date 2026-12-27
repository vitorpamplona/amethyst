#!/usr/bin/env bash
# Puts an AOT cache into amy's release image: the classes the common commands load, already linked,
# with the JIT's profiles of them. `amy event` then starts in about half the time. The desktop app
# does the same (desktopApp/build.gradle.kts, "The trained AOT cache").
#
# The JVM takes a cache only with the runtime, the jar order and the jars it was trained on, each with
# the size and modification time it had. So this stamps the jars to time 0, which tar and rpm keep, and
# must run after anything that rewrites them. A cache that doesn't fit is skipped without a word:
# the last step starts the image's own launcher with -XX:AOTMode=on, which fails instead.
#
# Usage: train-amy-aot-cache.sh <image dir (bin/ lib/ runtime/)>
set -euo pipefail

[[ $# -eq 1 && -x "$1/runtime/bin/java" && -x "$1/bin/amy" ]] || { echo "usage: $0 <amy image dir>" >&2; exit 1; }
image="$(cd "$1" && pwd -P)"
lib="$image/lib"
work="$(mktemp -d)"
trap 'rm -rf "${work:?}"' EXIT

# The options of whoever runs the build would go into the cache, or stop the JVM from taking it.
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS JDK_JAVA_OPTIONS
# A throwaway home, no network but this machine's own, and UTF-8 arguments.
mkdir "$work/home"
export HOME="$work/home" AMY_LOCAL_ONLY=1 LC_ALL=C.UTF-8

rm -f "$lib/amy.aot"
find "$lib" -maxdepth 1 -name '*.jar' -exec touch -t 197001010000.00 {} +

# As the launcher orders them: amy's own jar, then the rest by name.
main_jars=("$lib"/cli-*.jar)
[[ ${#main_jars[@]} -eq 1 && -f "${main_jars[0]}" ]] || { echo "error: expected one cli-*.jar in $lib" >&2; exit 1; }
classpath="${main_jars[0]}"
while IFS= read -r jar; do
    [[ "$lib/$jar" == "${main_jars[0]}" ]] || classpath="$classpath:$lib/$jar"
done < <(cd "$lib" && printf '%s\n' *.jar | LC_ALL=C sort)

run() {
    "$image/runtime/bin/java" -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED \
        --sun-misc-unsafe-memory-access=allow -XX:+ExitOnOutOfMemoryError -XX:+DisplayVMOutputToStderr \
        -XX:+UnlockDiagnosticVMOptions -XX:-AOTAdapterCaching -XX:-AOTStubCaching \
        "-Damy.native.dir=$lib/native" "$@" -cp "$classpath" com.vitorpamplona.amethyst.cli.AotTrainingKt > "$work/log" 2>&1 ||
        { echo "error: amy's AOT training failed:" >&2; tail -40 "$work/log" >&2; exit 1; }
}
run -XX:AOTMode=record "-XX:AOTConfiguration=$work/amy.aotconf"
run -XX:AOTMode=create "-XX:AOTConfiguration=$work/amy.aotconf" "-XX:AOTCache=$lib/amy.aot"
[[ -s "$lib/amy.aot" ]] || { echo "error: no AOT cache at $lib/amy.aot" >&2; exit 1; }

"$(dirname "${BASH_SOURCE[0]}")/check-amy-aot-cache.sh" "$image/bin/amy"
echo "AOT cache: $lib/amy.aot ($(($(wc -c < "$lib/amy.aot") / 1048576)) MB)"
