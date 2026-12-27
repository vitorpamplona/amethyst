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
import com.vitorpamplona.amethyst.commons.devtools.KindSampler
import com.vitorpamplona.amethyst.commons.devtools.KindVariant
import com.vitorpamplona.quartz.kinds.KindNames
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.core.isEphemeral
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable

/**
 * `amy kind <N|name>` — look up a Nostr event kind (nak's `kind`). Local,
 * accountless. A number prints that kind's label + defining NIP; a text query
 * searches labels.
 *
 *   kind 1              -> {"kind":1,"name":"Short Text Note","nip":"10",...}
 *   kind "text note"    -> {"query":…,"matches":[…]}
 *
 * Thin assembly only: the canonical kind registry lives in quartz
 * (`KindNames`) — the same data the Android relay view localizes on top of.
 */
object KindCommand {
    val USAGE: String =
        """
        |amy kind — look up a Nostr event kind (local, accountless)
        |
        |  kind N                       print kind N's label + defining NIP
        |  kind NAME                    search kind labels by name
        |  kind usage N [--relay URL[,URL…]] [--examples]
        |                               sample recent events of kind N from relays and group them
        |                               by client and by shape (tag names | content format)
        """.trimMargin()

    fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val arg = args.positional(0, "kind-number-or-name").trim()
        val n = arg.toIntOrNull()
        if (n != null) {
            val info = KindNames.infoFor(n)
            Output.emit(
                mapOf(
                    "kind" to n,
                    "name" to info?.name,
                    "nip" to info?.nip,
                    "known" to (info != null),
                    "class" to classOf(n),
                ),
            )
            return 0
        }
        val matches = KindNames.search(arg)
        Output.emit(
            mapOf(
                "query" to arg,
                "count" to matches.size,
                "matches" to matches.map { (kind, info) -> mapOf("kind" to kind, "name" to info.name, "nip" to info.nip) },
            ),
        )
        return 0
    }

    /** How relays keep the kind (NIP-01). */
    private fun classOf(kind: Int): String =
        when {
            kind.isReplaceable() -> "replaceable"
            kind.isEphemeral() -> "ephemeral"
            kind.isAddressable() -> "addressable"
            else -> "regular"
        }

    /** `amy kind usage N`: how a kind is written in the wild, by the app's Kind Lookup sampler. */
    suspend fun usage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "kind-number")
        val kind = raw.toIntOrNull()?.takeIf { it >= 0 } ?: return Output.error("bad_args", "kind usage expects a number, got '$raw'")
        val examples = args.bool("examples")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(1)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = QueryTargets.of(ctx, args)
            if (targets.all.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
            if (targets.relays.isEmpty()) return RelayError.noneServed(targets.refused)
            val sample = KindSampler.sample(kind, ctx.client, targets.relays.toList())

            fun rows(variants: List<KindVariant>) =
                variants.map { variant ->
                    mapOf(
                        "key" to variant.key.substringBefore('\u0000').ifEmpty { null },
                        "count" to variant.count,
                        "authors" to variant.authors,
                        "clients" to variant.clients.map { (client, count) -> mapOf("client" to client, "count" to count) },
                        "example_id" to variant.example.id,
                    ) + if (examples) mapOf("example" to CliJson.parse(variant.example.toJson())) else emptyMap()
                }
            Output.emit(
                mapOf(
                    "kind" to kind,
                    "name" to KindNames.infoFor(kind)?.name,
                    "queried_relays" to targets.relays.map { it.url },
                    "relays_with_events" to sample.relaysWithEvents,
                    "events" to sample.events,
                    "by_client" to rows(sample.byClient),
                    "by_shape" to rows(sample.byShape),
                ) + (if (targets.refused.isEmpty()) emptyMap() else mapOf("relay_errors" to RelayError.toMap(targets.refused))),
            )
            return 0
        }
    }
}
