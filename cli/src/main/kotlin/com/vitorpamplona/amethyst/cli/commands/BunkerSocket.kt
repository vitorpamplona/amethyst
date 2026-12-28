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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketListener
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSignerUnavailableException
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission

/**
 * The control socket of an account's running `amy bunker`: `bunker connect`, `clients`, `forget`,
 * `rotate` and `uri` reach it there, so one process alone changes the account's pairings. Its lock is
 * also what keeps a second bunker, or an offline `forget`, off an account that is being served.
 *
 * One JSON line each way: `{"method":…,"params":[…]}`, answered by `{"result":{…}}` or
 * `{"error":…,"detail":…}`. Whoever can open the socket controls the bunker, so it is owner-only
 * (`0600` in a `0700` folder), and a folder anyone else could have prepared is refused.
 */
object BunkerSocket {
    /** What a request came to: a verb's result, or its error. */
    class Reply private constructor(
        val result: Map<String, Any?>?,
        val error: String?,
        val detail: String?,
        val extra: Map<String, Any?> = emptyMap(),
    ) {
        fun toJson(): Map<String, Any?> = if (error == null) mapOf("result" to result) else mapOf("error" to error, "detail" to detail) + extra

        /** Prints it as the verb's own, and returns the exit code. */
        fun print(added: Map<String, Any?> = emptyMap()): Int {
            if (error != null) return Output.error(error, detail, extra)
            Output.emit(result.orEmpty() + added)
            return 0
        }

        companion object {
            fun ok(result: Map<String, Any?>) = Reply(result, null, null)

            fun failed(
                error: String,
                detail: String?,
                extra: Map<String, Any?> = emptyMap(),
            ) = Reply(null, error, detail, extra)

            fun parse(line: String): Reply {
                val json = CliJson.parseOrNull(line) as? JsonObject ?: return failed("runtime", "the running bunker sent an unreadable answer")
                (json["result"] as? JsonObject)?.let { return ok(it) }
                val error = (json["error"] as? JsonPrimitive)?.content ?: "runtime"
                return failed(error, (json["detail"] as? JsonPrimitive)?.content, json - "error" - "detail")
            }
        }
    }

    private const val TAG = "BunkerSocket"
    private const val SOCKET_NAME = "bunker.sock"

    /** Unix socket paths are capped near 104 (macOS) and 108 (Linux) bytes. */
    private const val MAX_PATH_BYTES = 100

    /** How long a program that opened the socket has to say what it wants. */
    private const val REQUEST_TIMEOUT_MS = 5_000L

    /** Beside the account, or under a name made from it in a folder of our own when that path is too long to bind. */
    fun pathFor(
        dataDir: DataDir,
        env: (String) -> String? = System::getenv,
    ): Path {
        val beside = dataDir.root.toPath().resolve(SOCKET_NAME)
        if (beside.toString().encodeToByteArray().size <= MAX_PATH_BYTES) return beside
        val runtime = env("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
        val folder = if (runtime != null) Path.of(runtime, "amy") else Path.of(System.getProperty("java.io.tmpdir"), "amy-${System.getProperty("user.name")}")
        val name = sha256(dataDir.root.path.encodeToByteArray()).toHexKey().take(16)
        return folder.resolve("$name.sock")
    }

    /**
     * Takes the account for this process: nobody else serves or edits its bunker until the listener is
     * closed. Null when another process has it; throws when the socket can't be made safely.
     */
    fun claim(dataDir: DataDir): UnixSocketListener? {
        val path = pathFor(dataDir)
        // Before any chmod: a link here would aim it at a folder of someone else's choosing.
        requireNoLink(path.parent, dataDir)
        SecureFileIO.secureMkdirs(path.parent.toFile())
        requireOurs(path.parent, dataDir)
        return try {
            UnixSocketListener.bind(path)
        } catch (e: Nip5fSocketInUseException) {
            null
        }
    }

    /** The account's own folder may be a link: the user made it. One in a temp folder may be anyone's. */
    private fun requireNoLink(
        folder: Path,
        dataDir: DataDir,
    ) {
        if (folder == dataDir.root.toPath() || !Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) throw refused(folder, "is not a folder")
    }

    /**
     * That [folder] is a real folder of the user who owns the account, closed to everyone else: in a
     * shared temp folder another user can put one in our name first, and would then hold the socket.
     */
    private fun requireOurs(
        folder: Path,
        dataDir: DataDir,
    ) {
        requireNoLink(folder, dataDir)
        if (Files.getOwner(folder) != Files.getOwner(dataDir.root.toPath())) throw refused(folder, "belongs to another user")
        if ("posix" in folder.fileSystem.supportedFileAttributeViews()) {
            if (Files.getPosixFilePermissions(folder).any { it !in OWNER_ONLY }) throw refused(folder, "is open to other users")
        }
    }

    private fun refused(
        folder: Path,
        why: String,
    ) = IOException("the bunker's control socket can't go in $folder, which $why")

    private val OWNER_ONLY = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)

    /** Asks the running bunker of this account. */
    suspend fun ask(
        dataDir: DataDir,
        method: String,
        params: List<String> = emptyList(),
    ): Reply {
        val path = pathFor(dataDir)
        requireOurs(path.parent, dataDir)
        val connection =
            try {
                withContext(Dispatchers.IO) { UnixSocketConnection.open(path) }
            } catch (e: Nip5fSignerUnavailableException) {
                return Reply.failed("not_running", "the bunker of this account is starting or stopping; try again")
            }
        return try {
            connection.writeLine(CliJson.encode(mapOf("method" to method, "params" to params)))
            connection.readLine()?.let(Reply::parse) ?: Reply.failed("not_running", "the bunker stopped before it answered")
        } finally {
            connection.close()
        }
    }

    /** Answers with [handle] until cancelled. A request that can't be read gets an error, never a default. */
    suspend fun serve(
        listener: UnixSocketListener,
        handle: suspend (method: String, params: List<String>) -> Reply,
    ) = coroutineScope {
        while (true) {
            val connection = listener.accept() ?: break
            launch {
                try {
                    answer(connection, handle)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "a control request failed", e)
                } finally {
                    connection.close()
                }
            }
        }
    }

    private suspend fun answer(
        connection: Nip5fConnection,
        handle: suspend (method: String, params: List<String>) -> Reply,
    ) {
        val line = withTimeoutOrNull(REQUEST_TIMEOUT_MS) { connection.readLine() } ?: return
        val request = CliJson.parseOrNull(line) as? JsonObject
        val method = (request?.get("method") as? JsonPrimitive)?.content
        val params = (request?.get("params") as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
        val reply =
            if (method == null || null in params) {
                Reply.failed("bad_args", "not a bunker control request")
            } else {
                try {
                    handle(method, params.filterNotNull())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Reply.failed("runtime", "${e::class.simpleName}: ${e.message}")
                }
            }
        connection.writeLine(CliJson.encode(reply.toJson()))
    }
}
