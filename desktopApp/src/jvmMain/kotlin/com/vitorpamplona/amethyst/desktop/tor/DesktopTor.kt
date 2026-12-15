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
package com.vitorpamplona.amethyst.desktop.tor

import com.vitorpamplona.amethyst.commons.tor.TorService
import com.vitorpamplona.amethyst.commons.util.restrictToOwner
import com.vitorpamplona.amethyst.desktop.app.DesktopInstance
import com.vitorpamplona.amethyst.ui.tor.ArtiNativeBridge
import com.vitorpamplona.amethyst.ui.tor.bundledArtiLibrary
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * The desktop's built-in Tor: Arti in this process, through the same wrapper crate, JNI bridge and
 * shared lifecycle ([TorService], `TorManager`) that Android runs. The library ships in the app's
 * resources, one build per OS and CPU (`tools/arti-build/build-arti-desktop.sh`).
 */
object DesktopTor {
    private const val TAG = "DesktopTor"

    /**
     * Whether this build carries Arti for this OS and CPU. A release always does
     * (`verifyDesktopArti` fails packaging without it); a dev build on a host whose library is not
     * committed yet does not, and then runs with the built-in Tor off, as a non-Mac iOS build does.
     */
    val hasBuiltInTor: Boolean by lazy {
        (bundledArtiLibrary() != null).also { found ->
            if (!found) {
                Log.w(TAG) {
                    "No Arti library for ${System.getProperty("os.name")} ${System.getProperty("os.arch")} " +
                        "in the app's resources: the built-in Tor is off"
                }
            }
        }
    }

    /** The [TorService] over Arti, its state and cache in this copy's Tor folder. */
    fun torService(scope: CoroutineScope): TorService {
        // Arti locks its state directory: a second copy of the app gets a folder of its own.
        val torDir = DesktopInstance.ownFolder(DesktopInstance.PerCopyFolder.TOR)
        if (!torDir.mkdirs() && !torDir.isDirectory) Log.w(TAG) { "Could not create $torDir" }
        // Owner-only (700): Arti's guard sample and circuits live here, and the wrapper turns off
        // Arti's own permission check on every host but Android (tools/arti-build/src/lib.rs).
        torDir.restrictToOwner(TAG)
        removeLegacyTorDaemonFiles(torDir)

        return TorService(
            engine = ArtiNativeBridge,
            dataDir = File(torDir, "arti").toOkioPath(),
            fileSystem = FileSystem.SYSTEM,
            scope = scope,
        )
    }

    /**
     * The C tor daemon (kmp-tor) the desktop ran before Arti kept its files in `work/` and `cache/`
     * of the same folder: a consensus cache and control-port files, nothing of the user's. Nothing
     * reads them anymore.
     */
    private fun removeLegacyTorDaemonFiles(torDir: File) {
        listOf("work", "cache").forEach { name ->
            val legacy = File(torDir, name)
            if (legacy.exists() && !legacy.deleteRecursively()) Log.w(TAG) { "Could not delete $legacy" }
        }
    }

    /** OS-specific data directory for Tor. */
    internal fun torDataDirectory(): File {
        val osName = System.getProperty("os.name", "").lowercase()
        val home = System.getProperty("user.home") ?: "."
        return when {
            osName.contains("mac") -> {
                File(home, "Library/Application Support/Amethyst/tor")
            }

            osName.contains("win") -> {
                File(System.getenv("APPDATA") ?: "$home/AppData/Roaming", "Amethyst/tor")
            }

            else -> {
                val xdgData = System.getenv("XDG_DATA_HOME") ?: "$home/.local/share"
                File(xdgData, "Amethyst/tor")
            }
        }
    }
}
