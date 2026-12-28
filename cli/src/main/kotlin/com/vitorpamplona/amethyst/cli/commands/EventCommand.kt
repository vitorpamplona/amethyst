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
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.actions.RawEventActions
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.SecretKeyGuardSigner
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.TagInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip13Pow.tags.PoWTag
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * `amy event`: build and sign any Nostr event (nak's `event`), from flags, from JSON, or from both.
 *
 * Signs with the active account. By default it only prints the signed event
 * (no relay traffic). Pass `--publish` to broadcast to the account's outbox,
 * or name relays (`--relay URL` or plain `wss://…` arguments), which implies publishing.
 *
 * It signs exactly what it is given: the account's NIP-89 client tag, which the app-level verbs add,
 * goes on only with `--client-tag`.
 *
 * Tags come from `--tag NAME=VALUE` (nak's `-t`, `;` between further entries), the `-e`/`-p`/`-d`/`-h`/`-a`
 * shortcuts, and `--tags` with a JSON array of arrays for anything else, e.g.
 *   --tags '[["p","<hex>"],["t","nostr"],["e","<id>","","root"]]'
 *
 * An event given as JSON (an argument, or `-` for any number on stdin) may lack any field: the flags
 * replace or add to what it has and the rest gets its default. One that is complete, signed and left
 * as it is passes through untouched, whoever signed it. `--template` is the strict reading of the same:
 * a kind it must have, an author it may only name when it is this account, and nothing changed.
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
        |        [--pow BITS [--pow-timeout SECS]]      mine a NIP-13 proof of work first, any kind
        |        [--client-tag | --no-client-tag]       add amy's NIP-89 client tag | don't (default)
        |        [--outbox]                             also send it to your outbox and to the read
        |                                                relays of everyone it tags (p, P), unless
        |                                                it is a list of people (kind 3, a mute list)
        |        [--dry-run | --confirm]                show the event and its relays and send
        |                                                nothing | ask at the terminal first
        |        [--timeout SECS] [--pre-auth]          wait this long for OKs (15) | log in to
        |                                                the relays (NIP-42) before sending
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
        |  event --template JSON|- [--pow BITS]         signs unsigned events exactly as written, such as
        |        [--publish] [--relay URL[,URL…]]       `pow mine`'s template_json: each must have a kind
        |                                                and may name no author but this account.
        |
        |  Without any flag about the event, the JSON is read from stdin; with one, that takes the
        |  `-`: `echo '{"tags":[["t","a"]]}' | amy event - --content hi`.
        |
        |  The event carries exactly the tags you give. To send the event --dry-run showed, pipe
        |  that to `amy publish`: another `amy event` signs another event.
        |  A code in an e, p, a or q tag becomes the id, key or address it names; --tags is signed
        |  as it is. -e/-p/-d/-h/-a add nothing when the event names the same already.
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
        val args = Args(rest, booleanFlags = setOf("confirm"), aliases = ArgNames.EVENT_ALIASES)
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
        val typedTags = args.flagAll("tag").map(::parseTag) + addresses.map { arrayOf("a", it) }
        // A code a person copies becomes what relays index, and a value the tag could never hold fails
        // here; `--tags` takes any text as it is. Null is a person to look up by name.
        val decoded = typedTags.map { TagInput.decodeOrNull(it[0], it[1]) }
        val relays = RawEventSupport.targetRelays(args, words, schemeRequired = true)
        val clientTag = args.bool("client-tag")
        if (args.bool("no-client-tag") && clientTag) throw BadArgs("--client-tag and --no-client-tag can't be used together")
        val template = args.flag("template")
        val pow = NotePostFlags.parsePow(args)
        val sending = RawPublish(args)
        val wantPublish = args.bool("publish") || relays.isNotEmpty() || sending.toOutbox
        val forceSign = args.bool("force-sign")
        val noSign = args.bool("no-sign")
        val envelope = args.bool("envelope")
        val fromFlags = EVENT_FLAGS.any(args::given) || addresses.isNotEmpty()
        args.rejectUnknown()

        if (noSign && (wantPublish || forceSign || envelope)) throw BadArgs("--no-sign leaves nothing to send: it can't go with --publish, a relay, --envelope or --force-sign")
        if (noSign && (sending.dryRun || pow != null || clientTag)) throw BadArgs("--no-sign prints the event as it is given: it can't go with --pow, --client-tag or --dry-run")
        if (envelope && sending.dryRun) throw BadArgs("--envelope and --dry-run each print the event their way: use one")
        if (envelope && wantPublish) throw BadArgs("--envelope prints the message instead of sending it: leave --publish and the relays out")
        if ("-" in json && contentFile == "-") throw BadArgs("the content and the events can't both come from stdin")
        if (template != null) {
            val both = EVENT_FLAGS.filter(args::given)
            if (both.isNotEmpty() || addresses.isNotEmpty()) throw BadArgs("--template is the whole event: drop ${both.ifEmpty { listOf("author") }.joinToString(", ") { "--$it" }}")
            if (json.isNotEmpty()) throw BadArgs("give the event once: as an argument or as --template")
            if (clientTag || noSign) throw BadArgs("--template signs the event as it is written: it can't go with --client-tag or --no-sign")
            // Read before the account is opened, so that a bad one fails without it.
            if (template != "-") parseTemplate(template)
        }
        if (template == null && json.isEmpty() && fromFlags) {
            if (kind == null) throw BadArgs("event requires --kind N, or an event as JSON to change")
            if (contentFile != "-") Stdin.warnUnread("add a `-` to build on the events there")
        }

        val text = content.orNull()
        val inputs =
            when {
                template != null -> InputReader.jsonValues(listOf(template), "template JSON")
                json.isEmpty() && fromFlags -> null
                else -> InputReader.jsonValues(json, "--kind N, or event JSON")
            }

        (if (noSign) Context.openOrAnonymous(dataDir) else Context.open(dataDir)).use { ctx ->
            val author = if (noSign) authors.singleOrNull()?.let { ctx.requireUserHex(it) } else null
            if (noSign && authors.size > 1) throw BadArgs("--author names one author")
            if (!noSign) {
                authors.forEach {
                    if (UserInput.keyOrNull(it)?.pubKey != ctx.identity.pubKeyHex) {
                        throw BadArgs("--author must be an address to tag or the account's own pubkey: choose who signs with --account")
                    }
                }
            }
            ctx.prepare()
            EventTags.codeWarnings(jsonTags).forEach(Output::warn)
            val typed = typedTags.mapIndexed { i, tag -> arrayOf(tag[0], decoded[i] ?: ctx.requireUserHex(tag[1])) + tag.drop(2) }
            val signer = SecretKeyGuardSigner(ctx.baseSigner).let { if (clientTag) NostrSignerWithClientTag(it, AMETHYST_CLIENT_TAG_NAME) else it }

            // Several events are sent at once, but signed one after the other: a bunker or a browser asks its user for each.
            val signing = Mutex()

            // Makes and sends the event, and returns how to report it.
            suspend fun one(json: String?): suspend () -> Int {
                val given = json?.let { if (template != null) parseTemplate(it) else Rumor.fromJson(it) }
                if (template != null && given?.pubKey != null && given.pubKey != ctx.identity.pubKeyHex) {
                    throw BadArgs("the template names ${given.pubKey} as its author, not this account")
                }
                val tags = jsonTags + EventTags.additions((given?.tags ?: emptyArray()) + jsonTags, typed)
                val draft = RawEventActions.merge(given, RawEventActions.Overrides(kind, text, createdAt, tags))
                if (noSign) {
                    val pubKey = author ?: draft.pubKey ?: ctx.identity.pubKeyHex.takeUnless { ctx.anonymous } ?: throw BadArgs("no author: name one with --author, as there is no account")
                    val unsigned = RawEventActions.unsigned(draft, pubKey)
                    return { report(unsigned, mapOf("signed" to false, "published" to false), Rumor.toJson(Rumor.create(unsigned))) }
                }
                val mining = pow != null && pow.target > 0
                if (mining && draft.tags.any { it.firstOrNull() == PoWTag.TAG_NAME }) {
                    throw BadArgs("--pow writes the nonce tag itself: leave out the one in your tags, or --pow to keep it")
                }
                val original = json?.let { runCatching { Event.fromJson(it) }.getOrNull() }
                val untouched = original?.takeIf { template == null && !forceSign && !mining && !clientTag && RawEventActions.stands(it, draft) }
                val startedAt = System.nanoTime()
                val event =
                    untouched
                        ?: signing.withLock { sign(signer, draft, pow, keepCreatedAt = createdAt != null || given?.createdAt != null) }
                        ?: return { Output.error("timeout", "pow: did not reach ${pow?.target} bits within ${pow?.timeoutSec}s; nothing was signed") }
                val mined = if (pow == null) emptyMap() else mapOf("pow" to event.pow(), "pow_target" to pow.target, "pow_millis" to (System.nanoTime() - startedAt) / 1_000_000)
                val eventJson = json?.takeIf { untouched != null } ?: event.toJson()
                if (envelope) {
                    return {
                        Output.bare(EventCmd(event, Output.oneLine(eventJson)).toJson())
                        0
                    }
                }
                return send(ctx, event, eventJson, relays, wantPublish, sending, mined)
            }

            return when {
                inputs == null -> one(null)()
                wantPublish -> sending.forEach(inputs, { kind ?: RawPublish.kindIn(it) }) { one(it) }
                else -> forEachInput(inputs) { one(it)() }
            }
        }
    }

    /** Signs [draft], mined at [pow] first; null when `--pow-timeout` ran out. */
    private suspend fun sign(
        signer: NostrSigner,
        draft: RawEventActions.Draft,
        pow: NotePostFlags.Pow?,
        keepCreatedAt: Boolean,
    ): Event? {
        if (pow == null) return RawEventActions.sign(draft, signer)
        return try {
            withContext(Dispatchers.Default) { RawEventActions.sign(draft, NotePostFlags.rawPowSigner(signer, pow, draft.kind, keepCreatedAt)) }
        } catch (e: CancellationException) {
            // The miner's own deadline; a run that was cancelled itself stays cancelled.
            currentCoroutineContext().ensureActive()
            null
        }
    }

    /** Sends [event] to [relays] (or the outbox) when it is to be published, and returns how to print it. */
    private suspend fun send(
        ctx: Context,
        event: Event,
        json: String,
        relays: Set<NormalizedRelayUrl>,
        publish: Boolean,
        sending: RawPublish,
        mined: Map<String, Any?>,
    ): suspend () -> Int {
        if (sending.dryRun) {
            val preview = sending.preview(ctx, event, sending.targets(ctx, event, relays))
            return { report(event, preview + mined, json) }
        }
        if (!publish) return { report(event, mapOf("published" to false) + EventReferences.field(event, emptyList()) + mined, json) }
        val sent = sending.send(ctx, event, sending.targets(ctx, event, relays))
        return { sent.failure() ?: report(event, mapOf("published" to true) + sent.fields + mined, json) }
    }

    private fun report(
        event: Event,
        fields: Map<String, Any?>,
        json: String,
    ): Int {
        Output.event(event, fields, json = json)
        return 0
    }
}

/** `--tag NAME=VALUE`, nak's `-t`: `;` separates the entries after the name. */
internal fun parseTag(raw: String): Array<String> {
    val name = raw.substringBefore('=', "").trim()
    if (name.isEmpty()) throw BadArgs("--tag expects NAME=VALUE, got '$raw'")
    if (name.startsWith("&")) throw BadArgs("--tag takes NAME=VALUE here: `&` belongs to a filter")
    return arrayOf(name) + raw.substringAfter('=').split(';')
}

/**
 * An unsigned event's JSON, read strictly: it needs a kind, and a field of the wrong type fails. A missing
 * `created_at` is now; quartz's own reader makes it 1970.
 */
internal fun parseTemplate(raw: String): Rumor {
    val json = CliJson.parseOrNull(raw.trim()) as? JsonObject ?: throw BadArgs("the template must be a JSON object with a kind")
    val kind = (json["kind"] as? JsonPrimitive)?.let { KindInput.numberOrNull(it.content) } ?: throw BadArgs("the template needs a kind from 0 to 65535")
    val createdAt = json["created_at"]?.let { (it as? JsonPrimitive)?.longOrNull?.takeIf { at -> at >= 0 } ?: throw BadArgs("the template's created_at must be unix seconds") }
    val content = json["content"]?.let { (it as? JsonPrimitive)?.takeIf { text -> text.isString }?.content ?: throw BadArgs("the template's content must be a string") }
    val tags =
        try {
            json["tags"]?.let { parseTags(it.toString()) }
        } catch (e: IllegalArgumentException) {
            throw BadArgs("the template's tags must be an array of string arrays: ${e.message}")
        }
    val pubKey = (json["pubkey"] as? JsonPrimitive)?.contentOrNull?.lowercase()
    return Rumor(null, pubKey, createdAt ?: TimeUtils.now(), kind, tags ?: emptyArray(), content.orEmpty())
}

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
