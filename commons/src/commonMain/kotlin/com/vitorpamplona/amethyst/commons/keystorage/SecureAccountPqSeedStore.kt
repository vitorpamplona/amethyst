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

import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedStore
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArrayOrNull
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

/**
 * The account's post-quantum (ML-DSA-44) seed in the platform's secure storage ([SecureKeyStorage]:
 * Android Keystore, the desktop keyring or vault, the iOS Keychain; a browser wraps this in
 * [PasswordPqSeedStore]), next to the account key, under
 * the alias `marmot-pq:<owner pubkey hex>` (`account-identity-proof-v3.md`, "Key management").
 *
 * Fail closed, as [AccountPqSeedStore] asks: [load] reads with [SecureKeyStorage.getPrivateKeyOrThrow],
 * so a locked or unreadable store throws instead of reading as "no seed", and marmot-kmp never mints a
 * replacement over a seed it could not see. A stored value that is not 32 bytes of hex also throws.
 * The seed is not part of any backup: it never leaves this store except as a kind 478 transfer inside
 * the account's own device group (a later step), which replaces it through `AccountPqIdentity.replaceSeed`.
 */
class SecureAccountPqSeedStore(
    private val slots: SecretSlots,
) : AccountPqSeedStore {
    /** The three operations this store needs from a secret storage, by opaque alias. */
    interface SecretSlots {
        suspend fun save(
            alias: String,
            secretHex: String,
        )

        /** Null only when the storage confirms the alias holds nothing; throws otherwise. */
        suspend fun loadOrThrow(alias: String): String?

        suspend fun delete(alias: String): Boolean
    }

    override suspend fun load(account: HexKey): ByteArray? {
        val hex = slots.loadOrThrow(alias(account)) ?: return null
        val seed = hex.hexToByteArrayOrNull()
        if (seed == null || seed.size != SEED_SIZE) throw SecureStorageException("The stored post-quantum seed is not $SEED_SIZE bytes")
        return seed
    }

    override suspend fun save(
        account: HexKey,
        seed: ByteArray,
    ) {
        require(seed.size == SEED_SIZE) { "A post-quantum seed is $SEED_SIZE bytes" }
        slots.save(alias(account), seed.toHexKey())
    }

    override suspend fun delete(account: HexKey) {
        slots.delete(alias(account))
    }

    companion object {
        const val ALIAS_PREFIX = "marmot-pq:"
        const val SEED_SIZE = 32

        /** The storage alias of [owner]'s seed: never an npub, so it cannot collide with an account key. */
        fun alias(owner: HexKey) = "$ALIAS_PREFIX${owner.lowercase()}"

        /** The production store, over the platform's [SecureKeyStorage]. */
        fun over(storage: SecureKeyStorage) =
            SecureAccountPqSeedStore(
                object : SecretSlots {
                    override suspend fun save(
                        alias: String,
                        secretHex: String,
                    ) = storage.savePrivateKey(alias, secretHex)

                    // A desktop key file whose password was skipped answers null too. As "no seed" that
                    // would have a new one made, and the kept one deleted when it can't be saved.
                    override suspend fun loadOrThrow(alias: String) =
                        storage.getPrivateKeyOrThrow(alias)
                            ?: if (storage.hasPrivateKey(alias)) throw KeyFileLockedException("The post-quantum seed is kept, but could not be read") else null

                    override suspend fun delete(alias: String) = storage.deletePrivateKey(alias)
                },
            )
    }
}
