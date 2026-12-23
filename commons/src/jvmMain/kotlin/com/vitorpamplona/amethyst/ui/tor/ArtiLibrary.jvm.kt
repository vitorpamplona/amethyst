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

import java.io.File

/**
 * Where the desktop app ships the Arti library: the folder Compose's `appResources` land in
 * (`compose.application.resources.dir`, set by the packaged launcher and by `:desktopApp:run`).
 * Null when the property is unset (unit tests) or the folder has no library for this OS and CPU.
 */
fun bundledArtiLibrary(resourcesDir: String? = System.getProperty("compose.application.resources.dir")): File? =
    resourcesDir
        ?.let { File(it, System.mapLibraryName(ARTI_LIBRARY)) }
        ?.takeIf { it.isFile }

/**
 * The bundled library by its absolute path, since the resources folder is not on
 * `java.library.path`; else `java.library.path`, which is how a test points at a local build.
 */
internal actual fun loadArtiLibrary() {
    val bundled = bundledArtiLibrary()
    if (bundled != null) {
        System.load(bundled.absolutePath)
    } else {
        System.loadLibrary(ARTI_LIBRARY)
    }
}
