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
package com.vitorpamplona.amethyst.commons.moderation

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceReplyEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent

/**
 * Spam bots answer a note the instant it reaches them, faster than a person can read it and type.
 * The "hide replies faster than" security setting hides a reply whose `created_at` is no more than
 * that many seconds after its direct parent's.
 */
object TooFastReplies {
    /**
     * The id of the note [event] directly answers, for the reply kinds this filter judges: notes,
     * comments, public, live and NIP-C7 chats, voice replies and NIP-17 DMs. Null for anything
     * else (reactions, zaps and reposts are not replies a person types).
     */
    fun directParentId(event: Event): HexKey? =
        when (event) {
            is TextNoteEvent -> event.replyingTo()
            is CommentEvent -> event.replyingTo()
            is ChannelMessageEvent -> event.replyingTo()
            is LiveActivitiesChatMessageEvent -> event.replyingTo()
            is ChatEvent -> event.replyingTo()
            is VoiceReplyEvent -> event.replyingTo()
            is ChatMessageEvent -> event.replyTo().lastOrNull()
            else -> null
        }

    /**
     * True when [reply] came [limitSeconds] or less after [parent]. A reply dated before its parent
     * counts too: no one answers a note before it exists. Off when [limitSeconds] is 0, and never
     * for an author answering their own note (a thread written in one go).
     */
    fun isTooFast(
        reply: Event,
        parent: Event,
        limitSeconds: Int,
    ): Boolean =
        limitSeconds > 0 &&
            reply.pubKey != parent.pubKey &&
            reply.createdAt - parent.createdAt <= limitSeconds
}
