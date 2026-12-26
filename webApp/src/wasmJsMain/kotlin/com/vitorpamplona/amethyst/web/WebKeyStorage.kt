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
package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.StoreAccountSessionStore
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageController
import com.vitorpamplona.amethyst.commons.keystorage.KeyStoragePrompts
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageStatus
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorage
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The browser's key storage as the shared UI sees it. Its actions run in [scope], the app's: the
 * screen that asked goes away with the login that follows, and must not cancel it.
 */
class WebKeyStorage(
    private val storage: SecureKeyStorage,
    override val prompts: KeyStoragePrompts,
    private val sessionStore: StoreAccountSessionStore,
    private val sessionManager: AccountSessionManager,
    private val scope: CoroutineScope,
) : KeyStorageController {
    override val status: StateFlow<KeyStorageStatus> get() = storage.status

    override val isBrowser: Boolean get() = true

    // There is no keyring to try again.
    override suspend fun retry(returnTo: Route?) = unlock(returnTo)

    /** Then an account that opened without its key, its password skipped, loads again with it. */
    override suspend fun unlock(returnTo: Route?) {
        scope
            .launch {
                storage.unlock()
                val readOnly = sessionManager.loggedInAccount()?.takeIf { !it.isWriteable() }
                if (readOnly == null) {
                    sessionManager.loginWithDefaultAccountIfLoggedOff()
                } else {
                    val npub =
                        readOnly.settings.keyPair.pubKey
                            .toNpub()
                    sessionStore.reloadWithKey(npub)?.let { sessionManager.startUI(it) { returnTo } }
                }
            }.join()
    }

    override suspend fun saveKeys() {
        scope
            .launch {
                storage.allowKeepingKeys()
                sessionStore.keepDeclinedKeys()
            }.join()
    }
}
