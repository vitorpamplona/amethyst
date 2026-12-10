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
package com.vitorpamplona.amethyst.commons.relayClient.event.watchers

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.quartz.experimental.decentralizedLists.header.AddressableListHeaderEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The reply, reaction and zap counters under a note keep their relay cursors on the [Note], which
 * holds those children. A note LocalCache rebuilt for the same id (after an account switch away and
 * back) has none of them, so it must be asked from scratch: by id, it kept the old cursor and showed
 * 5 replies and 36 likes instead of 119 and 424 for good.
 */
class EventWatcherNoteCursorsTest {
    private val relay = NormalizedRelayUrl("wss://relay.test/")
    private val id = "a".repeat(64)

    private fun note() = Note(id).also { it.addRelaySync(relay) }

    private fun EventWatcherSubAssembler.windows() =
        sub
            .filters()
            ?.get(relay)
            .orEmpty()
            .map { it.since }

    private fun EventWatcherSubAssembler.answer() = sub.listener.onEose(relay, sub.filters()?.get(relay))

    @Test
    fun aNoteRebuiltForTheSameIdIsAskedFromScratch() {
        val first = note()
        var keys = setOf(EventFinderQueryState(first, StubAccount()))
        val watcher = EventWatcherSubAssembler(EmptyNostrClient()) { keys }

        watcher.updateSubscriptions(keys)
        assertTrue(watcher.windows().isNotEmpty() && watcher.windows().all { it == null }, "a new note is asked from scratch")
        watcher.answer()
        watcher.updateSubscriptions(keys)
        val caughtUp = first.childCursorsOrNull()?.since(relay)
        assertNotNull(caughtUp)
        assertTrue(watcher.windows().all { it == caughtUp }, "then only for what came after")

        // LocalCache let the note go with its children and built a new one for the same id.
        val rebuilt = note()
        keys = setOf(EventFinderQueryState(rebuilt, StubAccount()))
        val stale = watcher.sub.filters()?.get(relay)
        watcher.updateSubscriptions(keys)
        assertTrue(watcher.windows().all { it == null }, "the rebuilt note holds nothing: from scratch")

        // The REQ planned for the old object answers late: it fetched only what that one lacked.
        watcher.sub.listener.onEose(relay, stale)
        assertNull(rebuilt.childCursorsOrNull()?.since(relay))

        watcher.answer()
        assertNotNull(rebuilt.childCursorsOrNull()?.since(relay), "its own from-scratch answer counts")
    }

    @Test
    fun anAnswerCutAtItsLimitDoesNotCatchTheNoteUp() {
        val note = note()
        val keys = setOf(EventFinderQueryState(note, StubAccount()))
        val watcher = EventWatcherSubAssembler(EmptyNostrClient()) { keys }
        watcher.updateSubscriptions(keys)

        // One of its filters gets as many stored events as its limit: the relay may have more.
        val sent =
            watcher.sub
                .filters()
                ?.get(relay)
                .orEmpty()
        val full = sent.filter { it.limit != null && it.tags?.get("e") != null }.minBy { it.limit!! }
        runBlocking {
            repeat(full.limit!!) { i ->
                val event = Event(i.toString().padStart(64, '0'), "11".repeat(32), 1000L - i, full.kinds!!.first(), arrayOf(arrayOf("e", id)), "", "")
                watcher.sub.listener.onEvent(event, false, relay, sent)
            }
        }
        watcher.sub.listener.onEose(relay, sent)

        assertNull(note.childCursorsOrNull()?.since(relay), "older replies or reactions may be missing: asked again")
    }

    @Test
    fun notesCaughtUpTogetherShareAFilterAndANewOneIsAskedApart() {
        val old = note()
        var keys = setOf(EventFinderQueryState(old, StubAccount()))
        val watcher = EventWatcherSubAssembler(EmptyNostrClient()) { keys }
        watcher.updateSubscriptions(keys)
        watcher.answer()

        val other = Note("b".repeat(64)).also { it.addRelaySync(relay) }
        keys = setOf(EventFinderQueryState(old, StubAccount()), EventFinderQueryState(other, StubAccount()))
        watcher.updateSubscriptions(keys)

        val byNote =
            watcher.sub
                .filters()
                ?.get(relay)
                .orEmpty()
                .groupBy({ it.tags?.get("e")?.single() }, { it.since })
        assertTrue(byNote.getValue(old.idHex).all { it == old.childCursorsOrNull()?.since(relay) })
        assertTrue(byNote.getValue(other.idHex).all { it == null })
        assertEquals(setOf(old.idHex, other.idHex), byNote.keys.filterNotNull().toSet())
    }

    private fun other(i: Int) = NormalizedRelayUrl("wss://other$i.test/")

    // An empty signature is a private rumor's, which the watcher never asks relays about.
    private val sig = "f".repeat(128)

    private fun idOf(i: Int) = i.toString(16).padStart(64, '0')

    private fun note(
        i: Int,
        vararg relays: NormalizedRelayUrl,
    ) = Note(idOf(i)).also { note -> relays.forEach { note.addRelaySync(it) } }

    private fun EventWatcherSubAssembler.on(relay: NormalizedRelayUrl) = sub.filters()?.get(relay).orEmpty()

    private fun EventWatcherSubAssembler.watch(notes: Collection<Note>) = updateSubscriptions(notes.mapTo(mutableSetOf()) { EventFinderQueryState(it, StubAccount()) })

    /** [note] alone on screen, answered by every relay it is asked on at [time]: caught up there. */
    private fun EventWatcherSubAssembler.catchUp(
        note: Note,
        time: Long,
    ) {
        watch(listOf(note))
        sub.filters()?.forEach { (relay, filters) -> newEose(relay, time, filters) }
    }

    private fun watcher() = EventWatcherSubAssembler(EmptyNostrClient()) { emptySet() }

    /** The ids a filter names, by the tag the reply filters use for notes. */
    private fun Filter.ids() = tags?.get("e") ?: tags?.get("E") ?: tags?.get("q")

    @Test
    fun aRelayIsAskedOneSetFromScratchAndOneCaughtUpHoweverTheNotesSpreadElsewhere() {
        val watcher = watcher()
        // Twelve notes caught up on this relay and on one other each, a different one per note.
        val caughtUp = (0 until 12).map { i -> note(i + 1, relay, other(i)).also { watcher.catchUp(it, 1000L + i) } }
        // And one never asked anywhere.
        val fresh = note(100, relay)

        watcher.watch(caughtUp + fresh)

        // By relay presence that was 13 groups, 4 filters each here: 52.
        val here = watcher.on(relay)
        assertEquals(8, here.size)
        assertEquals(List(4) { null } + List(4) { 1000L }, here.map { it.since }, "from scratch first, then from the oldest cursor here")
        assertTrue(here.take(4).all { it.ids() == listOf(fresh.idHex) })
        assertTrue(here.drop(4).all { it.ids() == caughtUp.map { it.idHex }.sorted() })

        caughtUp.forEachIndexed { i, note ->
            val there = watcher.on(other(i))
            assertEquals(4, there.size, "one caught up set on ${other(i)}")
            assertTrue(there.all { it.since == 1000L + i && it.ids() == listOf(note.idHex) })
        }
    }

    @Test
    fun theCountOnARelayDoesNotGrowWithTheNotesCaughtUpThere() {
        fun countFor(n: Int): Int {
            val watcher = watcher()
            val notes = (0 until n).map { i -> note(i + 1, relay, other(i)).also { watcher.catchUp(it, 1000L + i) } }
            watcher.watch(notes + note(1000, relay))
            return watcher.on(relay).size
        }

        assertEquals(8, countFor(2))
        assertEquals(8, countFor(40))
    }

    @Test
    fun aNoteCaughtUpOnOneRelayIsAskedFromScratchOnAnotherItNowReaches() {
        val a = other(1)
        val b = other(2)
        val watcher = watcher()
        val note = note(1, a).also { watcher.catchUp(it, 1000L) }
        // Seen on a second relay since.
        note.addRelaySync(b)
        val newcomer = note(2, a)

        watcher.watch(listOf(note, newcomer))

        assertEquals(List(4) { null } + List(4) { 1000L }, watcher.on(a).map { it.since })
        assertTrue(watcher.on(a).drop(4).all { it.ids() == listOf(note.idHex) }, "in a's caught up set")
        assertEquals(List(4) { null }, watcher.on(b).map { it.since })
        assertTrue(watcher.on(b).all { it.ids() == listOf(note.idHex) }, "in b's from scratch set")
    }

    @Test
    fun onceTheRelayAnswersTheNewNoteJoinsTheCaughtUpSet() {
        val watcher = watcher()
        val old = note(1, relay).also { watcher.catchUp(it, 1000L) }
        val fresh = note(2, relay)
        watcher.watch(listOf(old, fresh))
        assertEquals(8, watcher.on(relay).size)

        watcher.answer()
        assertNotNull(fresh.childCursorsOrNull()?.since(relay), "its from-scratch answer catches it up")

        watcher.watch(listOf(old, fresh))
        val here = watcher.on(relay)
        assertEquals(4, here.size)
        assertTrue(here.all { it.since != null && it.ids() == listOf(old.idHex, fresh.idHex).sorted() })
    }

    @Test
    fun aNoteCaughtUpLaterThanTheSetsWindowIsStillMovedByTheAnswer() {
        val watcher = watcher()
        val older = note(1, relay).also { watcher.catchUp(it, 1000L) }
        val newer = note(2, relay).also { watcher.catchUp(it, 2000L) }
        watcher.watch(listOf(older, newer))
        assertEquals(List(4) { 1000L }, watcher.on(relay).map { it.since }, "the set asks from the oldest of its cursors")

        watcher.newEose(relay, 3000L, watcher.on(relay))

        assertEquals(3000L, older.childCursorsOrNull()?.since(relay))
        assertEquals(3000L, newer.childCursorsOrNull()?.since(relay), "asked from before its own cursor: it misses nothing")
    }

    @Test
    fun aGitItemsFilterGoesWithTheSetItsNoteIsIn() {
        val watcher = watcher()
        val issue =
            note(1, relay).also {
                it.event = GitIssueEvent(it.idHex, "c".repeat(64), 10, arrayOf(arrayOf("a", "30617:${"c".repeat(64)}:repo")), "bug", sig)
                watcher.catchUp(it, 1000L)
            }
        val plain = note(2, relay)
        watcher.watch(listOf(issue, plain))

        val here = watcher.on(relay)
        assertEquals(List(4) { null } + List(5) { 1000L }, here.map { it.since }, "the plain note from scratch; the issue caught up, with its git filter")
        val git = here.single { it.kinds == GitItemThreadKinds }
        assertEquals(listOf(issue.idHex), git.ids())
        assertEquals(1000L, git.since)
    }

    @Test
    fun aPollIsAskedOnTheRelaysItDeclaresWithItsCursorThere() {
        val declared = other(1)
        val watcher = watcher()
        val poll =
            note(1, relay).also {
                it.event = PollEvent(it.idHex, "c".repeat(64), 10, arrayOf(arrayOf("relay", declared.url)), "Tea?", sig)
                watcher.catchUp(it, 1000L)
            }
        assertNotNull(poll.childCursorsOrNull()?.since(declared), "asked on the relay it declares, not only where it was seen")

        val newcomer = note(2, declared)
        watcher.watch(listOf(poll, newcomer))

        val there = watcher.on(declared)
        assertEquals(List(4) { null } + List(4) { 1000L }, there.map { it.since })
        assertTrue(there.take(4).all { it.ids() == listOf(newcomer.idHex) })
        assertTrue(there.drop(4).all { it.ids() == listOf(poll.idHex) })
    }

    @Test
    fun newVersionsOfAddressablesAreAskedOncePerRelayNotOncePerSet() {
        val author = "c".repeat(64)

        fun header(d: String) =
            AddressableNote(Address(AddressableListHeaderEvent.KIND, author, d)).apply {
                addRelaySync(relay)
                event = AddressableListHeaderEvent("d".repeat(64), author, 100, arrayOf(arrayOf("d", d)), "", "e".repeat(128))
            }

        val watcher = watcher()
        val caughtUp = header("books").also { watcher.catchUp(it, 1000L) }
        val fresh = header("films")
        watcher.watch(listOf(caughtUp, fresh))

        val here = watcher.on(relay)
        val newVersions = here.filter { it.tags?.containsKey("d") == true }
        assertEquals(1, newVersions.size, "one author and kind: one filter, whatever the sets")
        assertEquals(listOf("books", "films"), newVersions.single().tags?.get("d"))
        assertEquals(5 + 5 + 1, here.size)
        assertEquals(newVersions.single(), here.last(), "after both sets")
        assertEquals(List(5) { null } + List(5) { 1000L }, here.dropLast(1).map { it.since })
    }

    @Test
    fun anUnchangedScreenBuildsTheSameFiltersInTheSameOrder() {
        val watcher = watcher()
        val notes = (0 until 5).map { i -> note(i + 1, relay, other(i)).also { if (i % 2 == 0) watcher.catchUp(it, 1000L + i) } }
        val keys = notes.map { EventFinderQueryState(it, StubAccount()) }

        fun build(keys: List<EventFinderQueryState>) = watcher.updateFilter(keys, null).orEmpty().map { it.relay to it.filter.toJson() }

        val first = build(keys)
        assertEquals(first, build(keys))
        // A REQ is per relay: what one relay is sent does not depend on the order the notes come in.
        assertEquals(first.groupBy({ it.first }, { it.second }), build(keys.reversed()).groupBy({ it.first }, { it.second }))
    }

    private class StubAccount : UserFinderAccount {
        override val userFinderPubkeyHex: HexKey = "00".repeat(32)

        override fun indexRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun commonRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun cardHomeRelays(): Set<NormalizedRelayUrl> = emptySet()

        override fun trustProvider(): ServiceProviderTag? = null

        override fun followerCountProvider(): ServiceProviderTag? = null

        override fun declaredFollowsByOutboxRelay(): Map<NormalizedRelayUrl, Set<HexKey>> = emptyMap()
    }
}
