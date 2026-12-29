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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.utils.Log
import okio.Path
import okio.Path.Companion.toPath
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.JsReference
import kotlin.js.toJsReference

/**
 * The name the user's file at [path] had on their disk, for [path] a copy the file dialog made; null
 * for any other. The copy itself is called something random.
 */
fun pickedFileName(path: Path): String? = PickedFiles.fileAt(path)?.name?.ifEmpty { null }

/**
 * An address that plays the picked file at [uri], read from the user's disk, or null for any other
 * file. The caller revokes it (`URL.revokeObjectURL`).
 */
fun pickedFileUrl(uri: String): String? = PickedFiles.fileAt(uri.removePrefix("file://").toPath())?.let(::objectUrlOf)

private fun objectUrlOf(file: BrowserFile): String = js("URL.createObjectURL(file)")

/**
 * The copies of picked files, which take the page's memory (a video has none: it is read from the
 * browser's own handle, through `BrowserUploadFiles`). No system clears a page's temporary
 * folder, and an upload that failed needs its file to try again, so a copy goes once nothing holds
 * its [MediaUri] any more: the composer that showed it closed, or its upload ended.
 */
internal object PickedFiles {
    private val files = HashMap<String, BrowserFile>()
    private val registry = finalizationRegistry { path -> forget(path) }

    fun keepWhileUsed(
        uri: MediaUri,
        path: Path,
        file: BrowserFile,
    ) {
        files[path.toString()] = file
        register(registry, uri.toJsReference(), path.toString())
    }

    /** Keeps [file], which the app made itself, as the file at [path] until [forget]. */
    fun keep(
        path: Path,
        file: BrowserFile,
    ) {
        files[path.toString()] = file
    }

    /** The browser's own handle of the file picked as [path], which it reads from the disk. */
    fun fileAt(path: Path): BrowserFile? = files[path.toString()]

    fun forget(path: Path) = forget(path.toString())

    private fun forget(path: String) {
        files.remove(path)
        try {
            platformFileSystem.delete(path.toPath(), mustExist = false)
        } catch (e: Exception) {
            Log.w("PickedFiles", "Could not delete $path", e)
        }
    }
}

private external interface FinalizationRegistry : JsAny

private fun finalizationRegistry(onGone: (String) -> Unit): FinalizationRegistry = js("new globalThis.FinalizationRegistry(onGone)")

private fun register(
    registry: FinalizationRegistry,
    target: JsReference<MediaUri>,
    path: String,
): Unit = js("{ registry.register(target, path); }")
