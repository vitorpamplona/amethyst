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
package com.vitorpamplona.amethyst.cli

/**
 * The clients logged in to `amy signer` (NIP-5F), so a login outlives the run that made it.
 *
 * Shape on disk: a JSON object of `{client id: client name}`. A client id is the SHA-256 of the
 * secret the signer gave it, so the file holds no secret. An unnamed client maps to "".
 */
object LocalSignerClients {
    fun load(dataDir: DataDir): MutableMap<String, String> {
        val f = dataDir.localSignerFile
        if (!f.exists()) return linkedMapOf()
        return CliJson.files.decodeFromString<Map<String, String>>(f.readText()).toMutableMap()
    }

    fun save(
        dataDir: DataDir,
        clients: Map<String, String>,
    ) {
        SecureFileIO.writeTextAtomic(dataDir.localSignerFile, CliJson.files.encodeToString<Map<String, String>>(clients))
    }
}
