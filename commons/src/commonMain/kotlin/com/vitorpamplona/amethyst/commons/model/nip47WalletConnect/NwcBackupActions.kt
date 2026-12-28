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
package com.vitorpamplona.amethyst.commons.model.nip47WalletConnect

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * The events of an NWC wallet backup ([NwcBackupFormat]): what to ask relays for, how to read what
 * they answer, and the ones that publish and delete it. The app's [NwcBackupState] and
 * `amy nwc backup` share them; when to publish and which wallets are stored is theirs.
 */
object NwcBackupActions {
    private const val TAG = "NwcBackup"

    /** Wisp's marker of a deleted backup, for readers that ignore NIP-09. */
    private val DELETED_TAG = arrayOf("deleted", "true")

    /** One filter per app's d-tag, so `limit = 1` yields the newest event of each. */
    fun filters(pubKey: HexKey): List<Filter> =
        NwcBackupFormat.RESTORE_D_TAGS.map { dTag ->
            Filter(
                kinds = listOf(AppSpecificDataEvent.KIND),
                authors = listOf(pubKey),
                tags = mapOf("d" to listOf(dTag)),
                limit = 1,
            )
        }

    /**
     * The wallets in the live backups among [events], those of Wisp, Sidecar and zap.cooking too,
     * each connection once. Null when no backup can be read.
     */
    suspend fun open(
        events: List<Event>,
        signer: NostrSigner,
    ): NwcBackupState.FoundNwcBackup? {
        val wallets = ArrayList<NwcBackupState.RestorableWallet>()
        val seen = HashSet<Nip47WalletConnect.Nip47URINorm>()
        var defaultId: String? = null
        for (event in NwcBackupFormat.liveBackups(events)) {
            val payload = decryptAndDecode(event, signer) ?: continue
            val dTag = NwcBackupFormat.dTagOf(event.tags) ?: continue
            if (dTag == NwcBackupFormat.D_TAG) defaultId = payload.defaultId
            payload.wallets.forEach { entry ->
                val key = entry.uri.normalize() ?: return@forEach
                if (seen.add(key)) wallets += NwcBackupState.RestorableWallet(entry, dTag, event.createdAt)
            }
        }
        if (wallets.isEmpty()) return null
        return NwcBackupState.FoundNwcBackup(
            wallets = wallets,
            defaultId = defaultId?.takeIf { id -> wallets.any { it.wallet.id == id } },
        )
    }

    private suspend fun decryptAndDecode(
        event: Event,
        signer: NostrSigner,
    ): NwcBackupPayload? =
        try {
            // decrypt also handles zap.cooking's older NIP-04 backups.
            NwcBackupFormat.decodePlaintext(signer.decrypt(event.content, event.pubKey))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to decrypt NWC backup ${event.id.take(8)}", e)
            null
        }

    /** The signed backup carrying [json] ([NwcBackupFormat.encode]), encrypted to the signer's own key. */
    suspend fun backup(
        signer: NostrSigner,
        json: String,
    ): AppSpecificDataEvent {
        val encrypted = signer.nip44Encrypt(json, signer.pubKey)
        return signer.sign(
            AppSpecificDataEvent.build(dTag = NwcBackupFormat.D_TAG, description = encrypted) {
                add(NwcBackupFormat.contentTag())
            },
        )
    }

    /** The empty event that replaces the backup, so a relay that ignores NIP-09 stops serving it too. */
    suspend fun tombstone(signer: NostrSigner): AppSpecificDataEvent =
        signer.sign(
            AppSpecificDataEvent.build(dTag = NwcBackupFormat.D_TAG, description = "") {
                add(DELETED_TAG)
            },
        )

    /** The NIP-09 deletion of the backup behind [tombstone], every version of it by address. */
    suspend fun deletion(
        signer: NostrSigner,
        tombstone: AppSpecificDataEvent,
    ): DeletionRequestEvent = signer.sign(DeletionRequestEvent.build(listOf(tombstone)))
}
