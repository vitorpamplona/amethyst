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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException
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
            val expected = requestPath(conn.uniqueName, token)
            val answer = CompletableDeferred<RequestInterface.Response>()
            val handler = DBusSigHandler<RequestInterface.Response> { answer.complete(it) }
            val subscriptions = ArrayList<AutoCloseable>()
            var handle: String? = null
            try {
                // Subscribed before the call: the answer can come before the call returns.
                subscriptions += subscribe(conn, expected, handler)
                val chooser = conn.getRemoteObject(BUS_NAME, OBJECT_PATH, FileChooserInterface::class.java)
                val path =
                    try {
                        call(chooser, options + ("handle_token" to Variant(token))).path
                    } catch (e: DBusExecutionException) {
                        throw PortalUnavailableException("The file chooser portal refused the call", e)
                    }
                handle = path
                // Portals before 0.9 ignore handle_token and name the request themselves.
                if (path != expected) subscriptions += subscribe(conn, path, handler)
                val response = answer.await()
                handle = null
                filesOf(response.response.toInt(), response.results)
            } catch (e: DBusException) {
                throw PortalUnavailableException("Could not ask the file chooser portal", e)
            } finally {
                // Cancelled while the dialog is open: close it, so it doesn't outlive its caller.
                handle?.let { path -> withContext(NonCancellable) { closeRequest(conn, path) } }
                subscriptions.forEach { subscription ->
                    try {
                        subscription.close()
                    } catch (e: Exception) {
                        Log.d(TAG) { "Could not drop a portal subscription: ${e.message}" }
                    }
                }
            }
        }

    private fun subscribe(
        conn: DBusConnection,
        path: String,
        handler: DBusSigHandler<RequestInterface.Response>,
    ): AutoCloseable {
        val request = conn.getRemoteObject(BUS_NAME, path, RequestInterface::class.java)
        return conn.addSigHandler(RequestInterface.Response::class.java, request, handler)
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

    /** [filter] as the portal's `(sa(us))`, each extension in both cases: GTK's globs tell them apart. */
    internal fun toStruct(filter: FileFilter): Filter {
        val globs =
            filter.extensions
                .map { it.removePrefix(".").trim() }
                .filter { it.isNotEmpty() }
                .flatMap { listOf("*.${it.lowercase()}", "*.${it.uppercase()}") }
                .distinct()
                .map { FilterPattern(GLOB, it) }
        val mimes =
            filter.mimeTypes
                .filter { it.isNotBlank() }
                .distinct()
                .map { FilterPattern(MIME, it) }
        return Filter(filter.name, globs + mimes)
    }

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
