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
package com.vitorpamplona.amethyst.commons.ui.actions.uploads

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.emoji_import_too_large
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.mediaUriOfFile
import com.vitorpamplona.amethyst.commons.ui.components.showNotice
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import com.vitorpamplona.amethyst.commons.ui.platform.pickBrowserFiles
import com.vitorpamplona.amethyst.commons.ui.platform.readBytes
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import com.vitorpamplona.quartz.utils.Log
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A browser refuses an array of 1 GB, and the upload needs room for a second copy. */
private const val MAX_PICKED_BYTES = 1_000_000_000.0

/**
 * Shows the browser's file dialog for [mimeTypes] and reports each picked file, copied into the
 * app's temp folder (in memory: a page has no file system), with its MIME type. Empty is a cancel.
 */
internal suspend fun pickMedia(
    mimeTypes: List<String>,
    multiple: Boolean,
    camera: Boolean = false,
): List<SelectedMedia> = pickBrowserFiles(mimeTypes, multiple, camera).mapNotNull { it.copyToTemp() }

@OptIn(ExperimentalUuidApi::class)
private suspend fun BrowserFile.copyToTemp(): SelectedMedia? {
    if (size > MAX_PICKED_BYTES) {
        Log.w("BrowserMediaPicker") { "A picked file of ${size.toLong()} bytes is more than a page can hold" }
        showNotice(loadStringRes(Res.string.emoji_import_too_large))
        return null
    }
    val bytes = readBytes()
    if (bytes == null) {
        Log.w("BrowserMediaPicker") { "The browser could not read a picked file" }
        return null
    }
    val extension = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
    val folder = platformTempDirectory / "picked"
    platformFileSystem.createDirectories(folder)
    val path = folder / "${Uuid.random()}.$extension"
    platformFileSystem.write(path) { write(bytes) }
    val uri = mediaUriOfFile(path)
    PickedFiles.keepWhileUsed(uri, path, this)
    return SelectedMedia(uri, type.ifBlank { null })
}
