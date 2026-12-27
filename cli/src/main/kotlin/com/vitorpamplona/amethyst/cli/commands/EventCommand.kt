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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip13Pow.miner.PoWRankEvaluator
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy event --kind N [--content TEXT|--content-file PATH|-] [--tags JSON] [--tag NAME=VALUE,…]
 *            [--created-at TS] [--pow BITS] [--no-client-tag] [--publish] [--relay URL[,URL…]]`
 * `amy event --template JSON|- …` — build and sign an arbitrary Nostr event (nak's `event`).
 *
 * Signs with the active account. By default it only prints the signed event
 * (no relay traffic). Pass `--publish` to broadcast to the account's outbox,
 * or `--relay` to broadcast to a specific set (implies publish).
 *
 * `--tags` takes a JSON array-of-arrays, e.g.
 *   --tags '[["p","<hex>"],["t","nostr"],["e","<id>","","root"]]'
 *
 * `--template` signs an unsigned event exactly as written, without the account's NIP-89 client
 * tag: the tag is part of the hashed id, so adding one voids work `amy pow mine` did.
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
        |        [--tags JSON] [--created-at TS]        (or --relay) to broadcast. --tags takes a
        |        [--publish] [--relay URL[,URL…]]       JSON array-of-arrays, e.g. '[["t","nostr"]]'.
        |        [--content-file PATH|-]                the content from a file, or stdin with `-`
        |        [--tag NAME=VALUE,…]                   plain two-element tags; p/e/a take npub,
        |                                               nevent, naddr… (after --tags' ones)
        |        [--pow BITS [--pow-timeout SECS]]      mine NIP-13 proof of work first
        |        [--no-client-tag]                      leave out the NIP-89 client tag
        |  event --template JSON|- [--pow BITS]         sign an unsigned event exactly as written
        |        [--publish] [--relay URL[,URL…]]       (what `pow mine` prints as template_json);
        |                                               never adds a client tag
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        val template = args.flag("template")
        val pow = NotePostFlags.parsePow(args)
        // Publish when explicitly asked (--publish) or when a relay set is given.
        // Both are read either way: a flag nobody read counts as unknown below.
        val wantPublish = args.bool("publish") or RawEventSupport.relayFlag(args).isNotEmpty()
        val clientTag = !args.bool("no-client-tag")
        val draft = if (template != null) UnsignedEvent.ofTemplate(args, template) else UnsignedEvent.ofFlags(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)
        if (pow != null && pow.target > 0 && PoWPolicy.difficultyFor(draft.kind, pow.target) { null } == null) {
            return Output.error("bad_args", "kind ${draft.kind} is never mined (its proof of work would mean nothing); drop --pow")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            if (draft.pubKey != null && draft.pubKey != ctx.identity.pubKeyHex) {
                return Output.error("bad_args", "the template names ${draft.pubKey} as its author, not this account")
            }
            val tags = draft.tags + draft.shortTags.map { arrayOf(it.name, it.resolve(ctx)) }
            val signer = if (template == null && clientTag) ctx.signer else ctx.baseSigner
            val signed: Event =
                try {
                    NotePostFlags.powSigner(signer, pow, draft.kind).sign(draft.createdAt, draft.kind, tags, draft.content)
                } catch (e: CancellationException) {
                    if (pow?.timeoutSec == null) throw e
                    return Output.error("timeout", "pow: did not reach ${pow.target} bits within ${pow.timeoutSec}s; nothing was signed")
                }
            val mined = if (pow == null) emptyMap() else mapOf("pow" to PoWRankEvaluator.calculatePowRankOf(signed.id))
            val eventNode = CliJson.parse(signed.toJson())

            if (!wantPublish) {
                Output.emit(mapOf("event" to eventNode, "published" to false) + mined)
                return 0
            }

            val targets = RawEventSupport.publishTargets(ctx, args)
            if (targets.isEmpty()) {
                return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
            }
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event" to eventNode,
                    "published" to true,
                ) + mined + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }
}

/** What an event will say, before it is signed. [parseJson] and the two readers fail on anything malformed. */
internal class UnsignedEvent(
    val kind: Int,
    val content: String,
    val createdAt: Long,
    val tags: Array<Array<String>>,
    val shortTags: List<QueryFlags.TagTerm> = emptyList(),
    /** The author a template names; null when it doesn't. */
    val pubKey: String? = null,
) {
    companion object {
        private const val MAX_KIND = 65_535

        fun ofFlags(args: Args): UnsignedEvent {
            val rawKind = args.flag("kind") ?: throw IllegalArgumentException("event requires --kind N (or --template JSON)")
            val kind = rawKind.toIntOrNull()?.takeIf { it in 0..MAX_KIND } ?: throw IllegalArgumentException("--kind must be a number from 0 to $MAX_KIND, got '$rawKind'")
            val text = args.flag("content")
            val file = args.flag("content-file")
            require(text == null || file == null) { "--content and --content-file both give the content: pass one" }
            require("content" !in args.booleans && "content-file" !in args.booleans) { "--content and --content-file need a value" }
            val createdAt = args.flag("created-at")?.let { it.toLongOrNull()?.takeIf { at -> at >= 0 } ?: throw IllegalArgumentException("--created-at expects unix seconds, got '$it'") }
            val tags =
                args.flag("tags")?.let {
                    try {
                        parseTags(CliJson.parse(it))
                    } catch (e: Exception) {
                        throw IllegalArgumentException("--tags must be a JSON array of string arrays: ${e.message}")
                    }
                } ?: emptyArray()
            val short = args.flag("tag")?.let { QueryFlags.tags(it) }.orEmpty()
            require(short.none { it.all }) { "--tag takes NAME=VALUE pairs here; `&` belongs to a filter" }
            return UnsignedEvent(kind, file?.let(::readFile) ?: text ?: "", createdAt ?: TimeUtils.now(), tags, short)
        }

        fun ofTemplate(
            args: Args,
            raw: String,
        ): UnsignedEvent {
            val both = listOf("kind", "content", "content-file", "created-at", "tags", "tag").filter { args.flag(it) != null }
            require(both.isEmpty()) { "--template is the whole event: drop ${both.joinToString(", ") { "--$it" }}" }
            return parseJson(if (raw == "-") System.`in`.readBytes().decodeToString() else raw)
        }

        /** An unsigned event's JSON. A missing `created_at` is now; quartz's own reader makes it 1970. */
        fun parseJson(raw: String): UnsignedEvent {
            val json =
                try {
                    CliJson.parse(raw.trim()) as? JsonObject
                } catch (e: Exception) {
                    throw IllegalArgumentException("the template is not JSON: ${e.message}")
                } ?: throw IllegalArgumentException("the template must be a JSON object with a kind")
            val kind = (json["kind"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..MAX_KIND } ?: throw IllegalArgumentException("the template needs a kind from 0 to $MAX_KIND")
            val createdAt = json["created_at"]?.let { (it as? JsonPrimitive)?.longOrNull?.takeIf { at -> at >= 0 } ?: throw IllegalArgumentException("the template's created_at must be unix seconds") }
            val content = json["content"]?.let { (it as? JsonPrimitive)?.takeIf { text -> text.isString }?.content ?: throw IllegalArgumentException("the template's content must be a string") }
            val pubKey = json["pubkey"]?.let { (it as? JsonPrimitive)?.contentOrNull }?.lowercase()
            return UnsignedEvent(kind, content.orEmpty(), createdAt ?: TimeUtils.now(), json["tags"]?.let(::parseTags) ?: emptyArray(), pubKey = pubKey)
        }

        private fun readFile(path: String): String =
            try {
                if (path == "-") System.`in`.readBytes().decodeToString() else File(path).readText()
            } catch (e: IOException) {
                throw IllegalArgumentException("can't read --content-file $path: ${e.message}")
            }

        /**
         * A JSON array of string arrays. A number or boolean inside a tag reads as its text,
         * as Jackson's scalar coercion did; anything else fails.
         */
        private fun parseTags(root: JsonElement): Array<Array<String>> {
            require(root is JsonArray) { "tags are not an array" }
            return root
                .map { tag ->
                    require(tag is JsonArray) { "a tag is not an array" }
                    tag
                        .map { part ->
                            val p = part as? JsonPrimitive
                            require(p != null && p !is JsonNull) { "a tag entry is not a string" }
                            p.content
                        }.toTypedArray()
                }.toTypedArray()
        }
    }
}
