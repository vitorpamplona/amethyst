# From JDK 24 the JVM prints a sun.misc.Unsafe warning on stderr, where --json promises one JSON
# object. The flag against it is newer than JDK 21, which refuses to start with it, so ask the
# `release` file beside the java found above; no such file means no flag.
amy_java=$(command -v "$JAVACMD") || amy_java=$JAVACMD
while [ -h "$amy_java" ]; do
    amy_link=$(readlink "$amy_java") || break
    case $amy_link in
        /*) amy_java=$amy_link ;;
        *) amy_java=$(dirname "$amy_java")/$amy_link ;;
    esac
done
amy_version=
amy_release=$(dirname "$(dirname "$amy_java")")/release
if [ -r "$amy_release" ]; then
    while IFS= read -r amy_line; do
        case $amy_line in
            JAVA_VERSION=\"*)
                amy_java_version=${amy_line#JAVA_VERSION=\"}
                amy_java_version=${amy_java_version%%[!0-9A-Za-z._+-]*}
                amy_version=${amy_java_version%%[!0-9]*}
                if [ "${amy_version:-0}" -ge 24 ]; then
                    DEFAULT_JVM_OPTS="$DEFAULT_JVM_OPTS --sun-misc-unsafe-memory-access=allow"
                fi
                ;;
        esac
    done < "$amy_release"
fi
