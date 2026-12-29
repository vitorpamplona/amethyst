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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.ui.platform.ShareOutcome
import com.vitorpamplona.amethyst.commons.ui.platform.canShareFile
import com.vitorpamplona.amethyst.commons.ui.platform.downloadFile
import com.vitorpamplona.amethyst.commons.ui.platform.shareFile
import com.vitorpamplona.amethyst.commons.util.storedZip

/** The browser's share sheet where it takes the file, a download otherwise. */
private object BrowserFileSharer : FileSharer {
    override fun shareTextFilesAsZip(
        zipName: String,
        files: List<Pair<String, String>>,
        title: String,
    ) = share(zipName, "application/zip", storedZip(files.map { (name, content) -> name to content.encodeToByteArray() }))

    override fun shareTextFile(
        fileName: String,
        mimeType: String,
        content: String,
        title: String,
    ) = share(fileName, mimeType, content.encodeToByteArray())

    private fun share(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ) {
        if (canShareFile(fileName, mimeType)) {
            shareFile(fileName, mimeType, bytes) { if (it == ShareOutcome.FAILED) downloadFile(fileName, mimeType, bytes) }
        } else {
            downloadFile(fileName, mimeType, bytes)
        }
    }
}

@Composable
actual fun rememberFileSharer(): FileSharer = BrowserFileSharer
