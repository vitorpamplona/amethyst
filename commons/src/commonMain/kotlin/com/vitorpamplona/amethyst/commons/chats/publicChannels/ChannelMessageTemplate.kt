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

import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Dao
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.composer.withoutPrivateKeys
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.geohashChat.GeohashChatChannel
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.stream.BuzzChatMessage
import com.vitorpamplona.quartz.buzz.threading.buzzThreadRootForReplyTo
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.EphemeralChatEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
import com.vitorpamplona.quartz.nip01Core.tags.people.toPTag
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip28PublicChat.base.notify
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.previous
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.notify
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent

/**
 * Runs the chat composer's tagging over a typed [text]: bare `npub`/`note`/`nevent`/`naddr` words
 * become `nostr:` references and everyone cited is collected, seeded with the [reply] target and its
 * author. Its [NewMessageTagger.message] and [NewMessageTagger.pTags] are what
 * [channelMessageTemplate] takes; the chat composer and amy's chat verbs both tag here.
 */
suspend fun tagChannelMessage(
    text: String,
    reply: Note?,
    dao: Dao,
): NewMessageTagger =
    NewMessageTagger(
        message = text,
        pTags = listOfNotNull(reply?.author),
        eTags = listOfNotNull(reply),
        dao = dao,
    ).also { it.run() }

/**
 * The event a message to a public chat becomes, for each public chat kind: a NIP-28 channel, a
 * live stream's chat, an ephemeral relay room, a geohash cell, a NIP-29 group and a Buzz channel.
 * The chat composer's inline (non-thread, non-edit) send and the assistant's send_message both
 * build their event here, so the two never drift apart.
 *
 * [message] is the text after [com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger]
 * ran on it and [mentions] are the people it tagged. Every kind gets the text's hashtags, links,
 * quotes and custom [emojis]; [reply] makes it an answer to that message in the kind's own way.
 * The rest are the composer's options: a content [warning], an [expiresAt] time, a [geohash] (on a
 * NIP-28 message only), [attachments], the geohash [nickname] and [teleported] flag, and on Buzz
 * whether a reply is posted to the channel too ([buzzBroadcast]). [me] is the sender, for NIP-29's
 * `previous` references. Buzz refuses an imeta key it doesn't know, so the caller sanitizes
 * [attachments] for a Buzz channel. Null for a channel that isn't a public chat.
 */
fun channelMessageTemplate(
    channel: Channel,
    message: String,
    mentions: List<User>,
    reply: Note?,
    emojis: List<EmojiUrlTag>,
    me: HexKey,
    buzzBroadcast: Boolean = reply != null,
    warning: String? = null,
    expiresAt: Long? = null,
    geohash: String? = null,
    attachments: List<IMetaTag> = emptyList(),
    nickname: String? = null,
    teleported: Boolean = false,
): EventTemplate<out Event>? {
    val relay = channel.relays().firstOrNull()

    fun <T : Event> TagArrayBuilder<T>.textTags(cell: String? = null) {
        hashtags(findHashtags(message))
        references(findURLs(message))
        quotes(findNostrUris(message))
        warning?.let { contentWarning(it) }
        expiresAt?.let { expiration(it) }
        cell?.let { geohash(it) }
        emojis(emojis)
        imetas(attachments)
    }

    val template: EventTemplate<out Event>? =
        when (channel) {
            is PublicChatChannel -> {
                val parent = reply?.toEventHint<ChannelMessageEvent>()
                val channelEvent = channel.event
                when {
                    parent != null -> {
                        ChannelMessageEvent.reply(message, parent) {
                            notify(parent.toPTag())
                            textTags(geohash)
                        }
                    }

                    channelEvent != null -> {
                        ChannelMessageEvent.message(message, EventHintBundle(channelEvent, relay)) { textTags(geohash) }
                    }

                    else -> {
                        ChannelMessageEvent.message(message, ETag(channel.idHex, relay)) { textTags(geohash) }
                    }
                }
            }

            is LiveActivitiesChannel -> {
                val parent = reply?.toEventHint<LiveActivitiesChatMessageEvent>()
                val activity = channel.info
                when {
                    parent != null -> {
                        LiveActivitiesChatMessageEvent.reply(message, parent) {
                            notify(parent.toPTag())
                            textTags()
                        }
                    }

                    activity != null -> {
                        LiveActivitiesChatMessageEvent.message(message, EventHintBundle(activity, relay)) { textTags() }
                    }

                    else -> {
                        LiveActivitiesChatMessageEvent.message(message, channel.toATag()) { textTags() }
                    }
                }
            }

            is EphemeralChatChannel -> {
                EphemeralChatEvent.build(message, channel.roomId.relayUrl, channel.roomId.id) { textTags() }
            }

            // Bitchat kind 20000, signed and mined with the cell's anonymous identity by the sender.
            is GeohashChatChannel -> {
                GeohashChatEvent.build(message, channel.geohash, nickname = nickname, teleported = teleported) {
                    textTags()
                    reply?.idHex?.let { add(arrayOf("e", it, "", "reply")) }
                }
            }

            is RelayGroupChannel -> {
                if (BuzzRelayDialect.isBuzz(channel.groupId.relayUrl)) {
                    // Buzz's own kind-9 shape: NIP-10 marked thread tags, the parent's root resolved
                    // when the parent is itself a reply, and a `p` for everyone cited in the body.
                    val threadRoot = reply?.let { it.event?.tags?.buzzThreadRootForReplyTo(it.idHex) ?: it.idHex }
                    BuzzChatMessage.build(
                        channelId = channel.groupId.id,
                        // Buzz draws an attachment only where the body links it as `![image](url)`.
                        content = BuzzImeta.markdownMediaBody(message, attachments),
                        threadRoot = threadRoot,
                        replyTo = reply?.idHex,
                        mentions = mentions.map { it.pubkeyHex },
                        broadcast = buzzBroadcast,
                    ) { textTags() }
                } else {
                    // NIP-29: a kind-9 chat scoped by `h`. A reply quotes its parent (`q`, added by
                    // ChatEvent.reply) and notifies its author; everyone else cited in the body gets a `p`.
                    val parent = reply?.toEventHint<ChatEvent>()
                    if (parent != null) {
                        ChatEvent.reply(message, parent) {
                            hTag(channel.groupId.id)
                            previous(channel.previousEventRefs(me))
                            pTag(parent.toPTag())
                            pTags(mentions.filter { it.pubkeyHex != parent.event.pubKey }.map { it.toPTag() })
                            textTags()
                        }
                    } else {
                        ChatEvent.build(message) {
                            hTag(channel.groupId.id)
                            previous(channel.previousEventRefs(me))
                            pTags(mentions.map { it.toPTag() })
                            textTags()
                        }
                    }
                }
            }

            else -> {
                null
            }
        }
    // The text was tagged; a content warning or a nickname was not.
    return template?.withoutPrivateKeys()
}
