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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.util.deleteQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import kotlin.coroutines.cancellation.CancellationException

/**
 * The blob at [url] that several servers are asked to mirror. A server without BUD-04 `/mirror` has to be
 * sent the bytes: [file] downloads them once, to a temporary file, for all such servers. [close] deletes it.
 */
class BlossomMirrorSource(
    val url: String,
    val hash: HexKey,
    private val directory: Path = platformTempDirectory,
) : AutoCloseable {
    private val lock = Mutex()
    private var downloaded: Result<Path>? = null

    /** The verified bytes. A download that failed is not tried again for the next server. */
    internal suspend fun file(client: BlossomClient): Path = lock.withLock { downloaded ?: download(client).also { downloaded = it } }.getOrThrow()

    private suspend fun download(client: BlossomClient): Result<Path> {
        val name = "blossom-mirror-${RandomInstance.randomChars(12)}"
        val file = directory / name
        return try {
            PartialFiles.shared.track(file)
            val answer = client.downloadInto(url, directory, expectedHash = hash) { name }
            if (answer.blob == null) throw RuntimeException("Could not download $url: HTTP ${answer.status}")
            Result.success(file)
        } catch (e: CancellationException) {
            PartialFiles.shared.forget(file)
            throw e
        } catch (e: Exception) {
            PartialFiles.shared.forget(file)
            Result.failure(e)
        }
    }

    /** Call when no server is being sent the file any more. */
    override fun close() {
        val file = downloaded?.getOrNull() ?: return
        val _ = platformFileSystem.deleteQuietly(file)
        PartialFiles.shared.forget(file)
    }
}
