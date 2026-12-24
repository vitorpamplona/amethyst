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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import java.io.File
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [OneShotNoteCache] over an [EventCache], which holds users weakly (`LargeSoftCache` keeps
 * `WeakReference`s on the JVM): a user the command was handed must survive a collection until
 * the command is done with it.
 *
 * A user any consumed event points at stays reachable through that event's note, so a test that
 * consumes a relay list first proves nothing. The control below is a user with no events, which
 * an unheld cache does lose. Each case runs in its own child JVM, so what other tests left in
 * memory can't keep the user alive.
 */
class OneShotNoteCacheGcTest {
    /** The control: a bare [EventCache] loses a user with no events, or the case below tests nothing. */
    @Test
    fun anUnheldUserIsCollected() = assertCase("unheld")

    @Test
    fun aUserItHandedOutSurvivesAGc() = assertCase("held")

    private fun assertCase(case: String) {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process =
            ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), GcCase::class.java.name, case)
                .redirectErrorStream(true)
                .start()
        check(process.waitFor(CHILD_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "the $case child JVM did not finish" }
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.exitValue(), "case $case: $output")
    }

    private companion object {
        const val CHILD_TIMEOUT_SECONDS = 60L
    }
}

/** One [OneShotNoteCacheGcTest] case, run in a child JVM. Exits 0 when the case holds. */
object GcCase {
    private val alice = NostrSignerInternal(KeyPair("07".padStart(64, '0').hexToByteArray()))

    /** Collects until a weak reference nothing holds is cleared, then a few more times. */
    private fun collect() {
        val queue = ReferenceQueue<Any>()
        val sentinel = WeakReference(Any(), queue)
        var rounds = 0
        while (queue.poll() == null) {
            if (rounds++ >= 200) fail("no collection ran")
            System.gc()
            Thread.sleep(5)
        }
        repeat(3) { System.gc() }
        check(sentinel.refersTo(null))
    }

    private fun fail(why: String): Nothing {
        println(why)
        exitProcess(1)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        runBlocking {
            when (args.single()) {
                "unheld" -> {
                    val cache = EventCache()
                    val user = WeakReference(cache.getOrCreateUser(alice.pubKey))
                    collect()
                    if (!user.refersTo(null) || cache.getUserIfExists(alice.pubKey) != null) fail("an unheld user with no events survived")
                }

                "held" -> {
                    val notes = OneShotNoteCache(FakeRelayAccess())
                    val handedOut = System.identityHashCode(notes.user(alice.pubKey))
                    collect()
                    val after = notes.cache.getUserIfExists(alice.pubKey) ?: fail("the user it handed out was collected")
                    if (System.identityHashCode(after) != handedOut) fail("the user it handed out was replaced")
                }
            }
        }
        exitProcess(0)
    }
}
