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
package com.vitorpamplona.amethyst.commons.relayClient.event

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relayClient.user.LocalUserFinderSubscribedUser
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.user.rememberUserFinderSubscribedUser
import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.lang.management.ManagementFactory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import com.sun.management.ThreadMXBean as SunThreadMXBean

/**
 * A card's reaction row reads about a dozen observers of its note. Each used to register its own
 * query state with the event finder; inside an [EventFinderNoteScope] they share the scope's one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventFinderNoteScopeTest {
    private val client = EmptyNostrClient()
    private val cache = EventCache()
    private val userFinder = UserFinderFilterAssembler(client, cache, RelayOfflineTracker(client))
    private val finder = EventFinderFilterAssembler(client, cache, userFinder)

    private val account =
        object : UserFinderAccount {
            override val userFinderPubkeyHex: HexKey = "00".repeat(32)

            override fun indexRelays() = emptySet<NormalizedRelayUrl>()

            override fun outboxHomeRelays() = emptySet<NormalizedRelayUrl>()

            override fun searchRelays() = emptySet<NormalizedRelayUrl>()

            override fun searchOnlyRelays() = emptySet<NormalizedRelayUrl>()

            override fun followPlusAllMineWithSearchRelays() = emptySet<NormalizedRelayUrl>()

            override fun commonRelays() = emptySet<NormalizedRelayUrl>()

            override fun cardHomeRelays() = emptySet<NormalizedRelayUrl>()

            override fun trustProvider(): ServiceProviderTag? = null

            override fun followerCountProvider(): ServiceProviderTag? = null

            override fun declaredFollowsByOutboxRelay() = emptyMap<NormalizedRelayUrl, Set<HexKey>>()
        }

    private val lifecycleOwner =
        object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }

    private val notes = List(CARDS) { Note("%064x".format(it)) }

    // collectAsStateWithLifecycle reaches Dispatchers.Main, which a bare ImageComposeScene lacks;
    // without one its failures leak into the next runTest in the same JVM.
    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        finder.destroy()
        userFinder.destroy()
        Dispatchers.resetMain()
    }

    /** The observers ReactionsRow reads for one note (its reply, boost, like and zap cells). */
    @Composable
    private fun ReactionRowObservers(note: Note) {
        observeNoteReferences(note, account, finder)
        observeNoteReposts(note, account, finder)
        observeNoteReactions(note, account, finder)
        observeNoteZaps(note, account, finder)
        observeNoteRepostCount(note, account, finder)
        observeNoteReactionCount(note, account, finder)
        observeNoteReplies(note, account, finder)
        observeNoteZaps(note, account, finder)
        observeNoteReactions(note, account, finder)
        observeNoteHasEvent(note, account, finder)
    }

    private fun compose(scoped: Boolean): Pair<Int, Long> {
        var keys = 0
        val start = System.nanoTime()
        val scene =
            ImageComposeScene(10, 10, Density(1f)) {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    notes.forEach { note ->
                        if (scoped) {
                            EventFinderNoteScope(note, account, finder) { ReactionRowObservers(note) }
                        } else {
                            ReactionRowObservers(note)
                        }
                    }
                }
            }
        try {
            scene.render()
            keys = finder.allKeys().size
        } finally {
            scene.close()
        }
        return keys to (System.nanoTime() - start)
    }

    @Test
    fun aScopedRowRegistersItsNoteOnce() {
        val (unscopedKeys, _) = compose(scoped = false)
        val (scopedKeys, _) = compose(scoped = true)

        assertEquals(CARDS * OBSERVERS_PER_ROW, unscopedKeys)
        assertEquals(CARDS, scopedKeys)
        // Leaving composition releases every subscription either way.
        assertEquals(0, finder.allKeys().size)
    }

    @Test
    fun anObserverOfAnotherNoteInsideTheScopeStillSubscribes() {
        val other = Note("ff".repeat(32))
        val scene =
            ImageComposeScene(10, 10, Density(1f)) {
                CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                    EventFinderNoteScope(notes[0], account, finder) {
                        observeNoteReactions(notes[0], account, finder)
                        // A quoted note inside the card.
                        observeNoteReactions(other, account, finder)
                    }
                }
            }
        try {
            scene.render()
            assertEquals(setOf(notes[0], other), finder.allKeys().map { it.note }.toSet())
            assertEquals(2, finder.allKeys().size)
        } finally {
            scene.close()
        }
    }

    private fun render(content: @Composable () -> Unit) =
        ImageComposeScene(10, 10, Density(1f)) {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner, content = content)
        }.also { it.render() }

    @Test
    fun aScopeInsideTheCardsScopeAddsNothing() {
        val scene =
            render {
                EventFinderNoteScope(notes[0], account, finder) {
                    EventFinderNoteScope(notes[0], account, finder) { ReactionRowObservers(notes[0]) }
                }
            }
        try {
            assertEquals(1, finder.allKeys().size)
        } finally {
            scene.close()
        }
        assertEquals(0, finder.allKeys().size)
    }

    @Test
    fun aCardSubscribesItsAuthorOnceAndOthersOnTheirOwn() {
        val author = cache.getOrCreateUser("01".repeat(32))
        val other = cache.getOrCreateUser("02".repeat(32))
        val scene =
            render {
                CompositionLocalProvider(LocalUserFinderSubscribedUser provides rememberUserFinderSubscribedUser(author, account, userFinder)) {
                    repeat(3) { UserFinderFilterAssemblerSubscription(author, account, userFinder) }
                    // Someone the card mentions.
                    UserFinderFilterAssemblerSubscription(other, account, userFinder)
                }
            }
        try {
            assertEquals(2, userFinder.allKeys().size)
            assertEquals(setOf(author, other), userFinder.allKeys().map { it.user }.toSet())
        } finally {
            scene.close()
        }
        assertEquals(0, userFinder.allKeys().size)
    }

    @Test
    fun theFirstEditOfANoteOnScreenArrives() {
        val author = cache.getOrCreateUser("01".repeat(32))
        val note = Note("0a".repeat(32))
        note.loadEvent(TextNoteEvent("0a".repeat(32), author.pubkeyHex, 1, emptyArray(), "text", ""), author, emptyList())
        val edit = Note("0b".repeat(32))
        edit.loadEvent(TextNoteModificationEvent("0b".repeat(32), author.pubkeyHex, 2, emptyArray(), "new text", ""), author, emptyList())

        var seen: List<Note>? = null
        val scene = render { seen = observeNoteModifications(note, account, finder).value }
        try {
            assertEquals(null, seen)
            note.addEdit(edit)
            val deadline = System.nanoTime() + 5_000_000_000
            while (seen == null && System.nanoTime() < deadline) {
                Thread.sleep(20)
                scene.render()
            }
            assertEquals(listOf(edit), seen)
        } finally {
            scene.close()
        }
    }

    @Test
    fun aNoteThatTakesAnothersPlaceDoesNotShowItsEdits() {
        val author = cache.getOrCreateUser("01".repeat(32))
        val edited = Note("0a".repeat(32))
        edited.loadEvent(TextNoteEvent("0a".repeat(32), author.pubkeyHex, 1, emptyArray(), "text", ""), author, emptyList())
        val edit = Note("0b".repeat(32))
        edit.loadEvent(TextNoteModificationEvent("0b".repeat(32), author.pubkeyHex, 2, emptyArray(), "new text", ""), author, emptyList())
        edited.addEdit(edit)
        val shown = mutableStateOf(edited)

        var seen: List<Note>? = null
        val scene = render { seen = observeNoteModifications(shown.value, account, finder).value }

        fun waitFor(expected: List<Note>?) {
            val deadline = System.nanoTime() + 3_000_000_000
            while (seen != expected && System.nanoTime() < deadline) {
                Thread.sleep(20)
                Snapshot.sendApplyNotifications()
                scene.render()
            }
            assertEquals(expected, seen)
        }
        try {
            waitFor(listOf(edit))
            shown.value = notes[1]
            waitFor(null)
        } finally {
            scene.close()
        }
    }

    /** Not an assertion: prints the mount cost, for the record. */
    @Test
    fun mountCost() {
        repeat(WARMUP) {
            compose(scoped = false)
            compose(scoped = true)
        }
        val unscoped = LongArray(RUNS)
        val scoped = LongArray(RUNS)
        repeat(RUNS) {
            unscoped[it] = compose(scoped = false).second
            scoped[it] = compose(scoped = true).second
        }
        unscoped.sort()
        scoped.sort()
        val a0 = allocated()
        compose(scoped = false)
        val a1 = allocated()
        compose(scoped = true)
        val a2 = allocated()
        println("EventFinderNoteScope allocated on the UI thread: unscoped ${(a1 - a0) / 1024} KiB, scoped ${(a2 - a1) / 1024} KiB")
        println("EventFinderNoteScope mount+dispose of $CARDS rows: unscoped median ${unscoped[RUNS / 2] / 1000} us, scoped median ${scoped[RUNS / 2] / 1000} us")
    }

    companion object {
        private val threads = ManagementFactory.getThreadMXBean() as SunThreadMXBean

        fun allocated() = threads.currentThreadAllocatedBytes

        const val CARDS = 30
        const val OBSERVERS_PER_ROW = 10
        const val WARMUP = 20
        const val RUNS = 31
    }
}
