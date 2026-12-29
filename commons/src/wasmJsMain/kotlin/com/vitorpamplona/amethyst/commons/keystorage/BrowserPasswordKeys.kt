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
package com.vitorpamplona.amethyst.commons.keystorage

import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import okio.Path

/** [PasswordKeys] in [file], one of the page's own files ([PersistentFiles]). */
internal class BrowserPasswordKeys(
    private val file: Path,
) : PasswordKeys() {
    // A damaged file throws rather than reading as "no keys": the next key kept would replace it.
    override fun read(): Map<String, String> =
        if (platformFileSystem.exists(file)) {
            JsonMapper.fromJson<Map<String, String>>(platformFileSystem.read(file) { readUtf8() })
        } else {
            emptyMap()
        }

    // Stored before the app says it kept the key: a file is otherwise written to disk a little later.
    override suspend fun write(entries: Map<String, String>) {
        platformFileSystem.write(file) { writeUtf8(JsonMapper.toJson(entries)) }
        PersistentFiles.flush()
    }

    override suspend fun erase() {
        platformFileSystem.delete(file, mustExist = false)
        PersistentFiles.flush()
    }
}
