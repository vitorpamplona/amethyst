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
package com.vitorpamplona.amethyst.commons.actions.notes

import com.vitorpamplona.amethyst.commons.model.composer.messageTags
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.notify
import com.vitorpamplona.quartz.nip22Comments.tags.RootIdentifierTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.BaseZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip73ExternalIds.ExternalId
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nipA4PublicMessages.PublicMessageEvent
import com.vitorpamplona.quartz.nipA4PublicMessages.tags.ReceiverTag

/** What every composer can add to a post besides its text. Null or empty means "not asked for". */
data class PostExtras(
    val geohash: String? = null,
    val zapRaiser: Long? = null,
    val zapSplits: List<BaseZapSplitSetup>? = null,
    val contentWarning: String? = null,
    val expiration: Long? = null,
    val emojis: List<EmojiUrlTag> = emptyList(),
    /** The `imeta` of the files whose URL the text carries. */
    val attachments: List<IMetaTag> = emptyList(),
)

/** Writes [extras] as the tags every composer uses for them. */
fun <T : Event> TagArrayBuilder<T>.postExtras(extras: PostExtras) {
    extras.geohash?.let { geohash(it) }
    extras.zapRaiser?.let { zapraiser(it) }
    extras.zapSplits?.let { zapSplits(it) }
    extras.contentWarning?.let { contentWarning(it) }
    extras.expiration?.let { expiration(it) }

    emojis(extras.emojis)
    imetas(extras.attachments)
}

/**
 * NIP-22 comments on something outside nostr (a web page, a hashtag, a place, a book…), as the
 * app's comment composer and `amy notes comment` write them.
 */
object ExternalCommentTemplates {
    /** What [input] names: a web address, `#hashtag`, `geo:hash` or any other NIP-73 id; null for anything else. */
    fun subject(input: String): ExternalId? = RootIdentifierTag.parseExternalId(arrayOf(RootIdentifierTag.TAG_NAME, input.trim()))?.takeIf { it.toScope().length > it.toKind().length }

    /** [message] is already tagged (mentions as `nostr:`); [mentions] is whom it names. */
    fun comment(
        subject: ExternalId,
        message: String,
        mentions: List<PTag>? = null,
        extras: PostExtras = PostExtras(),
    ): EventTemplate<CommentEvent> =
        CommentEvent.replyExternalIdentity(msg = message, extId = subject) {
            mentions?.let { notify(it) }
            messageTags(message)
            postExtras(extras)
        }
}

/** NIP-A4 public messages (kind 24), as the app's composer and `amy notes message` write them. */
object PublicMessageTemplates {
    /** [message] is already tagged; [to] is everyone it is addressed to, the people it names included. */
    fun message(
        to: List<ReceiverTag>,
        message: String,
        extras: PostExtras = PostExtras(),
    ): EventTemplate<PublicMessageEvent> =
        PublicMessageEvent.build(to = to, msg = message) {
            messageTags(message)
            postExtras(extras)
        }
}
