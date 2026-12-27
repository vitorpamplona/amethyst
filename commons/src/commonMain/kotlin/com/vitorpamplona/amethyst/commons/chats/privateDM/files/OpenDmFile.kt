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
package com.vitorpamplona.amethyst.commons.chats.privateDM.files

import com.vitorpamplona.amethyst.commons.service.http.DecryptInformation
import com.vitorpamplona.amethyst.commons.service.http.decryptBlob
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent

/** What opening the blob a kind-15 message points at gave. */
sealed interface OpenedDmFile {
    class Opened(
        val bytes: ByteArray,
    ) : OpenedDmFile

    /** The blob isn't the file the message names: it hashes to [actual]. */
    class WrongFile(
        val expected: String,
        val actual: String,
    ) : OpenedDmFile

    /** No key, an algorithm other than AES-GCM, or a key that doesn't open the blob. */
    object Unreadable : OpenedDmFile
}

/**
 * Opens [blob], fetched from [ChatMessageEncryptedFileHeaderEvent.url]: checked against the hash
 * the message gives for the encrypted bytes, decrypted, then checked against the hash it gives for
 * the original file. A hash the message leaves out is not checked: the AES-GCM tag is.
 */
fun ChatMessageEncryptedFileHeaderEvent.openBlob(blob: ByteArray): OpenedDmFile {
    val key = key()
    val nonce = nonce()
    val algorithm = algo()
    if (key == null || nonce == null) return OpenedDmFile.Unreadable
    val cipher = runCatching { AESGCM(key, nonce) }.getOrNull() ?: return OpenedDmFile.Unreadable
    if (algorithm != null && !algorithm.equals(cipher.name(), ignoreCase = true)) return OpenedDmFile.Unreadable
    mismatch(hash(), blob)?.let { return it }
    val plain = runCatching { DecryptInformation(cipher, mimeType()).decryptBlob(blob) }.getOrNull() ?: return OpenedDmFile.Unreadable
    return mismatch(originalHash(), plain) ?: OpenedDmFile.Opened(plain)
}

private fun mismatch(
    expected: String?,
    bytes: ByteArray,
): OpenedDmFile.WrongFile? {
    if (expected.isNullOrEmpty()) return null
    val actual = sha256(bytes).toHexKey()
    return if (actual.equals(expected, ignoreCase = true)) null else OpenedDmFile.WrongFile(expected, actual)
}
