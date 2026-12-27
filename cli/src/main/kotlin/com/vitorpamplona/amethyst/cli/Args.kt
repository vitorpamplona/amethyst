/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.cli

/**
 * Minimal argv parser. Splits flags (--key value or --key=value) from positional args.
 * Boolean flags are the ones in [BOOLEAN_FLAGS] or the command's own set; any other flag takes the
 * next token unless that one starts with "--" or is absent.
 *
 * A literal `--` token ends flag parsing: every later token is positional even if
 * it starts with `--` (the same escape hatch getopt-style tools offer, so
 * `amy notes post -- "--good morning"` posts the literal text).
 *
 * Every accessor records the flag names a command supports; [rejectUnknown] then
 * turns any leftover `--typo` into a `bad_args` failure instead of a silent no-op.
 */
class Args(
    argv: Array<String>,
    /**
     * Flags this command knows take no value, on top of [BOOLEAN_FLAGS], which are boolean in
     * every command: one never swallows the token after it, so `--paused weekly` is the flag and
     * then the positional `weekly`, and `--paused=x` is a `bad_args` when read ([bool]). Name one
     * here only when another command gives the same name a value.
     */
    private val booleanFlags: Set<String> = emptySet(),
    /** Flags this command knows need a value: given bare (`--key-file` and nothing after), [flag] fails. */
    private val valueFlags: Set<String> = emptySet(),
) {
    val flags: Map<String, String>
    val booleans: Set<String>
    val positional: List<String>

    /** Flags given more than once; [flags] and [booleans] keep only the last. See [rejectRepeated]. */
    val repeated: Set<String>

    /** Flag names a command declared support for by reading them. */
    private val consumed = mutableSetOf<String>()

    private fun takesNoValue(name: String) = name in booleanFlags || (name in BOOLEAN_FLAGS && name !in valueFlags)

    init {
        val f = mutableMapOf<String, String>()
        val b = mutableSetOf<String>()
        val p = mutableListOf<String>()
        val r = mutableSetOf<String>()
        var i = 0
        var flagsEnded = false
        while (i < argv.size) {
            val a = argv[i]
            if (!flagsEnded && a == "--") {
                flagsEnded = true
                i++
            } else if (!flagsEnded && a.startsWith("--")) {
                val eq = a.indexOf('=')
                if (eq >= 0) {
                    val key = a.substring(2, eq)
                    if (key in f || key in b) r.add(key)
                    f[key] = a.substring(eq + 1)
                    i++
                } else {
                    val key = a.substring(2)
                    if (key in f || key in b) r.add(key)
                    val next = argv.getOrNull(i + 1)
                    if (next == null || next.startsWith("--") || takesNoValue(key)) {
                        b.add(key)
                        i++
                    } else {
                        f[key] = next
                        i += 2
                    }
                }
            } else {
                p.add(a)
                i++
            }
        }
        flags = f
        booleans = b
        positional = p
        repeated = r
    }

    /** True when the caller asked for help (`--help`, or `-h` slipping in as a positional). */
    val help: Boolean get() = "help" in booleans || positional.firstOrNull() == "-h"

    fun flag(
        name: String,
        default: String? = null,
    ): String? {
        consumed.add(name)
        // Never echoes what followed: it may be a secret in the wrong place.
        require(name !in valueFlags || name !in booleans) { "--$name needs a value" }
        return flags[name] ?: default
    }

    /**
     * [flag] for one that means nothing bare: `--relay` followed by nothing (an unset shell
     * variable) would otherwise read as absent, and the command would go to its default relays.
     */
    fun valueFlag(name: String): String? {
        consumed.add(name)
        require(name !in booleans) { "--$name needs a value" }
        return flags[name]
    }

    fun intFlag(
        name: String,
        default: Int,
    ): Int {
        val raw = valueFlag(name) ?: return default
        return raw.toIntOrNull()
            ?: throw IllegalArgumentException("--$name expects a number, got '$raw'")
    }

    fun longFlag(
        name: String,
        default: Long,
    ): Long {
        val raw = valueFlag(name) ?: return default
        return raw.toLongOrNull()
            ?: throw IllegalArgumentException("--$name expects a number, got '$raw'")
    }

    /** Read `--timeout` (seconds) and return milliseconds; non-numeric input is bad_args. */
    fun timeoutMs(defaultSecs: Long): Long = longFlag("timeout", defaultSecs) * 1000

    /** Like [timeoutMs] but with no default: null when `--timeout` is absent; non-numeric input is bad_args. */
    fun timeoutMsOrNull(): Long? {
        val raw = valueFlag("timeout") ?: return null
        val secs =
            raw.toLongOrNull()
                ?: throw IllegalArgumentException("--timeout expects a number, got '$raw'")
        return secs * 1000
    }

    fun requireFlag(name: String): String {
        consumed.add(name)
        return flags[name]
            ?: throw IllegalArgumentException("missing required flag: --$name")
    }

    fun bool(name: String): Boolean {
        consumed.add(name)
        // `--key-stdin=x`: a flag that takes no value was given one. Not echoed (it may be a secret).
        // Refused whatever the flag: read as absent, `--private=true` would publish in the open.
        require(name !in flags) { "--$name takes no value" }
        return name in booleans
    }

    /**
     * Fail with `bad_args` (exit 2) when argv carried a flag no accessor asked
     * about — the difference between `--limt 5` silently no-oping and the user
     * learning about the typo. Call after every supported flag has been read
     * (a conditional read still counts: `flag()`/`bool()` record the name even
     * when the flag is absent). Commands that forward arbitrary flags simply
     * don't call this.
     */
    fun rejectUnknown(vararg alsoAllowed: String) {
        val known = consumed + alsoAllowed + setOf("help")
        val unknown = (flags.keys + booleans).filterNot { it in known }
        require(unknown.isEmpty()) {
            "unknown flag${if (unknown.size > 1) "s" else ""}: ${unknown.joinToString(", ") { "--$it" }}"
        }
    }

    /**
     * Fail with `bad_args` (exit 2) when a flag was given more than once. Without it the last one
     * wins silently, which narrows a query without a word (`--kind 1 --kind 7` asks for kind 7
     * alone). Opt-in per command: a comma-separated list is the way to give several values.
     */
    fun rejectRepeated() {
        require(repeated.isEmpty()) {
            "flag${if (repeated.size > 1) "s" else ""} given more than once: ${repeated.joinToString(", ") { "--$it" }} (give several values comma-separated)"
        }
    }

    /**
     * Fail with `bad_args` (exit 2) when more than [max] positionals were given: without it a
     * stray word is dropped silently (`add SET free btc` would add only `free`). Opt-in per command.
     */
    fun rejectExtraPositionals(max: Int) {
        require(positional.size <= max) { "unexpected argument${if (positional.size - max > 1) "s" else ""}: ${positional.drop(max).joinToString(" ")} (quote a value with spaces; give several values comma-separated)" }
    }

    fun positional(
        index: Int,
        name: String,
    ): String =
        positional.getOrNull(index)
            ?: throw IllegalArgumentException("missing positional arg: $name")

    fun positionalOrNull(index: Int): String? = positional.getOrNull(index)

    companion object {
        /**
         * The flags that take no value in every command that has them. `ArgsBooleanFlagsTest` reads
         * the sources and fails when a `bool("x")` is missing here, or when one listed here is read
         * as a value somewhere: that name is ambiguous and each command declares it instead.
         */
        val BOOLEAN_FLAGS: Set<String> =
            setOf(
                "accept-from-channel",
                "accept-policy",
                "activity",
                "add-all",
                "again",
                "all",
                "all-servers",
                "all-coordinators",
                "allow-fallback",
                "anon",
                "anonymous",
                "any-key",
                "applied",
                "archived",
                "as-self",
                "assigned",
                "auth",
                "block",
                "await",
                "broadcast",
                "buzz",
                "calendars",
                "channel-sessions",
                "check",
                "check-nip05",
                "claim-untargeted",
                "clear",
                "closed",
                "collaborative",
                "complete",
                "counts",
                "default",
                "defaults",
                "delete-blobs",
                "dev-transport-self",
                "diagnose",
                "down",
                "draft",
                "drop-attachments",
                "drop-v2",
                "dry-run",
                "everywhere",
                "examples",
                "existing",
                "explicit",
                "follow",
                "following",
                "follows",
                "force",
                "forum",
                "from-link",
                "full",
                "global",
                "hand",
                "health",
                "help",
                "hidden",
                "hide-violations",
                "ids",
                "include-hidden",
                "include-history",
                "include-muted",
                "include-violations",
                "interactive",
                "keep-events",
                "keep-metadata",
                "keep-old",
                "key-stdin",
                "known",
                "last-resort",
                "lift",
                "legacy",
                "listing",
                "local",
                "locked",
                "membership",
                "long",
                "media",
                "messages",
                "logs",
                "mark-read",
                "mine",
                "mirror",
                "missing",
                "multiple",
                "muted",
                "my-turn",
                "negentropy",
                "name-only",
                "needs-you",
                "new",
                "nip04",
                "no-aggregators",
                "no-backdate",
                "no-collaborative",
                "no-complete",
                "no-explicit",
                "no-client-tag",
                "no-fetch",
                "no-join",
                "no-key",
                "no-locked",
                "no-notify",
                "no-preconnect",
                "no-probe",
                "no-progress",
                "no-reachability-cache",
                "no-search",
                "no-state",
                "no-sync-deletions",
                "no-verify",
                "non-zaps",
                "nonzap",
                "nostrconnect",
                "offer-draw",
                "offline",
                "once",
                "online",
                "onstage",
                "open",
                "optional-auth",
                "orphans",
                "or-fetch",
                "paginate",
                "paths",
                "parts",
                "paused",
                "pending",
                "personal-fork",
                "plain",
                "poll-multi",
                "poll-zap",
                "print",
                "private",
                "privatize",
                "public",
                "publish",
                "published",
                "publishing",
                "raw",
                "read-only",
                "redownload",
                "refresh",
                "rejoin",
                "remove-dead",
                "removed",
                "replace",
                "resume",
                "reveal",
                "requests",
                "restricted",
                "revoke",
                "roles-v2",
                "root-revision",
                "send-lists",
                "shared",
                "short",
                "seen-on",
                "series",
                "stat",
                "scrub",
                "strict",
                "subscribe",
                "sync",
                "teleport",
                "thread",
                "thread-sessions",
                "typing",
                "unchecked",
                "unencrypted",
                "unmuted",
                "unread",
                "undo",
                "unmuted",
                "unrestricted",
                "unpaid",
                "up",
                "upcoming",
                "update",
                "theirs",
                "verify",
                "visible",
                "with-edits",
                "worn",
                "yes",
                "zaps-only",
            )
    }
}
