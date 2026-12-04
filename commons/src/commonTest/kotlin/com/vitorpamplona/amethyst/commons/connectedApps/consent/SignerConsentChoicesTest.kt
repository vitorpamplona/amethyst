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

import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SensitiveSignerOps
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Security review 2026-12-04 #12a/#12e/#12f: what the consent prompts offer and show. */
class SignerConsentChoicesTest {
    private fun info(
        op: NostrSignerOp,
        narrowOp: NostrSignerOp? = null,
    ) = SignerConsentInfo(appletTitle = "App", coordinate = "c", op = op, operationSummary = "s", contentPreview = "", narrowOp = narrowOp)

    private fun pending(
        token: String,
        op: NostrSignerOp,
    ): PendingConsent = ConsentQueue.Request(token, "c", info(op), 0L, SignerOpGrant.DenyOnce)

    @Test
    fun sensitiveOpsAreTheDestructiveKindsAndBroadDecrypt() {
        for (kind in listOf(0, 3, 5, 9321, 10000, 10001, 10002, 10006, 10007, 10030, 10050, 17375, 22242, 27235, 30000, 30002, 30003)) {
            assertTrue(SensitiveSignerOps.isSensitive(NostrSignerOp.SignKind(kind)), "kind $kind")
        }
        assertTrue(SensitiveSignerOps.isSensitive(NostrSignerOp.Decrypt))
        for (kind in listOf(1, 6, 7, 1111, 30023, 30315, 9734)) {
            assertFalse(SensitiveSignerOps.isSensitive(NostrSignerOp.SignKind(kind)), "kind $kind")
        }
        assertFalse(SensitiveSignerOps.isSensitive(NostrSignerOp.Encrypt))
        assertFalse(SensitiveSignerOps.isSensitive(NostrSignerOp.DecryptFrom("1".repeat(64))))
    }

    @Test
    fun aSensitivePromptOffersNoStandingGrant() {
        assertFalse(SignerConsentChoices.offersStandingGrant(info(NostrSignerOp.SignKind(3))))
        assertFalse(SignerConsentChoices.offersStandingGrant(info(NostrSignerOp.Decrypt, NostrSignerOp.DecryptFrom("1".repeat(64)))))
        assertTrue(SignerConsentChoices.offersStandingGrant(info(NostrSignerOp.SignKind(1))))
    }

    @Test
    fun theBatchSheetDoesNotPreselectSensitiveRequests() {
        val batch = listOf(pending("a", NostrSignerOp.SignKind(1)), pending("b", NostrSignerOp.SignKind(5)), pending("c", NostrSignerOp.Decrypt))

        assertEquals(setOf("a"), SignerConsentChoices.initiallySelected(batch))
    }

    @Test
    fun rememberInTheBatchSheetNeverStoresASensitiveGrant() {
        val note = info(NostrSignerOp.SignKind(1))
        val wipe = info(NostrSignerOp.SignKind(3))
        val alice = NostrSignerOp.DecryptFrom("1".repeat(64))

        assertEquals(SignerOpGrant.AllowForOp(NostrSignerOp.SignKind(1)), SignerConsentChoices.batchGrant(note, remember = true))
        assertEquals(SignerOpGrant.AllowOnce, SignerConsentChoices.batchGrant(wipe, remember = true))
        assertEquals(SignerOpGrant.AllowOnce, SignerConsentChoices.batchGrant(note, remember = false))
        // The per-conversation decrypt grant is the one a decrypt may remember.
        assertEquals(SignerOpGrant.AllowForOp(alice), SignerConsentChoices.batchGrant(info(NostrSignerOp.Decrypt, alice), remember = true))
    }

    @Test
    fun anAuthorChosenTitleIsKeptToOneShortLine() {
        assertEquals("Amethyst wants to sign in", ConsentText.singleLine("Amethyst\nwants\tto\r\n sign in"))
        assertEquals("a b", ConsentText.singleLine("a\u2028b"))
        assertEquals("evil txt.exe", ConsentText.singleLine("evil\u202Etxt.exe"))
        val long = "x".repeat(200)
        val cut = ConsentText.singleLine(long)
        assertEquals(ConsentText.MAX_TITLE_CHARS, cut.length)
        assertTrue(cut.endsWith("…"))
        assertEquals("Plain title", ConsentText.singleLine("Plain title"))
    }
}
