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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.awaitCreatedAtToSupersede
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Where an account's [DeploymentRecord] lives besides this device, so every device the user signs
 * in on finds their server. Only the record goes: never a host token.
 */
interface DeploymentSync {
    /** The newest record known from the user's relays, or null when none has arrived. */
    suspend fun fetch(): DeploymentRecord?

    /** Each record that arrives from the user's relays after [fetch], as it arrives. */
    val updates: Flow<DeploymentRecord?> get() = emptyFlow()

    /** Publishes [record]; a failure is logged, never thrown, since the device's own copy stands. */
    suspend fun publish(record: DeploymentRecord)

    object None : DeploymentSync {
        override suspend fun fetch(): DeploymentRecord? = null

        override suspend fun publish(record: DeploymentRecord) {}
    }
}

/**
 * The record as a NIP-78 app-data event, NIP-44 encrypted to the user's own key. It travels like
 * Amethyst's synced settings, in its own event so the two never merge: published to the outbox
 * and private storage relays, and loaded with the settings by the account's startup subscription
 * (`AmethystMetadataTagMapFilter`), so it is in the cache before the screen opens. Relays see
 * only that the user keeps an Amethyst server record.
 */
class AccountDeploymentSync(
    private val account: Account,
) : DeploymentSync {
    private val order = Mutex()
    private var lastPublishedAt = 0L

    // Held so the cache keeps the note, and with it the event, while this lives.
    private val note = account.cache.getOrCreateAddressableNote(AppSpecificDataEvent.createAddress(account.signer.pubKey, D_TAG))

    override suspend fun fetch(): DeploymentRecord? = decode(note.event)

    override val updates: Flow<DeploymentRecord?> =
        note
            .flow()
            .metadata.stateFlow
            .distinctUntilChangedBy { it.note.event?.id }
            .map { decode(it.note.event) }

    private suspend fun decode(event: Event?): DeploymentRecord? {
        if (event !is AppSpecificDataEvent || event.pubKey != account.signer.pubKey) return null
        return try {
            HostingSecrets.decodeRecord(account.signer.decrypt(event.content, event.pubKey))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the server record", e)
            null
        }
    }

    override suspend fun publish(record: DeploymentRecord) {
        if (!account.signer.isWriteable()) return
        try {
            // Two saves within a second (a machine, then its address) must not tie on created_at.
            val createdAt =
                order.withLock {
                    awaitCreatedAtToSupersede(maxOf(lastPublishedAt, note.event?.createdAt ?: 0L)).also { lastPublishedAt = it }
                }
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
    }
}
