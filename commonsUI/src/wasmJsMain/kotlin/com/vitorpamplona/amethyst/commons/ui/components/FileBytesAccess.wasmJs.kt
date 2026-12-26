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
import com.vitorpamplona.amethyst.commons.ui.platform.SaveChoice
import com.vitorpamplona.amethyst.commons.ui.platform.askWhereToSave
import com.vitorpamplona.amethyst.commons.ui.platform.downloadFile
import com.vitorpamplona.amethyst.commons.ui.platform.pickBrowserFiles
import com.vitorpamplona.amethyst.commons.ui.platform.readBytes
import com.vitorpamplona.amethyst.commons.ui.platform.write
import okio.IOException

/** The browser's "save as" and "open" dialogs. A browser without the first saves to its downloads. */
private object BrowserFileBytesAccess : FileBytesAccess {
    override suspend fun save(
        suggestedName: String,
        mimeType: String,
        content: suspend () -> ByteArray,
    ): Boolean =
        when (val choice = askWhereToSave(suggestedName)) {
            is SaveChoice.Canceled -> {
                false
            }

            is SaveChoice.Chosen -> {
                val error = choice.target.write(content())
                if (error != null) throw IOException("Could not write $suggestedName: $error")
                true
            }

            is SaveChoice.Unsupported -> {
                downloadFile(suggestedName, mimeType, content())
                true
            }
        }

    override suspend fun open(mimeTypes: List<String>): ByteArray? {
        val file = pickBrowserFiles(mimeTypes, multiple = false).firstOrNull() ?: return null
        return file.readBytes() ?: throw IOException("The browser could not read the file")
    }
}

@Composable
actual fun rememberFileBytesAccess(): FileBytesAccess = BrowserFileBytesAccess
