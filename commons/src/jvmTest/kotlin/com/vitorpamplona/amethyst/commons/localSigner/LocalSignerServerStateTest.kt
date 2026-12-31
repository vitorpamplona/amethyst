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
package com.vitorpamplona.amethyst.commons.localSigner

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.InMemoryNip46ClientStore
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LocalSignerServerStateTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** The real socket, at a path of the test's own. */
    private class TempPort(
        val path: String,
    ) : LocalSignerPort by JvmLocalSignerPort {
        override fun defaultSocketPath() = path
    }

    private fun host() =
        LocalSignerHost(
            accounts = { emptyList() },
            activeAccount = { null },
            clientStore = InMemoryNip46ClientStore(),
            consent = Nip46ConsentPrompter.Unanswered,
        )

    private fun settings() =
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { folder.root.toOkioPath() / "signer.preferences_pb" },
        )

    @Test
    fun quickTogglesEndOnTheLastOne() =
        runBlocking {
            // Unix socket paths are short; the JUnit folder may not be.
            val socket = Files.createTempDirectory("n5f").resolve("s.sock")
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = settings()
            try {
                val state = LocalSignerServerState(TempPort(socket.toString()), host(), store, scope)
                repeat(20) {
                    state.setEnabled(true)
                    state.setEnabled(false)
                }
                // Waits for the toggles themselves: the status is also off, with no socket, before the first one runs.
                withTimeout(30_000) {
                    scope.coroutineContext.job.children
                        .toList()
                        .joinAll()
                }
                assertIs<LocalSignerServerState.Status.Off>(state.status.value)
                assertEquals(false, Files.exists(socket), "the socket stays down")
                assertEquals(false, store.data.first()[booleanPreferencesKey("nip5f.signer.enabled")])

                state.setEnabled(true)
                withTimeout(5_000) { while (state.status.value !is LocalSignerServerState.Status.Serving) delay(20) }
                assertEquals(true, JvmLocalSignerPort.isListening(socket.toString()))
                state.stop()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun aListenerThatDiesShowsAsFailed() =
        runBlocking {
            val dies = CompletableDeferred<Unit>()
            val port =
                object : LocalSignerPort {
                    override fun defaultSocketPath() = "/nowhere/s.sock"

                    override fun connector(socketPath: String): Nip5fConnector = error("unused")

                    override fun isListening(socketPath: String) = false

                    override fun listen(socketPath: String) =
                        object : Nip5fListener {
                            override suspend fun accept(): Nip5fConnection? {
                                dies.await()
                                throw IOException("socket file removed")
                            }

                            override fun close() {}
                        }
                }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val state = LocalSignerServerState(port, host(), settings(), scope)
                state.setEnabled(true)
                withTimeout(5_000) { while (state.status.value !is LocalSignerServerState.Status.Serving) delay(20) }
                dies.complete(Unit)
                val failed = withTimeout(5_000) { state.status.first { it is LocalSignerServerState.Status.Failed } }
                assertEquals("socket file removed", (failed as LocalSignerServerState.Status.Failed).reason)
                assertEquals(false, state.isServing)
            } finally {
                scope.cancel()
            }
        }
}
