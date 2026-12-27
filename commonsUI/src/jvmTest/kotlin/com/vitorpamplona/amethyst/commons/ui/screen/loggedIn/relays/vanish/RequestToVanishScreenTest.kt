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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.vanish

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.notices.VanishRequestNotSent
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11Fetcher
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.vanish_all_relays
import com.vitorpamplona.amethyst.commons.resources.vanish_request_sent
import com.vitorpamplona.amethyst.commons.resources.vanish_send_request
import com.vitorpamplona.amethyst.commons.ui.components.toasts.NoticeToastMsg
import com.vitorpamplona.amethyst.commons.ui.components.toasts.ResourceToastMsg
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.compose.resources.getString
import org.junit.Rule
import org.junit.rules.ExternalResource
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A NIP-46 bunker or a signer app answers late, or says no. The request is irreversible, so the
 * screen says it was sent, and closes, only once the signer signed it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RequestToVanishScreenTest {
    // Outside the compose rule, so the dispatcher is still there when the scene closes.
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() {
                scope.cancel()
                Dispatchers.resetMain()
            }
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val signer = SlowVanishSigner(KeyPair())
    private val leftScreen = AtomicInteger()

    private val allRelays = runBlocking { getString(Res.string.vanish_all_relays) }
    private val send = runBlocking { getString(Res.string.vanish_send_request) }

    /** Fills the form for every relay and confirms it, up to the signer being asked. */
    private fun confirmVanishFromEverywhere(): AccountViewModel {
        val accountViewModel = previewAccountViewModel(signer.keyPair, scope, signer)
        val nav =
            object : INav by EmptyNav() {
                override fun popBack() {
                    leftScreen.incrementAndGet()
                }
            }
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                RequestToVanishScreen(Nip11CachedRetriever(Nip11Fetcher.Offline), accountViewModel, nav)
            }
        }

        compose.onNodeWithText(allRelays).performScrollTo().performClick()
        compose.onNodeWithText(send).performScrollTo().performClick()
        // The dialog's button, over the form's.
        compose.onAllNodesWithText(send).onLast().performClick()
        compose.waitUntil(10_000) { signer.asked.isCompleted }
        compose.waitForIdle()
        return accountViewModel
    }

    @Test
    fun saysItWasSentOnlyOnceTheSignerSigned() {
        val accountViewModel = confirmVanishFromEverywhere()

        assertNull(accountViewModel.toastManager.toasts.value, "nothing was sent yet")
        assertEquals(0, leftScreen.get())
        compose.onNodeWithText(send).assertIsNotEnabled()

        signer.answer.complete(null)
        compose.waitUntil(10_000) { leftScreen.get() > 0 }

        assertEquals(1, leftScreen.get())
        assertEquals(Res.string.vanish_request_sent, assertIs<ResourceToastMsg>(accountViewModel.toastManager.toasts.value).resourceId)
    }

    @Test
    fun aRefusalStaysOnTheScreenAndSaysWhy() = staysAfter(SignerExceptions.ManuallyUnauthorizedException("User has rejected the request."), PostNotSent.Reason.SignerRefused)

    @Test
    fun aTimeoutStaysOnTheScreenAndSaysWhy() = staysAfter(SignerExceptions.TimedOutException("User didn't accept or reject in time."), PostNotSent.Reason.SignerTimedOut)

    private fun staysAfter(
        failure: SignerExceptions,
        reason: PostNotSent.Reason,
    ) {
        val accountViewModel = confirmVanishFromEverywhere()

        signer.answer.complete(failure)
        compose.waitUntil(10_000) { accountViewModel.toastManager.toasts.value != null }

        val toast = assertIs<NoticeToastMsg>(accountViewModel.toastManager.toasts.value)
        assertEquals(reason, assertIs<VanishRequestNotSent>(toast.notice).reason)
        // Ready to try again.
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithText(send).assertIsEnabled() }.isSuccess }
        assertEquals(0, leftScreen.get())
    }
}

/** Signs with a local key, but a request to vanish only once [answer] comes: null signs it, an exception is thrown. */
private class SlowVanishSigner(
    val keyPair: KeyPair,
    private val inner: NostrSignerInternal = NostrSignerInternal(keyPair),
) : NostrSigner(inner.pubKey) {
    val asked = CompletableDeferred<Unit>()
    val answer = CompletableDeferred<Exception?>()

    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        if (kind == RequestToVanishEvent.KIND) {
            asked.complete(Unit)
            answer.await()?.let { throw it }
        }
        return inner.sign(createdAt, kind, tags, content)
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey): HexKey = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String): String = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = false
}
