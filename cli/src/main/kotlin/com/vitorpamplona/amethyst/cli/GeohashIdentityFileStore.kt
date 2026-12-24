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

import com.vitorpamplona.amethyst.commons.model.GeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.preferences.GeohashIdentitySecrets
import kotlinx.serialization.Serializable
import java.io.File

/**
 * The account's geohash-chat identity secrets ([GeohashIdentitySecrets]) in
 * `~/.amy/<account>/geohash-identity.json`, owner-only (0600) like every other secret file there.
 * [com.vitorpamplona.amethyst.commons.model.GeohashChatIdentityState] runs over it the way it runs
 * over the app's encrypted per-account store: a local-key account derives its per-cell keys from
 * its private key and never writes a seed; a bunker account keeps a random device seed here, so its
 * cell identities survive between runs.
 */
class GeohashIdentityFileStore(
    private val file: File,
) : GeohashIdentityStore {
    @Serializable
    private data class Stored(
        val deviceSeed: String? = null,
        val nickname: String? = null,
    )

    override suspend fun read(): GeohashIdentitySecrets {
        if (!file.exists()) return GeohashIdentitySecrets()
        val stored = CliJson.sparseFiles.decodeFromString<Stored>(file.readText())
        return GeohashIdentitySecrets(deviceSeed = stored.deviceSeed, nickname = stored.nickname)
    }

    override suspend fun write(value: GeohashIdentitySecrets) {
        SecureFileIO.writeTextAtomic(file, CliJson.sparseFiles.encodeToString(Stored(value.deviceSeed, value.nickname)))
    }

    companion object {
        fun of(dataDir: DataDir) = GeohashIdentityFileStore(File(dataDir.root, "geohash-identity.json"))
    }
}
