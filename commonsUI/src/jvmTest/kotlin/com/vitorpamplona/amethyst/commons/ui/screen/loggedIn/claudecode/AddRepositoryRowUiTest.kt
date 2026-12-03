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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeWorkspaceViewModel
import com.vitorpamplona.amethyst.commons.claudecode.GitHubPullRequests
import com.vitorpamplona.amethyst.commons.claudecode.GitWorkspace
import com.vitorpamplona.amethyst.commons.claudecode.RepoPickerModel
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.claudecode.ClaudeBackend
import com.vitorpamplona.claudecode.process.ClaudeCodeStarter
import com.vitorpamplona.claudecode.session.ClaudeSessionStore
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Add repository" in a workstream's panel, rendered: the new workstream's picker offers the
 * repositories cloned here before, less the ones the workstream has, and Add clones the pick in.
 */
class AddRepositoryRowUiTest {
    companion object {
        // Set for the whole class: the composition's effects still touch Main while the rule tears it down.
        // So each test ends its ViewModels' work (cancelled and joined) itself: what comes back after
        // this class puts Main back fails whichever test runs next.
        private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        @JvmStatic
        @BeforeClass
        fun setMain() = Dispatchers.setMain(main)

        @JvmStatic
        @AfterClass
        fun resetMain() {
            Dispatchers.resetMain()
            main.close()
        }
    }

    @get:Rule
    val compose = createComposeRule()

    private lateinit var tmp: File
    private lateinit var scope: CoroutineScope
    private lateinit var service: ClaudeCodeService
    private val realGh = GitHubPullRequests.runGh

    @Before
    fun setUp() {
        // No GitHub here: the panel's rows (`gh pr view`) and its picker (`gh repo list`, `gh search
        // repos`) get "offline" at once, and whatever `gh` is installed is never asked.
        GitHubPullRequests.runGh = { _, _, _ -> GitWorkspace.Result(1, "offline") }
        tmp = Files.createTempDirectory("add-repo-ui").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        service =
            ClaudeCodeService(
                backend = ClaudeBackend(ClaudeSessionStore(File(tmp, "config")), ClaudeCodeStarter { _, _ -> throw IOException("not in tests") }, findExecutable = { null }),
                scope = scope,
                agentWorkspaces = AgentWorkspaces(File(tmp, "agents")),
            )
    }

    @After
    fun tearDown() {
        scope.cancel()
        GitHubPullRequests.runGh = realGh
        tmp.deleteRecursively()
    }

    private fun git(
        dir: File,
        vararg args: String,
    ) {
        val p =
            ProcessBuilder(listOf("git", "-c", "user.email=t@t", "-c", "user.name=T") + args)
                .directory(dir)
                .redirectErrorStream(true)
                .start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
    }

    /** A bare repository with one commit, as a `file://` URL. */
    private fun remote(name: String): String {
        val bare = File(tmp, "remotes/$name.git").apply { mkdirs() }
        git(bare, "init", "--quiet", "--bare", "-b", "main")
        val seed = File(tmp, "seed-$name").apply { mkdirs() }
        git(seed, "init", "--quiet", "-b", "main")
        File(seed, "README.md").writeText("# $name\n")
        git(seed, "add", ".")
        git(seed, "commit", "--quiet", "-m", "init")
        git(bare, "fetch", "--quiet", seed.absolutePath, "main:main")
        return bare.toURI().toString().replaceFirst("file:/", "file:///")
    }

    private fun shot(name: String) {
        val file = File(System.getProperty("java.io.tmpdir"), "add-repository-$name.png")
        ImageIO.write(compose.onRoot().captureToImage().toAwtImage(), "png", file)
        println("UI-SHOT ${file.absolutePath}")
    }

    @Test
    fun picksARepositoryClonedHereBeforeAndAddsIt() {
        val (appUrl, libUrl) = remote("app") to remote("lib")
        val ws = runBlocking { service.agentWorkspaces.create(listOf(appUrl), "Work", agentId = "claude") }
        // lib was cloned here before, by another workstream: the picker knows it.
        runBlocking { service.agentWorkspaces.create(listOf(libUrl), "Earlier", agentId = "claude") }
        runBlocking { service.refresh() }
        val chat = service.newChat(File(ws.dir), PermissionMode.AUTO)
        val viewModel = ClaudeCodeWorkspaceViewModel(service, chat.key)
        viewModel.refresh()
        compose.waitUntil(30_000) { viewModel.rows.value.size == 1 }
        val picker = RepoPickerModel(service, scope)
        var done = false

        compose.setContent { AmethystPreviewTheme(dark = false) { AddRepositoryRow(viewModel, picker) { done = true } } }

        val lib = AgentWorkspaces.ownerAndName(libUrl)
        val app = AgentWorkspaces.ownerAndName(appUrl)
        compose.waitUntil(30_000) { compose.onAllNodesWithText(lib).fetchSemanticsNodes().isNotEmpty() }
        // Nothing picked yet: the button doesn't count one.
        assertTrue(compose.onAllNodesWithText("Add 1 repository").fetchSemanticsNodes().isEmpty())
        // The workstream's own repository is no choice.
        assertTrue(compose.onAllNodesWithText(app).fetchSemanticsNodes().isEmpty(), "offered $app, which the workstream has")
        shot("1-offered")

        compose.onNodeWithText(lib).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Add 1 repository").fetchSemanticsNodes().isNotEmpty() }
        // Picked: a chip, and no longer a suggestion.
        assertEquals(1, compose.onAllNodesWithText(lib).fetchSemanticsNodes().size, "$lib is both picked and offered")
        shot("2-picked")
        compose.onNodeWithText("Add 1 repository").performClick()
        compose.waitUntil(60_000) { done }
        // The panel reads the workstream again, and the picker follows it.
        compose.waitUntil(30_000) { viewModel.rows.value.size == 2 }
        compose.waitForIdle()
        // In the workstream now: neither picked nor offered.
        assertTrue(compose.onAllNodesWithText(lib).fetchSemanticsNodes().isEmpty(), "$lib is still offered after it was added")
        shot("3-added")

        val repos =
            service.agentWorkspaces
                .get(ws.id)
                ?.repos
                .orEmpty()
        assertEquals(listOf(appUrl, libUrl), repos.map { it.url })
        assertTrue(File(ws.dir, repos.last().name).resolve(".git").exists())
        runBlocking {
            viewModel.viewModelScope.coroutineContext.job
                .cancelAndJoin()
        }
    }

    @Test
    fun thePanelsPlusOpensThePickerAndTheAddedRepositoryJoinsTheList() {
        val (appUrl, libUrl) = remote("app") to remote("lib")
        val ws = runBlocking { service.agentWorkspaces.create(listOf(appUrl), "Work", agentId = "claude") }
        runBlocking { service.agentWorkspaces.create(listOf(libUrl), "Earlier", agentId = "claude") }
        runBlocking { service.refresh() }
        val chat = service.newChat(File(ws.dir), PermissionMode.AUTO)
        // The panel's ViewModel is kept here, not by the rule: the test ends its work itself, below.
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            }
        var shown by mutableStateOf(true)

        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                AmethystPreviewTheme(dark = false) {
                    if (shown) PullRequestsPanel(key = chat.key, busy = false, nav = mockk(relaxed = true), width = 420.dp, items = emptyList(), cwd = ws.dir, service = service)
                }
            }
        }
        // The workstream's one repository, and the + beside "Changes".
        compose.waitUntil(30_000) { compose.onAllNodesWithText("app").fetchSemanticsNodes().isNotEmpty() }
        shot("panel-1-before")
        compose.onNodeWithContentDescription("Add repository").performClick()

        val lib = AgentWorkspaces.ownerAndName(libUrl)
        compose.waitUntil(30_000) { compose.onAllNodesWithText(lib).fetchSemanticsNodes().isNotEmpty() }
        shot("panel-2-picker")
        compose.onNodeWithText(lib).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Add 1 repository").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Add 1 repository").performClick()

        // The picker closes, and the panel lists the new clone beside the first.
        compose.waitUntil(60_000) {
            compose.onAllNodesWithText("lib").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Add 1 repository").fetchSemanticsNodes().isEmpty()
        }
        compose.waitForIdle()
        shot("panel-3-after")
        assertEquals(
            listOf(appUrl, libUrl),
            service.agentWorkspaces
                .get(ws.id)
                ?.repos
                ?.map { it.url },
        )

        // The panel's last refresh still looks at the clones' checks after it lists them, on IO,
        // and comes back on Main: it ends here, while Main is still set.
        val panel = ViewModelProvider.create(owner)["ClaudeCodePullRequestsPanel-${chat.key}", ClaudeCodeWorkspaceViewModel::class]
        shown = false
        compose.waitForIdle()
        runBlocking {
            panel.viewModelScope.coroutineContext.job
                .cancelAndJoin()
        }
        owner.viewModelStore.clear()
    }
}
