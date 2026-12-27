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
package com.vitorpamplona.amethyst.cli.commands.trust

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.lists.ListSupport
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.SCORE_SERVICES
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.TrustProviderRow
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.emptyProviderList
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.rankProvider
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.withProviderRows
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.withoutScoreProvider
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes

/**
 * `amy trust provider set` and `amy trust remove`: the manual form and the "Remove provider" button
 * of the app's Web of Trust screen, over the same edits of the kind 10040.
 */
object TrustProvider {
    /** `trust provider set KEY --relay URL [--service T[,T]] [--private]`: replaces the current score provider. */
    suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 1)
        val who = args.positional(0, "KEY")
        val relay = requireNotNull(RelayUrlNormalizer.normalizeOrNull(args.requireFlag("relay"))) { "--relay is not a relay url" }
        val names =
            args
                .flag("service")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct() ?: SCORE_SERVICES.map { it.toValue() }
        val isPrivate = args.bool("private")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        names.forEach { require(TrustProviderRow.isRowName(it)) { "'$it' is not a service, like 30382:rank" } }
        require(ProviderTypes.rank.toValue() in names) { "--service must include ${ProviderTypes.rank.toValue()}, the score the network is made of" }

        return ListSupport.editing(dataDir) { ctx ->
            val provider = ctx.requireUserHex(who)
            val latest = (readOwnProviderList(ctx, timeoutMs) ?: return@editing ownListUnreachable()).event
            val replaced = latest?.rankProvider(ctx.signer)?.pubkey?.takeIf { it != provider }
            val event = withProviderRows(latest, names.map { TrustProviderRow(it, provider, relay) }, isPrivate, ctx.signer)
            RawEventSupport.publishAndEmit(
                ctx,
                event,
                ctx.outboxRelays(),
                mapOf("provider" to provider, "relay" to relay.url, "services" to names, "private" to isPrivate, "replaced" to replaced, "based_on" to latest?.id),
            )
        }
    }

    /**
     * `trust remove --yes`: no score provider. An account with no list of its own sees the apps' house
     * view, and an empty list of its own is what turns that off, on every device.
     */
    suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = ListSupport.args(rest, positionals = 0)
        val yes = args.bool("yes")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "trust remove turns your Web of Trust off; pass --yes")

        return ListSupport.editing(dataDir) { ctx ->
            val latest = (readOwnProviderList(ctx, timeoutMs) ?: return@editing ownListUnreachable()).event
            val fields = mapOf("removed" to latest?.rankProvider(ctx.signer)?.pubkey, "based_on" to latest?.id)
            val event = if (latest == null) emptyProviderList(ctx.signer) else withoutScoreProvider(latest, ctx.signer)
            if (event == null) {
                Output.emit(fields + mapOf("event_id" to latest?.id, "changed" to false))
                return@editing 0
            }
            RawEventSupport.publishAndEmit(ctx, event, ctx.outboxRelays(), fields + ("changed" to true))
        }
    }
}
