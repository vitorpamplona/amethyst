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
package com.vitorpamplona.amethyst.commons.ui.connectedApps.consent

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConsentInfo
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.InMemoryNip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The dialog iOS and the web show a bunker's questions in. */
@OptIn(ExperimentalCoroutinesApi::class)
class Nip46ConsentDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val consent = QueuedNip46Consent(clientStore = { InMemoryNip46ClientStore() })
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun ask(
        title: String,
        kind: Int,
    ): Deferred<SignerOpGrant> =
        scope.async {
            consent.queues.signerOps.ask(
                SignerConsentInfo(appletTitle = title, coordinate = COORDINATE, op = NostrSignerOp.SignKind(kind), operationSummary = "sign $title", contentPreview = "text of $title"),
                COORDINATE,
            )
        }

    private fun show() = compose.setContent { AmethystPreviewTheme(dark = false) { Nip46ConsentDialogs(consent, accountViewModel = null) } }

    private fun waitForText(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aChoiceAnswersTheQuestionOnScreen() {
        val answer = ask("Publisher", 1)
        show()
        waitForText("Allow once")
        assertTrue(answer.isActive)

        val _ = compose.onNodeWithText("Allow once").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SignerOpGrant.AllowOnce, answer.getCompleted())
    }

    @Test
    fun questionsLeftOnScreenAreDenied() {
        val first = ask("Publisher", 1)
        val second = ask("Publisher", 5)
        show()
        waitForText("Allow 2")

        compose.mainClock.advanceTimeBy(QueuedNip46Consent.ANSWER_WITHIN_MS + 1_000)
        compose.waitForIdle()
        assertEquals(SignerOpGrant.DenyOnce, first.getCompleted())
        assertEquals(SignerOpGrant.DenyOnce, second.getCompleted())
        assertTrue(
            consent.queues.signerOps.pending.value
                .isEmpty(),
        )
    }

    private companion object {
        const val COORDINATE = "nip46:account:app"
    }
}
