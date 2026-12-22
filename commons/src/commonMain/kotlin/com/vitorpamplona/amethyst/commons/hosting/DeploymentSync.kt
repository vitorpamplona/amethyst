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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.awaitCreatedAtToSupersede
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where an account's [DeploymentRecord] lives besides this device, so every device the user signs
 * in on finds their server. Only the record goes: never a host token.
 */
interface DeploymentSync {
    /** The newest record on the user's relays, or null when there is none or they can't be asked. */
    suspend fun fetch(): DeploymentRecord?

    /** Publishes [record]; a failure is logged, never thrown, since the device's own copy stands. */
    suspend fun publish(record: DeploymentRecord)

    object None : DeploymentSync {
        override suspend fun fetch(): DeploymentRecord? = null

        override suspend fun publish(record: DeploymentRecord) {}
    }
}

/**
 * The record as a NIP-78 app-data event, NIP-44 encrypted to the user's own key, on their outbox
 * and private storage relays (the same places as Amethyst's synced settings, in its own event so
 * the two never merge). Relays see only that the user keeps an Amethyst server record.
 */
class AccountDeploymentSync(
    private val account: Account,
) : DeploymentSync {
    private val order = Mutex()
    private var lastPublishedAt = 0L

    private fun relays(): Set<NormalizedRelayUrl> = account.outboxRelays.flow.value + account.privateStorageRelayList.flow.value

    override suspend fun fetch(): DeploymentRecord? {
        val relays = relays()
        if (relays.isEmpty()) return null
        val client = account.client
        // A REQ sent into a still-connecting socket reads as no record, so wait for one to connect.
        relays.forEach { client.keepConnected(it) }
        try {
            withTimeoutOrNull(CONNECT_WAIT_MS) { client.connectedRelaysFlow().first { connected -> relays.any { it in connected } } }
            val filter = Filter(kinds = listOf(AppSpecificDataEvent.KIND), authors = listOf(account.signer.pubKey), tags = mapOf("d" to listOf(D_TAG)), limit = 1)
            val newest =
                client
                    .fetchAll(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = IDLE_TIMEOUT_MS)
                    .filter { it.pubKey == account.signer.pubKey && it.kind == AppSpecificDataEvent.KIND }
                    .maxByOrNull { it.createdAt }
                    ?: return null
            lastPublishedAt = maxOf(lastPublishedAt, newest.createdAt)
            return HostingSecrets.decodeRecord(account.signer.decrypt(newest.content, newest.pubKey))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the server record", e)
            return null
        } finally {
            relays.forEach { client.releaseConnection(it) }
        }
    }

    override suspend fun publish(record: DeploymentRecord) {
        if (!account.signer.isWriteable()) return
        try {
            // Two saves within a second (a machine, then its address) must not tie on created_at.
            val createdAt = order.withLock { awaitCreatedAtToSupersede(lastPublishedAt).also { lastPublishedAt = it } }
            val encrypted = account.signer.nip44Encrypt(HostingSecrets.encodeRecord(record), account.signer.pubKey)
            account.sendMyPublicAndPrivateOutbox(account.signer.sign(AppSpecificDataEvent.build(dTag = D_TAG, description = encrypted, createdAt = createdAt)))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not publish the server record", e)
        }
    }

    companion object {
        const val D_TAG = "AmethystPersonalServer"
        private const val TAG = "AccountDeploymentSync"
        private const val CONNECT_WAIT_MS = 5_000L
        private const val IDLE_TIMEOUT_MS = 4_000L
    }
}
