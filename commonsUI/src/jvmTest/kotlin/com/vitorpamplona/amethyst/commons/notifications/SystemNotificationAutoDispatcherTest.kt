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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.ICacheEventStream
import com.vitorpamplona.amethyst.commons.moderation.notifications.DndState
import com.vitorpamplona.amethyst.commons.moderation.notifications.KindToggles
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_dm
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_mention
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SystemNotificationAutoDispatcherTest {
    private val me = "a".repeat(64)
    private val friend = "b".repeat(64)
    private val signed = "d".repeat(128)
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val onScreen = MutableStateFlow(false)

    private val stream =
        object : ICacheEventStream {
            override val newEventBundles = MutableSharedFlow<Set<Note>>(extraBufferCapacity = 16)
            override val deletedEventBundles = MutableSharedFlow<Set<Note>>()
        }

    private val sent = Channel<NotificationSpec>(Channel.UNLIMITED)
    private val dispatcher =
        object : NotificationDispatcher {
            override val permission = MutableStateFlow<PermissionState>(PermissionState.Granted)
            override val nativeAvailable = MutableStateFlow(true)

            override suspend fun requestPermission() = permission.value

            override suspend fun refreshPermission() = permission.value

            override suspend fun send(spec: NotificationSpec): SendResult {
                sent.send(spec)
                return SendResult.Delivered
            }

            override fun release() {}
        }

    private val settings =
        mockk<NotificationSettings>(relaxed = true) {
            every { enabled } returns MutableStateFlow(true)
            every { kinds } returns MutableStateFlow(KindToggles(dm = true))
            every { dnd } returns MutableStateFlow(DndState())
            every { previewInToast } returns MutableStateFlow(true)
        }

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun start(isAcceptable: (Note) -> Boolean = { true }) =
        SystemNotificationAutoDispatcher(
            dispatcher = dispatcher,
            settings = settings,
            myPubKeyHex = me,
            eventStream = stream,
            authorOf = { null },
            displayNameOf = { "Alice" },
            isAcceptable = isAcceptable,
            isWindowFocused = onScreen,
            sessionStartSec = TimeUtils.now() - 10,
            scope = scope,
            isPrivate = { it.isPrivateRumor() },
        ).start()

    private fun arrives(event: Event) = check(stream.newEventBundles.tryEmit(setOf(Note(event.id).also { it.event = event })))

    private fun mention(
        n: Int,
        sig: String = signed,
        createdAt: Long = TimeUtils.now(),
        text: String = "hello",
    ) = TextNoteEvent("$n".repeat(64), friend, createdAt, arrayOf(arrayOf("p", me)), text, sig)

    private fun nextSent() = runBlocking { withTimeout(10_000) { sent.receive() } }

    @Test
    fun aMentionNamesItsAuthorAndOpensTheNote() {
        start()
        arrives(mention(1))

        val spec = nextSent()
        assertEquals(runBlocking { loadStringRes(Res.string.desktop_notification_mention, "Alice") }, spec.title)
        assertEquals("hello", spec.body)
        assertEquals(NotificationTarget.Note("1".repeat(64)), spec.target)
        assertEquals(me, spec.account)
    }

    @Test
    fun aPrivateNoteOrMessageShowsNeitherTextNorAuthor() {
        start()
        arrives(mention(1, sig = "", text = "secret"))
        arrives(ChatMessageEvent("2".repeat(64), friend, TimeUtils.now(), arrayOf(arrayOf("p", me)), "secret", ""))

        val generic = runBlocking { loadStringRes(Res.string.desktop_notification_dm) }
        repeat(2) {
            val spec = nextSent()
            assertEquals(generic, spec.title)
            assertEquals("", spec.body)
            assertEquals(NotifKind.DM, spec.kind)
        }
    }

    @Test
    fun oldUnwantedOrOnScreenEventsStayQuiet() {
        start(isAcceptable = { it.idHex.first() != '2' })
        arrives(mention(1, createdAt = TimeUtils.now() - 60))
        arrives(mention(2))
        onScreen.value = true
        arrives(mention(3))
        onScreen.value = false
        arrives(mention(4))

        // The only one to come through.
        assertEquals("4".repeat(64), nextSent().threadId)
        assertEquals(null, sent.tryReceive().getOrNull())
    }
}
