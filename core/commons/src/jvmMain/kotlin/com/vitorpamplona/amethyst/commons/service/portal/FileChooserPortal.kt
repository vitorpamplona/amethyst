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
package com.vitorpamplona.amethyst.commons.service.portal

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import kotlin.random.Random

/** A filter the dialog offers: its [name], and the [extensions] (no dot) or [mimeTypes] it shows. */
data class FileFilter(
    val name: String,
    val extensions: Collection<String> = emptyList(),
    val mimeTypes: Collection<String> = emptyList(),
)

/** The portal could not be asked: no session bus, no portal, or no file chooser behind it. */
class PortalUnavailableException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * The XDG desktop portal's file chooser (`org.freedesktop.portal.FileChooser`), over D-Bus.
 *
 * Inside a Flatpak this is how the app reaches the user's files without any `--filesystem`
 * permission: the desktop (GNOME, KDE, …) draws its own dialog outside the sandbox, and each file
 * the user picks comes back as a path in the document portal (`/run/user/<uid>/doc/…`) that this
 * process alone may read, and write when it was picked to save. Outside a sandbox the portal
 * answers with the files' real paths.
 *
 * Each call either returns the user's answer (an empty list or null when they cancelled) or throws
 * [PortalUnavailableException], before any dialog showed, so the caller can fall back to its own.
 */
object FileChooserPortal {
    private const val TAG = "FileChooserPortal"
    private const val BUS_NAME = "org.freedesktop.portal.Desktop"
    private const val OBJECT_PATH = "/org/freedesktop/portal/desktop"

    /** Glob patterns, `(us)` kind 0. */
    private val GLOB = UInt32(0)

    /** MIME type patterns, `(us)` kind 1. */
    private val MIME = UInt32(1)

    private const val DBUS_NAME = "org.freedesktop.DBus"
    private const val DBUS_PATH = "/org/freedesktop/DBus"
    private const val REQUEST_PREFIX = "$OBJECT_PATH/request/"
    private const val MAX_EARLY = 16
    private const val GLOB_SPECIAL = "*?[]"

    /** How often a wait checks that the portal it asked is still on the bus. */
    private const val LIVENESS_CHECK_MS = 2_000L

    /**
     * Whether the app's pickers go through the portal: inside a Flatpak (where nothing else can see
     * the user's files), or anywhere when `AMETHYST_FILE_CHOOSER=portal` asks for the desktop's own
     * dialogs (and to try this path outside a sandbox).
     */
    val preferred: Boolean by lazy {
        val forced = System.getenv("AMETHYST_FILE_CHOOSER")?.trim()?.lowercase()
        when (forced) {
            "portal" -> true
            "awt" -> false
            else -> FlatpakSandbox.isActive
        }
    }

    private val connectionLock = Mutex()
    private var connection: DBusConnection? = null

    /**
     * Asks for files to open: one, or several when [multiple]. Empty when the user cancelled.
     *
     * @throws PortalUnavailableException when the portal can't be asked.
     */
    suspend fun openFiles(
        title: String,
        multiple: Boolean = false,
        filters: List<FileFilter> = emptyList(),
    ): List<File> {
        val options = HashMap<String, Variant<*>>()
        options["multiple"] = Variant(multiple)
        options["modal"] = Variant(true)
        putFilters(options, filters)
        return ask(options) { chooser, withToken -> chooser.openFile("", title, withToken) }
    }

    /**
     * Asks where to save a file, offering [suggestedName] in [currentFolder] (the dialog's own choice
     * when null or when the portal can't show it). Null when the user cancelled. The returned file may
     * not exist yet; this process may create and write it.
     *
     * @throws PortalUnavailableException when the portal can't be asked.
     */
    suspend fun saveFile(
        title: String,
        suggestedName: String? = null,
        currentFolder: File? = null,
        filters: List<FileFilter> = emptyList(),
    ): File? {
        val options = HashMap<String, Variant<*>>()
        options["modal"] = Variant(true)
        suggestedName?.takeIf { it.isNotBlank() }?.let { options["current_name"] = Variant(it) }
        currentFolder?.let { options["current_folder"] = Variant(nulTerminated(it.absolutePath)) }
        putFilters(options, filters)
        return ask(options) { chooser, withToken -> chooser.saveFile("", title, withToken) }.firstOrNull()
    }

    private suspend fun ask(
        options: Map<String, Variant<*>>,
        call: (FileChooserInterface, Map<String, Variant<*>>) -> DBusPath,
    ): List<File> =
        withContext(Dispatchers.IO) {
            val conn = connection()
            val token = "amethyst_" + Random.nextLong().toULong().toString(16)
            val request = PendingRequest(requestPath(conn.uniqueName, token))
            var subscription: AutoCloseable? = null
            var handle: String? = null
            try {
                // Every Response sent to this connection, subscribed before the call: the answer can
                // come before the call returns, and portals before 0.9 (which ignore handle_token)
                // only tell its path once it does.
                subscription = conn.addSigHandler(RequestInterface.Response::class.java, request)
                val owner = portalOwner(conn) ?: throw PortalUnavailableException("No file chooser portal on the session bus")
                val chooser = conn.getRemoteObject(BUS_NAME, OBJECT_PATH, FileChooserInterface::class.java)
                val path =
                    try {
                        call(chooser, options + ("handle_token" to Variant(token))).path
                    } catch (e: DBusExecutionException) {
                        throw PortalUnavailableException("The file chooser portal refused the call", e)
                    }
                handle = path
                request.expect(path)
                val response = awaitWhileServed(conn, owner, request.answer)
                handle = null
                if (response == null) {
                    // The portal left the bus with its dialog open: nothing will answer it.
                    Log.w(TAG) { "The file chooser portal went away without an answer" }
                    emptyList()
                } else {
                    filesOf(response.response.toInt(), response.results)
                }
            } catch (e: DBusException) {
                throw PortalUnavailableException("Could not ask the file chooser portal", e)
            } finally {
                // Cancelled while the dialog is open: close it, so it doesn't outlive its caller.
                handle?.let { path -> withContext(NonCancellable) { closeRequest(conn, path) } }
                try {
                    subscription?.close()
                } catch (e: Exception) {
                    Log.d(TAG) { "Could not drop a portal subscription: ${e.message}" }
                }
            }
        }

    /**
     * The answer, or null once the portal that took the request is gone (the connection dropped, or
     * another process, or none, owns its name now): a dialog whose portal died never answers.
     */
    private suspend fun awaitWhileServed(
        conn: DBusConnection,
        owner: String,
        answer: Deferred<RequestInterface.Response>,
    ): RequestInterface.Response? {
        while (true) {
            withTimeoutOrNull(LIVENESS_CHECK_MS) { answer.await() }?.let { return it }
            if (!conn.isConnected || portalOwner(conn) != owner) return if (answer.isCompleted) answer.await() else null
        }
    }

    /** The unique name that serves [BUS_NAME] now; null when nobody does. */
    private fun portalOwner(conn: DBusConnection): String? =
        try {
            conn.getRemoteObject(DBUS_NAME, DBUS_PATH, DBus::class.java).GetNameOwner(BUS_NAME)
        } catch (e: DBusExecutionException) {
            null
        } catch (e: DBusException) {
            null
        }

    /**
     * The answer to one request, out of every `Response` signal sent to this connection: the one on
     * its path, which is the token's path up front and the path the call returned once it has. An
     * answer on a path not known yet is kept until [expect] names it.
     */
    internal class PendingRequest(
        expected: String,
    ) : DBusSigHandler<RequestInterface.Response> {
        private val paths = hashSetOf(expected)
        private val early = HashMap<String, RequestInterface.Response>()
        val answer = CompletableDeferred<RequestInterface.Response>()

        override fun handle(signal: RequestInterface.Response) {
            synchronized(this) {
                val path = signal.path
                when {
                    path in paths -> answer.complete(signal)

                    // Only this process's requests answer here, and only while one waits: a few at most.
                    path.startsWith(REQUEST_PREFIX) && early.size < MAX_EARLY -> early[path] = signal
                }
            }
        }

        fun expect(path: String) {
            synchronized(this) {
                paths += path
                early.remove(path)?.let { answer.complete(it) }
            }
        }
    }

    private fun closeRequest(
        conn: DBusConnection,
        path: String,
    ) {
        try {
            conn.getRemoteObject(BUS_NAME, path, RequestInterface::class.java).close()
        } catch (e: DBusException) {
            Log.d(TAG) { "Could not close the portal request $path: ${e.message}" }
        } catch (e: DBusExecutionException) {
            Log.d(TAG) { "Could not close the portal request $path: ${e.message}" }
        }
    }

    private suspend fun connection(): DBusConnection =
        connectionLock.withLock {
            connection?.takeIf { it.isConnected }?.let { return@withLock it }
            try {
                DBusConnectionBuilder
                    .forSessionBus()
                    .withShared(false)
                    .build()
                    .also { connection = it }
            } catch (e: DBusException) {
                throw PortalUnavailableException("No D-Bus session bus", e)
            } catch (e: IOException) {
                throw PortalUnavailableException("No D-Bus session bus", e)
            }
        }

    private fun putFilters(
        options: MutableMap<String, Variant<*>>,
        filters: List<FileFilter>,
    ) {
        val structs = filters.map(::toStruct).filter { it.patterns.isNotEmpty() }
        if (structs.isEmpty()) return
        options["filters"] = Variant(structs, "a(sa(us))")
        options["current_filter"] = Variant(structs.first(), "(sa(us))")
    }

    /** [filter] as the portal's `(sa(us))`, each extension in any case: GTK's globs tell cases apart. */
    internal fun toStruct(filter: FileFilter): Filter {
        val globs =
            filter.extensions
                .map { it.removePrefix(".").trim() }
                .filter { it.isNotEmpty() }
                .map(::anyCaseGlob)
                .distinct()
                .map { FilterPattern(GLOB, it) }
        val mimes =
            filter.mimeTypes
                .filter { it.isNotBlank() }
                .distinct()
                .map { FilterPattern(MIME, it) }
        return Filter(filter.name, globs + mimes)
    }

    /**
     * `*.<extension>` matching the extension in any mix of cases (`jpg` gives `*.[jJ][pP][gG]`, so
     * `photo.Jpg` shows too), with each glob metacharacter in it taken literally.
     */
    internal fun anyCaseGlob(extension: String): String =
        "*." +
            extension
                .lowercase()
                .map { c ->
                    val upper = c.uppercaseChar()
                    when {
                        upper != c -> "[$c$upper]"
                        c in GLOB_SPECIAL -> "[$c]"
                        else -> c.toString()
                    }
                }.joinToString("")

    /** Where the portal signals the answer to the request named [token] (portal 0.9 and later). */
    internal fun requestPath(
        uniqueName: String,
        token: String,
    ): String = "$OBJECT_PATH/request/${uniqueName.removePrefix(":").replace('.', '_')}/$token"

    /** The files of a `Response`: none unless [code] is 0 (chose); only `file:` URIs make files. */
    internal fun filesOf(
        code: Int,
        results: Map<String, Variant<*>>,
    ): List<File> {
        if (code != 0) {
            if (code != 1) Log.w(TAG) { "The file chooser ended without an answer ($code)" }
            return emptyList()
        }
        val uris =
            when (val value = results["uris"]?.value) {
                is List<*> -> value
                is Array<*> -> value.toList()
                else -> emptyList()
            }
        return uris.mapNotNull { (it as? String)?.let(::fileOf) }
    }

    internal fun fileOf(uri: String): File? =
        try {
            URI(uri).takeIf { it.scheme == "file" }?.let(::File)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG) { "Not a file URI from the portal: $uri" }
            null
        } catch (e: URISyntaxException) {
            Log.w(TAG) { "Not a file URI from the portal: $uri" }
            null
        }

    /** A path as the portal's `ay`: its bytes and a closing NUL. */
    internal fun nulTerminated(path: String): ByteArray = path.encodeToByteArray() + 0.toByte()
}

/** Whether this process runs inside a Flatpak sandbox: `FLATPAK_ID`, or the sandbox's `/.flatpak-info`. */
object FlatpakSandbox {
    val isActive: Boolean by lazy {
        !System.getenv("FLATPAK_ID").isNullOrBlank() || File("/.flatpak-info").exists()
    }
}
