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
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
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
 * AmethystApp's composition, so it must provide the finders its note preview reads itself.
 */
class SignerConsentPreviewUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val alice = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    private lateinit var issueNote: Note

    // A git status names its target issue by title, which it fetches through LocalEventFinder:
    // the crash was "LocalUserFinderAccount not provided".
    @Test
    fun gitStatusPreviewRendersWithoutAppFinders() {
        // The issue is loaded, so the preview names it in one line, the path that reads the finders.
        val issue =
            EventFactory.create<Event>(
                "d".repeat(64),
                alice,
                1_790_800_000,
                GitIssueEvent.KIND,
                arrayOf(arrayOf("a", "30617:$alice:amethyst"), arrayOf("subject", "Crash in preview")),
                "It crashes",
                "0".repeat(128),
            )
        // LocalCache holds notes weakly: kept here so it outlives a collection.
        issueNote = LocalCache.getOrCreateNote(issue.id)
        issueNote.loadEvent(issue, LocalCache.getOrCreateUser(alice), emptyList())
        val issueId = issue.id
        val template =
            EventTemplate<Event>(
                1_790_900_000,
                GitStatusClosedEvent.KIND,
                arrayOf(arrayOf("e", issueId, "", "root"), arrayOf("p", alice)),
                "Closing as fixed",
            )
        val info =
            SignerConsentInfo(
                appletTitle = "Some app",
                coordinate = "test",
                op = NostrSignerOp.SignKind(GitStatusClosedEvent.KIND),
                operationSummary = "Sign a status",
                contentPreview = "Closing as fixed",
                accountPubKey = alice,
                previewTemplate = template,
            )
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                SignerConsentCard(info, mockAccountViewModel(), onGrant = {})
            }
        }
        compose.waitForIdle()
        assertTrue(
            compose.onAllNodesWithText("Crash in preview", substring = true).fetchSemanticsNodes().isNotEmpty(),
            "the status preview did not name its issue: " +
                compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().flatMap {
                    it.config
                        .getOrNull(SemanticsProperties.Text)
                        .orEmpty()
                        .map { t -> t.text }
                },
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }
}
