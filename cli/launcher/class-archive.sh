# ---- Class archive (AppCDS): amy starts and loads its classes about twice as fast with one. ----
# Spliced by cli/build.gradle.kts into both POSIX launchers, right before they `exec` java with "$@".
# They set AMY_CDS_JAVA (the java command), AMY_CDS_HOME (what holds lib/) and AMY_CDS_CP (the class path).
#
# The first run finds no archive, so it starts a second, detached java that makes one while the command
# itself runs as always; later runs use it. It is named after the java binary and the jars, so another
# JDK or an upgrade makes its own, and it only ever appears whole. It lives beside lib/, or in the
# user's cache directory when that is not writable. AMY_CDS=off turns all of this off. Nothing here may
# print, fail the command or change its exit code.
amy_cds_find() {
    AMY_CDS_ARCHIVE=
    [ "${AMY_CDS-}" != off ] || return 0
    amy_cds_java=$AMY_CDS_JAVA
    case $amy_cds_java in */*) ;; *) amy_cds_java=$(command -v "$amy_cds_java") || return 0 ;; esac
    # Sizes and dates of the java binary and of every jar. Not the "total" line: the blocks a file takes
    # still change after it was written.
    amy_cds_key=$(TZ=UTC LC_ALL=C ls -lnL "$amy_cds_java" "$AMY_CDS_HOME/lib" 2>/dev/null | grep -v "^total" | cksum) || return 0
    amy_cds_key=${amy_cds_key%% *}
    if [ -w "$AMY_CDS_HOME" ]; then
        amy_cds_dir=$AMY_CDS_HOME/cds
    elif [ -n "${XDG_CACHE_HOME-}${HOME-}" ]; then
        amy_cds_dir=${XDG_CACHE_HOME:-$HOME/.cache}/amy/cds
    else
        return 0
    fi
    if [ -r "$amy_cds_dir/$amy_cds_key.jsa" ]; then
        AMY_CDS_ARCHIVE=$amy_cds_dir/$amy_cds_key.jsa
        return 0
    fi
    mkdir -p "$amy_cds_dir" 2>/dev/null || return 0
    # A java that can't make one is not asked again for a week.
    [ -z "$(find "$amy_cds_dir/$amy_cds_key.failed" -prune -mtime -7 2>/dev/null)" ] || return 0
    # Without the caller's descriptors, or a lock or pipe on one would outlive the command.
    amy_cds_make </dev/null >/dev/null 2>&1 3>&- 4>&- 5>&- 6>&- 7>&- 8>&- 9>&- &
}

amy_cds_make() {
    amy_cds_work=$amy_cds_dir/$amy_cds_key.making
    # One maker at a time; the leftovers of one that was killed go after ten minutes.
    if [ -n "$(find "$amy_cds_work" -prune -mmin +10)" ]; then rm -rf "$amy_cds_work"; fi
    mkdir "$amy_cds_work" || return 0
    # Archives of older versions, and of a JDK that is gone.
    find "$amy_cds_dir" -name '*.jsa' -mtime +30 -exec rm -f {} +
    unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS AMY_STORE AMY_PASSPHRASE AMY_ALLOW_HOSTS
    # Its own empty home, no network: the run only exists to load classes.
    HOME=$amy_cds_work AMY_LOCAL_ONLY=1 AMY_BOOTSTRAP_RELAYS=ws://127.0.0.1:1 \
        nice "$amy_cds_java" -XX:ArchiveClassesAtExit="$amy_cds_work/amy.jsa" -Djava.awt.headless=true \
        -Duser.home="$amy_cds_work" -Djava.util.prefs.userRoot="$amy_cds_work" -Damy.home="$amy_cds_work" -Damy.warmup=true \
        -cp "$AMY_CDS_CP" com.vitorpamplona.amethyst.cli.MainKt || :
    if [ -s "$amy_cds_work/amy.jsa" ]; then
        mv -f "$amy_cds_work/amy.jsa" "$amy_cds_dir/$amy_cds_key.jsa"
        rm -f "$amy_cds_dir/$amy_cds_key.failed"
    else
        : >"$amy_cds_dir/$amy_cds_key.failed"
    fi
    rm -rf "$amy_cds_work"
}

amy_cds_find
if [ -n "$AMY_CDS_ARCHIVE" ]; then
    # First, so that JAVA_OPTS wins. An archive java can't use is ignored; the JVM's own warnings about
    # that would go to stdout, into the command's output, so only its errors are kept, on stderr.
    set -- -XX:SharedArchiveFile="$AMY_CDS_ARCHIVE" -Xshare:auto -Xlog:disable -Xlog:all=error:stderr "$@"
fi
