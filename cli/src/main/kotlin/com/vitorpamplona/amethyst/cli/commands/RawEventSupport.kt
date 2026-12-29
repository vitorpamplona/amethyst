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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.ArgNames
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FilterInput
import com.vitorpamplona.amethyst.commons.relays.settings.typedRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.utils.Hex

/**
 * Shared helpers for the nak-style raw-event verbs (`event`, `publish`,
 * `fetch`, `subscribe`, `count`). Kept tiny — parsing/normalisation only,
 * no protocol logic.
 */
object RawEventSupport {
    /**
     * Read a blob from the first positional argument, or from stdin when the
     * argument is omitted or `-`. Used by verbs that take one event or text; one that takes a list
     * uses [InputReader][com.vitorpamplona.amethyst.cli.InputReader]. [what] names it in errors.
     */
    fun readArgOrStdin(
        args: Args,
        what: String,
    ): String =
        when (val arg = args.positionalOrNull(0)) {
            null -> Stdin.readTextInsteadOf(what)
            "-" -> Stdin.readText()
            else -> arg
        }.trim()

    /** [readArgOrStdin] for a text that must arrive as it was given: see [TextArg]. */
    fun readTextArgOrStdin(
        args: Args,
        what: String,
    ): String = TextArg.of(args.positionalOrNull(0), path = null, fileFlag = "file").orStdin(what)

    /** Whether [word] is an input of a verb that takes JSON next to relays: an object, or `-` for stdin. */
    fun isJsonOrStdin(word: String): Boolean = word == "-" || word.trimStart().startsWith("{")

    /** Every `--relay` value (`--relay A --relay B`, `--relay A,B`), normalized; one that is no relay url is a `bad_args` failure. */
    fun relayFlag(
        args: Args,
        name: String = "relay",
    ): Set<NormalizedRelayUrl> = args.listFlag(name).mapTo(LinkedHashSet(), ::relayUrl)

    /**
     * [Args.rejectUnknown] for a verb that reads `--relay` when it publishes or queries: a url that is
     * none is refused here, before anything is signed or sent.
     */
    fun rejectUnknown(args: Args) {
        relayFlag(args)
        args.rejectUnknown()
    }

    /** A `note1…`, `nevent1…` or 64-hex event reference as its raw id, or null when it is none of them. */
    fun eventIdOrNull(input: String): HexKey? = decodeEventIdAsHexOrNull(input.trim().removePrefix("nostr:"))?.takeIf(Hex::isHex64)

    /** [raw] as a relay url, or a `bad_args` failure that names it. */
    fun relayUrl(raw: String): NormalizedRelayUrl = typedRelayUrlOrNull(raw) ?: throw BadArgs("invalid relay url: ${raw.trim()}")

    /**
     * [relayFlag] plus the plain relay arguments from index [from] on (`amy fetch --kind 1 wss://relay`).
     * An argument there that is not a relay is `bad_args`, so call it once the verb has read its other
     * positionals. [schemeRequired] is for a verb where naming a relay publishes: there a relay argument
     * needs its `wss://`, or the `world` of an unquoted `--content hello world` would be sent somewhere.
     */
    fun targetRelays(
        args: Args,
        from: Int = 0,
        schemeRequired: Boolean = false,
    ): Set<NormalizedRelayUrl> = targetRelays(args, args.positional.drop(from), schemeRequired)

    /** The same for a verb that sorted its positionals itself: [words] are those left to be relays. */
    fun targetRelays(
        args: Args,
        words: List<String>,
        schemeRequired: Boolean = false,
    ): Set<NormalizedRelayUrl> {
        val named =
            words.map { word ->
                relayArgument(word, schemeRequired)
                    ?: throw BadArgs("unexpected argument: ${shortened(word)} (not a relay url; quote a value that has spaces)")
            }
        return relayFlag(args) + named
    }

    /**
     * [word] as a relay argument, or null when it doesn't look like one. The normalizer turns any word
     * into a host, so a bare host counts only with a dot, a port, or the name `localhost`. A `wss://`
     * that is no valid url is a `bad_args` failure.
     */
    fun relayArgument(
        word: String,
        schemeRequired: Boolean = false,
    ): NormalizedRelayUrl? =
        when {
            SCHEME.containsMatchIn(word) -> relayUrl(word)
            schemeRequired || !BARE_HOST.matches(word) -> null
            else -> typedRelayUrlOrNull(word)
        }

    private val SCHEME = Regex("^wss?://", RegexOption.IGNORE_CASE)
    private val BARE_HOST = Regex("^(localhost|\\[[0-9a-fA-F:]+]|[\\w-]+(\\.[\\w-]+)+|[\\w-]+(?=:[0-9]))(:[0-9]{1,5})?(/\\S*)?$")

    /** A stray argument as an error may repeat it: a key pasted in the wrong place stays unreadable. */
    private fun shortened(word: String): String {
        val safe = withoutKeys(word)
        return if (safe.length > 40) "${safe.take(8)}…" else safe
    }

    /**
     * The exit decision after a publish: `null` when at least one relay (or
     * no relay at all — a deliberately local-only build) accepted the event,
     * or a non-zero exit code after reporting `rejected` when every targeted
     * relay refused it. Callers use `publishGuard(ack, event.id)?.let { return it }`
     * so a total rejection stops a `set -e` script instead of exiting 0.
     * The error carries each relay's own reason (the NIP-01 OK message, a
     * connect error, or a timeout note) — the answer to "why didn't it post".
     * [extra] adds fields to that error, e.g. what a multi-event command already published.
     */
    fun publishGuard(
        ack: Map<NormalizedRelayUrl, PublishResult>,
        eventId: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Int? {
        if (ack.isEmpty() || ack.any { it.value.accepted }) return null
        // `rejected` means a relay actually answered `OK false`. When every
        // failure is transport-level (silent, unreachable, dropped) the honest
        // code is `timeout` (exit 124) — a retry-on-124 script should retry a
        // flaky network, not give up on a "rejection" no relay ever voiced.
        val genuinelyRejected = ack.values.any { !it.isTransportFailure }
        return if (genuinelyRejected) {
            Output.error(
                "rejected",
                "no relay accepted event $eventId",
                extra = mapOf("event_id" to eventId, "rejected_by" to rejectedBy(ack)) + extra,
            )
        } else {
            Output.error(
                "timeout",
                "no relay answered for event $eventId (all unreachable or silent)",
                extra = mapOf("event_id" to eventId, "rejected_by" to rejectedBy(ack)) + extra,
            )
        }
    }

    /**
     * The canonical relay-ack projection every publishing command emits:
     * `published_to` is the flat list of accepting relay URLs; `rejected_by`
     * is a list of `{relay, reason}` objects so a partial failure explains
     * itself, plus `retry_after_ms` when the relay refused as `rate-limited:`
     * and stated its NIP-01 back-off. Use `Output.emit(mapOf(…) + RawEventSupport.ackFields(ack))`.
     */
    fun ackFields(ack: Map<NormalizedRelayUrl, PublishResult>): Map<String, Any?> =
        mapOf(
            "published_to" to ack.filterValues { it.accepted }.keys.map { it.url },
            "rejected_by" to rejectedBy(ack),
        )

    private fun rejectedBy(ack: Map<NormalizedRelayUrl, PublishResult>): List<Map<String, Any>> =
        ack
            .filterValues { !it.accepted }
            .map { (relay, result) ->
                val entry = mapOf<String, Any>("relay" to relay.url, "reason" to result.message)
                result.retryAfterMs?.let { entry + ("retry_after_ms" to it) } ?: entry
            }

    /**
     * Resolve where to publish: the explicit `--relay` set when given,
     * otherwise the account's NIP-65 outbox. Empty only when neither is
     * available (caller turns that into a `no_relays` error).
     */
    suspend fun publishTargets(
        ctx: Context,
        args: Args,
    ): Set<NormalizedRelayUrl> = relayFlag(args).ifEmpty { ctx.outboxRelays() }

    /**
     * Where to read from for `fetch` / `subscribe` / `count`: the relays
     * [named] on the command line ([targetRelays]), else the account's outbox, else the bootstrap union.
     */
    suspend fun queryTargets(
        ctx: Context,
        named: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> = named.ifEmpty { ctx.outboxRelays().ifEmpty { ctx.bootstrapRelays() } }

    /** The same for a verb whose relays come from `--relay` alone. */
    suspend fun queryTargets(
        ctx: Context,
        args: Args,
    ): Set<NormalizedRelayUrl> = queryTargets(ctx, relayFlag(args))

    /** The [Args] of a verb that builds a filter: nak's short flags included. */
    fun filterArgs(rest: Array<String>): Args = Args(rest, aliases = ArgNames.FILTER_ALIASES)

    /** The flags [filterInput] reads. */
    val FILTER_FLAGS = listOf("kind", "author", "id", "tag", "since", "until", "limit", "search")

    /** What the filter flags take, for the usage of every verb that has them. */
    val VALUES_HELP: String =
        """
        |  A person (U, and a p tag) is an npub, nprofile, hex key, name@domain, bare domain or alias.
        |  ID is hex, a note or a nevent, or a single naddr. --author with an address (naddr or
        |  kind:pubkey:d) finds what refers to it. e, a and q tags take the same codes.
        |  --tag &t=x asks for events with every such value, where t=x asks for any of them.
        """.trimMargin()

    /**
     * The query flags shared by `fetch` / `subscribe` / `count` / `sync` / `filter`, checked:
     *
     *   --kind, -k     event kinds
     *   --author, -a   a person ([Context.requireUser]), or an address: what refers to it
     *   --id, -i       note / nevent / 64-hex, or one naddr
     *   --tag, -t      NAME=VALUE, see [tagFilters]; -e -p -d -h VALUE for those tags
     *   --since / --until, -s / -u   a time ([Args.timeFlag])
     *   --limit N, -l
     *   --search TEXT  NIP-50
     *
     * Lists may be comma-separated or repeated. An entry that could match nothing is a `bad_args`
     * failure: silently dropping it would run the query with a *weaker* filter than the user
     * asked for and return silently-wrong results. Names are looked up later, by [buildFilter].
     */
    fun filterInput(args: Args): FilterInput =
        FilterInput(
            kinds = args.kindListFlag(),
            authors = args.listFlag("author"),
            ids = args.listFlag("id"),
            tags = tagFilters(args),
            since = args.sinceFlag(),
            until = args.untilFlag(),
            limit = args.intFlagOrNull("limit", min = 0),
            search = args.flag("search"),
        )

    /** [input] as the filter to send, with the people in it that were given by name looked up. */
    suspend fun buildFilter(
        ctx: Context,
        input: FilterInput,
    ): Filter = input.toFilter(ctx::requireUserHex)

    /** One `X=` of a comma list; a longer name isn't split on, so `client=a,b` is one value. */
    private val TAG_START = Regex("^\\s*&?[a-zA-Z]=")

    /**
     * Every `--tag NAME=VALUE`, in order. The value is taken as typed, commas included, except that one
     * `--tag` whose every piece starts with a single-letter name is a list (`--tag e=ID,p=PK`). A short
     * flag (`-t r=…`, `-p PK`) is always one value.
     */
    fun tagFilters(args: Args): List<Pair<String, String>> =
        args
            .occurrences("tag")
            .flatMap { use ->
                val raw = use.value!!
                val pieces = raw.split(',')
                if (use.short || pieces.size == 1 || !pieces.all { TAG_START.containsMatchIn(it) }) listOf(raw) else pieces.map { it.trim() }
            }.map { raw ->
                val name = raw.substringBefore('=', "").trim()
                if (name.isEmpty()) throw BadArgs("--tag expects NAME=VALUE, got '$raw'")
                name to raw.substringAfter('=')
            }

    const val NO_RELAYS = "no outbox relays configured; run `amy relay add` or `amy create`"

    /** The account's outbox, or null when it has none (the caller answers `no_relays` through [noRelays]). */
    suspend fun requireOutbox(ctx: Context): Set<NormalizedRelayUrl>? = ctx.outboxRelays().ifEmpty { null }

    fun noRelays() = Output.error("no_relays", NO_RELAYS)

    /**
     * Publishes [event] to [relays] and emits [fields] with `event_id`, `created_at` and the
     * [ackFields], plus what [after] adds once a relay took it (a second write that depends on
     * the first). A total rejection is reported through [publishGuard] and is the exit code.
     */
    suspend fun publishAndEmit(
        ctx: Context,
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
        after: suspend () -> Map<String, Any?> = { emptyMap() },
    ): Int {
        val ack = ctx.publish(event, relays)
        publishGuard(ack, event.id)?.let { return it }
        Output.emit(fields + mapOf("event_id" to event.id, "created_at" to event.createdAt) + ackFields(ack) + after())
        return 0
    }

    /** An addressable event named on the command line, with the relays an `naddr1…` names. */
    class AddressRef(
        val address: Address,
        val relays: Set<NormalizedRelayUrl>,
    )

    /**
     * [input] as an address of [kind]: an `naddr1…`, a `<kind>:<pubkey>:<d>` coordinate, or else
     * the `d` tag of [ownPubKey]'s own event. Null when it is empty or names another kind.
     */
    fun resolveAddress(
        input: String,
        kind: Int,
        ownPubKey: HexKey,
    ): AddressRef? {
        val trimmed = input.trim().removePrefix("nostr:")
        if (trimmed.isEmpty()) return null
        val ref =
            when {
                trimmed.startsWith("naddr1") -> NAddress.parse(trimmed)?.let { AddressRef(it.address(), it.relay.toSet()) }
                trimmed.startsWith("$kind:") -> Address.parse(trimmed)?.let { AddressRef(it, emptySet()) }
                else -> AddressRef(Address(kind, ownPubKey, trimmed), emptySet())
            }
        return ref?.takeIf { it.address.kind == kind }
    }
}
