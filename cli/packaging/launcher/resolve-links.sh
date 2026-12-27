# Where this script really is: $0 may be a symlink on the PATH, or a chain of them. Plain
# `readlink`, since older macOS versions have no `readlink -f`.
self=$0
while [ -h "$self" ]; do
    link=$(readlink "$self") || exit 1
    case $link in
        /*) self=$link ;;
        *) self=$(dirname "$self")/$link ;;
    esac
done
