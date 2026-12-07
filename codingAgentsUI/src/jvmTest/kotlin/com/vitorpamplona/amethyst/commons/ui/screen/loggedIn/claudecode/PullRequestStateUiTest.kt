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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.PullRequestInfo
import com.vitorpamplona.amethyst.commons.claudecode.WorkspaceRepo
import com.vitorpamplona.amethyst.commons.claudecode.WorkspaceRepoRow
import com.vitorpamplona.amethyst.commons.claudecode.WorkspaceRepoStatus
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A pull request's row in the Changes panel: an open one keeps GitHub's state dot, a merged or
 * closed one is done and says so in a pill, with no dot, and a merged one shows no line counts.
 */
class PullRequestStateUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun row(
        name: String,
        state: String,
        number: Int,
    ) = WorkspaceRepoRow(
        status = WorkspaceRepoStatus(WorkspaceRepo("https://github.com/o/$name.git", name, "main", "agent/x"), ahead = 0, uncommitted = 0),
        pullRequest = PullRequestInfo("https://github.com/o/$name/pull/$number", state, isDraft = false, title = "build: warnings as errors", number = number, additions = 120, deletions = 30),
        draftTitle = "",
        draftBody = "",
    )

    @Test
    fun aMergedOrClosedPullRequestShowsAPillAndNoDot() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Surface {
                    Column(Modifier.width(320.dp)) {
                        listOf(row("open-repo", "OPEN", 1), row("merged-repo", "MERGED", 2), row("closed-repo", "CLOSED", 3)).forEach {
                            PanelRow(it, onChanges = {}, onOpenPullRequest = {}, onPropose = {}, onAskToCommit = {})
                        }
                    }
                }
            }
        }
        val file = File(System.getProperty("java.io.tmpdir"), "pull-request-state.png")
        ImageIO.write(compose.onRoot().captureToImage().toAwtImage(), "png", file)
        println("UI-SHOT ${file.absolutePath}")

        // The pills: one per done pull request.
        assertEquals(1, compose.onAllNodesWithText("Merged").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("Closed").fetchSemanticsNodes().size)
        // The state icon of each row carries its state as its description; only the open one has a
        // dot too, whose tooltip says the same, so its label shows once and the others' only in text.
        assertEquals(1, compose.onAllNodesWithContentDescription("Pull request open").fetchSemanticsNodes().size)
        // A merged one has no lines left to change: only the open and the closed rows count theirs.
        assertEquals(2, compose.onAllNodesWithText("+120").fetchSemanticsNodes().size)
    }
}
