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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitUiFeature
import com.vitorpamplona.amethyst.commons.relayClient.event.LocalEventFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinder
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinderAccount
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeatures
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.utils.EventFactory
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The NIP-34 cards of [NoteSpecCardsUiTest], drawn with [GitUiFeature] installed: a status draws its
 * content and commits, and a legacy reply (1622) names the issue and repository it sits in.
 */
@OptIn(ExperimentalTestApi::class)
class GitNoteSpecCardsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val alice = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val bob = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"

    /** LocalCache holds notes weakly: the fixtures are kept here so they outlive a collection. */
    private val held = ArrayList<Note>()

    private val nav = mockk<INav>(relaxed = true)

    private fun id(seed: String) = seed.repeat(64 / seed.length)

    private fun event(
        seed: String,
        kind: Int,
        tags: Array<Array<String>>,
        content: String = "",
        pubKey: String = alice,
        createdAt: Long = 1_790_900_000,
    ): Event = EventFactory.create(id(seed), pubKey, createdAt, kind, tags, content, "0".repeat(128))

    /** The note for [event] as the cache stores it, or loaded into its note when the cache declines it. */
    private fun consume(event: Event): Note {
        val note = if (event.kind in 30000..39999 || event.kind in 10000..19999 || event.kind == 3) addressable(event) else LocalCache.getOrCreateNote(event.id)
        held += note
        LocalCache.justConsume(event, null, wasVerified = true)
        if (note.event == null) note.loadEvent(event, LocalCache.getOrCreateUser(event.pubKey), emptyList())
        assertTrue(note.event != null, "could not load ${event.kind}:${event.id}")
        return note
    }

    private fun addressable(event: Event): Note {
        val d = event.tags.firstOrNull { it.size > 1 && it[0] == "d" }?.get(1) ?: ""
        return LocalCache.getOrCreateAddressableNote(Address(event.kind, event.pubKey, d))
    }

    private fun show(
        note: Note,
        quotesLeft: Int = 2,
    ) {
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                // The finders AmethystApp provides at its root, which git and community cards reach for.
                CompositionLocalProvider(
                    LocalUserFinder provides accountViewModel.dataSources().userFinder,
                    LocalUserFinderAccount provides accountViewModel.account,
                    LocalEventFinder provides accountViewModel.dataSources().eventFinder,
                ) {
                    NoteCompose(baseNote = note, quotesLeft = quotesLeft, accountViewModel = accountViewModel, nav = nav)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Every text on screen, for a failure message. */
    private fun texts() =
        compose
            .onAllNodes(hasText("", substring = true))
            .fetchSemanticsNodes()
            .flatMap { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .map { it.text }
            }.joinToString(" | ")

    // ---------------------------------------------------------------------------------------------
    // NIP-34 status (1630-1633) and the legacy reply (1622)
    // ---------------------------------------------------------------------------------------------

    private fun repository() = consume(event("b7", 30617, arrayOf(arrayOf("d", "garden-app"), arrayOf("name", "Garden App"))))

    private fun issue(seed: String) = consume(event(seed, 1621, arrayOf(arrayOf("a", "30617:$alice:garden-app"), arrayOf("subject", "Crash when watering")), "It crashes."))

    // 1631: `content` is markdown, drawn by the rich text viewer; the `merge-commit` and
    // `applied-as-commits` tags name the commits.
    @Test
    fun gitAppliedStatusShowsContentAndCommits() {
        repository()
        val target = issue("b8")
        val duplicate = consume(event("b9", 1, emptyArray(), "The older report"))
        show(
            consume(
                event(
                    "c9",
                    1631,
                    arrayOf(
                        arrayOf("e", target.idHex, "", "root"),
                        arrayOf("p", alice),
                        arrayOf("merge-commit", "0123456789abcdef0123456789abcdef01234567"),
                        arrayOf("applied-as-commits", "89abcdef0123456789abcdef0123456789abcdef", "fedcba9876543210fedcba9876543210fedcba98"),
                    ),
                    "Fixed, see nostr:${NNote.create(duplicate.idHex)}",
                ),
            ),
        )
        assertTrue(shown("0123456"), "the merge commit is missing")
        assertTrue(shown("89abcde"), "the applied commits are missing")
        assertTrue(shown("Fixed,"), "the content is missing")
        // The rich text viewer lays a paragraph out word by word (the test's plain platform draws
        // each word, link and mention as its own text); a plain Text is one node with all of it.
        assertTrue(!shown("Fixed, see"), "the content is printed as one plain text instead of by the rich text viewer: " + texts())
    }

    // A legacy 1622 reply to another reply names the issue it belongs to and its repository.
    @Suppress("DEPRECATION")
    @Test
    fun legacyGitReplyShowsItsIssueAndRepository() {
        repository()
        val root = issue("d4")
        val first = consume(event("d5", 1622, arrayOf(arrayOf("a", "30617:$alice:garden-app"), arrayOf("e", root.idHex, "", "root")), "Can you share a log?", pubKey = bob))
        show(
            consume(
                event(
                    "d6",
                    1622,
                    arrayOf(arrayOf("a", "30617:$alice:garden-app"), arrayOf("e", root.idHex, "", "root"), arrayOf("e", first.idHex, "", "reply")),
                    "Here it is",
                ),
            ),
        )
        assertTrue(shown("Crash when watering"), "the reply does not name its issue")
        assertTrue(shown("Garden App"), "the reply does not name its repository")
    }

    // A 1622 on the repository itself: the quote above it is the repository, so no second line
    // names it. (The quoted repository card names it once; a second "Garden App" is that line.)
    @Suppress("DEPRECATION")
    @Test
    fun legacyGitReplyToTheRepositoryDoesNotRepeatIt() {
        repository()
        show(consume(event("f3", 1622, arrayOf(arrayOf("a", "30617:$alice:garden-app")), "Nice project", pubKey = bob)))
        assertTrue(shown("Nice project"), "the reply's text is missing")
        assertEquals(1, compose.onAllNodesWithText("Garden App", substring = true).fetchSemanticsNodes().size, "the repository the quote above already shows is named again: " + texts())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() {
            Dispatchers.setMain(Dispatchers.Unconfined)
            AmethystUiFeatures.install(GitUiFeature)
        }

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }
}
