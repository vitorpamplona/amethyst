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
package com.vitorpamplona.amethyst.commons.relays.health

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.checkup.removeRelay
import com.vitorpamplona.amethyst.commons.relays.checkup.replaceRelay
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The real [RelayListMutator]: edits the account's lists through the same saves the settings
 * screens use (`RelayRoleEdits`), one publish per list.
 *
 * [removeFromAllUserLists] takes the relay out of every role list that holds it, never out of the
 * blocked list (that would unblock it). The outbox and inbox are one NIP-65 event, so they go in
 * one publish; the other lists are signed in parallel.
 */
class AccountRelayListMutator(
    private val account: Account,
) : RelayListMutator {
    override suspend fun removeFromAllUserLists(url: NormalizedRelayUrl): RelayRemovalResult {
        val outbox = account.relaysIn(RelayRole.OUTBOX)
        val inbox = account.relaysIn(RelayRole.INBOX)
        val inNip65 = url in outbox || url in inbox
        val others = RelayRole.entries.filter { it != RelayRole.OUTBOX && it != RelayRole.INBOX && url in account.relaysIn(it) }

        if (!inNip65 && others.isEmpty()) return RelayRemovalResult.Success

        val (nip65Saved, othersFailed) =
            coroutineScope {
                val nip65 = if (inNip65) async { saveNip65Without(url, outbox, inbox) } else null
                val rest = others.map { role -> async { if (account.removeRelay(role, url)) null else role } }
                (nip65?.await() ?: true) to rest.awaitAll().filterNotNull()
            }

        val failed =
            buildSet {
                if (!nip65Saved) {
                    if (url in outbox) add(RelayRole.OUTBOX)
                    if (url in inbox) add(RelayRole.INBOX)
                }
                addAll(othersFailed)
            }
        return when {
            failed.isEmpty() -> RelayRemovalResult.Success
            (!inNip65 || !nip65Saved) && othersFailed.size == others.size -> RelayRemovalResult.Failure(null)
            else -> RelayRemovalResult.Partial(failed.mapNotNullTo(mutableSetOf()) { it.listKind() }, failed)
        }
    }

    override suspend fun replace(
        role: RelayRole,
        relay: NormalizedRelayUrl,
        replacing: NormalizedRelayUrl?,
    ): Boolean = account.replaceRelay(role, relay, replacing)

    private suspend fun saveNip65Without(
        url: NormalizedRelayUrl,
        outbox: List<NormalizedRelayUrl>,
        inbox: List<NormalizedRelayUrl>,
    ): Boolean =
        try {
            account.sendNip65RelayList(nip65ListOf(writes = (outbox - url).toSet(), reads = (inbox - url).toSet()))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AccountRelayListMutator", "Could not save the NIP-65 list without $url", e)
            false
        }

    private fun RelayRole.listKind(): RelayListKind? =
        when (this) {
            RelayRole.OUTBOX, RelayRole.INBOX -> RelayListKind.Nip65
            RelayRole.DM_INBOX -> RelayListKind.DmInbox
            RelayRole.SEARCH -> RelayListKind.Search
            else -> null
        }
}
