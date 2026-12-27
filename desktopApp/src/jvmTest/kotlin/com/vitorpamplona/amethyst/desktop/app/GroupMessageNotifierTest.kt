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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmotGroupLastReadRoute
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClick
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClickRules
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.PreferencesNotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.notifications.GroupMessageNotifier
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The private groups' system notifications of the desktop and the web, by Android's rules. */
class GroupMessageNotifierTest {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val me = KeyPair()
    private val friend = KeyPair()
    private val client = NostrClient(BasicOkHttpWebSocket.Builder(httpClient = { OkHttpClient() }, canDial = { false }), scope)

    private val sent: MutableList<NotificationSpec> = Collections.synchronizedList(ArrayList())
    private val dismissed: MutableList<NotificationDismissal> = Collections.synchronizedList(ArrayList())

    private val dispatcher =
        object : NotificationDispatcher {
            override val permission = MutableStateFlow<PermissionState>(PermissionState.Granted)
            override val nativeAvailable = MutableStateFlow(true)

            override suspend fun requestPermission() = permission.value

            override suspend fun refreshPermission() = permission.value

            override suspend fun send(spec: NotificationSpec): SendResult {
                sent.add(spec)
                return SendResult.Delivered
            }

            override fun dismiss(what: NotificationDismissal) {
                dismissed.add(what)
            }

            override fun release() = Unit
        }

    private val prefs = Preferences.userRoot().node("amethyst-test-" + UUID.randomUUID())
    private val settings =
        PreferencesNotificationSettings(prefs).apply {
            setEnabled(true)
            setPreviewInToast(true)
        }
    private var locked = false
    private val lookedAt = MutableStateFlow(false)
    private val notifier = GroupMessageNotifier(settings, { dispatcher }, privateMessagesLocked = { locked })

    private val account =
        Account(
            settings = AccountSettings(keyPair = me),
            signer = NostrSignerInternal(me),
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.LackPermission) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
            cashuMintTransport = OkHttpMintTransport { OkHttpClient() },
            otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
            cache = LocalCache,
            client = client,
            scope = scope,
            appVersion = "test",
            encryptionKeyCache = EncryptionKeyCache(),
            saveSettings = {},
            marmotNotifier = { notifier },
            nip46Consent = Nip46ConsentPrompter.Unanswered,
            geohashIdentityStore = InMemoryGeohashIdentityStore(),
        )

    private val chat = Random.nextBytes(32).toHexKey()

    @AfterTest
    fun tearDown() {
        scope.cancel()
        prefs.removeNode()
    }

    private fun message(
        text: String,
        createdAt: Long = TimeUtils.now(),
        author: KeyPair = friend,
    ): Event = RumorAssembler.assembleRumor(author.pubKey.toHexKey(), EventTemplate<Event>(createdAt, 9, emptyArray(), text))

    /** Posts [event] as the account's decrypting side does. */
    private suspend fun arrives(event: Event) = account.marmot.notifyMarmotGroupMessage(chat, event)

    /** Runs [test] with the account watched. Messages go out in order, so the last one says the others were dropped. */
    private fun watched(test: suspend () -> Unit) =
        runBlocking {
            account.marmotGroupList
                .getOrCreateGroup(chat)
                .displayName.value = "Hikers"
            scope.launch { notifier.run(account, LocalCache, lookedAt, { null }, TimeUtils.now()) }
            // Until it watches, a message goes nowhere.
            withTimeout(10_000) {
                while (sent.isEmpty()) {
                    arrives(message("warm-up"))
                    delay(50)
                }
            }
            delay(300)
            sent.clear()
            test()
        }

    private suspend fun sentOnce(): NotificationSpec {
        withTimeout(10_000) { while (sent.isEmpty()) delay(20) }
        delay(100)
        return sent.single()
    }

    @Test
    fun aMessageNamesItsGroupAndSenderAndOpensTheChat() =
        watched {
            val event = message("see you at 8")
            arrives(event)
            val spec = sentOnce()
            assertEquals("Hikers", spec.title)
            assertTrue(spec.body.endsWith(": see you at 8"), spec.body)
            assertEquals(marmotGroupLastReadRoute(chat), spec.conversation)
            assertEquals(event.createdAt, spec.createdAt)
            assertTrue(spec.threadId!!.length <= 64, "Windows takes 64 characters")

            val click = NotificationClick.of(spec)
            assertEquals(me.pubKey.toHexKey(), click.account)
            assertEquals(Route.MarmotGroupChat(chat), NotificationClickRules.routeFor(click.target as NotificationTarget, account))
        }

    @Test
    fun theTextStaysOutBehindTheLockOrWithPreviewsOff() =
        watched {
            locked = true
            arrives(message("secret"))
            assertTrue(sentOnce().body.endsWith(": New message"))

            locked = false
            settings.setPreviewInToast(false)
            sent.clear()
            arrives(message("secret again"))
            assertTrue(sentOnce().body.endsWith(": New message"))
        }

    @Test
    fun myOwnOldMutedAndLookedAtMessagesAreSilent() =
        watched {
            arrives(message("mine", author = me))
            arrives(message("old", createdAt = TimeUtils.now() - 16 * 60))

            lookedAt.value = true
            arrives(message("on screen"))
            delay(200)
            lookedAt.value = false

            account.marmot.setMarmotChatSetting(chat, MarmotChatSetting.MUTE, true)
            arrives(message("muted"))
            // Muting also takes down what the chat still shows.
            val all = NotificationDismissal.OfConversation(me.pubKey.toHexKey(), marmotGroupLastReadRoute(chat))
            withTimeout(5_000) { while (all !in dismissed) delay(20) }
            account.marmot.setMarmotChatSetting(chat, MarmotChatSetting.MUTE, false)

            arrives(message("news"))
            assertTrue(sentOnce().body.endsWith(": news"))
        }

    @Test
    fun aMessageTheChatHidesIsSilent() =
        watched {
            val reported = KeyPair()
            val report = NostrSignerInternal(me).sign(ReportEvent.build(reported.pubKey.toHexKey(), ReportType.SPAM))
            LocalCache.justConsumeMyOwnEvent(report)
            arrives(message("buy now", author = reported))
            arrives(message("news"))
            assertTrue(sentOnce().body.endsWith(": news"))
        }
}
