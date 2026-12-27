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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.actions.RawEventActions
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * `amy event`: build and sign any Nostr event (nak's `event`), from flags, from JSON, or from both.
 *
 * Signs with the active account. By default it only prints the signed event
 * (no relay traffic). Pass `--publish` to broadcast to the account's outbox,
 * or name relays (`--relay URL` or plain `wss://…` arguments), which implies publishing.
 *
 * Tags come from `--tag NAME=VALUE` (nak's `-t`, `;` between further entries), the `-e`/`-p`/`-d`/`-h`/`-a`
 * shortcuts, and `--tags` with a JSON array of arrays for anything else, e.g.
 *   --tags '[["p","<hex>"],["t","nostr"],["e","<id>","","root"]]'
 *
 * An event given as JSON (an argument, or `-` for any number on stdin) may lack any field: the flags
 * replace or add to what it has and the rest gets its default. One that is complete, signed and left
 * as it is passes through untouched, whoever signed it.
 *
 * Thin assembly only: what an event becomes is commons' [RawEventActions]; this file parses flags.
 */
object EventCommand {
    val USAGE: String =
        """
        |amy event — build + sign an arbitrary event with the active account
        |
        |  event --kind N [--content TEXT]             prints the signed event; add --publish
        |        [--tag NAME=VALUE]… [--tags JSON]      or relays (--relay, or plain wss://…
        |        [--created-at TS] [--publish]          arguments) to broadcast it.
        |        [--relay URL[,URL…]] [wss://RELAY…]
        |        [--content-file PATH|-]                the content from a file or stdin
        |  event EVENT-JSON|- [any of the above]       completes, changes and signs events given as
        |                                                JSON; `-` is stdin, any number of them. Flags
        |                                                replace a value and add tags; what is missing
        |                                                gets kind 1, no content, no tags and the
        |                                                time. A signed event that nothing changes
        |                                                passes through as it is; a changed one is
        |                                                signed by the active account.
        |        [--force-sign]                         sign it again even so
        |        [--no-sign [--author USER]]            print it unsigned with its id, as USER's (the
        |                                                default is the JSON's pubkey, then yours);
        |                                                works without an account
        |        [--envelope]                           print ["EVENT",{…}], the websocket message
        |
        |  Without any flag about the event, the JSON is read from stdin; with one, that takes the
        |  `-`: `echo '{"tags":[["t","a"]]}' | amy event - --content hi`.
        |
        |  --tag repeats; `;` adds entries: --tag 'e=ID;wss://hint;reply'. --tags takes a JSON
        |  array of arrays: '[["t","nostr"]]'. Short flags: -k kind, -c content, -t tag,
        |  --ts/--time created-at, -e/-p/-d/-h/-a VALUE for those tags. TS is unix seconds, a
        |  date (2024-03-01) or a span back from now (2h, "3 days ago").
        |  The result has the event's nevent or naddr, with the relays that took it as hints.
        """.trimMargin()

    private val EVENT_FLAGS = listOf("kind", "content", "content-file", "created-at", "tag", "tags")

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = Args(rest, aliases = ArgNames.EVENT_ALIASES)
        val (json, words) = args.positional.partition(RawEventSupport::isJsonOrStdin)
        val kind = args.kindFlag()
        val contentFile = args.flag("content-file")
        val content = TextArg.of(args.flag("content"), contentFile, fileFlag = "content-file", dashIsStdin = false)
        val createdAt = args.timeFlag("created-at")
        if (createdAt != null && createdAt < 0) throw BadArgs("--created-at must not be before 1970")

        val jsonTags =
            try {
                args.flag("tags")?.let(::parseTags) ?: emptyArray()
            } catch (e: IllegalArgumentException) {
                throw BadArgs("--tags must be a JSON array of string arrays: ${e.message}")
            }
        // nak's `-a` is an address to tag or the pubkey to sign as; amy signs as the account only.
        val (addresses, authors) = args.flagAll("author").partition { Address.parse(it) != null || it.startsWith("naddr1") }
        val tags = jsonTags + args.flagAll("tag").map(::parseTag) + addresses.map { arrayOf("a", addressOf(it)) }
        val relays = RawEventSupport.targetRelays(args, words, schemeRequired = true)
        val wantPublish = args.bool("publish") || relays.isNotEmpty()
        val forceSign = args.bool("force-sign")
        val noSign = args.bool("no-sign")
        val envelope = args.bool("envelope")
        val fromFlags = EVENT_FLAGS.any(args::given) || addresses.isNotEmpty()
        args.rejectUnknown()

        if (noSign && (wantPublish || forceSign || envelope)) throw BadArgs("--no-sign leaves nothing to send: it can't go with --publish, a relay, --envelope or --force-sign")
        if (envelope && wantPublish) throw BadArgs("--envelope prints the message instead of sending it: leave --publish and the relays out")
        if ("-" in json && contentFile == "-") throw BadArgs("the content and the events can't both come from stdin")
        if (json.isEmpty() && fromFlags) {
            if (kind == null) throw BadArgs("event requires --kind N, or an event as JSON to change")
            if (contentFile != "-") Stdin.warnUnread("add a `-` to build on the events there")
        }

        val overrides = RawEventActions.Overrides(kind, content.orNull(), createdAt, tags)
        val inputs = if (json.isEmpty() && fromFlags) null else InputReader.jsonValues(json, "--kind N, or event JSON")

        (if (noSign) Context.openOrAnonymous(dataDir) else Context.open(dataDir)).use { ctx ->
            val author = if (noSign) authors.singleOrNull()?.let { ctx.requireUserHex(it) } else null
            if (noSign && authors.size > 1) throw BadArgs("--author names one author")
            if (!noSign) {
                authors.forEach {
                    if (decodePublicKeyAsHexOrNull(it) != ctx.identity.pubKeyHex) {
                        throw BadArgs("--author must be an address to tag or the account's own pubkey: choose who signs with --account")
                    }
                }
            }
            ctx.prepare()

            suspend fun one(text: String?): Int {
                val draft = RawEventActions.merge(text?.let(Rumor::fromJson), overrides)
                if (noSign) {
                    val pubKey = author ?: draft.pubKey ?: ctx.identity.pubKeyHex.takeUnless { ctx.anonymous } ?: throw BadArgs("no author: name one with --author, as there is no account")
                    val unsigned = RawEventActions.unsigned(draft, pubKey)
                    Output.event(unsigned, mapOf("signed" to false, "published" to false), json = Rumor.toJson(Rumor.create(unsigned)))
                    return 0
                }
                val original = text?.let { runCatching { Event.fromJson(it) }.getOrNull() }
                val untouched = original?.takeIf { !forceSign && RawEventActions.stands(it, draft) }
                val event = untouched ?: RawEventActions.sign(draft, ctx.baseSigner)
                val eventJson = text?.takeIf { untouched != null } ?: event.toJson()
                if (envelope) {
                    Output.bare(EventCmd(event, Output.oneLine(eventJson)).toJson())
                    return 0
                }
                return send(ctx, event, eventJson, relays, wantPublish)
            }

            return if (inputs == null) one(null) else forEachInput(inputs) { one(it) }
        }
    }

    /** Prints [event], after sending it to [relays] (or the outbox) when it is to be published. */
    private suspend fun send(
        ctx: Context,
        event: Event,
        json: String,
        relays: Set<NormalizedRelayUrl>,
        publish: Boolean,
    ): Int {
        if (!publish) {
            Output.event(event, mapOf("published" to false) + EventReferences.field(event, emptyList()), json = json)
            return 0
        }
        val targets = relays.ifEmpty { ctx.outboxRelays() }
        if (targets.isEmpty()) {
            return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
        }
        val ack = ctx.publish(event, targets)
        RawEventSupport.publishGuard(ack, event.id)?.let { return it }
        Output.event(event, mapOf("published" to true) + RawEventSupport.ackFields(ack) + EventReferences.field(event, ack), json = json)
        return 0
    }
}

/** `--tag NAME=VALUE`, nak's `-t`: `;` separates the entries after the name. */
internal fun parseTag(raw: String): Array<String> {
    val name = raw.substringBefore('=', "").trim()
    if (name.isEmpty()) throw BadArgs("--tag expects NAME=VALUE, got '$raw'")
    return arrayOf(name) + raw.substringAfter('=').split(';')
}

private fun addressOf(raw: String): String = (Nip19Parser.uriToRoute(raw)?.entity as? NAddress)?.aTag() ?: raw

/**
 * `--tags`: a JSON array of string arrays. A number or boolean inside a tag reads as its text,
 * as Jackson's scalar coercion did; anything else fails the flag.
 */
private fun parseTags(json: String): Array<Array<String>> {
    val root = CliJson.parse(json) as? JsonArray ?: throw IllegalArgumentException("not an array")
    return root
        .map { tag ->
            val parts = tag as? JsonArray ?: throw IllegalArgumentException("a tag is not an array")
            parts
                .map { part ->
                    val p = part as? JsonPrimitive
                    require(p != null && p !is JsonNull) { "a tag entry is not a string" }
                    p.content
                }.toTypedArray()
        }.toTypedArray()
}
