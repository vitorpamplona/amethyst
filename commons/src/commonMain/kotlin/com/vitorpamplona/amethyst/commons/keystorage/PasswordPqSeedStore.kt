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
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.toNpub

/** Whether a device keeps a post-quantum seed for an account that can sign on it. */
enum class PqSeedState {
    /** It does, or will as soon as one is needed: the post-quantum identity is on. */
    KEPT,

    /** The user did not have the account's private key saved here, so no seed is kept either. */
    ACCOUNT_KEY_NOT_KEPT,

    /** The account signs elsewhere (an extension, a remote signer) and the user has not asked for a seed here yet. */
    NOT_SET_UP,
}

/**
 * [SecureAccountPqSeedStore] where secrets are kept only under a password the user chooses and types
 * at each visit (the browser: [PasswordKeys]). The seed gets the private keys' own protection, and
 * their rules:
 * - An account whose private key is kept here has its seed kept too, under the same password.
 * - One whose key the user chose not to keep has none ([PqSeedState.ACCOUNT_KEY_NOT_KEPT]). A seed
 *   for this visit only would be another key at each visit, which every contact is asked to confirm.
 * - One that signs through an extension or a remote signer has no password here and is asked for
 *   none, until the user creates the key in Settings ([PqSeedState.NOT_SET_UP]).
 *
 * Without a seed the account runs Marmot with its Nostr key alone. That is decided before the first
 * KeyPackage is made: an identity whose store then refuses the seed would publish none.
 */
class PasswordPqSeedStore(
    private val keys: PasswordSlots,
) : AccountPqSeedStore {
    /** [SecureAccountPqSeedStore.SecretSlots] that know what is kept without the password. */
    interface PasswordSlots : SecureAccountPqSeedStore.SecretSlots {
        /** Whether something is kept under [alias], locked or not. */
        fun has(alias: String): Boolean

        val isUnlocked: Boolean

        /** Lets a locked store, or one the user declined before in this visit, ask for its password again. */
        suspend fun askAgain()
    }

    private val seeds = SecureAccountPqSeedStore(keys)

    /** [ownsKey]: the account signs with a private key held by this app, not through another one. */
    fun stateOf(
        account: HexKey,
        ownsKey: Boolean,
    ): PqSeedState =
        when {
            ownsKey -> if (keys.has(account.hexToByteArray().toNpub())) PqSeedState.KEPT else PqSeedState.ACCOUNT_KEY_NOT_KEPT
            keys.has(SecureAccountPqSeedStore.alias(account)) -> PqSeedState.KEPT
            else -> PqSeedState.NOT_SET_UP
        }

    /** The password was not typed yet, or skipped: a seed kept here can't be read until it is. */
    val isLocked: Boolean get() = !keys.isUnlocked

    suspend fun askAgain() = keys.askAgain()

    /**
     * A skipped password reads as nothing there. For a seed that must throw instead: a null would have
     * a second one made, and the first deleted when that one can't be saved.
     */
    override suspend fun load(account: HexKey): ByteArray? {
        val seed = seeds.load(account)
        if (seed == null && keys.has(SecureAccountPqSeedStore.alias(account))) throw KeyFileLockedException("The post-quantum seed is kept, but locked")
        return seed
    }

    override suspend fun save(
        account: HexKey,
        seed: ByteArray,
    ) = seeds.save(account, seed)

    /** Needs no password. */
    override suspend fun delete(account: HexKey) = seeds.delete(account)
}
