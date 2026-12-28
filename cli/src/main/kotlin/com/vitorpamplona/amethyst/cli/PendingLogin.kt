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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.secrets.IdentitySecret
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable

/**
 * A `bunker://` login that sent its `connect` and has no answer yet. The signer may have taken the
 * address's single-use secret for our key, so the key is kept: the same address logs in with it
 * again, where a new key would be refused.
 */
@Serializable
data class PendingLogin(
    val remotePubkey: String,
    val relays: List<String>,
    /** SHA-256 of the address's secret: enough to know the address again. */
    val connectSecretHash: String? = null,
    val clientPubkey: String,
    val secret: IdentitySecret,
) {
    fun isFor(bunker: Bunker): Boolean = remotePubkey == bunker.remotePubkey && relays.toSet() == bunker.relays.toSet() && connectSecretHash == hash(bunker.connectSecret)

    companion object {
        fun of(
            bunker: Bunker,
            clientPubkey: String,
            secret: IdentitySecret,
        ) = PendingLogin(bunker.remotePubkey, bunker.relays, hash(bunker.connectSecret), clientPubkey, secret)

        private fun hash(secret: String?): String? = secret?.let { sha256(it.encodeToByteArray()).toHexKey() }

        fun load(dataDir: DataDir): PendingLogin? =
            dataDir.pendingLoginFile
                .takeIf { it.isFile }
                ?.let { file -> runCatching { CliJson.sparseFiles.decodeFromString<PendingLogin>(file.readText()) }.getOrNull() }

        fun save(
            dataDir: DataDir,
            pending: PendingLogin,
        ) = SecureFileIO.writeTextAtomic(dataDir.pendingLoginFile, CliJson.sparseFiles.encodeToString(pending))

        /** The login is over: its key now belongs to the account, or was deleted by [discard]. */
        fun clear(dataDir: DataDir) {
            val file = dataDir.pendingLoginFile
            if (!file.delete() && file.exists()) Log.w("PendingLogin") { "could not delete $file" }
        }

        /** Deletes the client [key] of a login that did not end well, unless the account already signs with it (`--replace`). */
        fun dropKey(
            dataDir: DataDir,
            key: IdentitySecret,
        ) {
            if (dataDir.loadIdentityFileOrNull()?.secret != key) dataDir.deleteSecret(key)
        }

        /** Deletes the key of [pending], a login that is over, unless it is [keep], the key of the one that replaced it. */
        fun deleteKey(
            dataDir: DataDir,
            pending: PendingLogin,
            keep: IdentitySecret,
        ) {
            if (pending.secret != keep) dropKey(dataDir, pending.secret)
        }

        /** Undoes a login that asked nobody anything: its [key] goes, and the [earlier] pending login is back. */
        fun forget(
            dataDir: DataDir,
            key: IdentitySecret,
            earlier: PendingLogin?,
        ) {
            if (earlier?.secret != key) dropKey(dataDir, key)
            if (earlier == null) clear(dataDir) else save(dataDir, earlier)
        }

        /** Forgets the pending login and its key, unless that is [keep], the key of the login that replaces it. Whether there was one. */
        fun discard(
            dataDir: DataDir,
            keep: IdentitySecret? = null,
        ): Boolean {
            val pending = load(dataDir)
            pending?.secret?.takeIf { it != keep }?.let { dropKey(dataDir, it) }
            clear(dataDir)
            return pending != null
        }
    }
}
