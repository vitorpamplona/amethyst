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
package com.vitorpamplona.amethyst.commons.connectedApps.consent

import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.amethyst.commons.napplet.NappletPromptQueues
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SignerConsentAlertsTest {
    private val queues = NappletPromptQueues()
    private val away = MutableStateFlow(true)
    private val log = mutableListOf<String>()

    private fun TestScope.start(show: suspend (Boolean) -> Unit = { log += if (it) "connect" else "sign" }) {
        val alerts = SignerConsentAlerts(queues, away, show = show, clear = { log += "clear" })
        backgroundScope.launch { alerts.run() }
        runCurrent()
    }

    private fun TestScope.askToSign() =
        backgroundScope
            .async {
                queues.signerOps.ask(SignerConsentInfo(appletTitle = "A", coordinate = "c", op = NostrSignerOp.SignKind(1), operationSummary = "s", contentPreview = "p"))
            }.also { runCurrent() }

    private fun TestScope.askToConnect() = backgroundScope.async { queues.connects.ask(SignerConnectInfo(appletTitle = "A", coordinate = "c", domain = "d")) }.also { runCurrent() }

    @Test
    fun eachQuestionIsAnnouncedWhileAwayAndTakenDownWhenNoneIsLeft() =
        runTest {
            start()
            val connect = askToConnect()
            val sign = askToSign()
            assertEquals(listOf("connect", "sign"), log)

            queues.connects.pending.value
                .single()
                .answer(AppConnectResult.Blocked)
            runCurrent()
            assertEquals(listOf("connect", "sign"), log)

            queues.signerOps.pending.value
                .single()
                .dismiss()
            runCurrent()
            assertEquals(listOf("connect", "sign", "clear"), log)
            assertEquals(AppConnectResult.Blocked, connect.await())
            assertEquals(SignerOpGrant.DenyOnce, sign.await())
        }

    @Test
    fun aQuestionInFrontOfTheUserIsNotAnnounced() =
        runTest {
            away.value = false
            start()
            val sign = askToSign()
            away.value = true
            runCurrent()
            assertTrue(log.isEmpty())
            assertTrue(sign.isActive)
        }

    @Test
    fun comingBackTakesTheAnnouncementDownAndLeavesTheQuestion() =
        runTest {
            start()
            val sign = askToSign()
            away.value = false
            runCurrent()
            assertEquals(listOf("sign", "clear"), log)
            assertTrue(sign.isActive)
        }

    @Test
    fun anAnnouncementThatFailsDoesNotStopTheNext() =
        runTest {
            var tries = 0
            start(
                show = {
                    tries++
                    error("no notifications")
                },
            )
            val first = askToSign()
            val second = askToSign()
            assertEquals(2, tries)
            assertTrue(first.isActive && second.isActive)
        }
}
