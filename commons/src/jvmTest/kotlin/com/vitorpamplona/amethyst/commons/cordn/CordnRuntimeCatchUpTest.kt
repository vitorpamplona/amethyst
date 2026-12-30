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
package com.vitorpamplona.amethyst.commons.cordn

import com.vitorpamplona.amethyst.commons.model.cordn.CordnRuntime
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnSystemEvent
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.cordn.client.CordnLinks
import com.vitorpamplona.cordn.fixture.CordnFixtureCoordinator
import com.vitorpamplona.cordn.spec01GroupMetadata.CordnGroupMetadata
import com.vitorpamplona.quartz.contextvm.cep04Encryption.CvmGiftWrap
import com.vitorpamplona.quartz.contextvm.fixture.CvmFixtureServer
import com.vitorpamplona.quartz.contextvm.fixture.InMemoryRelayPool
import com.vitorpamplona.quartz.contextvm.transport.CvmRelayPool
import com.vitorpamplona.quartz.contextvm.transport.CvmSubscription
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * The catch-up path of [CordnRuntime] (`fileMessages`), with two accounts in one group.
 *
 * Two runtimes, each with its own files, talk to one in-memory coordinator through the shipped
 * ContextVM stack: `CordnLinks` → `CvmTransport` → a relay in memory → `CvmFixtureServer` →
 * `CordnFixtureCoordinator`. Only the relay and the coordinator are stand-ins.
 *
 * The catch-up case: Bob is offline while Alice posts, renames the group and posts again. When Bob comes
 * back, his catch-up reads the older message, then the rename's Commit. The Commit's delivery
 * flushes the older message to `fileMessages`, which finds the room behind the group's epoch and
 * records the rename row there. That row must reach disk: round 5 found it shown for one run and
 * gone after the next restart (fixed in a0a5a5fc07).
 *
 * The other tests use the same two-party setup for the round-5 audit items K1 (an unreadable rows
 * file is never overwritten), K2 (a live Commit's row names its committer and sorts between the
 * messages around it) and K6 (a burst, then a restart, loses nothing).
 */
class CordnRuntimeCatchUpTest {
    /** Reversible, and can be locked the way a keystore that is not unlocked yet is: reads then fail. */
    private class LockableCipher : CordnBlobCipher {
        @Volatile
        var locked = false

        override fun encrypt(bytes: ByteArray) = ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5A).toByte() }

        override fun decrypt(bytes: ByteArray): ByteArray {
            check(!locked) { "the keystore is locked" }
            return encrypt(bytes)
        }
    }

    /**
     * [InMemoryRelayPool] for real threads: it and the fixture server keep plain lists, and the
     * runtimes publish from several dispatchers, so every publish and every pump runs under one lock.
     */
    private class LockedRelayPool(
        val lock: ReentrantLock,
        private val delegate: InMemoryRelayPool,
    ) : CvmRelayPool {
        override fun subscribe(
            pubKey: HexKey,
            kinds: IntArray,
            onEvent: (Event) -> Unit,
        ): CvmSubscription {
            val sub = lock.withLock { delegate.subscribe(pubKey, kinds, onEvent) }
            return object : CvmSubscription {
                override fun close() = lock.withLock { sub.close() }
            }
        }

        override suspend fun publish(event: Event) = lock.withLock { runBlocking { delegate.publish(event) } }
    }

    private val lock = ReentrantLock()
    private val memory = InMemoryRelayPool()
    private val pool = LockedRelayPool(lock, memory)
    private val serverSigner = NostrSignerInternal(KeyPair())
    private val fixture = CordnFixtureCoordinator()
    private val server =
        CvmFixtureServer(
            relays = memory,
            signer = serverSigner,
            crypto = CvmGiftWrap(),
            injectClientPubkey = true,
            handler = fixture::handle,
        )

    @Volatile
    private var pumping = true
    private val pumper: Thread

    init {
        lock.withLock {
            server.start()
            fixture.emitStream = { frames, clientPubKey, requestEventId ->
                frames.forEach { server.reply(it, clientPubKey, requestEventId) }
            }
        }
        pumper =
            thread(name = "cordn-fixture-pump", isDaemon = true) {
                while (pumping) {
                    lock.withLock { runBlocking { server.pump() } }
                    Thread.sleep(2)
                }
            }
    }

    private val config =
        CoordinatorConfig(
            pubKey = serverSigner.pubKey,
            relays = listOf(RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!),
        )

    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    private fun tempDir() = Files.createTempDirectory("cordn-catchup").toFile()

    private val aliceDir = tempDir()
    private val bobDir = tempDir()

    private val leaked = CopyOnWriteArrayList<Throwable>()
    private val scopes = mutableListOf<CoroutineScope>()

    private fun runtime(
        signer: NostrSigner,
        dir: File,
        cipher: CordnBlobCipher = LockableCipher(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        relays: CvmRelayPool = pool,
    ): CordnRuntime {
        val scope =
            CoroutineScope(dispatcher + Job() + CoroutineExceptionHandler { _, t -> leaked += t })
                .also { scopes += it }
        return CordnRuntime(
            accountSigner = signer,
            client = EmptyNostrClient(),
            filesDir = dir.toOkioPath(),
            scope = scope,
            cipher = cipher,
            links = CordnLinks.over(signer) { relays },
        )
    }

    private suspend fun <T> awaitValue(
        what: String,
        read: suspend () -> T?,
    ): T =
        withTimeoutOrNull(AWAIT_BUDGET_MS) {
            var value = read()
            while (value == null) {
                delay(POLL_MS)
                value = read()
            }
            value
        } ?: throw AssertionError("timed out waiting for $what")

    @After
    fun cleanup() {
        pumping = false
        pumper.join(2_000)
        scopes.forEach { it.cancel() }
        aliceDir.deleteRecursively()
        bobDir.deleteRecursively()
        leaked.firstOrNull()?.let { throw AssertionError("a runtime coroutine leaked", it) }
    }

    private fun renamesIn(events: List<CordnSystemEvent>) = events.filterIsInstance<CordnSystemEvent.Renamed>().map { it.name }

    /** Alice's group with Bob in it, Bob's room read. Returns the gid. */
    private suspend fun groupWithBob(
        a: CordnRuntime,
        b: CordnRuntime,
        name: String = "Before",
    ): String {
        b.session(config)
        b.publishKeyPackage(config.pubKey)
        val created = a.createGroupAndInvite(config, CordnGroupMetadata(name = name), listOf(bob.pubKey))
        assertTrue("the invitation went out: ${created.failed}", created.failed.isEmpty())
        val invitation = awaitValue("Bob's invitation") { b.invitations().pending.firstOrNull { it.welcome.gid == created.gid } }
        assertEquals(created.gid, b.accept(invitation))
        return created.gid
    }

    private fun systemRowsFileOf(dir: File): File? = dir.walkTopDown().firstOrNull { it.isFile && it.name == "system" }

    private fun contents(room: CordnGroupChatroom) =
        room.messages.value
            .sortedBy { it.cursor }
            .map { it.envelope.content }

    /** K2: a Commit read live names its committer, and lands between the messages around it. */
    @Test
    fun `a rename read live names who made it and sits between the messages around it`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val b = runtime(bob, bobDir)
            val gid = groupWithBob(a, b)
            val aliceManager = requireNotNull(a.sessionOrNull(config.pubKey)).manager
            val room = awaitValue("Bob's room") { b.groups.get(config.pubKey, gid) }
            val startEpoch = room.epoch.value

            aliceManager.send(gid, "one")
            awaitValue("the first message") { contents(room).takeIf { "one" in it } }
            a.updateGroupMetadata(config.pubKey, gid) { it.copy(name = "Renamed live") }
            aliceManager.send(gid, "two")
            awaitValue("the second message") { contents(room).takeIf { "two" in it } }

            val renamed =
                awaitValue("the rename row") {
                    room.systemEvents.value
                        .filterIsInstance<CordnSystemEvent.Renamed>()
                        .firstOrNull()
                }
            assertEquals("Renamed live", renamed.name)
            assertEquals("the row names the committer", alice.pubKey, renamed.by)
            val one = room.messages.value.first { it.envelope.content == "one" }
            val two = room.messages.value.first { it.envelope.content == "two" }
            assertTrue("the row sorts after the message before the Commit", renamed.cursor > one.cursor)
            assertTrue("and no later than the message after it", renamed.cursor <= two.cursor)
            assertEquals(startEpoch + 1, room.epoch.value)
            assertEquals(alice.pubKey, two.envelope.pubKey)
            b.stop()
            a.stop()
        }

    /** K1: rows recorded while the rows file cannot be read are shown, and the file is not replaced. */
    @Test
    fun `a rows file that cannot be read is left as it is`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val bobCipher = LockableCipher()
            val b = runtime(bob, bobDir, bobCipher)
            val gid = groupWithBob(a, b)
            val room = awaitValue("Bob's room") { b.groups.get(config.pubKey, gid) }

            a.updateGroupMetadata(config.pubKey, gid) { it.copy(name = "First rename") }
            awaitValue("the first row") { renamesIn(room.systemEvents.value).takeIf { "First rename" in it } }
            val file = awaitValue("Bob's rows file") { systemRowsFileOf(bobDir) }
            delay(WRITE_SETTLE_MS)
            val before = file.readBytes()

            bobCipher.locked = true
            a.updateGroupMetadata(config.pubKey, gid) { it.copy(name = "Second rename") }
            awaitValue("the second row, shown for this run") { renamesIn(room.systemEvents.value).takeIf { "Second rename" in it } }
            delay(WRITE_SETTLE_MS)
            assertTrue("the unreadable file was not overwritten", before.contentEquals(file.readBytes()))
            b.stop()

            // Readable again: the rows of the run before are all there.
            bobCipher.locked = false
            val b2 = runtime(bob, bobDir, bobCipher)
            b2.restore()
            awaitValue("Bob's room after the restart") { b2.groups.get(config.pubKey, gid) }
            b2.restoreRoomState(config.pubKey, gid)
            assertEquals(listOf("First rename"), renamesIn(requireNotNull(b2.groups.get(config.pubKey, gid)).systemEvents.value))
            b2.stop()
            a.stop()
        }

    /** K6: a burst while Bob reads, more while he is away, and nothing lost or reordered after a restart. */
    @Test
    fun `a burst of messages and a restart lose nothing and keep their order`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val b = runtime(bob, bobDir)
            val gid = groupWithBob(a, b)
            val aliceManager = requireNotNull(a.sessionOrNull(config.pubKey)).manager
            val room = awaitValue("Bob's room") { b.groups.get(config.pubKey, gid) }

            val live = (1..BURST).map { "burst $it" }
            live.forEach { aliceManager.send(gid, it) }
            awaitValue("the whole burst") { contents(room).takeIf { it.containsAll(live) } }
            b.stop()

            val away = (1..AWAY).map { "away $it" }
            away.forEach { aliceManager.send(gid, it) }

            val b2 = runtime(bob, bobDir)
            b2.restore()
            val room2 = awaitValue("Bob's room after the restart") { b2.groups.get(config.pubKey, gid) }
            b2.restoreRoomState(config.pubKey, gid)
            awaitValue("everything, in order") { contents(room2).takeIf { it == live + away } }
            b2.stop()
            a.stop()
        }

    /**
     * Round 11: opening a room after a restart showed "No messages yet" until the stored history
     * was read, and text typed in that window was wiped when the read put the stored draft back.
     */
    @Test
    fun `a room opened after a restart loads its history without losing what was typed meanwhile`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val b = runtime(bob, bobDir)
            val gid = groupWithBob(a, b)
            val aliceManager = requireNotNull(a.sessionOrNull(config.pubKey)).manager
            val room = awaitValue("Bob's room") { b.groups.get(config.pubKey, gid) }
            aliceManager.send(gid, "said before the restart")
            awaitValue("the message") { contents(room).takeIf { it.isNotEmpty() } }
            b.saveRoomState(config.pubKey, gid)
            b.stop()

            val b2 = runtime(bob, bobDir)
            b2.restore()
            val room2 = awaitValue("Bob's room after the restart") { b2.groups.get(config.pubKey, gid) }
            assertFalse("the stored history is not read until the room opens", room2.historyLoaded.value)

            // Typed the moment the room opened, before the history read below finished.
            room2.draft.value = "typed while loading"
            b2.restoreRoomState(config.pubKey, gid)

            assertTrue(room2.historyLoaded.value)
            assertEquals("typed while loading", room2.draft.value)
            assertEquals(listOf("said before the restart"), contents(room2))
            b2.stop()
            a.stop()
        }

    @Test
    fun `a rename read while filing a catch-up batch survives the next restart`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val b = runtime(bob, bobDir)

            val gid = groupWithBob(a, b)
            assertEquals(
                "Before",
                b.groups
                    .get(config.pubKey, gid)
                    ?.name
                    ?.value,
            )

            // Bob goes offline. Alice talks, renames, talks again.
            b.stop()
            val aliceManager = requireNotNull(a.sessionOrNull(config.pubKey)).manager
            aliceManager.send(gid, "said while Bob was away")
            a.updateGroupMetadata(config.pubKey, gid) { it.copy(name = "Renamed while away") }
            aliceManager.send(gid, "said after the rename")

            // Bob comes back: his catch-up files the older message when the Commit arrives.
            val b2 = runtime(bob, bobDir)
            b2.restore()
            val room = awaitValue("Bob's room after the restart") { b2.groups.get(config.pubKey, gid) }
            awaitValue("the rename row") { renamesIn(room.systemEvents.value).takeIf { "Renamed while away" in it } }
            awaitValue("the catch-up's last message") { room.newest.value?.takeIf { it.envelope.content == "said after the rename" } }

            // The older message was filed when the Commit moved the group, before the Commit's own delivery.
            val renamed = room.systemEvents.value.single { it is CordnSystemEvent.Renamed }
            assertEquals("the row names who renamed it", alice.pubKey, renamed.by)
            assertTrue("the row sorts before the message after it", renamed.cursor < requireNotNull(room.newest.value).cursor)

            // Rows are written in one batch a second after they are recorded.
            delay(WRITE_SETTLE_MS)
            b2.stop()

            // A second restart reads the rows from disk: MLS state cannot rebuild them.
            val b3 = runtime(bob, bobDir)
            b3.restore()
            awaitValue("Bob's room after the second restart") { b3.groups.get(config.pubKey, gid) }
            b3.restoreRoomState(config.pubKey, gid)
            val restored = requireNotNull(b3.groups.get(config.pubKey, gid)).systemEvents.value
            assertEquals(listOf("Renamed while away"), renamesIn(restored))
            assertEquals(alice.pubKey, restored.single { it is CordnSystemEvent.Renamed }.by)

            b3.stop()
            a.stop()
        }

    /**
     * The catch-up can apply the rename before the restart gets to reading its stored rooms. A room
     * first read after that has the new name and nothing to compare it with, so the row was lost.
     * Here the coordinator answers inside each publish and the loop runs in place, so the whole
     * catch-up is over by the time starting it returns.
     */
    @Test
    fun `a rename read before the restart got to its stored rooms still gets its row`() =
        runBlocking {
            val a = runtime(alice, aliceDir)
            val b = runtime(bob, bobDir)
            val gid = groupWithBob(a, b)
            b.stop()
            a.updateGroupMetadata(config.pubKey, gid) { it.copy(name = "Renamed while away") }

            val answersAtOnce =
                object : CvmRelayPool by pool {
                    override suspend fun publish(event: Event) {
                        pool.publish(event)
                        lock.withLock { runBlocking { server.pump() } }
                    }
                }
            val b2 = runtime(bob, bobDir, dispatcher = Dispatchers.Unconfined, relays = answersAtOnce)
            b2.restore()
            val room = awaitValue("Bob's room after the restart") { b2.groups.get(config.pubKey, gid) }
            awaitValue("the new name") { room.name.value.takeIf { it == "Renamed while away" } }

            assertEquals(listOf("Renamed while away"), renamesIn(room.systemEvents.value))
            assertEquals(
                alice.pubKey,
                room.systemEvents.value
                    .single()
                    .by,
            )
            b2.stop()
            a.stop()
        }

    private companion object {
        const val AWAIT_BUDGET_MS = 30_000L
        const val POLL_MS = 20L
        const val WRITE_SETTLE_MS = 2_500L
        const val BURST = 25
        const val AWAY = 5
    }
}
