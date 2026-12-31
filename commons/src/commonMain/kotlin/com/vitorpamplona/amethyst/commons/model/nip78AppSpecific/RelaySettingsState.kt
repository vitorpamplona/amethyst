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
package com.vitorpamplona.amethyst.commons.model.nip78AppSpecific

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.awaitCreatedAtToSupersede
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * The account's [RelaySettings], kept in a NIP-78 event of their own, NIP-44 encrypted to the
 * user's key: relays see only that the user keeps Amethyst relay settings. The account's startup
 * subscription loads it with the other app-data events (`AmethystMetadataTagMapFilter`); until it
 * arrives every relay follows the defaults.
 */
class RelaySettingsState(
    private val signer: NostrSigner,
    cache: LocalCache,
    scope: CoroutineScope,
    private val publish: suspend (Event) -> Unit,
) {
    // Held so the cache keeps the note, and with it the event, while this lives.
    private val note = cache.getOrCreateAddressableNote(AppSpecificDataEvent.createAddress(signer.pubKey, D_TAG))

    private val _flow = MutableStateFlow(RelaySettings())
    val flow: StateFlow<RelaySettings> = _flow.asStateFlow()

    /** Orders the read-modify-write of [setPostsOnlyTo] and the created_at it stamps. */
    private val order = Mutex()
    private var lastPublishedAt = 0L

    init {
        scope.launch(Dispatchers.IO) {
            note
                .flow()
                .metadata.stateFlow
                .distinctUntilChangedBy { it.note.event?.id }
                .collect { state -> decode(state.note.event)?.let { _flow.value = it } }
        }
    }

    private suspend fun decode(event: Event?): RelaySettings? {
        if (event !is AppSpecificDataEvent || event.pubKey != signer.pubKey || event.content.isBlank()) return null
        return try {
            JsonMapper.fromJson<RelaySettings>(signer.decrypt(event.content, event.pubKey))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the relay settings", e)
            null
        }
    }

    /**
     * Remembers whether posts started from [relay]'s feed go there alone, and publishes the
     * settings when they changed. A read-only account keeps the choice for this session only.
     */
    suspend fun setPostsOnlyTo(
        relay: NormalizedRelayUrl,
        onlyHere: Boolean,
    ) {
        val (updated, createdAt) =
            order.withLock {
                val updated = _flow.value.withPostsOnlyTo(relay, onlyHere)
                if (updated == _flow.value) return
                _flow.value = updated
                if (!signer.isWriteable()) return
                updated to awaitCreatedAtToSupersede(maxOf(lastPublishedAt, note.event?.createdAt ?: 0L)).also { lastPublishedAt = it }
            }
        try {
            val encrypted = signer.nip44Encrypt(JsonMapper.toJson(updated), signer.pubKey)
            publish(signer.sign(AppSpecificDataEvent.build(dTag = D_TAG, description = encrypted, createdAt = createdAt)))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not publish the relay settings", e)
        }
    }

    companion object {
        const val D_TAG = "AmethystRelaySettings"
        private const val TAG = "RelaySettingsState"
    }
}
