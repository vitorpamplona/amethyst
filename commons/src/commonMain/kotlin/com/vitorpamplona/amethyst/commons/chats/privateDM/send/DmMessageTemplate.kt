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
package com.vitorpamplona.amethyst.commons.chats.privateDM.send

import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrEventUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.messages.changeSubject
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag

/**
 * The kind-14 rumor a NIP-17 message becomes: the twin of
 * [com.vitorpamplona.amethyst.commons.chats.publicChannels.channelMessageTemplate] for private
 * rooms. The DM composer, the notification's inline reply, the assistant's send_message and
 * `amy dm send` all build their message here, so the four never drift apart.
 *
 * [message] is the text after [com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger]
 * rewrote its `@npub`/`note1` words into `nostr:` URIs. Only the rewritten text is used: the
 * tagger's p-tags never reach the event, since a NIP-17 room is its p-tags and a mentioned user
 * would move the message to a different conversation.
 *
 * With [reply] the message answers that one, in its room (its members plus its author); else it
 * goes to [room]. Every message gets the text's hashtags, links and `q` quotes, its custom
 * [emojis] and the [attachments] the text links. The rest are the composer's options: a NIP-14
 * [subject] (a room's name), a content [warning], an [expiresAt] time, a [geohash], a
 * [zapRaiser] amount and [zapSplits].
 */
fun dmMessageTemplate(
    message: String,
    room: List<PTag>,
    reply: EventHintBundle<BaseDMGroupEvent>? = null,
    emojis: List<EmojiUrlTag> = emptyList(),
    attachments: List<IMetaTag> = emptyList(),
    subject: String? = null,
    warning: String? = null,
    expiresAt: Long? = null,
    geohash: String? = null,
    zapRaiser: Long? = null,
    zapSplits: List<ZapSplitSetup>? = null,
): EventTemplate<ChatMessageEvent> {
    fun TagArrayBuilder<ChatMessageEvent>.messageTags() {
        hashtags(findHashtags(message))
        references(findURLs(message))
        quotes(findNostrEventUris(message))

        subject?.ifBlank { null }?.let { changeSubject(it) }
        geohash?.let { geohash(it) }
        zapRaiser?.let { zapraiser(it) }
        zapSplits?.ifEmpty { null }?.let { zapSplits(it) }
        warning?.let { contentWarning(it) }
        expiresAt?.let { expiration(it) }

        emojis(emojis)
        imetas(attachments)
    }

    return if (reply == null) {
        ChatMessageEvent.build(message, room) { messageTags() }
    } else {
        ChatMessageEvent.reply(message, reply) { messageTags() }
    }
}

/**
 * A file uploaded for a NIP-17 room, as the composer and `amy dm send-file` describe it: where
 * it is, how it was encrypted ([cipher]) and what it is before encryption.
 */
class DmFileUpload(
    val url: String,
    val cipher: AESGCM,
    /** The type of the file before it was encrypted. */
    val mimeType: String? = null,
    /** SHA-256 of the encrypted bytes at [url]. */
    val hash: String? = null,
    /** SHA-256 of the file before encryption. */
    val originalHash: String? = null,
    /** Size of the encrypted bytes. */
    val size: Int? = null,
    val dimension: DimensionTag? = null,
    val blurhash: String? = null,
    val thumbhash: String? = null,
)

/**
 * The kind-15 rumor an encrypted file sent to a NIP-17 [room] becomes. [caption] is the NIP-94
 * accessibility description (`alt`; the generic NIP-31 boilerplate alt is not written) and
 * [warning] a content warning. The chat composer's file send and `amy dm send-file` both build
 * it here.
 */
fun dmFileTemplate(
    room: List<PTag>,
    file: DmFileUpload,
    caption: String? = null,
    warning: String? = null,
): EventTemplate<ChatMessageEncryptedFileHeaderEvent> =
    ChatMessageEncryptedFileHeaderEvent.build(
        url = file.url,
        to = room,
        cipher = file.cipher,
        mimeType = file.mimeType,
        originalHash = file.originalHash,
        hash = file.hash,
        size = file.size,
        dimension = file.dimension,
        blurhash = file.blurhash,
        thumbhash = file.thumbhash,
    ) {
        if (!caption.isNullOrEmpty()) alt(caption)
        warning?.let { contentWarning(it) }
    }

/**
 * A file sent without encryption to a NIP-17 [room]: a kind-14 message whose text is the link,
 * carrying the file's `imeta` ([attachments]) and a content [warning].
 */
fun dmHiddenLinkTemplate(
    room: List<PTag>,
    url: String,
    attachments: List<IMetaTag>,
    warning: String? = null,
): EventTemplate<ChatMessageEvent> =
    ChatMessageEvent.build(url, room) {
        references(listOf(url))
        warning?.let { contentWarning(it) }
        imetas(attachments)
    }
