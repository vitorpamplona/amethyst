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
package com.vitorpamplona.amethyst.desktop.app

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.ICacheEventStream
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.relayGroupChannelLastReadRoute
import com.vitorpamplona.amethyst.commons.moderation.notifications.DndState
import com.vitorpamplona.amethyst.commons.moderation.notifications.KindToggles
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.notifications.NotificationMessage
import com.vitorpamplona.amethyst.commons.notifications.NotificationTopic
import com.vitorpamplona.amethyst.commons.notifications.SystemNotificationAutoDispatcher
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A NIP-29 group message raises a desktop toast when it is for the user, and only then. */
class RelayGroupToastTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val me = NostrSignerSync(KeyPair())
    private val other = NostrSignerSync(KeyPair())
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://groups.example/")!!
    private val group = "toast-${Random.nextLong()}"

    private val bundles = MutableSharedFlow<Set<Note>>(extraBufferCapacity = 16)
    private val sent = Channel<NotificationSpec>(Channel.UNLIMITED)

    private val toasts =
        mockk<NotificationDispatcher> {
            every { permission } returns MutableStateFlow(PermissionState.Granted)
        }

    private val settings =
        mockk<NotificationSettings> {
            every { enabled } returns MutableStateFlow(true)
            every { kinds } returns MutableStateFlow(KindToggles())
            every { dnd } returns MutableStateFlow(DndState())
            every { previewInToast } returns MutableStateFlow(true)
        }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun groupMessage(
        by: NostrSignerSync,
        text: String,
        vararg tags: Array<String>,
    ): Note {
        val event = by.sign<Event>(EventTemplate(TimeUtils.now(), ChatEvent.KIND, arrayOf(arrayOf("h", group), *tags), "$text ${Random.nextLong()}"))
        // LocalCache holds notes weakly: take the note before consuming.
        val note = LocalCache.getOrCreateNote(event.id)
        LocalCache.justConsume(event, relay, false)
        return note
    }

    @Test
    fun aMentionInAGroupToastsAndChatterDoesNot() =
        runBlocking {
            coEvery { toasts.send(any()) } coAnswers {
                sent.send(firstArg())
                SendResult.Delivered
            }
            SystemNotificationAutoDispatcher(
                dispatcher = toasts,
                settings = settings,
                myPubKeyHex = me.pubKey,
                eventStream =
                    object : ICacheEventStream {
                        override val newEventBundles = bundles
                        override val deletedEventBundles = MutableSharedFlow<Set<Note>>()
                    },
                authorOf = { null },
                displayNameOf = { "Alice" },
                compose = { NotificationMessage(NotificationTopic.MENTION, it.id, "The group", "Alice: hi", it.createdAt, null, "") },
                isWindowFocused = MutableStateFlow(false),
                sessionStartSec = TimeUtils.now() - 10,
                scope = scope,
            ).start()
            withTimeout(5_000) { bundles.subscriptionCount.first { it > 0 } }

            // The chatter goes first, so a toast for it would arrive before the mention's.
            bundles.emit(setOf(groupMessage(other, "gm all")))
            val mention = groupMessage(other, "hey nostr:${me.pubKey.hexToByteArray().toNpub()}", arrayOf("p", me.pubKey))
            bundles.emit(setOf(mention))

            val toast = withTimeout(10_000) { sent.receive() }
            assertEquals(mention.idHex, toast.deepLinkNoteId)
            assertEquals(NotifKind.MENTION, toast.kind)
            assertEquals("The group", toast.title)
            assertEquals("Alice: hi", toast.body)
            assertEquals(relayGroupChannelLastReadRoute(GroupId(group, relay)), toast.conversation, "reading the group withdraws it")
        }
}
