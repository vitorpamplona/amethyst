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
 * What [Args] and [GlobalArgs] must know about a flag name before a command reads it: at parse time
 * nothing else says whether `--name TEXT` is one argument or two. `ArgSourcesTest` compares these sets
 * with the accessors used in the sources, so a new name that belongs here fails the build until added.
 */
object ArgNames {
    /** Names every verb reads with [Args.bool]: they never take the token after them. */
    val BOOLEANS: Set<String> =
        setOf(
            "accept-from-channel",
            "accept-policy",
            "accept-unverified",
            "all",
            "all-kinds",
            "allow-fallback",
            "anon",
            "any-key",
            "any-repo",
            "applied",
            "as-self",
            "assigned",
            "auth",
            "broadcast",
            "buzz",
            "check",
            "claim-untargeted",
            "clear",
            "closed",
            "complete",
            "default",
            "dev-transport-self",
            "diagnose",
            "down",
            "draft",
            "drop-v2",
            "dry-run",
            "eager-auth",
            "envelope",
            "existing",
            "explicit",
            "follow",
            "following",
            "force",
            "force-sign",
            "forum",
            "from-link",
            "full",
            "hand",
            "help",
            "hidden",
            "ids",
            "ids-only",
            "include-history",
            "interactive",
            "keep-events",
            "keep-metadata",
            "key-stdin",
            "last-resort",
            "legacy",
            "listing",
            "livekit",
            "locked",
            "log",
            "mine",
            "mirror",
            "multiple",
            "muted",
            "new",
            "new-listing",
            "nevent-always",
            "nip04",
            "no-aggregators",
            "no-auth",
            "no-backdate",
            "no-fetch",
            "no-key",
            "no-livekit",
            "no-preconnect",
            "no-probe",
            "no-profiles",
            "no-progress",
            "no-reachability-cache",
            "no-sign",
            "no-state",
            "no-sync-deletions",
            "no-verify",
            "nonzap",
            "nostrconnect",
            "offer-draw",
            "offline",
            "once",
            "outbox",
            "onstage",
            "open",
            "orphan",
            "paginate",
            "pass",
            "paused",
            "personal-fork",
            "poll-multi",
            "print",
            "print-url",
            "private",
            "privatize",
            "public",
            "publish",
            "published",
            "publishing",
            "raw",
            "read-only",
            "redownload",
            "references",
            "refresh",
            "rejoin",
            "replace",
            "restricted",
            "revoke",
            "roles-v2",
            "root-revision",
            "strict",
            "subscribe",
            "sync",
            "teleport",
            "thread",
            "unchecked",
            "unmuted",
            "unrestricted",
            "up",
            "update",
            "visible",
            "with-edits",
            "yes",
        )

    /**
     * Names that are a switch in some verbs and take a value in others. Each `Args(...)` that reads
     * one says which with `booleanFlags` or `valueFlags`.
     */
    val DUAL_USE: Set<String> =
        setOf("admin-adds", "edit", "grasp", "group", "history", "mentionable", "only", "root", "unlisted")

    /** Names some verb reads as a list, so a repeat is not an error before that verb has read them. */
    val LISTS: Set<String> =
        setOf(
            "accept-from",
            "admin",
            "also-relay",
            "android-abis",
            "archetypes",
            "attach",
            "audio",
            "author",
            "categories",
            "children",
            "clone",
            "commit",
            "community-relays",
            "emoji",
            "filter",
            "funding",
            "grasp",
            "hashtag",
            "id",
            "image",
            "imeta",
            "intents",
            "kind",
            "kinds",
            "kp-ref",
            "label",
            "maintainer",
            "members",
            "mention",
            "mention-group",
            "methods",
            "mint",
            "mints",
            "moderators",
            "optional",
            "patch",
            "payer-data",
            "poll-option",
            "relay",
            "relays",
            "remove",
            "requires",
            "role",
            "server",
            "status",
            "supported-kinds",
            "tag",
            "topic",
            "type",
            "url",
            "web",
            "website",
            "words",
            "zap-split",
        )

    /** The verbs that build a filter: nak's short flags, where `-e`, `-p`, `-d` and `-h` are tag filters. */
    val FILTER_ALIASES: Map<String, FlagAlias> =
        mapOf(
            "k" to FlagAlias("kind"),
            "a" to FlagAlias("author"),
            "i" to FlagAlias("id"),
            "t" to FlagAlias("tag"),
            "s" to FlagAlias("since"),
            "u" to FlagAlias("until"),
            "l" to FlagAlias("limit"),
        ) + listOf("e", "p", "d", "h").associateWith { FlagAlias("tag", tag = it) }

    /** `event`: nak's short flags. `-e`, `-p`, `-d` and `-h` add that tag to the event, and so does `-a` with an address. */
    val EVENT_ALIASES: Map<String, FlagAlias> =
        mapOf(
            "k" to FlagAlias("kind"),
            "a" to FlagAlias("author"),
            "c" to FlagAlias("content"),
            "t" to FlagAlias("tag"),
            "ts" to FlagAlias("created-at"),
            "time" to FlagAlias("created-at"),
        ) + listOf("e", "p", "d", "h").associateWith { FlagAlias("tag", tag = it) }

    /** The short flags of a top-level command, for the parsing that happens before the command runs. */
    fun aliasesOf(command: String): Map<String, FlagAlias> =
        when (command) {
            "fetch", "subscribe", "count", "filter", "sync" -> FILTER_ALIASES
            "event" -> EVENT_ALIASES
            else -> emptyMap()
        }
}

/** Another spelling of [flag]. With [tag], `-e X` reads as the flag's value `e=X`. */
class FlagAlias(
    val flag: String,
    val tag: String? = null,
)
