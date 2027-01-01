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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.marmot.features.accountSync.BackupPointerTransport
import com.vitorpamplona.marmot.features.accountSync.NostrBackupPointerTransport
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupSignIns
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.utils.Log

/** [MarmotDevicesTransport] over an [Account]'s relay client and relay lists. */
class AccountMarmotDevicesTransport(
    private val account: Account,
) : MarmotDevicesTransport {
    private fun ownInbox(): Set<NormalizedRelayUrl> =
        account.dmRelayList.flow.value
            .ifEmpty { account.dmRelays.flow.value }
            .ifEmpty { account.outboxRelays.flow.value }

    private fun keyPackageRelays(): Set<NormalizedRelayUrl> = account.marmot.keyPackagePublishRelays().ifEmpty { account.outboxRelays.flow.value }

    override suspend fun publishGroupEvent(event: OutboundGroupEvent): Boolean {
        val relays = account.marmot.marmotGroupRelays(event.nostrGroupId)
        if (relays.isEmpty()) return false
        return account.client.publishAndConfirm(event.signedEvent, relays, untilFirstAccept = true)
    }

    override suspend fun publishToSelf(wrap: GiftWrapEvent): Boolean = account.client.publishAndConfirm(wrap, ownInbox(), untilFirstAccept = true)

    override suspend fun publishWelcome(delivery: WelcomeDelivery): Boolean = account.client.publishAndConfirm(delivery.giftWrapEvent, account.marmot.welcomeRelays(delivery), untilFirstAccept = true)

    override suspend fun publishKeyPackage(event: KeyPackageEvent): Boolean {
        account.cache.justConsumeMyOwnEvent(event)
        return account.client.publishAndConfirm(event, keyPackageRelays())
    }

    // Quartz's relay client checks no signature, and marmot-kmp takes the author on the event at
    // its word: every fetch here that feeds a trust decision keeps only events that verify, so a
    // relay cannot forge a sign-in, plant a publication in this device's slot or delete one.

    override suspend fun fetchOwnKeyPackage(eventId: HexKey): KeyPackageEvent? {
        (account.cache.getNoteIfExists(eventId)?.event as? KeyPackageEvent)?.let { return it }
        val relays = keyPackageRelays() + account.outboxRelays.flow.value
        val filter = Filter(ids = listOf(eventId), authors = listOf(account.signer.pubKey), kinds = listOf(KeyPackageEvent.KIND))
        val filters = relays.associateWith { listOf(filter) }
        val first = account.client.fetchFirst(filters = filters, idleTimeoutMs = FETCH_IDLE_MS)
        if (first == null || isOwnKeyPackage(first, eventId)) return first as? KeyPackageEvent
        // The first answer was forged: it would hide the real one another relay holds.
        Log.w(TAG) { "a relay served a KeyPackage ${eventId.take(8)} that does not verify" }
        val result = account.client.fetchAllWithHooks(filters = filters, idleTimeoutMs = FETCH_IDLE_MS) { _, event -> isOwnKeyPackage(event, eventId) }
        return result.events.firstNotNullOfOrNull { it.second as? KeyPackageEvent }
    }

    private fun isOwnKeyPackage(
        event: Event,
        eventId: HexKey,
    ) = event is KeyPackageEvent && event.id == eventId && event.pubKey == account.signer.pubKey && event.verify()

    override suspend fun ownKeyPackages(): List<KeyPackageEvent>? {
        val relays = keyPackageRelays()
        if (relays.isEmpty()) return null
        val filter = Filter(authors = listOf(account.signer.pubKey), kinds = listOf(KeyPackageEvent.KIND))
        val result = account.client.fetchAllWithHooks(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = FETCH_IDLE_MS) { _, event -> event.verify() }
        // Nobody answered: unknown, not "none" (an empty list would be recorded as the first check).
        if (!result.anyRelayServed) return null
        return result.events
            .mapNotNull { it.second as? KeyPackageEvent }
            .groupBy { it.dTag() }
            .mapNotNull { (_, versions) -> versions.maxByOrNull { it.createdAt } }
    }

    override suspend fun ownKeyPackageRead(): DeviceGroupSignIns.Read? {
        val relays = keyPackageRelays()
        if (relays.isEmpty()) return null
        val author = listOf(account.signer.pubKey)
        val filters = listOf(Filter(authors = author, kinds = listOf(KeyPackageEvent.KIND), limit = READ_LIMIT), Filter(authors = author, kinds = listOf(DeletionRequestEvent.KIND), limit = READ_LIMIT))
        val read = OwnKeyPackageRead(relays)
        val result = account.client.fetchAllWithHooks(filters = relays.associateWith { filters }, idleTimeoutMs = FETCH_IDLE_MS, onEvent = { relay, event -> read.accept(relay, event) })
        return read.of(result)
    }

    /**
     * The sign-in check's read (`device-group.md` "Evidence") over what the relays sent: only events
     * of this account whose signatures verify count as evidence, while every event a relay sent,
     * forged or not, counts toward the length of its answer, so a relay that filled its answer with
     * forgeries still leaves the read incomplete. [accept] is the fetch's hook (one caller at a time).
     */
    internal class OwnKeyPackageRead(
        private val relays: Set<NormalizedRelayUrl>,
        private val verify: (Event) -> Boolean = { it.verify() },
    ) {
        private val received = HashMap<Pair<NormalizedRelayUrl, Int>, Int>()

        fun accept(
            relay: NormalizedRelayUrl,
            event: Event,
        ): Boolean {
            val key = relay to event.kind
            received[key] = (received[key] ?: 0) + 1
            val ok = verify(event)
            if (!ok) Log.w(TAG) { "${relay.url} served a kind ${event.kind} ${event.id.take(8)} that does not verify; not counted as evidence" }
            return ok
        }

        /** Null when no relay answered. */
        fun of(result: FetchAllResult): DeviceGroupSignIns.Read? {
            if (!result.anyRelayServed) return null
            // Complete: every relay ended both answers, each with fewer events than asked (`Evidence`).
            val complete =
                result.stalled.isEmpty() &&
                    relays.all { relay ->
                        result.doneReasons[relay] == "eose" && (received[relay to KeyPackageEvent.KIND] ?: 0) < READ_LIMIT && (received[relay to DeletionRequestEvent.KIND] ?: 0) < READ_LIMIT
                    }
            return DeviceGroupSignIns.Read(result.events.map { it.second }.distinctBy { it.id }, complete)
        }
    }

    override suspend fun publishOwnEvent(event: Event): Boolean = account.client.publishAndConfirm(event, account.outboxRelays.flow.value + keyPackageRelays())

    // `transports/nostr.md` "Backup pointer": exactly one tag, `d`, so the app's client tag stays off it.
    override val backupPointers: BackupPointerTransport = NostrBackupPointerTransport(account.client, account.signer.withoutClientTag(), { account.outboxRelays.flow.value })

    companion object {
        private const val TAG = "AccountMarmotDevicesTransport"
        const val FETCH_IDLE_MS = 8_000L

        /** Asked of each relay per kind; an answer this long may hold more, so the read is not complete. */
        const val READ_LIMIT = 500
    }
}
