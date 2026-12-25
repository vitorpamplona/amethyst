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

import com.vitorpamplona.amethyst.commons.tor.ArtiBridge
import com.vitorpamplona.quartz.utils.Log

/**
 * The [ArtiBridge] of Android and the desktop: the JNI calls of [ArtiNative], over the same
 * wrapper crate (`tools/arti-build`) built for each platform.
 *
 * [ArtiNative] keeps its package because its JNI symbol names (`Java_com_vitorpamplona_
 * amethyst_ui_tor_ArtiNative_*`) are compiled into the library, and Android's R8 keeps it and
 * [ArtiLogCallback] by name (`apps/amethyst/proguard-rules.pro`, `tools/r8-verify/reflection-contract.txt`).
 *
 * Touching [ArtiNative] loads the library, so this object never does it on its own: the first
 * bridge call `TorService` makes, on its IO dispatcher, loads it.
 *
 * The status callback, [rotateCircuits] and [setDormant] came with a later build of the library.
 * A library without them (a stale local build) throws [UnsatisfiedLinkError], which these answer
 * as [ArtiBridge.UNSUPPORTED] so the lifecycle keeps its older behavior instead of crashing.
 */
object ArtiNativeBridge : ArtiBridge {
    override fun setLogCallback(callback: (String) -> Unit) = ArtiNative.setLogCallback(ArtiLogCallback { callback(it) })

    override fun initialize(dataDir: String): Int = ArtiNative.initialize(dataDir)

    override fun isBootstrapped(): Int = ArtiNative.isBootstrapped()

    override fun bootstrapProgressPermille(): Int = ArtiNative.bootstrapProgressPermille()

    override fun startSocksProxy(port: Int): Int = ArtiNative.startSocksProxy(port)

    override fun stopSocksProxy(): Int = ArtiNative.stopSocksProxy()

    override fun destroy(): Int = ArtiNative.destroy()

    override fun setStatusCallback(callback: (permille: Int, ready: Boolean) -> Unit): Boolean =
        try {
            ArtiNative.setStatusCallback(ArtiStatusCallback { permille, ready -> callback(permille, ready != 0) })
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w("ArtiNativeBridge") { "Arti library has no status callback, polling instead: ${e.message}" }
            false
        }

    override fun rotateCircuits(): Int = orUnsupported { ArtiNative.rotateCircuits() }

    override fun setDormant(dormant: Boolean): Int = orUnsupported { ArtiNative.setDormant(if (dormant) 1 else 0) }

    private inline fun orUnsupported(call: () -> Int): Int =
        try {
            call()
        } catch (_: UnsatisfiedLinkError) {
            ArtiBridge.UNSUPPORTED
        }
}
