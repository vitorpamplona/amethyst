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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.TagInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip13Pow.tags.PoWTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy event` — build and sign an arbitrary Nostr event (nak's `event`).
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
 * Thin assembly only: event construction + signing live in quartz
 * (`EventTemplate` / `NostrSigner.sign`); this file parses flags.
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
        |        [--pow BITS [--pow-timeout SECS]]     mine a NIP-13 proof of work first, any kind
        |        [--client-tag]                        add amy's NIP-89 client tag (else never added)
        |        [--outbox]                            also send it to your outbox and to the read
        |                                              relays of everyone it tags (p, P)
        |        [--dry-run | --confirm]               show the event and its relays and send
        |                                              nothing | ask at the terminal first
        |        [--timeout SECS] [--pre-auth]         wait this long for OKs (15) | log in to
        |                                              the relays (NIP-42) before sending
        |
        |  The event carries exactly the tags you give. To send the event --dry-run showed, pipe
        |  that to `amy publish`: another `amy event` signs another event.
        |  A code in an e, p, a or q tag becomes the id, key or address it names; --tags is signed
        |  as it is. -e/-p/-d/-h/-a add nothing when the event names the same already.
        |  --tag repeats; `;` adds entries: --tag 'e=ID;wss://hint;reply'. --tags takes a JSON
        |  array of arrays: '[["t","nostr"]]'. Short flags: -k kind, -c content, -t tag,
        |  --ts/--time created-at, -e/-p/-d/-h/-a VALUE for those tags. TS is unix seconds, a
        |  date (2024-03-01) or a span back from now (2h, "3 days ago").
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = Args(rest, booleanFlags = setOf("confirm"), aliases = ArgNames.EVENT_ALIASES)
        val kind = args.kindFlag() ?: throw BadArgs("event requires --kind N")
        val content = args.flag("content", "") ?: ""
        val createdAt = args.timeFlag("created-at") ?: TimeUtils.now()
        if (createdAt < 0) throw BadArgs("--created-at must not be before 1970")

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
        val relays = RawEventSupport.targetRelays(args, schemeRequired = true)
        val clientTag = args.bool("client-tag")
        val pow = NotePostFlags.parsePow(args)
        val keepCreatedAt = args.given("created-at")
        val sending = RawPublish(args)
        val wantPublish = args.bool("publish") || relays.isNotEmpty() || sending.toOutbox
        args.rejectUnknown()
        if (pow != null && pow.target > 0 && (jsonTags + typedTags).any { it.firstOrNull() == PoWTag.TAG_NAME }) {
            throw BadArgs("--pow writes the nonce tag itself: leave out the one in your tags, or --pow to keep it")
        }

        Context.open(dataDir).use { ctx ->
            authors.forEach { author ->
                if (UserInput.keyOrNull(author)?.pubKey != ctx.identity.pubKeyHex) {
                    throw BadArgs("--author must be an address to tag or the account's own pubkey: choose who signs with --account")
                }
            }
            ctx.prepare()
            val signer = if (clientTag) NostrSignerWithClientTag(ctx.baseSigner, AMETHYST_CLIENT_TAG_NAME) else ctx.baseSigner
            EventTags.codeWarnings(jsonTags).forEach { System.err.println("warning: $it") }
            val tags = EventTags.merge(jsonTags, typedTags.mapIndexed { i, tag -> arrayOf(tag[0], decoded[i] ?: ctx.requireUserHex(tag[1])) + tag.drop(2) })
            val startedAt = System.nanoTime()
            val template = EventTemplate<Event>(createdAt, kind, tags, content)
            val signed =
                sign(signer, template, pow, keepCreatedAt)
                    ?: return Output.error("timeout", "pow: did not reach ${pow?.target} bits within ${pow?.timeoutSec}s; nothing was signed")
            val mined = if (pow == null) emptyMap() else mapOf("pow" to signed.pow(), "pow_target" to pow.target, "pow_millis" to (System.nanoTime() - startedAt) / 1_000_000)

            if (sending.dryRun) {
                Output.event(signed, sending.preview(ctx, sending.targets(ctx, signed, relays)) + mined)
                return 0
            }
            if (!wantPublish) {
                Output.event(signed, mapOf("published" to false) + mined)
                return 0
            }

            val sent = sending.send(ctx, signed, sending.targets(ctx, signed, relays))
            sent.exit?.let { return it }
            Output.event(signed, mapOf("published" to true) + sent.fields + mined)
            return 0
        }
    }

    /** Signs [template], mined at [pow] first; null when `--pow-timeout` ran out. */
    private suspend fun sign(
        signer: NostrSigner,
        template: EventTemplate<Event>,
        pow: NotePostFlags.Pow?,
        keepCreatedAt: Boolean,
    ): Event? {
        if (pow == null) return signer.sign(template)
        return try {
            withContext(Dispatchers.Default) { NotePostFlags.rawPowSigner(signer, pow, template.kind, keepCreatedAt).sign(template) }
        } catch (e: CancellationException) {
            // The miner's own deadline; a run that was cancelled itself stays cancelled.
            currentCoroutineContext().ensureActive()
            null
        }
    }
}

/** `--tag NAME=VALUE`, nak's `-t`: `;` separates the entries after the name. */
private fun parseTag(raw: String): Array<String> {
    val name = raw.substringBefore('=', "").trim()
    if (name.isEmpty()) throw BadArgs("--tag expects NAME=VALUE, got '$raw'")
    return arrayOf(name) + raw.substringAfter('=').split(';')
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
