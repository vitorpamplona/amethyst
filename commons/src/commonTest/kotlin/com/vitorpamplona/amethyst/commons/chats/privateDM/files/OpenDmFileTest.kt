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

import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertIs

/** A file from a private message opens only when it is the one the message names. */
class OpenDmFileTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val cipher = AESGCM()
    private val file = "hello file".encodeToByteArray()
    private val blob = cipher.encrypt(file)

    private suspend fun message(
        cipher: AESGCM = this.cipher,
        hash: String? = sha256(blob).toHexKey(),
    ): ChatMessageEncryptedFileHeaderEvent = signer.sign(ChatMessageEncryptedFileHeaderEvent.build(listOf(PTag(signer.pubKey)), "https://files.example/x", cipher, mimeType = "text/plain", hash = hash))

    @Test
    fun itOpens() = runTest { assertContentEquals(file, assertIs<OpenedDmFile.Opened>(message().openBlob(blob)).bytes) }

    @Test
    fun anotherFileIsNamedAsSuch() = runTest { assertIs<OpenedDmFile.WrongFile>(message().openBlob("something else".encodeToByteArray())) }

    @Test
    fun aKeyThatIsNotTheFilesDoesNotOpenIt() = runTest { assertIs<OpenedDmFile.Unreadable>(message(cipher = AESGCM()).openBlob(blob)) }

    @Test
    fun withNoHashTheTagStillCatchesAChangedFile() = runTest { assertIs<OpenedDmFile.Unreadable>(message(hash = null).openBlob(blob.copyOf().also { it[0] = (it[0] + 1).toByte() })) }
}
