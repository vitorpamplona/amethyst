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
package com.vitorpamplona.amethyst.commons.chats.publicChannels

import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.stream.BuzzChatMessage
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.buzz.stream.mentions
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A message to a Buzz channel, in Buzz's own kind-9 shape: NIP-10 marked thread tags, a `p` for
 * everyone cited in the body, and the body's hashtags, links, quotes and custom [emojis]. The chat
 * composer and `amy buzz post|reply|send-later` all build it here.
 *
 * [replyTo] and [threadRoot] place a reply: the root is the parent's own when the parent is itself
 * a reply (`buzzThreadRootForReplyTo`). [broadcast] also shows the reply in the channel. Buzz
 * refuses an imeta key it doesn't know, so the caller sanitizes [attachments] ([BuzzImeta]).
 */
fun buzzMessageTemplate(
    channelId: String,
    message: String,
    threadRoot: HexKey? = null,
    replyTo: HexKey? = null,
    mentions: List<HexKey> = emptyList(),
    broadcast: Boolean = false,
    emojis: List<EmojiUrlTag> = emptyList(),
    attachments: List<IMetaTag> = emptyList(),
    warning: String? = null,
    expiresAt: Long? = null,
    createdAt: Long = TimeUtils.now(),
    extra: TagArrayBuilder<ChatEvent>.() -> Unit = {},
): EventTemplate<ChatEvent> =
    BuzzChatMessage.build(
        channelId = channelId,
        // Buzz draws an attachment only where the body links it as `![image](url)`.
        content = BuzzImeta.markdownMediaBody(message, attachments),
        threadRoot = threadRoot,
        replyTo = replyTo,
        mentions = mentions,
        broadcast = broadcast,
        createdAt = createdAt,
    ) {
        hashtags(findHashtags(message))
        references(findURLs(message))
        quotes(findNostrUris(message))
        warning?.let { contentWarning(it) }
        expiresAt?.let { expiration(it) }
        emojis(emojis)
        imetas(attachments)
        extra()
    }

/**
 * A kind-40003 edit replacing the text of message [messageId]: its author's own, or an agent's by
 * its owner, which the relay checks. The chat composer and `amy buzz edit` both build it here.
 *
 * Buzz's clients render an edit with the original's tags overlaid by the edit's: attachments come
 * ONLY from the edit, and custom emoji from the edit whenever it has any. So it carries every one of
 * [attachments] and [emojis] plus each of [originalEmojis] the new [message] still uses, like Buzz's
 * own `build_message_edit`, or they would vanish. [mentions] are the people the new text cites.
 */
fun buzzEditTemplate(
    channelId: String,
    messageId: HexKey,
    message: String,
    mentions: List<HexKey> = emptyList(),
    attachments: List<IMetaTag> = emptyList(),
    emojis: List<EmojiUrlTag> = emptyList(),
    originalEmojis: List<EmojiUrlTag> = emptyList(),
): EventTemplate<StreamMessageEditEvent> {
    val used = (emojis + originalEmojis.filter { message.contains(":${it.code}:") }).distinctBy { it.code }
    return StreamMessageEditEvent.build(channelId, messageId, message) {
        mentions(mentions)
        imetas(attachments)
        emojis(used)
    }
}

/** What a rewritten Buzz message keeps of its attachments: [text] with every kept one linked, and their tags. */
class BuzzEditAttachments(
    val text: String,
    val tags: List<IMetaTag>,
)

/**
 * The attachments of a message ([originalTags]) carried into its replacement [text]. A one-shot
 * editor never shows the user the links the message had, so one [text] leaves out is linked again
 * at its end, unless [drop]: then only those [text] links itself stay.
 */
fun carryBuzzAttachments(
    originalTags: TagArray,
    text: String,
    drop: Boolean = false,
): BuzzEditAttachments {
    val original = originalTags.flatMap { IMetaTag.parse(it).orEmpty() }.distinctBy { it.url }
    val linked = original.filter { it.url in text }
    if (drop) return BuzzEditAttachments(BuzzImeta.markdownMediaBody(text, linked), BuzzImeta.sanitize(linked))
    val body = (listOf(text) + (original - linked.toSet()).map { it.url }).joinToString("\n")
    return BuzzEditAttachments(BuzzImeta.markdownMediaBody(body, original), BuzzImeta.sanitize(original))
}
