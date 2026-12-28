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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayReadFailure
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import kotlinx.coroutines.CancellationException

/**
 * What the relays of a multi-step read said, so a verb that found nothing can tell "there is nothing"
 * from "nobody answered". Hand [heard] to [NoteSupport.access].
 */
internal class RelayAnswers {
    private val served = LinkedHashSet<NormalizedRelayUrl>()
    private val failed = LinkedHashMap<NormalizedRelayUrl, RelayReadFailure>()

    fun heard(
        asked: Set<NormalizedRelayUrl>,
        result: FetchAllResult,
    ) = synchronized(this) {
        // Reads may run side by side.
        asked.forEach { relay ->
            when (val failure = RelayReadFailure.of(result, relay)) {
                null -> served.add(relay)
                else -> failed[relay] = failure
            }
        }
    }

    private fun failures(): Map<NormalizedRelayUrl, RelayReadFailure> = failed - served

    /** `timeout` or `fetch_failed` when relays were asked and none of them answered, else null. */
    fun failure(): Int? {
        val failures = failures()
        if (served.isNotEmpty() || failures.isEmpty()) return null
        val timedOut = failures.values.all { it.reason == RelayReadFailure.Reason.TIMEOUT }
        return Output.error(if (timedOut) "timeout" else "fetch_failed", "no relay answered", errors(failures))
    }

    /** The relays that didn't answer, for a result that may miss what they hold. */
    fun warnings(): Map<String, Any?> = failures().let { if (it.isEmpty()) emptyMap() else errors(it) }

    private fun errors(failures: Map<NormalizedRelayUrl, RelayReadFailure>) =
        mapOf(
            "relay_errors" to
                failures.entries.associate { (relay, failure) ->
                    relay.url to if (failure.message.isBlank()) failure.reason.code else "${failure.reason.code}: ${failure.message}"
                },
        )
}

/** A user argument, with the relays that came with it: an nprofile's, or those its NIP-05 domain lists. */
internal class UserHints(
    val pubKey: HexKey,
    val relays: Set<NormalizedRelayUrl>,
) {
    companion object {
        suspend fun resolve(
            ctx: Context,
            input: String,
        ): UserHints {
            val text = input.trim()
            val hints =
                when (val entity = Nip19Parser.uriToRoute(text)?.entity) {
                    is NProfile -> entity.relay.toSet()
                    null -> if ('@' in text) nip05Relays(ctx, text) else emptySet()
                    else -> emptySet()
                }
            return UserHints(ctx.requireUserHex(text), hints)
        }

        /** Best effort: whether the address itself resolves is for [Context.requireUserHex] to say. */
        private suspend fun nip05Relays(
            ctx: Context,
            address: String,
        ): Set<NormalizedRelayUrl> =
            try {
                Nip05Id
                    .parse(address)
                    ?.let { ctx.nip05Client.get(it) }
                    ?.relays
                    .orEmpty()
                    .mapNotNull(RelayUrlNormalizer::normalizeOrNull)
                    .toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptySet()
            }
    }
}

/** Every input at once, for a verb whose result is one object about all of them. */
internal suspend fun Inputs.values(): List<String> =
    buildList {
        each.collect { input ->
            when (input) {
                is Input.Value -> add(input.text)
                is Input.Broken -> throw BadArgs(input.reason)
            }
        }
        if (isEmpty()) throw BadArgs("missing $what: stdin was empty")
    }
