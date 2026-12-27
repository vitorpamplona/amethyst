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
            "allow-publish",
            "accept-from-channel",
            "accept-policy",
            "accept-unverified",
            "address",
            "all",
            "all-kinds",
            "allow-fallback",
            "allow-stale",
            "allow-unverified",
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
            "client-tag",
            "closed",
            "complete",
            "default",
            "default-grasp",
            "dev-transport-self",
            "diagnose",
            "discard-pending",
            "down",
            "draft",
            "drop-v2",
            "dry-run",
            "eager-auth",
            "envelope",
            "existing",
            "explicit",
            "ff",
            "ff-only",
            "follow",
            "following",
            "force",
            "force-sign",
            "forum",
            "from-config",
            "from-link",
            "full",
            "git-init",
            "hand",
            "help",
            "hidden",
            "ids",
            "include-hidden",
            "ids-only",
            "include-history",
            "interactive",
            "keep",
            "keep-events",
            "keep-metadata",
            "key-stdin",
            "last-resort",
            "legacy",
            "lift",
            "listing",
            "livekit",
            "local",
            "locked",
            "log",
            "log-requests",
            "mark-applied",
            "mine",
            "mirror",
            "multiple",
            "muted",
            "ncryptsec",
            "new",
            "new-listing",
            "nevent-always",
            "nip04",
            "no-aggregators",
            "no-auth",
            "no-backdate",
            "no-fetch",
            "no-ff",
            "no-grasp",
            "no-key",
            "no-livekit",
            "no-local",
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
            "one-time",
            "online",
            "onstage",
            "open",
            "orphan",
            "outbox",
            "paginate",
            "pass",
            "paused",
            "personal-fork",
            "poll-multi",
            "pre-auth",
            "print",
            "print-url",
            "private",
            "privatize",
            "prompt",
            "public",
            "publish",
            "published",
            "publishing",
            "qrcode",
            "raw",
            "read",
            "read-only",
            "rebase",
            "redownload",
            "references",
            "refresh",
            "rejoin",
            "replace",
            "restricted",
            "revoke",
            "roles-v2",
            "root-revision",
            "series",
            "strict",
            "subscribe",
            "sync",
            "teleport",
            "thread",
            "typing",
            "unchecked",
            "unmuted",
            "unrestricted",
            "unverified",
            "up",
            "update",
            "visible",
            "with-edits",
            "with-inbox",
            "write",
            "yes",
        )

    /**
     * Names that are a switch in some verbs and take a value in others. Each `Args(...)` that reads
     * one says which with `booleanFlags` or `valueFlags`.
     */
    val DUAL_USE: Set<String> =
        setOf("admin-adds", "confirm", "edit", "grasp", "group", "history", "id", "mentionable", "only", "pubkey", "root", "unlisted")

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
            "authorized-keys",
            "authorized-secrets",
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

    /** `bunker`: nak's `-k` and `-s`. */
    val BUNKER_ALIASES: Map<String, FlagAlias> =
        mapOf(
            "k" to FlagAlias("authorized-keys"),
            "s" to FlagAlias("authorized-secrets"),
        )

    /** The short flags of a top-level command, for the parsing that happens before the command runs. */
    fun aliasesOf(command: String): Map<String, FlagAlias> =
        when (command) {
            "fetch", "subscribe", "count", "filter", "sync" -> FILTER_ALIASES
            "event" -> EVENT_ALIASES
            "bunker" -> BUNKER_ALIASES
            else -> emptyMap()
        }
}

/** Another spelling of [flag]. With [tag], `-e X` reads as the flag's value `e=X`. */
class FlagAlias(
    val flag: String,
    val tag: String? = null,
)
