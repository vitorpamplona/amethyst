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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.keystorage.KeyFileLockedException
import com.vitorpamplona.amethyst.commons.keystorage.KeyNotKeptException
import com.vitorpamplona.amethyst.commons.keystorage.PasswordPqSeedStore
import com.vitorpamplona.amethyst.commons.keystorage.PqSeedState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The account's post-quantum identity (`account-identity-proof-v3.md`) on its [MarmotManager]: on for
 * every account that can sign and whose seed this device keeps ([Account.pqSeedState]).
 */
object MarmotPqIdentity {
    /** Turns it on, or not, while [manager] is built: before anything mints a KeyPackage. */
    internal fun start(
        account: Account,
        manager: MarmotManager,
    ) {
        val seeds = account.marmotPqSeedStore ?: return
        val state = account.pqSeedState()
        if (state == PqSeedState.KEPT) install(account, manager, AccountPqIdentity(seeds, account.signer.pubKey))
        // The user took the private key back out of this device: the seed goes with it.
        if (state == PqSeedState.ACCOUNT_KEY_NOT_KEPT && !account.settings.rememberKey && !account.settings.transientAccount) {
            account.scope.launch {
                try {
                    seeds.delete(account.signer.pubKey)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("MarmotPqIdentity", "Could not delete the post-quantum seed of an account whose key is not kept", e)
                }
            }
        }
    }

    /**
     * Creates the key of an account that had none here ([PqSeedState.NOT_SET_UP]) and turns the
     * identity on. The seed is stored, and read back, before anything uses it; the caller then
     * replaces the KeyPackages (`AccountMarmotActions.ensureMarmotKeyPackagePublished`), and the leaves
     * follow on their own pass. Throws, with nothing changed, when it could not be stored.
     */
    internal suspend fun create(
        account: Account,
        manager: MarmotManager,
    ) {
        if (manager.pqIdentity != null) return
        val seeds = checkNotNull(account.marmotPqSeedStore as? PasswordPqSeedStore) { "This device creates its post-quantum key by itself" }
        check(account.pqSeedState() != PqSeedState.ACCOUNT_KEY_NOT_KEPT) { "The account's private key is not kept on this device" }
        seeds.askAgain()
        val identity = AccountPqIdentity(seeds, account.signer.pubKey)
        val _ = identity.keyPair()
        install(account, manager, identity)
        // What restoreAll does for an identity that is there from the start.
        manager.peerPqKeyPins?.restore()
        manager.restoreHeldWelcomes()
    }

    /** Peers' keys are pinned beside the chat settings. Pins and held invites are restored by restoreAll. */
    private fun install(
        account: Account,
        manager: MarmotManager,
        identity: AccountPqIdentity,
    ) {
        manager.pqIdentity = identity
        manager.peerPqKeyPins = PeerPqKeyPins(account.marmotLocalBlobs?.let { MarmotPqPinBlobStore(it) }, account.signer.pubKey)
        // Invites held for a key confirmation outlive a restart (the relay cursor moves on).
        manager.heldWelcomeStore = account.marmotLocalBlobs?.let { MarmotHeldWelcomeBlobStore(it) }
    }

    /** Whether [e] only says that the user skipped the password, or chose to keep nothing here. */
    fun isUsersChoice(e: Throwable): Boolean = generateSequence(e) { it.cause }.any { it is KeyNotKeptException || it is KeyFileLockedException }
}

/** Whether this device keeps a post-quantum seed for this account; null when it can't sign, or nothing here keeps seeds. */
fun Account.pqSeedState(): PqSeedState? =
    when (val seeds = marmotPqSeedStore.takeIf { signer.isWriteable() }) {
        null -> null
        is PasswordPqSeedStore -> seeds.stateOf(signer.pubKey, ownsKey = settings.keyPair.privKey != null)
        else -> PqSeedState.KEPT
    }
