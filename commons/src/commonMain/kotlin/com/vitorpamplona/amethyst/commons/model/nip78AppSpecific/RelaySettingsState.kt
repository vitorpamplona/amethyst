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

    /**
     * Orders every change to [_flow] (the user's and the stored event's), the created_at each
     * publish stamps, and the bookkeeping below.
     */
    private val order = Mutex()

    /** The created_at of the newest event this session published. */
    private var lastPublishedAt = 0L

    /** The id of the stored event [_flow] already holds: one this session read or published. */
    private var readId: String? = null

    /** Relays whose settings the user changed this session: they win over an older stored event. */
    private val touched = mutableSetOf<NormalizedRelayUrl>()

    init {
        scope.launch(Dispatchers.IO) {
            note
                .flow()
                .metadata.stateFlow
                .distinctUntilChangedBy { it.note.event?.id }
                .collect { state -> state.note.event?.let { absorb(it) } }
        }
    }

    private suspend fun decode(event: Event): RelaySettings? {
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
     * Takes in a stored event. One at least as new as this session's last publish replaces the
     * settings (another device, or our own coming back). An older one, which arrives after the user
     * already changed something (the startup subscription was slow), keeps this session's changes
     * and takes every other relay from it, then publishes the merge so those relays aren't lost.
     */
    private suspend fun absorb(event: Event) {
        if (event.id == readId) return
        val stored = decode(event) ?: return
        val republish =
            order.withLock {
                if (event.id == readId) return
                if (event.createdAt >= lastPublishedAt) {
                    readId = event.id
                    touched.clear()
                    _flow.value = stored
                    return
                }
                val current = _flow.value
                val merged = touched.fold(stored) { acc, relay -> acc.withPostsOnlyTo(relay, current.postsOnlyTo(relay)) }
                readId = event.id
                if (merged == current) return
                _flow.value = merged
                if (!signer.isWriteable()) return
                merged to stampLocked(event)
            }
        sign(republish.first, republish.second)
    }

    /**
     * Remembers whether posts started from [relay]'s feed go there alone, and publishes the
     * settings when they changed. A read-only account keeps the choice for this session only, and
     * so does one whose stored event can't be read (a signer that refused to decrypt it): a new
     * event would replace that one and every relay it holds.
     */
    suspend fun setPostsOnlyTo(
        relay: NormalizedRelayUrl,
        onlyHere: Boolean,
    ) {
        // Read what is stored first, so the change builds on it.
        note.event?.let { absorb(it) }
        val (updated, createdAt) =
            order.withLock {
                val updated = _flow.value.withPostsOnlyTo(relay, onlyHere)
                if (updated == _flow.value) return
                _flow.value = updated
                touched += relay
                val stored = note.event
                if (!signer.isWriteable()) return
                if (stored != null && stored.id != readId) {
                    Log.w(TAG) { "Not publishing the relay settings: the stored ones couldn't be read" }
                    return
                }
                updated to stampLocked(stored)
            }
        sign(updated, createdAt)
    }

    /** A created_at newer than [stored] and than this session's last publish. Call under [order]. */
    private suspend fun stampLocked(stored: Event?): Long = awaitCreatedAtToSupersede(maxOf(lastPublishedAt, stored?.createdAt ?: 0L)).also { lastPublishedAt = it }

    private suspend fun sign(
        settings: RelaySettings,
        createdAt: Long,
    ) {
        try {
            val encrypted = signer.nip44Encrypt(JsonMapper.toJson(settings), signer.pubKey)
            val event = signer.sign(AppSpecificDataEvent.build(dTag = D_TAG, description = encrypted, createdAt = createdAt))
            order.withLock { if (event.createdAt == lastPublishedAt) readId = event.id }
            publish(event)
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
