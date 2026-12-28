#!/bin/sh
# amy launcher: runs amy on the Java runtime bundled beside it, so no system Java is needed.
# Built from cli/packaging/launcher/ by :cli:amyImage, which fills in the @...@ lines.
@RESOLVE_LINKS@
DIR=$(cd "$(dirname "$self")/.." && pwd -P) || exit 1

@UTF8_LOCALE@

# The jars in the one order the AOT cache was trained with; "lib/*" would give the order of the
# directory, which differs from machine to machine.
CLASSPATH=
for jar in @JARS@; do
    CLASSPATH=$CLASSPATH${CLASSPATH:+:}$DIR/lib/$jar
done

set -- -cp "$CLASSPATH" @MAIN_CLASS@ "$@"
# The classes of the common commands, already loaded and linked (scripts/train-amy-aot-cache.sh).
# A cache that doesn't fit this machine costs only the time it saves, so its messages are off.
if [ -f "$DIR/lib/amy.aot" ]; then
    set -- @AOT_OPTIONS@ "-XX:AOTCache=$DIR/lib/amy.aot" "$@"
fi
exec "$DIR/runtime/bin/java" @JVM_OPTIONS@ "-Damy.native.dir=$DIR/lib/native" "$@"
