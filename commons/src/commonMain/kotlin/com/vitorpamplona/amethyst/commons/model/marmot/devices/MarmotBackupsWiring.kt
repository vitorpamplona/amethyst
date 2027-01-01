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

import com.vitorpamplona.marmot.features.accountSync.BackupBlobs
import com.vitorpamplona.marmot.features.accountSync.BackupLedger
import com.vitorpamplona.marmot.features.accountSync.BackupLedgerStore
import com.vitorpamplona.marmot.features.accountSync.RecoveryKeys
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * The backup ledger (marmot-kmp's versioned [BackupLedger]: the backup no relay accepted yet, the
 * blobs condemned for deletion, the takeover clock and, while no device group is trusted, the
 * recovery key's public half) in the app's encrypted blobs. It never holds words or private keys.
 */
class MarmotBackupLedgerStore(
    private val blobs: DeviceGroupBlobs,
) : BackupLedgerStore {
    override suspend fun load(): BackupLedger? = blobs.load(NAME)?.let { BackupLedger.decode(it) }

    override suspend fun save(ledger: BackupLedger) = blobs.save(NAME, ledger.encode())

    companion object {
        const val NAME = "marmot_backup_ledger"
    }
}

/** marmot-kmp's [BackupBlobs] over the front end's Blossom client, uploads and deletes signed by the account (BUD-11). */
class MarmotHistoryBackupBlobs(
    private val blobs: MarmotHistoryBlobs,
) : BackupBlobs {
    override suspend fun upload(bytes: ByteArray): String? = blobs.uploadAsAccount(bytes)

    override suspend fun upload(
        bytes: ByteArray,
        before: suspend (server: String) -> Unit,
    ): String? = blobs.uploadAsAccount(bytes, before)

    override suspend fun fetch(
        url: String,
        maxBytes: Long,
    ): ByteArray? = blobs.fetch(url, maxBytes)

    override suspend fun delete(
        server: String,
        sha256: HexKey,
    ): Boolean = blobs.deleteAsAccount(server, sha256)
}

/**
 * Turning backups on (`account-sync.md` "The account's recovery key", steps 1 and 2): fresh 24
 * words shown once, and the two positions the user types back. Kept in memory by the screen or
 * verb that shows them, never written anywhere.
 */
class RecoveryWordsSetup(
    val words: List<String>,
    /** 0-based positions, ascending. */
    val positions: List<Int>,
) {
    fun confirms(typed: List<String>): Boolean = RecoveryKeys.confirms(words, positions, typed)

    override fun toString(): String = "RecoveryWordsSetup(<secret>, positions=$positions)"

    companion object {
        fun fresh(): RecoveryWordsSetup {
            val words = RecoveryKeys.generateWords()
            return RecoveryWordsSetup(words, RecoveryKeys.confirmationPositions(words.size))
        }
    }
}

/** What [MarmotDevices.enableBackups] did. */
enum class BackupEnableResult {
    /** The typed words did not match. */
    MISMATCH,

    /** Another device changed the account entry since this one read it: read again and retry. */
    CHANGED,

    /** No relay confirmed the roster update; nothing changed. */
    NOT_CONFIRMED,

    ENABLED,
}

/** Backups as a devices screen shows them. */
data class MarmotBackupsSnapshot(
    val enabled: Boolean = false,
    val isWriter: Boolean = false,
    /** The writer's label, when another device writes. */
    val writerLabel: String? = null,
    /** This device trusts no device group and keeps the key itself. */
    val keptLocally: Boolean = false,
    val lastBackupAt: Long? = null,
    /** The recovery key is a 12-word v1 key: the screen asks for new words. */
    val legacyKey: Boolean = false,
)
