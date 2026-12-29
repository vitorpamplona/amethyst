# Java decodes the command line with the charset of the locale it starts in, before any -D flag
# counts. In a C or POSIX locale (cron, small containers, ssh without LANG) that is ASCII, so every
# byte of an accented letter or an emoji becomes U+FFFD, and amy would sign the damaged text. LC_ALL,
# LC_CTYPE and LANG name the locale, in that order. `locale charmap` answers for one that is named
# but not installed, which the C library quietly replaces with C.
amy_locale=${LC_ALL:-${LC_CTYPE:-${LANG:-}}}
case $amy_locale in
    '' | C | POSIX) amy_locale=ascii ;;
    *)
        case $(locale charmap 2> /dev/null) in
            ANSI_X3.4-1968 | US-ASCII) amy_locale=ascii ;;
        esac
        ;;
esac
if [ "$amy_locale" = ascii ]; then
    LC_ALL=C.UTF-8
    export LC_ALL
fi
unset amy_locale
