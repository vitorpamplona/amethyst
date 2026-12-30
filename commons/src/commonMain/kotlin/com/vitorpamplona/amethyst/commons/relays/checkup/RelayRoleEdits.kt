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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException

/*
 * Edits of one role's relay list for the relay tools, through the same saves the settings screens
 * use, so the side effects match (account events republished to new outboxes, key packages to new
 * key package relays, lists sent everywhere). Each edit is one publish of the list.
 */

/**
 * Replaces the relays of [role] with [relays], in order. For the NIP-65 roles the other direction
 * is kept as it is. Returns false when the list could not be saved (signer refused, offline, …).
 *
 * [shown] is what [relays] was made from: a relay it didn't have, since the signer had not decrypted
 * it or it arrived later, stays in the list instead of counting as removed. It defaults to what
 * [relaysIn] shows as this is called, never as the signer answers: the list can change meanwhile.
 */
suspend fun Account.saveRelays(
    role: RelayRole,
    relays: List<NormalizedRelayUrl>,
    shown: Set<NormalizedRelayUrl> = relaysIn(role).toSet(),
): Boolean = editRole(role) { listed -> relays + listed.filter { it !in shown && it !in relays } }

/**
 * Saves what [edit] makes of the relays listed in [role], unless it changes nothing. False when the
 * list could not be read or saved.
 */
private suspend fun Account.editRole(
    role: RelayRole,
    edit: (List<NormalizedRelayUrl>) -> List<NormalizedRelayUrl>?,
): Boolean =
    try {
        edit(listedRelaysIn(role))?.let { publishRole(role, it) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("RelayRoleEdits", "Could not save the ${role.name} relay list", e)
        false
    }

private suspend fun Account.publishRole(
    role: RelayRole,
    relays: List<NormalizedRelayUrl>,
) {
    when (role) {
        RelayRole.OUTBOX -> sendNip65RelayList(nip65ListOf(writes = relays.toSet(), reads = relaysIn(RelayRole.INBOX).toSet()))
        RelayRole.INBOX -> sendNip65RelayList(nip65ListOf(writes = relaysIn(RelayRole.OUTBOX).toSet(), reads = relays.toSet()))
        RelayRole.DM_INBOX -> saveDMRelayList(relays)
        RelayRole.KEY_PACKAGE -> saveKeyPackageRelayList(relays)
        RelayRole.PRIVATE_HOME -> savePrivateOutboxRelayList(relays)
        RelayRole.INDEXER -> saveIndexerRelayList(relays)
        RelayRole.SEARCH -> saveSearchRelayList(relays)
        RelayRole.BROADCAST -> saveBroadcastRelayList(relays)
        RelayRole.PROXY -> saveProxyRelayList(relays)
        RelayRole.FAVORITE -> saveFavoriteRelayList(relays)
        RelayRole.TRUSTED -> saveTrustedRelayList(relays)
        RelayRole.LOCAL -> saveLocalRelayList(relays)
    }
}

/**
 * Adds [relay] to [role] and, when [replacing] is given, removes it in the same publish (it takes
 * [relay]'s place in the order). True when saved or when nothing had to change.
 */
suspend fun Account.replaceRelay(
    role: RelayRole,
    relay: NormalizedRelayUrl,
    replacing: NormalizedRelayUrl? = null,
): Boolean {
    if (role.list?.accepts(relay) == false) return false
    return editRole(role) { current ->
        val updated =
            when {
                replacing != null && replacing in current -> current.map { if (it == replacing) relay else it }.distinct()
                relay in current -> current
                else -> current + relay
            }
        updated.takeIf { it != current }
    }
}

suspend fun Account.addRelay(
    role: RelayRole,
    relay: NormalizedRelayUrl,
): Boolean = replaceRelay(role, relay, null)

suspend fun Account.removeRelay(
    role: RelayRole,
    relay: NormalizedRelayUrl,
): Boolean = editRole(role) { current -> if (relay in current) current - relay else null }
