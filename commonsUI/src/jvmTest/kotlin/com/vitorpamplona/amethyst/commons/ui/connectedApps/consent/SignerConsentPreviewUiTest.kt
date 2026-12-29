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

import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConsentInfo
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The signer's consent prompt draws in a window (desktop) or sheet (Android) of its own, outside
 * AmethystApp's composition, so it must provide the finders its note preview reads itself: ones
 * that read the cache and send nothing, since the asking app wrote the event.
 */
class SignerConsentPreviewUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val alice = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    /** LocalCache holds notes weakly: kept here so the issue outlives a collection. */
    private lateinit var issueNote: Note

    /** A loaded issue, under a new id so no other test's note in the shared cache can stand in for it. */
    private fun loadedIssue(): Note {
        val issue =
            EventFactory.create<Event>(
                KeyPair().pubKey.toHexKey(),
                alice,
                1_790_800_000,
                GitIssueEvent.KIND,
                arrayOf(arrayOf("a", "30617:$alice:amethyst"), arrayOf("subject", ISSUE_TITLE)),
                "It crashes",
                "0".repeat(128),
            )
        issueNote = LocalCache.getOrCreateNote(issue.id)
        issueNote.loadEvent(issue, LocalCache.getOrCreateUser(alice), emptyList())
        return issueNote
    }

    /** A request to sign a status closing [issue], for [account]. */
    private fun closeRequest(
        issue: Note,
        account: String,
    ) = SignerConsentInfo(
        appletTitle = "Some app",
        coordinate = "test",
        op = NostrSignerOp.SignKind(GitStatusClosedEvent.KIND),
        operationSummary = "Sign a status",
        contentPreview = "Closing as fixed",
        accountPubKey = account,
        previewTemplate =
            EventTemplate(
                1_790_900_000,
                GitStatusClosedEvent.KIND,
                arrayOf(arrayOf("e", issue.idHex, "", "root"), arrayOf("p", alice)),
                "Closing as fixed",
            ),
    )

    /** Shows the card for the request [info] builds for the account; returns that account's view model. */
    private fun show(info: (AccountViewModel) -> SignerConsentInfo): AccountViewModel {
        lateinit var shownWith: AccountViewModel
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            shownWith = accountViewModel
            AmethystPreviewTheme(dark = false) {
                SignerConsentCard(remember(accountViewModel) { info(accountViewModel) }, accountViewModel, onGrant = {})
            }
        }
        compose.waitForIdle()
        return shownWith
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Every text on screen, for a failure message. */
    private fun texts() =
        compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().flatMap {
            it.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { t -> t.text }
        }

    // A git status names its target issue by title, read through LocalEventFinder: the prompt
    // draws outside AmethystApp, and this crashed with "LocalUserFinderAccount not provided".
    @Test
    fun gitStatusPreviewRendersWithoutAppFinders() {
        val issue = loadedIssue()
        show { closeRequest(issue, it.account.pubKey) }
        assertTrue(shown(ISSUE_TITLE), "the status preview did not name its issue: ${texts()}")
    }

    // The asking app wrote the event: drawing it must not make the account fetch what it names.
    @Test
    fun previewSendsNothingThroughTheAccountsFinders() {
        val issue = loadedIssue()
        val accountViewModel = show { closeRequest(issue, it.account.pubKey) }
        assertTrue(shown(ISSUE_TITLE), "the status preview did not draw: ${texts()}")
        assertTrue(
            accountViewModel
                .dataSources()
                .eventFinder
                .allKeys()
                .isEmpty(),
            "the preview subscribed the account's event finder: " +
                accountViewModel
                    .dataSources()
                    .eventFinder
                    .allKeys()
                    .map { it.note.idHex.take(8) + ":" + it.note.event?.kind } + " issue=" + issue.idHex.take(8),
        )
        assertTrue(
            accountViewModel
                .dataSources()
                .userFinder
                .allKeys()
                .isEmpty(),
            "the preview subscribed the account's user finder",
        )
    }

    // With several accounts logged in, a request to another one must not be drawn as this one.
    @Test
    fun requestToAnotherAccountShowsNoNotePreview() {
        val issue = loadedIssue()
        show { closeRequest(issue, alice) }
        assertTrue(!shown(ISSUE_TITLE), "another account's request was drawn with this one: ${texts()}")
        assertTrue(shown("Closing as fixed"), "the text preview is missing: ${texts()}")
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()

        private const val ISSUE_TITLE = "Crash in preview"
    }
}
