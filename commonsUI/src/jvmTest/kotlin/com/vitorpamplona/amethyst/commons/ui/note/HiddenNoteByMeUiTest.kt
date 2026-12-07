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

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.HiddenWordSource
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.hiddenWordSource
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import org.junit.Rule
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The hidden-note placeholder: from plain data, it names the list and the matched word only when
 * given one, as plain text with capped lines; and the helper that finds that list asks once per
 * placeholder and its inputs, off the main thread.
 */
class HiddenNoteByMeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val curator = "c".repeat(64)
    private val author = "a".repeat(64)
    private val rootId = "1".repeat(64)
    private var lastId = 0

    private fun nextId() = (lastId++).toString().padStart(64, '0')

    private fun subscribedSet(
        dTag: String,
        title: String?,
        vararg words: String,
    ) = SubscribedMuteSet(
        address = Address(MuteSetEvent.KIND, curator, dTag),
        relayHint = null,
        title = title,
        description = null,
        words = words.toList(),
        rawWordCount = words.size,
        createdAt = 1L,
        state = SubscribedMuteSet.State.Loaded,
    )

    private val phishing = subscribedSet("seed-phishing", "Phishing domains", "hwl-phish-word", "claim-airdrop.example")
    private val sets = listOf(phishing)

    private val showAnywayTaps = AtomicInteger()
    private val viewListTaps = mutableListOf<SubscribedMuteSet>()

    private fun showPlaceholder(
        hiddenBy: HiddenWordSource?,
        modifier: Modifier = Modifier,
    ) {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                HiddenNoteByMe(
                    modifier = modifier,
                    hiddenBy = hiddenBy,
                    onViewList = { viewListTaps += it },
                    onClick = { showAnywayTaps.incrementAndGet() },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun clickableCount() = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size

    private fun layoutOf(text: String): TextLayoutResult {
        val node = compose.onNodeWithText(text, substring = true).fetchSemanticsNode()
        val getLayout = checkNotNull(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action) { "no text layout for \"$text\"" }
        val results = mutableListOf<TextLayoutResult>()
        val _ = getLayout(results)
        return results.single()
    }

    // --- The placeholder, from plain data ---

    @Test
    fun withNoListItReadsAsItAlwaysHas() {
        showPlaceholder(hiddenBy = null)
        assertTrue(shown("This post was hidden because it mentions your hidden users or words"))
        assertTrue(shown("Show Anyway"))
        assertFalse(shown("View list"))
        assertFalse(shown("Matched"))
        assertFalse(shown("hidden by the list"))
        assertEquals(1, clickableCount())

        compose.onNodeWithText("Show Anyway").performClick()
        assertEquals(1, showAnywayTaps.get())
    }

    @Test
    fun aListWordNamesTheListAndTheWordWithBothButtons() {
        showPlaceholder(HiddenWordSource(phishing, "hwl-phish-word"))
        assertTrue(shown("This post was hidden by the list Phishing domains"))
        assertTrue(shown("Matched: hwl-phish-word"))
        assertFalse(shown("mentions your hidden users or words"))
        assertEquals(2, clickableCount())

        compose.onNodeWithText("View list").performClick()
        assertEquals(listOf(phishing), viewListTaps)
        assertEquals(0, showAnywayTaps.get())

        compose.onNodeWithText("Show Anyway").performClick()
        assertEquals(1, showAnywayTaps.get())
        assertEquals(1, viewListTaps.size)
    }

    @Test
    fun aListWithNoTitleReadsUntitledList() {
        showPlaceholder(HiddenWordSource(subscribedSet("untitled", null, "spam"), "spam"))
        assertTrue(shown("This post was hidden by the list Untitled list"))
    }

    @Test
    fun aWordThatIsAUrlIsPlainText() {
        val word = "https://claim-airdrop.example/verify"
        showPlaceholder(HiddenWordSource(phishing, word))
        assertTrue(shown("Matched: $word"))
        assertEquals(2, clickableCount(), "only the two buttons take a click")

        compose.onNodeWithText("Matched: $word").performClick()
        assertEquals(0, showAnywayTaps.get())
        assertEquals(emptyList(), viewListTaps)
    }

    @Test
    fun aWordThatIsANostrUriIsPlainText() {
        val word = "nostr:npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
        showPlaceholder(HiddenWordSource(phishing, word))
        assertTrue(shown("Matched: $word"))
        assertEquals(2, clickableCount(), "only the two buttons take a click")
    }

    @Test
    fun aLongWordAndALongTitleStayWithinTheirLineCaps() {
        val word = "https://claim-airdrop.example/" + "verify-wallet-".repeat(12) + "now"
        val title = "Wallet drainers, fake airdrops, phishing domains and every other scam link seen on relays this year"
        assertTrue(word.length >= 200)
        showPlaceholder(HiddenWordSource(subscribedSet("long", title, word), word), Modifier.width(320.dp))

        val sentence = layoutOf("This post was hidden by the list")
        assertTrue(sentence.lineCount <= 3, "the sentence takes ${sentence.lineCount} lines")
        assertTrue(sentence.hasVisualOverflow, "the long title is cut, not wrapped further")

        val matched = layoutOf("Matched:")
        assertTrue(matched.lineCount <= 2, "the word takes ${matched.lineCount} lines")
        assertTrue(matched.hasVisualOverflow, "the long word is cut, not wrapped further")

        assertTrue(shown("Show Anyway"))
        assertTrue(shown("View list"))
    }

    // --- Finding the list ---

    /** What [HiddenUsersState] would build from [ownWords] and [subscribedSets]. */
    private fun choices(
        ownWords: Set<String> = emptySet(),
        subscribedSets: List<SubscribedMuteSet> = sets,
    ): LiveHiddenUsers {
        val listWords = HiddenUsersState.appliedListWords(subscribedSets)
        return LiveHiddenUsers(
            showSensitiveContent = null,
            hiddenWordsMatcher = HiddenWordsMatcher.of(ownWords, listWords),
            hiddenUsersHashCodes = emptySet(),
            spammersHashCodes = emptySet(),
            hiddenWords = ownWords,
            listWords = listWords,
        )
    }

    private fun note(
        content: String,
        tags: Array<Array<String>> = emptyArray(),
    ): Note {
        val id = nextId()
        return Note(id).also { it.event = TextNoteEvent(id, author, 1_700_000_000L, tags, content, "sig") }
    }

    private fun repostOf(target: Note): Note {
        val id = nextId()
        return Note(id).also {
            it.event = RepostEvent(id, "b".repeat(64), 1_700_000_000L, arrayOf(arrayOf("e", target.idHex)), "", "sig")
            it.replyTo = listOf(target)
        }
    }

    private val finds = AtomicInteger()

    @Volatile private var lastFound: HiddenWordSource? = null

    /** What the helper returned in the latest composition: written by the composition, read by the test. */
    private val composed = AtomicReference<HiddenWordSource?>()

    private fun countingFind(
        note: Note,
        choices: LiveHiddenUsers,
        subscribedSets: List<SubscribedMuteSet>,
    ): HiddenWordSource? {
        // Counted once the answer is stored, so a test that sees the count can trust [lastFound].
        val found = note.hiddenWordSource(choices, subscribedSets)
        lastFound = found
        finds.incrementAndGet()
        return found
    }

    /** The source the helper settles on for [note], once its one background find has answered. */
    private fun sourceFor(
        note: Note,
        choices: LiveHiddenUsers,
    ): HiddenWordSource? {
        compose.setContent {
            composed.set(rememberHiddenWordSource(note, choices, sets, ::countingFind))
        }
        compose.waitUntil(WAIT_MILLIS) { finds.get() == 1 && composed.get() == lastFound }
        compose.waitForIdle()
        return composed.get()
    }

    @Test
    fun aNoteHiddenOnlyByAListWordNamesTheListAndTheWord() = assertEquals(HiddenWordSource(phishing, "hwl-phish-word"), sourceFor(note("Placeholder test A hwl-phish-word"), choices()))

    @Test
    fun aBlockedAuthorWhoWroteAListWordNamesNoList() {
        val blocked = choices().copy(hiddenUsersHashCodes = setOf(author.hashCode()), hiddenUsers = setOf(author))
        assertNull(sourceFor(note("hwl-phish-word"), blocked))
    }

    @Test
    fun anOwnWordNamesNoList() = assertNull(sourceFor(note("Placeholder test B hwl-own-word"), choices(ownWords = setOf("hwl-own-word"))))

    @Test
    fun anOwnWordBesideAListWordNamesNoList() = assertNull(sourceFor(note("hwl-own-word and hwl-phish-word"), choices(ownWords = setOf("hwl-own-word"))))

    @Test
    fun aMutedThreadNamesNoList() {
        val muted = choices().copy(mutedThreads = setOf(rootId))
        assertNull(sourceFor(note("hwl-phish-word", arrayOf(arrayOf("e", rootId, "", "root"))), muted))
    }

    @Test
    fun aRepostOfAPostAListHidNamesTheList() = assertEquals(HiddenWordSource(phishing, "claim-airdrop.example"), sourceFor(repostOf(note("claim-airdrop.example")), choices()))

    @Test
    fun withNoListSubscribedItNeverLooks() {
        composed.set(HiddenWordSource(phishing, "unset"))
        compose.setContent {
            composed.set(rememberHiddenWordSource(note("hwl-phish-word"), choices(subscribedSets = emptyList()), emptyList(), ::countingFind))
        }
        compose.waitForIdle()
        assertNull(composed.get())
        assertEquals(0, finds.get())
    }

    @Test
    fun aPlaceholderThatRecomposesAsksOnceUntilAnInputChanges() {
        val hidden = note("hwl-phish-word")
        var recompositions by mutableIntStateOf(0)
        var currentChoices by mutableStateOf(choices())
        var composedTimes = 0

        compose.setContent {
            // Read so that changing it recomposes this scope with the same inputs.
            recompositions.let { composedTimes++ }
            composed.set(rememberHiddenWordSource(hidden, currentChoices, sets, ::countingFind))
        }
        compose.waitUntil(WAIT_MILLIS) { composed.get() != null }
        assertEquals(HiddenWordSource(phishing, "hwl-phish-word"), composed.get())

        repeat(5) {
            recompositions++
            compose.waitForIdle()
        }
        assertTrue(composedTimes >= 6, "the scope recomposed $composedTimes times")
        assertEquals(1, finds.get(), "recomposing with the same inputs does not ask again")

        // The account adds the word to its own hidden words: asked again, and the list is no longer named.
        currentChoices = choices(ownWords = setOf("hwl-phish-word"))
        compose.waitUntil(WAIT_MILLIS) { finds.get() == 2 && composed.get() == null }
        assertNull(composed.get())
    }

    @Test
    fun anotherNoteDropsTheFirstNotesListAtOnce() {
        val first = note("hwl-phish-word")
        val second = note("claim-airdrop.example")
        val secondMayAnswer = CountDownLatch(1)
        val choices = choices()
        var current by mutableStateOf(first)

        compose.setContent {
            composed.set(
                rememberHiddenWordSource(current, choices, sets) { note, choices, subscribedSets ->
                    if (note == second) secondMayAnswer.await(WAIT_MILLIS, TimeUnit.MILLISECONDS)
                    countingFind(note, choices, subscribedSets)
                },
            )
        }
        compose.waitUntil(WAIT_MILLIS) { composed.get() != null }
        assertEquals(HiddenWordSource(phishing, "hwl-phish-word"), composed.get())

        // While the second note's find is still running, the first note's list is not shown for it.
        current = second
        compose.waitForIdle()
        assertNull(composed.get())

        secondMayAnswer.countDown()
        compose.waitUntil(WAIT_MILLIS) { composed.get() != null }
        assertEquals(HiddenWordSource(phishing, "claim-airdrop.example"), composed.get())
        assertEquals(2, finds.get())
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
