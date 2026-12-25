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
package com.vitorpamplona.amethyst.ui.tor

import com.vitorpamplona.amethyst.ui.tor.ArtiNative.initialize
import com.vitorpamplona.amethyst.ui.tor.ArtiNative.startSocksProxy
import com.vitorpamplona.amethyst.ui.tor.ArtiNative.stopSocksProxy

/**
 * JNI bridge to the custom-built Arti native library (`tools/arti-build`): `libarti_android.so`
 * in the APK, and the same crate built for the desktop host (`libarti_android.so`, `.dylib` or
 * `arti_android.dll` in the desktop app's resources).
 *
 * The package is `com.vitorpamplona.amethyst.ui.tor`, not `…commons.*`, because the native side
 * exports its functions as `Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_*`: renaming this
 * class means rebuilding every committed library (Android's reproducible ones included).
 *
 * The native TorClient is created once via [initialize] and persists for the
 * app's lifetime — its state file lock is never released until the process exits.
 *
 * The SOCKS proxy can be started and stopped independently via [startSocksProxy]
 * and [stopSocksProxy] without affecting the TorClient.
 */
object ArtiNative {
    init {
        loadArtiLibrary()
    }

    external fun getVersion(): String

    external fun setLogCallback(callback: ArtiLogCallback)

    /**
     * Registers the receiver of every bootstrap status change (progress and readiness), called on
     * Arti's threads from the next [initialize] on, the current status first.
     */
    external fun setStatusCallback(callback: ArtiStatusCallback)

    /**
     * New SOCKS streams go out on fresh circuits through fresh exits; the client, its guards and
     * its consensus stay, and streams already open keep their circuits.
     * @return 0 on success, -1 when there is no client.
     */
    external fun rotateCircuits(): Int

    /**
     * 1 suspends Arti's periodic background work (directory refreshes, guard probes, channel
     * padding) until the next stream wakes it; 0 resumes it.
     * @return 0 on success, -1 when there is no client.
     */
    external fun setDormant(dormant: Int): Int

    /**
     * Initialize the Arti runtime and bootstrap the Tor client.
     * @param dataDir Path to the app's private data directory for Arti state/cache.
     * @return 0 on success, negative on error.
     */
    external fun initialize(dataDir: String): Int

    /**
     * Whether Tor can carry traffic right now.
     *
     * [initialize] returns as soon as the client exists (the proxy is routable immediately and each
     * stream waits for its own circuit), so this is the separate signal for "circuits can be built
     * now". [setStatusCallback] pushes its changes; this is the read the lifecycle trusts.
     *
     * Reports Arti's *live* readiness rather than the outcome of the initial download, so a
     * bootstrap that failed once and then succeeded on a later stream is picked up.
     *
     * @return 1 when ready for traffic, 0 when not yet, -1 when there is no client.
     */
    external fun isBootstrapped(): Int

    /**
     * Directory-download progress in permille (0..1000), or -1 when there is no client.
     *
     * Lets the lifecycle tell a slow download from a stalled one, which a timeout cannot: measured
     * cold downloads ran 12.6-34.4s on the same hardware, so any fixed patience is either short
     * enough to kill healthy ones or long enough to sit on a dead one.
     */
    external fun bootstrapProgressPermille(): Int

    /**
     * Start the SOCKS5 proxy on the given port.
     * Can be called multiple times — stops any existing listener first.
     * @return 0 on success, negative on error.
     */
    external fun startSocksProxy(port: Int): Int

    /**
     * Stop the SOCKS5 proxy listener and release the port.
     * The TorClient stays alive — no state file lock issues.
     * @return 0 on success.
     */
    external fun stopSocksProxy(): Int

    /**
     * Drop the in-process TorClient so the next [initialize] call rebuilds
     * it from scratch (fresh bootstrap, new guards/circuits). Aborts the
     * SOCKS listener and all in-flight connection handlers so the state
     * file lock can be released.
     * @return 0 on success.
     */
    external fun destroy(): Int
}

/**
 * Callback interface for Arti log messages from the native layer.
 */
fun interface ArtiLogCallback {
    fun onLogLine(line: String)
}

/**
 * Callback interface for Arti's bootstrap status. The native side looks the method up by name and
 * signature (`onBootstrapStatus`, `(II)V`), so R8 keeps it (`apps/amethyst/proguard-rules.pro`).
 */
fun interface ArtiStatusCallback {
    /** [permille] is the directory progress (0..1000); [ready] is 1 when Tor can carry traffic. */
    fun onBootstrapStatus(
        permille: Int,
        ready: Int,
    )
}
