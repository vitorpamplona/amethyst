# The classes a command loads, kept already parsed between runs: signing then starts in about two
# thirds of the time. The first command that signs or reads a relay writes them as it exits, about a
# second longer, and later ones map the file. Only for a Java that brought its own `release` file, and
# without a word when anything is in the way.
#
# The JVM trusts what it maps, so the folder must be this user's and closed to everybody else. The
# name says all the JVM checks (the jars with their times, the Java), so a file never goes stale. Each
# writer has its own file. It gets the final name once its JVM is gone and another JVM has taken it,
# which it doesn't when the writer was killed halfway.
amy_class_archive() {
    [ "${amy_version:-0}" -ge 21 ] || return 0
    ! "$cygwin" && ! "$msys" || return 0
    case " $JAVA_OPTS $AMY_OPTS $JAVA_TOOL_OPTIONS $JDK_JAVA_OPTIONS $_JAVA_OPTIONS" in
        *Archive* | *Xshare* | *SharedClass* | *AOT* | *javaagent* | *agentlib* | *agentpath* | *patch-module*) return 0 ;;
    esac
    case $(cat "$amy_release") in *[Oo]pen[Jj]9*) return 0 ;; esac

    amy_root=${XDG_CACHE_HOME:-}
    case $amy_root in /*) ;; *) amy_root=${HOME:-}/.cache ;; esac
    # What DEFAULT_JVM_OPTS or the JVM's own path lists would read as more than a path.
    case $amy_root in
        /.cache | [!/]* | *[\"\\:]* | *"
"*) return 0 ;;
    esac
    # Only a command that signs or reads a relay writes: --help or whoami would leave most classes out,
    # and a server would write only when it is stopped.
    amy_write=
    for amy_arg; do
        case $amy_arg in
            serve | subscribe | help | -h | --help) amy_write= && break ;;
            event | publish | fetch | notes | dm | profile | marmot | sync | zap) amy_write=yes ;;
        esac
    done
    amy_dir=$amy_root/amy
    if [ ! -d "$amy_dir" ]; then
        [ -n "$amy_write" ] || return 0
        # Not in the home of somebody else, as under sudo.
        amy_link=$amy_root
        [ -d "$amy_link" ] || amy_link=$(dirname "$amy_link")
        [ -O "$amy_link" ] || return 0
        (umask 077 && mkdir -p "$amy_dir") 2> /dev/null || return 0
    fi
    [ -O "$amy_dir" ] && [ ! -h "$amy_dir" ] || return 0
    case $(ls -ld "$amy_dir") in drwx------*) ;; *) return 0 ;; esac
    # Whoever may rename the folder could put another in its place.
    case $(ls -ldL "$amy_root") in d???????w[!tT]*) return 0 ;; esac

    amy_sum=$({ printf '%s\n' "$CLASSPATH" && ls -lnL "$APP_HOME/lib" && cat "$amy_release"; } 2> /dev/null | cksum) || return 0
    amy_archive=$amy_dir/classes-@VERSION@-java-$amy_java_version-${amy_sum%% *}.jsa
    if [ ! -f "$amy_archive" ]; then
        for amy_new in "$amy_archive".*; do
            [ -f "$amy_new" ] || continue
            ! kill -0 "${amy_new##*.}" 2> /dev/null || return 0
            if "$JAVACMD" -Xshare:on "-XX:SharedArchiveFile=$amy_new" -cp "$CLASSPATH" -version > /dev/null 2>&1; then
                mv -f "$amy_new" "$amy_archive" 2> /dev/null || :
            else
                rm -f "$amy_new"
            fi
        done
    fi
    if [ -f "$amy_archive" ] && [ -O "$amy_archive" ] && [ ! -h "$amy_archive" ]; then
        amy_flag=-XX:SharedArchiveFile=$amy_archive
    else
        [ -n "$amy_write" ] || return 0
        amy_flag=-XX:ArchiveClassesAtExit=$amy_archive.$$
        find "$amy_dir" -name 'classes-*' -mtime +30 -exec rm -f {} + 2> /dev/null || :
    fi
    # The JVM's log goes to stdout, into the JSON: its warnings go to stderr, those about the archive nowhere.
    amy_log="-Xlog:disable -Xlog:all=warning,cds*=off"
    [ "$amy_version" -lt 24 ] || amy_log="$amy_log,aot*=off"
    DEFAULT_JVM_OPTS="$DEFAULT_JVM_OPTS $amy_log:stderr \"$amy_flag\""
}
amy_class_archive "$@"
