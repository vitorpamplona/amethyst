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
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.TagInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * `amy event` — build and sign an arbitrary Nostr event (nak's `event`).
 *
 * Signs with the active account. By default it only prints the signed event
 * (no relay traffic). Pass `--publish` to broadcast to the account's outbox,
 * or name relays (`--relay URL` or plain `wss://…` arguments), which implies publishing.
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
        |
        |  A code in an e, p, a or q tag becomes the id, key or address it names.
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
        val args = Args(rest, aliases = ArgNames.EVENT_ALIASES)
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
        val wantPublish = args.bool("publish") || relays.isNotEmpty()
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            authors.forEach { author ->
                if (UserInput.keyOrNull(author)?.pubKey != ctx.identity.pubKeyHex) {
                    throw BadArgs("--author must be an address to tag or the account's own pubkey: choose who signs with --account")
                }
            }
            ctx.prepare()
            val tags = jsonTags + typedTags.mapIndexed { i, tag -> arrayOf(tag[0], decoded[i] ?: ctx.requireUserHex(tag[1])) + tag.drop(2) }
            val signed: Event = ctx.signer.sign(createdAt, kind, tags, content)

            if (!wantPublish) {
                Output.event(signed, mapOf("published" to false))
                return 0
            }

            val targets = relays.ifEmpty { ctx.outboxRelays() }
            if (targets.isEmpty()) {
                return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
            }
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.event(signed, mapOf("published" to true) + RawEventSupport.ackFields(ack))
            return 0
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
