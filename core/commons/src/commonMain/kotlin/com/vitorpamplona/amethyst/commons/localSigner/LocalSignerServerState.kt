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

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * Amethyst as a NIP-5F local signer: listens on the computer's signer socket while [enabled] and
 * answers other programs through [host]. Off by default; the switch is kept in [settings].
 *
 * Several signers on one computer: there is one default socket, and a signer MUST NOT take over
 * one another signer listens on. So when another signer (or another Amethyst) already serves
 * there, this one does not start: [status] says [Status.InUse], and the user turns the other off
 * or points programs at another socket with `NOSTR_SIGNER_SOCKET`. A socket file nobody answers on
 * is left over from a signer that died, and is replaced.
 */
class LocalSignerServerState(
    private val port: LocalSignerPort,
    val host: LocalSignerHost,
    private val settings: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    sealed interface Status {
        data object Off : Status

        data class Serving(
            val socket: String,
        ) : Status

        /** Another signer already listens at [socket]. */
        data class InUse(
            val socket: String,
        ) : Status

        data class Failed(
            val socket: String,
            val reason: String,
        ) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Off)
    val status: StateFlow<Status> = _status

    val enabled: StateFlow<Boolean> get() = _enabled
    private val _enabled = MutableStateFlow(false)

    private val lock = Mutex()
    private var server: Nip5fSignerServer? = null

    /** The socket this signer serves at: the one every client uses by default. */
    val socket: String get() = port.defaultSocketPath()

    /** Set once the user flips the switch: the saved value read at [start] no longer applies. */
    @Volatile private var touched = false

    /** Reads the saved switch and starts serving if it was on. */
    fun start() {
        scope.launch {
            val on = settings.data.map { it[ENABLED] ?: false }.first()
            if (!touched) _enabled.value = on
            sync()
        }
    }

    fun setEnabled(on: Boolean) {
        touched = true
        _enabled.value = on
        scope.launch {
            // Each toggle saves and applies the switch as it is now, not as it was when this
            // one was launched: quick flips can run out of order, and must still end on the last.
            settings.edit { it[ENABLED] = _enabled.value }
            sync()
        }
    }

    /** Tries again after another signer let go of the socket. */
    fun retry() {
        scope.launch { sync() }
    }

    /** Brings the socket in line with the switch. */
    private suspend fun sync() =
        lock.withLock {
            val on = _enabled.value
            if (on && _status.value is Status.Serving && server != null) return@withLock
            server?.stop()
            server = null
            if (!on) {
                _status.value = Status.Off
                return@withLock
            }
            val path = socket
            _status.value =
                try {
                    val listener = port.listen(path)
                    val started = Nip5fSignerServer(listener, host)
                    started.start(scope) { failure -> if (failure != null) scope.launch { onDied(started, path, failure) } }
                    server = started
                    Log.i(TAG) { "Serving as a NIP-5F signer at $path" }
                    Status.Serving(path)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Nip5fSocketInUseException) {
                    Log.w(TAG) { "Another signer already serves at $path" }
                    Status.InUse(path)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not serve as a NIP-5F signer at $path", e)
                    Status.Failed(path, e.message ?: e::class.simpleName.orEmpty())
                }
        }

    /** The accept loop of [died] ended on an error: say so, so the user sees Retry. */
    private suspend fun onDied(
        died: Nip5fSignerServer,
        path: String,
        failure: Exception,
    ) = lock.withLock {
        if (server !== died) return@withLock
        server = null
        _status.value = Status.Failed(path, failure.message ?: failure::class.simpleName.orEmpty())
    }

    /** Stops listening and removes the socket, for the app's exit. */
    fun stop() {
        server?.stop()
        server = null
        _status.value = Status.Off
    }

    /** True while the socket is up, so closing the window keeps the app in the tray. */
    val isServing: Boolean get() = _status.value is Status.Serving

    companion object {
        private const val TAG = "LocalSignerServer"
        private val ENABLED = booleanPreferencesKey("nip5f.signer.enabled")
    }
}
