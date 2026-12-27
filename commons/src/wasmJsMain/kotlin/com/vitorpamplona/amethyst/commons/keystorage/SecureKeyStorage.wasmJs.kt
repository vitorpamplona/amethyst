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
package com.vitorpamplona.amethyst.commons.keystorage

import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A browser has no OS keychain, so private keys are kept as the desktop keeps them without one: each
 * a NIP-49 `ncryptsec` under a password the user chooses, asked through [prompts] at each visit
 * ([PasswordKeys]). With no [prompts] attached nothing is kept.
 *
 * What is stored is useless without that password, unlike what the page encrypts by itself
 * ([WebSecretKey][com.vitorpamplona.amethyst.commons.model.preferences.WebSecretKey]). Once it is
 * typed, the password and the key are in the page's memory, where any script of the page could read
 * them: an extension (NIP-07) or a remote signer (NIP-46) keeps the key out of the page altogether.
 */
actual class SecureKeyStorage private actual constructor() {
    actual companion object {
        private const val KEY_FILE = "keys.ncryptsec.json"

        actual fun create(context: Any?): SecureKeyStorage = SecureKeyStorage()
    }

    /** Asks for the password. */
    var prompts: KeyStoragePrompts? = null

    // Read when first asked: the page's files must be open.
    private val keys by lazy { BrowserPasswordKeys(PersistentFiles.filesDirectory / KEY_FILE) }

    private val _status by lazy { MutableStateFlow(keys.status()) }

    /** Whether there are keys here and they are unlocked. Never a keyring's states. */
    val status: StateFlow<KeyStorageStatus> get() = _status

    private suspend fun <T> updatingStatus(block: suspend () -> T): T =
        try {
            block()
        } finally {
            _status.value = keys.status()
        }

    actual suspend fun savePrivateKey(
        npub: String,
        privKeyHex: String,
    ) = updatingStatus { keys.put(npub, privKeyHex, prompts) }

    actual suspend fun getPrivateKey(npub: String): String? = getPrivateKeyOrThrow(npub)

    /** Null too for a key whose password the user skipped, as on the desktop: the account opens without signing. */
    actual suspend fun getPrivateKeyOrThrow(npub: String): String? = updatingStatus { keys.get(npub, prompts) }

    actual suspend fun deletePrivateKey(npub: String): Boolean = updatingStatus { keys.delete(npub) }

    actual suspend fun hasPrivateKey(npub: String): Boolean = keys.has(npub)

    /**
     * The accounts' post-quantum seeds, beside the private keys and under the same password. Each is on
     * disk when its save returns ([BrowserPasswordKeys.write]), before anything is published with it.
     */
    fun pqSeedStore() =
        PasswordPqSeedStore(
            object : PasswordPqSeedStore.PasswordSlots {
                override fun has(alias: String) = keys.has(alias)

                override val isUnlocked get() = keys.isUnlocked

                override suspend fun askAgain() {
                    allowKeepingKeys()
                    unlock()
                }

                override suspend fun save(
                    alias: String,
                    secretHex: String,
                ) = savePrivateKey(alias, secretHex)

                override suspend fun loadOrThrow(alias: String) = getPrivateKeyOrThrow(alias)

                override suspend fun delete(alias: String) = deletePrivateKey(alias)
            },
        )

    /** Takes back this visit's "Don't save" (Save keys). */
    fun allowKeepingKeys() {
        keys.allowKeeping()
        _status.value = keys.status()
    }

    /** Asks for the password now (Unlock). */
    suspend fun unlock() = updatingStatus { keys.unlock(prompts) }
}
