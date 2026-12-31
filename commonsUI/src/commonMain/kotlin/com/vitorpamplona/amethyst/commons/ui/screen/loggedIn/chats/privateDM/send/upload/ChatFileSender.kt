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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.upload

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.DmFileUpload
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmFileTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmHiddenLinkTemplate
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.IMetaAttachments
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler

class ChatFileSender(
    val chatroom: ChatroomKey,
    val account: Account,
) {
    internal sealed interface PreparedMessage {
        val messageId: HexKey

        class Encrypted(
            val template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>,
            override val messageId: HexKey,
        ) : PreparedMessage

        class HiddenLink(
            val template: EventTemplate<ChatMessageEvent>,
            override val messageId: HexKey,
        ) : PreparedMessage
    }

    /** Templates and IDs are prepared once so a timestamp boundary cannot change the awaited ID. */
    internal fun prepare(uploads: List<SuccessfulUploads>): List<PreparedMessage> =
        uploads.map {
            if (it.cipher != null) {
                val template = encryptedFileTemplate(it.result, it.caption, it.contentWarningReason, it.cipher)
                PreparedMessage.Encrypted(template, RumorAssembler.assembleRumor(account.signer, template).id)
            } else {
                val template = hiddenLinkTemplate(it.result, it.caption, it.contentWarningReason)
                PreparedMessage.HiddenLink(template, RumorAssembler.assembleRumor(account.signer, template).id)
            }
        }

    suspend fun sendNIP17(uploads: List<SuccessfulUploads>): List<HexKey> = sendPrepared(prepare(uploads))

    internal suspend fun sendPrepared(messages: List<PreparedMessage>): List<HexKey> =
        messages.map { message ->
            when (message) {
                is PreparedMessage.Encrypted -> account.sendNip17EncryptedFile(message.template)
                is PreparedMessage.HiddenLink -> account.sendNip17PrivateMessage(message.template)
            }
            message.messageId
        }

    suspend fun sendNIP17(
        result: UploadOrchestrator.OrchestratorResult.ServerResult,
        caption: String?,
        contentWarningReason: String?,
        cipher: AESGCM,
    ): HexKey {
        val template = encryptedFileTemplate(result, caption, contentWarningReason, cipher)
        val messageId = RumorAssembler.assembleRumor(account.signer, template).id
        account.sendNip17EncryptedFile(
            template,
        )
        return messageId
    }

    private fun room() = chatroom.users.map { LocalCache.getOrCreateUser(it).toPTag() }

    private fun encryptedFileTemplate(
        result: UploadOrchestrator.OrchestratorResult.ServerResult,
        caption: String?,
        contentWarningReason: String?,
        cipher: AESGCM,
    ) = dmFileTemplate(
        room = room(),
        file =
            DmFileUpload(
                url = result.url,
                cipher = cipher,
                mimeType = result.mimeTypeBeforeEncryption,
                hash = result.fileHeader.hash,
                originalHash = result.hashBeforeEncryption,
                size = result.fileHeader.size,
                dimension = result.fileHeader.dim,
                blurhash = result.fileHeader.blurHash?.blurhash,
                thumbhash = result.fileHeader.thumbHash?.thumbhash,
            ),
        caption = caption,
        warning = contentWarningReason,
    )

    private fun hiddenLinkTemplate(
        result: UploadOrchestrator.OrchestratorResult.ServerResult,
        caption: String?,
        contentWarningReason: String?,
    ): EventTemplate<ChatMessageEvent> {
        val iMetaAttachments = IMetaAttachments()
        iMetaAttachments.add(result, caption, contentWarningReason)
        return dmHiddenLinkTemplate(room(), result.url, iMetaAttachments.filterIsIn(setOf(result.url)), contentWarningReason)
    }

    suspend fun sendNIP17AsHiddenLink(
        result: UploadOrchestrator.OrchestratorResult.ServerResult,
        caption: String?,
        contentWarningReason: String?,
    ): HexKey {
        val template = hiddenLinkTemplate(result, caption, contentWarningReason)
        val messageId = RumorAssembler.assembleRumor(account.signer, template).id

        account.sendNip17PrivateMessage(template)
        return messageId
    }

    suspend fun sendAll(uploads: List<SuccessfulUploads>): List<HexKey> = sendNIP17(uploads)
}
