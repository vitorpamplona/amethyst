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
package com.vitorpamplona.amethyst.commons.browser

import androidx.datastore.core.DataStore
import androidx.datastore.core.FileStorage
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission.Decision
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class BrowserSitePermissionRegistryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private fun store(): DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(scope = scope, produceFile = { File(folder.root, "perms.preferences_pb").toOkioPath() })

    // What escapes the registry's scope. Without a handler it would be uncaught on its thread, and
    // kotlinx-coroutines-test would blame it on whichever runTest starts next.
    private val escaped = ConcurrentLinkedQueue<Throwable>()
    private val registryJob = SupervisorJob()
    private val registryScope = CoroutineScope(Dispatchers.IO + registryJob + CoroutineExceptionHandler { _, e -> escaped += e })

    private val file get() = File(folder.root, "perms.preferences_pb")

    private fun RefusingStorage.store(): DataStore<Preferences> = PreferenceDataStoreFactory.create(storage = this, scope = scope)

    /**
     * The answers on disk, read past the store's cache. Only once the writes waited for are done: on Windows
     * a reader holding the file open is enough to make the store's rename onto it fail.
     */
    private suspend fun onDisk(): Map<String, Any> =
        if (file.exists()) {
            file
                .inputStream()
                .use { PreferencesFileSerializer.readFrom(it) }
                .asMap()
                .mapKeys { it.key.name }
        } else {
            emptyMap()
        }

    private suspend fun waitFor(condition: suspend () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(20) }

    @After
    fun cancelScopes() {
        scope.cancel()
        registryScope.cancel()
    }

    @Test
    fun answersSurviveARestartAndAskRemovesThem() =
        runBlocking {
            val dataStore = store()
            val first = BrowserSitePermissionRegistry(scope).also { it.attach(dataStore) }
            // b's answer and its reset go first, so the state waited for below (a's two answers and
            // nothing else) only exists once every write has landed.
            first.set("https://b.example", BrowserSitePermission.LOCATION, Decision.ALLOW)
            first.set("https://b.example", BrowserSitePermission.LOCATION, Decision.ASK)
            first.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)
            first.set("https://a.example", BrowserSitePermission.MICROPHONE, Decision.BLOCK)
            assertEquals(Decision.ALLOW, first.decision("https://a.example", BrowserSitePermission.CAMERA))
            assertEquals(Decision.ASK, first.decision("https://b.example", BrowserSitePermission.LOCATION))
            // Written through: wait until the store holds exactly a's two answers and none of b's. The
            // writes land in order ({b}, {}, {a.camera}, {a.camera, a.microphone}), so that state is
            // the last one. Any wait that an earlier state also satisfies (a count, or this check
            // with a's writes first) lets the restart read a store with writes still to come.
            withTimeout(5_000) {
                while (true) {
                    val keys =
                        dataStore.data
                            .first()
                            .asMap()
                            .keys
                            .map { it.name }
                    if (keys.size == 2 && keys.none { it.startsWith("https://b.example") }) break
                    delay(20)
                }
            }

            val second = BrowserSitePermissionRegistry(scope).also { it.attach(dataStore) }
            withTimeout(5_000) { while (second.decisions.value.isEmpty()) delay(20) }
            assertEquals(
                mapOf("https://a.example" to mapOf(BrowserSitePermission.CAMERA to Decision.ALLOW, BrowserSitePermission.MICROPHONE to Decision.BLOCK)),
                second.decisions.value,
            )
            scope.cancel()
        }

    @Test
    fun withoutAStoreAnswersHoldForTheSession() {
        val registry = BrowserSitePermissionRegistry(scope)
        registry.set("https://a.example", BrowserSitePermission.CAMERA, Decision.BLOCK)
        assertEquals(Decision.BLOCK, registry.decision("https://a.example", BrowserSitePermission.CAMERA))
        scope.cancel()
    }

    @Test
    fun aFailedWriteDoesNotStopTheAnswersAfterIt() =
        runBlocking {
            val storage = RefusingStorage(file, failWrites = setOf(1))
            val registry = BrowserSitePermissionRegistry(registryScope).also { it.attach(storage.store()) }
            registry.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)
            registry.set("https://b.example", BrowserSitePermission.MICROPHONE, Decision.BLOCK)

            waitFor { storage.writesDone.get() == 2 }
            assertEquals(mapOf("https://b.example|microphone" to "BLOCK"), onDisk())
            // The session keeps the answer whose write failed.
            assertEquals(Decision.ALLOW, registry.decision("https://a.example", BrowserSitePermission.CAMERA))
        }

    @Test
    fun aFailedWriteLetsNothingEscapeTheRegistrysScope() =
        runBlocking {
            val storage = RefusingStorage(file, failWrites = setOf(1))
            val registry = BrowserSitePermissionRegistry(registryScope).also { it.attach(storage.store()) }
            registry.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)
            registry.set("https://b.example", BrowserSitePermission.MICROPHONE, Decision.BLOCK)

            waitFor { escaped.isNotEmpty() || storage.writesDone.get() == 2 }
            assertEquals(emptyList<Throwable>(), escaped.toList())
        }

    @Test
    fun aResetWhoseWriteFailedIsUndoneByTheNextWrite() =
        runBlocking {
            val storage = RefusingStorage(file, failWrites = setOf(2))
            val dataStore = storage.store()
            val first = BrowserSitePermissionRegistry(registryScope).also { it.attach(dataStore) }
            first.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)
            first.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ASK)
            first.set("https://b.example", BrowserSitePermission.MICROPHONE, Decision.BLOCK)

            waitFor { storage.writesDone.get() == 3 }
            // The store writes the file it reads, not its cache: the reset never reaches the disk, and the
            // next write takes it out of the cache as well, so a restart allows the camera again.
            assertEquals(mapOf("https://a.example|camera" to "ALLOW", "https://b.example|microphone" to "BLOCK"), onDisk())
            val second = BrowserSitePermissionRegistry(registryScope).also { it.attach(dataStore) }
            withTimeout(5_000) { second.decisions.first { it.size == 2 } }
            assertEquals(Decision.ALLOW, second.decision("https://a.example", BrowserSitePermission.CAMERA))
            assertEquals(emptyList<Throwable>(), escaped.toList())
        }

    @Test
    fun anUnreadableStoreLetsNothingEscapeAndKeepsWriting() =
        runBlocking {
            val storage = RefusingStorage(file, failReads = setOf(1))
            val registry = BrowserSitePermissionRegistry(registryScope).also { it.attach(storage.store()) }
            // The writer reads nothing until it has an answer, so the loader's read is the first one. Wait for
            // the loader to give up, not just to start: DataStore refuses a write that was queued before the
            // read's failure was recorded and handled after it.
            waitFor { registryJob.children.count() == 1 }
            assertEquals(1, storage.reads.get())
            registry.set("https://a.example", BrowserSitePermission.CAMERA, Decision.ALLOW)

            waitFor { escaped.isNotEmpty() || storage.writesDone.get() == 1 }
            assertEquals(emptyList<Throwable>(), escaped.toList())
            assertEquals(mapOf("https://a.example|camera" to "ALLOW"), onDisk())
            assertEquals(Decision.ALLOW, registry.decision("https://a.example", BrowserSitePermission.CAMERA))
        }

    /**
     * A preferences file whose writes and reads numbered in [failWrites] / [failReads] (from 1) throw. A failed
     * write runs DataStore's write block against a scratch copy that is then thrown away, as `FileStorage` does
     * when the rename onto the real file is refused: the store's cache takes the new value, the disk does not.
     */
    private class RefusingStorage(
        file: File,
        private val failWrites: Set<Int> = emptySet(),
        private val failReads: Set<Int> = emptySet(),
    ) : Storage<Preferences> {
        private val delegate = FileStorage(PreferencesFileSerializer) { file }
        private val writes = AtomicInteger()
        val reads = AtomicInteger()

        /** Writes finished, failed or not. */
        val writesDone = AtomicInteger()

        override fun createConnection(): StorageConnection<Preferences> {
            val real = delegate.createConnection()
            return object : StorageConnection<Preferences> by real {
                override suspend fun <R> readScope(block: suspend ReadScope<Preferences>.(locked: Boolean) -> R): R {
                    if (reads.incrementAndGet() in failReads) throw IOException("read refused on purpose")
                    return real.readScope(block)
                }

                override suspend fun writeScope(block: suspend WriteScope<Preferences>.() -> Unit) {
                    try {
                        if (writes.incrementAndGet() !in failWrites) return real.writeScope(block)
                        ScratchScope.block()
                        throw IOException("rename refused on purpose")
                    } finally {
                        writesDone.incrementAndGet()
                    }
                }
            }
        }

        private object ScratchScope : WriteScope<Preferences> {
            override suspend fun writeData(value: Preferences) = Unit

            override suspend fun readData(): Preferences = error("not read")

            override fun close() = Unit
        }
    }
}
