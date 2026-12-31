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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.auth.AuthCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.auth.ScreenAuthAccount
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isAnyTagged
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.RequestContext
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Two accounts, one shared connection, a relay that serves gift wraps only to a logged-in recipient. */
class SecondAccountDmLoginTest {
    private val rig = RelayRig()
    private val relay = relayUrl(7791)
    private val connections = AtomicInteger()
    private val logins = Collections.synchronizedList(mutableListOf<HexKey>())
    private val client = rig.client()
    private val coordinator = AuthCoordinator(client, rig.scope)

    /** Runs as the relay lets a key in, before its OK goes out. */
    private var onLogin: (HexKey) -> Unit = {}

    @AfterTest
    fun tearDown() = rig.close()

    /**
     * As nostrcheck-server and strfry do: asks for a login only while NOBODY on the connection has
     * logged in. With [oneLogin], a second key is refused too, as strfry does.
     */
    private inner class LoginOnceRules(
        private val oneLogin: Boolean,
    ) : FullAuthPolicy(relay) {
        private var toClient: (Message) -> Unit = {}
        override val filtersOutgoingEvents = true

        override fun onConnect(
            scope: RequestContext,
            send: (Message) -> Unit,
        ) {
            connections.incrementAndGet()
            toClient = send
            super.onConnect(scope) {} // no challenge on connect
        }

        override suspend fun authorize(event: RelayAuthEvent) {
            if (oneLogin && isAuthenticated()) throw IllegalStateException("error: already authenticated")
            logins.add(event.pubKey)
            onLogin(event.pubKey)
        }

        override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> {
            if (isAuthenticated()) return PolicyResult.Accepted(cmd)
            toClient(AuthMessage(challenge))
            return PolicyResult.Rejected("auth-required: direct messages are only served to their recipients")
        }

        override fun canSendToSession(event: Event) = event.kind != GiftWrapEvent.KIND || event.tags.isAnyTagged("p", authenticatedUsers)
    }

    private inner class Person(
        usesRelay: Boolean = true,
    ) {
        val keys = KeyPair()
        val pubkey = keys.pubKey.toHexKey()
        val got: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val screen = ScreenAuthAccount(account(keys, if (usesRelay) relay else null, client, rig.scope))

        fun openInbox() =
            client.subscribe(
                "dms-$pubkey".take(40),
                mapOf(relay to listOf(Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(pubkey))))),
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        got.add(event.id)
                    }
                },
            )

        fun closeInbox() = client.unsubscribe("dms-$pubkey".take(40))

        suspend fun awaitDm(ms: Long = 6_000) = withTimeoutOrNull(ms) { while (got.isEmpty()) delay(20) }.let { got.distinct().size }
    }

    private fun sendDmTo(person: Person) =
        runBlocking {
            val wrap: Event = NostrSignerInternal(KeyPair()).sign(eventTemplate<Event>(GiftWrapEvent.KIND, "sealed") { add(arrayOf("p", person.pubkey)) })
            rig.seed(relay, listOf(wrap))
        }

    private fun start(oneLogin: Boolean = false) {
        rig.policy(relay) { LoginOnceRules(oneLogin) }
        client.connect()
    }

    private suspend fun signedIn(): Person =
        Person().also {
            sendDmTo(it)
            coordinator.subscribe(it.screen)
            it.openInbox()
            assertEquals(1, it.awaitDm())
        }

    private suspend fun switchFrom(a: Person): Person {
        val b = Person()
        sendDmTo(b)
        coordinator.unsubscribe(a.screen)
        a.closeInbox()
        coordinator.subscribe(b.screen)
        b.openInbox()
        return b
    }

    /** Long enough for a wrong reconnect to show. */
    private suspend fun settle() = delay(1_500)

    @Test
    fun bothRegisteredBeforeConnectingShareOneConnection() =
        runBlocking {
            start()
            val a = Person()
            val b = Person()
            listOf(a, b).forEach {
                sendDmTo(it)
                coordinator.subscribe(it.screen)
            }
            a.openInbox()
            b.openInbox()
            assertEquals(1 to 1, a.awaitDm() to b.awaitDm())
            settle()
            assertEquals(1, connections.get())
        }

    @Test
    fun switchingAccountsReadsTheNewInbox() =
        runBlocking {
            start()
            val b = switchFrom(signedIn())
            assertEquals(1, b.awaitDm())
            settle()
            assertEquals(2, connections.get(), "one reconnect, not a loop")
        }

    @Test
    fun switchingAccountsWorksWhereASecondLoginIsRefused() =
        runBlocking {
            start(oneLogin = true)
            val a = signedIn()
            val b = switchFrom(a)
            assertEquals(1, b.awaitDm())
            assertEquals(listOf(a.pubkey, b.pubkey), logins.toList())
            settle()
            assertEquals(2, connections.get(), "one reconnect, not a loop")
        }

    /** The app's screens overlap for a moment: the new account registers before the old one leaves. */
    private fun overlappingSwitch(
        oneLogin: Boolean,
        expectedConnections: Int,
    ) = runBlocking {
        start(oneLogin)
        val a = signedIn()
        val b = Person()
        sendDmTo(b)
        coordinator.subscribe(b.screen)
        b.openInbox()
        // Where a second login is accepted, the new account need not wait for the old one to leave.
        if (oneLogin) delay(500) else assertEquals(1, b.awaitDm())
        coordinator.unsubscribe(a.screen)
        a.closeInbox()
        assertEquals(1, b.awaitDm())
        settle()
        assertEquals(expectedConnections, connections.get(), "no reconnect loop")
    }

    @Test
    fun anOverlappingSwitchReadsTheNewInbox() = overlappingSwitch(oneLogin = false, expectedConnections = 2)

    /** The old account logs in first on the new connection too, so the new one needs another once it left. */
    @Test
    fun anOverlappingSwitchWorksWhereASecondLoginIsRefused() = overlappingSwitch(oneLogin = true, expectedConnections = 3)

    /** The old account leaves just as the new one is let in: that login stands, no further reconnect. */
    @Test
    fun anAccountLeavingDuringTheNewLoginCostsNoSecondReconnect() =
        runBlocking {
            start()
            val a = signedIn()
            val b = Person()
            sendDmTo(b)
            onLogin = { if (it == b.pubkey) coordinator.unsubscribe(a.screen) }
            coordinator.subscribe(b.screen)
            b.openInbox()
            assertEquals(1, b.awaitDm())
            settle()
            assertEquals(2, connections.get())
        }

    /** Only a remote signer's client key is logged in: reconnecting could drop a signature on its way. */
    @Test
    fun aRelayLoggedInWithASignersKeyIsLeftAlone() =
        runBlocking {
            start()
            val clientKey = NostrSignerInternal(KeyPair())
            coordinator.open({ setOf(relay) }, clientKey)
            Person().openInbox()
            withTimeoutOrNull(6_000) { while (clientKey.pubKey !in logins) delay(20) }
            assertEquals(listOf(clientKey.pubKey), logins.toList())
            settle()
            coordinator.subscribe(Person().screen)
            settle()
            assertEquals(1, connections.get())
        }

    /** Both stay: one of them is refused for good, and must not make the app reconnect over and over. */
    @Test
    fun twoAccountsOnARelayWithOneLoginDoNotFightOverIt() =
        runBlocking {
            start(oneLogin = true)
            signedIn()
            val b = Person()
            coordinator.subscribe(b.screen)
            b.openInbox()
            settle()
            settle()
            assertEquals(2, connections.get(), "one try, not a loop")
        }

    /** A push for another account registers it for a few seconds: the account on screen keeps its connection. */
    @Test
    fun aNotificationLookupLeavesTheConnectionAlone() =
        runBlocking {
            start()
            signedIn()
            coordinator.subscribe(ScreenAuthAccount(Person().screen.account, inBackground = true))
            settle()
            assertEquals(1, connections.get())
        }

    /** Its traffic never goes to this relay: no reconnect, and the relay never learns its key. */
    @Test
    fun anAccountThatDoesNotUseTheRelayLeavesItAlone() =
        runBlocking {
            start()
            signedIn()
            val bystander = Person(usesRelay = false)
            coordinator.subscribe(bystander.screen)
            settle()
            assertEquals(1, connections.get())
            assertFalse(bystander.pubkey in logins)
        }

    /** A window recreated by a rotation, or a second screen of the same account. */
    @Test
    fun registeringTheSameAccountAgainLeavesTheConnectionAlone() =
        runBlocking {
            start()
            val a = signedIn()
            coordinator.unsubscribe(a.screen)
            coordinator.subscribe(ScreenAuthAccount(a.screen.account))
            settle()
            assertEquals(1, connections.get())
        }
}

private fun account(
    keys: KeyPair,
    dmRelay: NormalizedRelayUrl?,
    client: INostrClient,
    scope: CoroutineScope,
) = Account(
    settings =
        AccountSettings(keys, defaultRelayAuthPolicy = MutableStateFlow(RelayAuthPolicy.ALWAYS)).apply {
            dmRelay?.let { backupDMRelayList = runBlocking { DmRelayListEvent.create(listOf(it), NostrSignerInternal(keys)) } }
        },
    signer = NostrSignerInternal(keys),
    geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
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
    marmotNotifier = { MarmotGroupNotifier.None },
    nip46Consent = Nip46ConsentPrompter.Unanswered,
    geohashIdentityStore = InMemoryGeohashIdentityStore(),
    powQueue = { null },
)
