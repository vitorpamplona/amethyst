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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.desktop.napplet

import com.vitorpamplona.amethyst.commons.connectedApps.consent.ConsentQueue
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConnectInfo
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConsentInfo
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the desktop's question windows show; how a question waits is QueuedNip46ConsentTest's (commonsUI). */
class DesktopNip46ConsentTest {
    @Test
    fun theWindowShowsTheOldestQuestionOfTheAppsItShows() {
        val connects = ConsentQueue<SignerConnectInfo, AppConnectResult>(AppConnectResult.Cancelled)
        val ops = ConsentQueue<SignerConsentInfo, SignerOpGrant>(SignerOpGrant.DenyOnce)
        runTest {
            val first = async { ops.ask(opInfo("A"), "nip46:x:a") }
            runCurrent()
            val second = async { connects.ask(connectInfo("B"), "nip46:x:b") }
            runCurrent()

            assertEquals("nip46:x:a", oldestQuestion({ true }, connects.pending.value, ops.pending.value)?.app)
            assertEquals("nip46:x:b", oldestQuestion({ it == "nip46:x:b" }, connects.pending.value, ops.pending.value)?.app)
            assertNull(oldestQuestion({ false }, connects.pending.value, ops.pending.value))

            first.cancel()
            second.cancel()
        }
    }

    @Test
    fun aQuestionsWindowIsNamedAfterTheAppItCarries() {
        assertEquals("B", consentTitle(connectInfo("B")))
        assertEquals("A", consentTitle(opInfo("A")))
        assertNull(consentTitle(connectInfo(" ")))
        assertNull(consentTitle("anything else"))
    }

    private fun connectInfo(title: String) = SignerConnectInfo(appletTitle = title, coordinate = "c", domain = "d")

    private fun opInfo(title: String) = SignerConsentInfo(appletTitle = title, coordinate = "c", op = NostrSignerOp.SignKind(1), operationSummary = "s", contentPreview = "p")
}
