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
package com.vitorpamplona.amethyst.commons.account.startup

import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Carries out [StartupAccountOptions] on a [sessionManager], the same way on every front end: logs
 * in with the startup key or signs up the startup name, else opens the saved account through
 * [openSavedAccount], and adds the local relays to every account that logs in while it runs.
 *
 * [transientAccount] keeps the startup account's key and settings off the device: the desktop's
 * test runs, which must not stop at a keyring prompt. Android and iOS save it like any login, so
 * the next launch opens the same account.
 */
class StartupAccountRunner(
    private val options: StartupAccountOptions,
    private val sessionManager: AccountSessionManager,
    private val scope: CoroutineScope,
    private val transientAccount: Boolean,
    /** Opens the saved account, or the login screen: what a launch without options does. */
    private val openSavedAccount: suspend () -> Unit,
    /** The new account, once a startup sign-up made it (the desktop keeps its nsec in a file). */
    private val onSignedUp: (AccountSettings) -> Unit = {},
) {
    /** Starts the session. Call once, where the platform would otherwise open the saved account. */
    suspend fun startSession() {
        when {
            options.loginKey != null -> login(options.loginKey)
            options.signUpName != null -> signUp(options.signUpName)
            else -> openSavedAccount()
        }
    }

    /**
     * Adds the local relays to the local relay list of every account that logs in from now on
     * (only those it lacks), so the account reads and writes on them. Does nothing without any.
     * Returns the collector, which never ends on its own: a caller that applies new options
     * cancels it first, or every application adds another.
     */
    fun keepLocalRelaysAdded(): Job? {
        val relays = options.normalizedLocalRelays
        if (relays.isEmpty()) return null
        return scope.launch {
            sessionManager.accountContent
                .mapNotNull { (it as? AccountState.LoggedIn)?.account }
                .distinctUntilChanged()
                .collect { account ->
                    val current = account.localRelayList.flow.value
                    if (!current.containsAll(relays)) {
                        account.saveLocalRelayList((current + relays).toList())
                    }
                    Log.i(TAG) { "Local relays of ${account.pubKey.take(8)}: ${(current + relays).joinToString { it.url }}" }
                }
        }
    }

    /**
     * Logs in with [key]. A transient login reaches no keyring, password file or account list; a
     * domain's NIP-46 signer is never used, since it would wait on a remote approval. An unusable
     * key falls back to [openSavedAccount].
     */
    private fun login(key: String) {
        sessionManager.login(
            key = key,
            password = "",
            transientAccount = transientAccount,
            rememberKey = !transientAccount,
            allowRemoteSigner = false,
        ) { error ->
            Log.e(TAG) { "Could not log in with the startup key: ${error ?: "invalid key"}" }
            scope.launch { openSavedAccount() }
        }
    }

    /**
     * Signs up as the sign-up screen does with [name]: a new key, Amethyst's default relays (or
     * [StartupAccountOptions.effectiveSignUpRelays]) and lists published to them, and the follow
     * import to start on.
     */
    private suspend fun signUp(name: String) {
        val account =
            try {
                sessionManager.signUp(name, transientAccount = transientAccount, relays = options.effectiveSignUpRelays)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // signUp set the loading screen; without this it would stay there.
                Log.e(TAG, "Could not sign up at start", e)
                openSavedAccount()
                return
            }
        Log.i(TAG) { "Signed up ${account.keyPair.pubKey.toNpub()} as \"$name\" on ${options.effectiveSignUpRelays?.joinToString { it.url } ?: "the default relays"}" }
        onSignedUp(account)
    }

    companion object {
        private const val TAG = "StartupAccount"
    }
}
