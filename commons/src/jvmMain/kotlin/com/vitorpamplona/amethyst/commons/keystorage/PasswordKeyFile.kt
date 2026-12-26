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

import com.vitorpamplona.amethyst.commons.util.restrictToOwner
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import com.vitorpamplona.quartz.utils.Log
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Properties

/**
 * [PasswordKeys] in [file].
 *
 * [legacyFile] is the old console-password fallback (`npub:base64(AES-GCM)` lines). When the
 * password typed here also opens it, its private keys move into [file]; it is renamed aside once
 * nothing is left in it that [file] cannot hold (the legacy app's metadata key is not a private
 * key), and until then reads fall back to it.
 */
internal class PasswordKeyFile(
    private val file: File,
    private val legacyFile: File? = null,
    private val decryptLegacy: (ciphertext: String, password: String) -> String = { _, _ -> error("no legacy cipher") },
    logN: Int = Nip49.DEFAULT_LOG_N,
) : PasswordKeys(logN) {
    override fun legacyEntries(): Map<String, String> {
        val legacy = legacyFile ?: return emptyMap()
        if (!legacy.exists()) return emptyMap()
        return legacy
            .readLines()
            .mapNotNull { line ->
                val parts = line.split(":", limit = 2)
                if (parts.size == 2 && isLegacyCiphertext(parts[1])) parts[0] to parts[1] else null
            }.toMap()
    }

    /** Base64 of salt (16), IV (12) and an AES-GCM ciphertext with its 16-byte tag. */
    private fun isLegacyCiphertext(value: String): Boolean {
        val bytes = runCatching { Base64.getDecoder().decode(value.trim()) }.getOrNull() ?: return false
        return bytes.size > LEGACY_HEADER_AND_TAG
    }

    override fun legacyDecrypt(
        ciphertext: String,
        password: String,
    ): String = decryptLegacy(ciphertext, password)

    override fun retireLegacy() {
        val legacy = legacyFile ?: return
        if (!legacy.renameTo(File(legacy.parentFile, legacy.name + ".migrated"))) Log.w(TAG) { "Could not set the old password file aside" }
    }

    override suspend fun erase() {
        if (!file.delete() && file.exists()) Log.w(TAG) { "Could not delete the key file" }
    }

    override fun read(): Map<String, String> {
        if (!file.exists()) return emptyMap()
        val props = Properties()
        file.inputStream().use { props.load(it) }
        return props.stringPropertyNames().associateWith { props.getProperty(it) }
    }

    override suspend fun write(entries: Map<String, String>) {
        file.parentFile?.let { parent ->
            parent.mkdirs()
            parent.restrictToOwner(TAG)
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.delete()
        temp.createNewFile()
        temp.restrictToOwner(TAG)
        val props = Properties()
        entries.forEach { (k, v) -> props.setProperty(k, v) }
        temp.outputStream().use { props.store(it, "Amethyst private keys, NIP-49 encrypted") }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        private const val TAG = "PasswordKeyFile"
        private const val LEGACY_HEADER_AND_TAG = 16 + 12 + 16
    }
}
