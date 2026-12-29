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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path
import okio.use

/**
 * How [StillImageMediaUploader] reads the files it is given: from [platformFileSystem] here. A
 * browser overrides it, so a picked video can stay on the user's disk instead of in the page's memory.
 */
open class UploadFiles {
    /** The whole file; throws when it can't be read. */
    open suspend fun read(path: Path): ByteArray = withContext(Dispatchers.IO) { platformFileSystem.read(path) { readByteArray() } }

    /** [length] bytes from [offset], fewer at the file's end; throws when it can't be read. */
    open suspend fun readRange(
        path: Path,
        offset: Long,
        length: Int,
    ): ByteArray =
        withContext(Dispatchers.IO) {
            platformFileSystem.openReadOnly(path).use { handle ->
                val out = ByteArray(length)
                val read = handle.read(offset, out, 0, length)
                if (read <= 0) ByteArray(0) else out.copyOf(read)
            }
        }

    /** The sha256 of [bytes], which a page can have worked out off its only thread. */
    open suspend fun hashOf(bytes: ByteArray): HexKey = withContext(Dispatchers.Default) { sha256(bytes).toHexKey() }

    /** The largest file [read] takes; null for no limit. */
    open val maxBytes: Long? = null

    /** In bytes; null when there is no such file. */
    open fun size(path: Path): Long? = platformFileSystem.metadataOrNull(path)?.size

    open fun delete(path: Path) = platformFileSystem.delete(path, mustExist = false)
}
