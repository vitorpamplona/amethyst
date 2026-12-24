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
package com.vitorpamplona.amethyst.cli.commands.cashu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `<account>/cashu.lock` keeps two amy processes from spending at once. The other process is a
 * real child JVM ([Holder]): a JVM cannot test an OS file lock against itself, since a second
 * `lock()` in the same JVM throws instead of waiting.
 */
class CashuSpendLockTest {
    private val dir = Files.createTempDirectory("cashu-lock").toFile()
    private val lockFile = File(dir, CashuSpendLock.FILE_NAME)

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    /** Holds the lock on args[0], writes args[1] once it has it, and lets go once args[2] exists. */
    object Holder {
        @JvmStatic
        fun main(args: Array<String>) {
            runBlocking {
                CashuSpendLock.withLock(File(args[0])) {
                    File(args[1]).writeText("held")
                    val release = File(args[2])
                    val deadline = System.currentTimeMillis() + 120_000
                    while (!release.exists() && System.currentTimeMillis() < deadline) delay(20)
                }
            }
        }
    }

    /** Starts a child JVM holding the lock until [release] exists, and waits until it holds it. */
    private fun startHolder(release: File): Process {
        val ready = File(dir, "ready")
        val java =
            ProcessHandle
                .current()
                .info()
                .command()
                .orElse("java")
        val child =
            ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), Holder::class.java.name, lockFile.path, ready.path, release.path)
                .redirectErrorStream(true)
                .redirectOutput(File(dir, "child.log"))
                .start()
        val deadline = System.currentTimeMillis() + 60_000
        while (!ready.exists()) {
            assertTrue(child.isAlive, "the holder exited early: " + File(dir, "child.log").readText())
            assertTrue(System.currentTimeMillis() < deadline, "the holder never took the lock")
            Thread.sleep(20)
        }
        return child
    }

    @Test
    fun aWaitForTheLockCanBeCancelled() {
        val release = File(dir, "release")
        val child = startHolder(release)
        try {
            val gaveUp = CountDownLatch(1)
            var result: String? = "not run"
            val waiter =
                thread {
                    result = runBlocking { withTimeoutOrNull(500) { CashuSpendLock.withLock(lockFile) { "took it" } } }
                    gaveUp.countDown()
                }
            assertTrue(gaveUp.await(20, TimeUnit.SECONDS), "a cancelled wait kept blocking while the other process held the lock")
            assertNull(result, "took the lock while the other process held it")
            waiter.join(10_000)
            assertTrue(release.createNewFile())
            assertTrue(child.waitFor(30, TimeUnit.SECONDS))
            // The cancelled wait let go of the in-process queue and the file.
            assertEquals("next", runBlocking { withTimeoutOrNull(10_000) { CashuSpendLock.withLock(lockFile) { "next" } } })
        } finally {
            release.createNewFile()
            child.waitFor(30, TimeUnit.SECONDS)
            child.destroy()
        }
    }

    @Test
    fun anotherProcessWaitsForTheHolderToLetGo() {
        val release = File(dir, "release")
        val child = startHolder(release)
        try {
            val acquired = CountDownLatch(1)
            val waiter = thread { runBlocking { CashuSpendLock.withLock(lockFile) { acquired.countDown() } } }
            assertFalse(acquired.await(1, TimeUnit.SECONDS), "took the lock while the other process held it")
            assertTrue(release.createNewFile())
            assertTrue(acquired.await(60, TimeUnit.SECONDS), "never took the lock after the other process let go")
            waiter.join(10_000)
        } finally {
            release.createNewFile()
            child.waitFor(30, TimeUnit.SECONDS)
            child.destroy()
        }
    }

    @Test
    fun spendsInOneProcessQueueInsteadOfFailing() =
        runBlocking {
            val inside = AtomicInteger()
            var maxInside = 0
            (1..8)
                .map {
                    async(Dispatchers.Default) {
                        CashuSpendLock.withLock(lockFile) {
                            val now = inside.incrementAndGet()
                            synchronized(this@CashuSpendLockTest) { maxInside = maxOf(maxInside, now) }
                            delay(10)
                            inside.decrementAndGet()
                        }
                    }
                }.awaitAll()
            assertEquals(1, maxInside, "one spend at a time")
        }

    @Test
    fun aFailedSpendLetsGo() {
        assertFailsWith<IllegalStateException> { runBlocking { CashuSpendLock.withLock(lockFile) { error("mint down") } } }
        assertEquals("next", runBlocking { CashuSpendLock.withLock(lockFile) { "next" } })
    }
}
