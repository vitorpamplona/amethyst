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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.actions.notes.signTemplate
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.composer.quoteMessage
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.RelaySubscriptionsCoordinator
import com.vitorpamplona.amethyst.commons.service.http.EmptyRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobFailure
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UnavailableMediaUploader
import com.vitorpamplona.amethyst.commons.state.UiSettingsState
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.amethyst.commons.tor.TorRelayEvaluation
import com.vitorpamplona.amethyst.commons.tor.TorRelaySettings
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.EmptyIAuthStatus
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip05DnsIdentifiers.EmptyNip05Client
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.tags.MarkedETag
import com.vitorpamplona.quartz.nip10Notes.tags.markedETags
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.client
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins the events the note composer signs for representative inputs: a post with every
 * option, a reply deep in a thread (its p-tag and e-tag repair rules), a NIP-22 comment on
 * an Amethyst root, a fork, and a poll. `NotePostBuilder` took this code out of the
 * ViewModel; these keep the app's output byte for byte the same.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShortNoteTemplatePinTest {
    private lateinit var scope: CoroutineScope
    private lateinit var signer: RecordingSigner
    private lateinit var accountViewModel: AccountViewModel
    private lateinit var vm: ShortNotePostViewModel

    private val me = keys("a1")
    private val alice = keys("a2")
    private val bob = keys("a3")
    private val carol = keys("a4")
    private val dave = keys("a5")
    private val erin = keys("a6")

    private val names =
        mapOf(
            me.pubKey.toHex() to "ME",
            alice.pubKey.toHex() to "ALICE",
            bob.pubKey.toHex() to "BOB",
            carol.pubKey.toHex() to "CAROL",
            dave.pubKey.toHex() to "DAVE",
            erin.pubKey.toHex() to "ERIN",
        )

    private val real = relay("wss://real.pin.example")
    private val carolHome = relay("wss://carol.pin.example")

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        signer = RecordingSigner(NostrSignerInternal(me))
        accountViewModel = accountViewModel(signer, me, scope)
        vm = ShortNotePostViewModel().also { it.init(accountViewModel) }
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun aPostWithEveryOption() =
        runTest {
            vm.load(replyingTo = null, quote = null, fork = null, version = null, draft = null)
            vm.message.setTextAndPlaceCursorAtEnd("hello #nostr https://example.com/a.png ${NPub.create(bob.pubKey.toHex())} bye")
            vm.wantsToMarkAsSensitive = true
            vm.contentWarningDescription = "spoilers"
            vm.wantsExpirationDate = true
            vm.expirationDate = 1_900_000_000
            vm.wantsToAddGeoHash = true
            vm.pickedGeoHash = "u4pruy"
            vm.wantsZapRaiser = true
            vm.zapRaiserAmount.value = 1000
            vm.wantsForwardZapTo = true
            vm.forwardZapTo.value.addItem(LocalCache.getOrCreateUser(erin.pubKey.toHex()))
            vm.wantsSubject = true
            vm.subject.setTextAndPlaceCursorAtEnd("Topic")

            val note = post()
            assertEquals(1, note.kind)
            assertEquals(
                listOf(
                    "[p, BOB]",
                    "[t, nostr]",
                    "[r, https://example.com/a.png]",
                    "[subject, Topic]",
                    "[g, u4pruy]",
                    "[g, u4pru]",
                    "[g, u4pr]",
                    "[g, u4p]",
                    "[g, u4]",
                    "[g, u]",
                    "[zapraiser, 1000]",
                    "[zap, ERIN, , 1.0]",
                    "[content-warning, spoilers]",
                    "[expiration, 1900000000]",
                ),
                symbolic(note),
            )
        }

    @Test
    fun aReplyDeepInAThread() =
        runTest {
            val root = signed(alice, TextNoteEvent.build("root by alice"))
            LocalCache.justConsume(root, real, true)
            // Carol's reply carries a stale hint and no author for the root: the composer repairs both.
            val parentTemplate =
                TextNoteEvent.build("carol answers") {
                    markedETags(listOf(MarkedETag(root.id, relay("wss://stale.pin.example"), MarkedETag.MARKER.ROOT, null)))
                    pTags(listOf(PTag(alice.pubKey.toHex(), null), PTag(dave.pubKey.toHex(), null)))
                }
            val parent = signed(carol, parentTemplate)
            LocalCache.justConsume(parent, carolHome, true)
            val parentNote = LocalCache.getNoteIfExists(parent.id)!!

            vm.load(replyingTo = parentNote, quote = null, fork = null, version = null, draft = null)
            vm.message.setTextAndPlaceCursorAtEnd("agreed ${NPub.create(bob.pubKey.toHex())}")

            val note = post()
            assertEquals(1, note.kind)
            assertEquals(
                listOf(
                    "[e, ROOT, wss://real.pin.example/, root, ALICE]",
                    "[e, PARENT, wss://carol.pin.example/, reply, CAROL]",
                    "[p, ALICE, wss://real.pin.example/]",
                    // Dave's hint: Carol's note, which tags him, was seen there.
                    "[p, DAVE, wss://carol.pin.example/]",
                    "[p, CAROL, wss://carol.pin.example/]",
                    "[p, BOB]",
                ),
                symbolic(note, mapOf(root.id to "ROOT", parent.id to "PARENT")),
            )
        }

    @Test
    fun aCommentOnAnAmethystRoot() =
        runTest {
            val root = signed(alice, TextNoteEvent.build("root from amethyst") { client(AMETHYST_CLIENT_TAG_NAME) })
            LocalCache.justConsume(root, real, true)
            val rootNote = LocalCache.getNoteIfExists(root.id)!!

            vm.load(replyingTo = rootNote, quote = null, fork = null, version = null, draft = null)
            vm.message.setTextAndPlaceCursorAtEnd("nice #tag")

            val note = post()
            assertEquals(1111, note.kind)
            assertEquals(
                listOf(
                    "[E, ROOT, wss://real.pin.example/, ALICE]",
                    "[K, 1]",
                    "[P, ALICE, wss://real.pin.example/]",
                    "[e, ROOT, wss://real.pin.example/, ALICE]",
                    "[k, 1]",
                    // Once: the reply builder writes the parent's author, the notify list leaves it out.
                    "[p, ALICE, wss://real.pin.example/]",
                    "[t, tag]",
                ),
                symbolic(note, mapOf(root.id to "ROOT")),
            )
        }

    @Test
    fun aFork() =
        runTest {
            val original = signed(alice, TextNoteEvent.build("forkable text"))
            LocalCache.justConsume(original, real, true)
            val originalNote = LocalCache.getNoteIfExists(original.id)!!

            vm.load(replyingTo = null, quote = null, fork = originalNote, version = null, draft = null)

            val note = post()
            assertEquals(1, note.kind)
            assertEquals("forkable text", note.content)
            assertEquals(
                listOf(
                    "[e, ORIGINAL, wss://real.pin.example/, fork, ALICE]",
                    "[p, ALICE, wss://real.pin.example/]",
                    "[zap, ALICE, wss://real.pin.example/, 0.8]",
                    "[zap, ME, , 0.2]",
                ),
                symbolic(note, mapOf(original.id to "ORIGINAL")),
            )
        }

    @Test
    fun aPoll() =
        runTest {
            vm.load(replyingTo = null, quote = null, fork = null, version = null, draft = null)
            vm.wantsPoll = true
            vm.message.setTextAndPlaceCursorAtEnd("which one?")
            vm.pollOptions.clear()
            vm.pollOptions.add(PollOptionDraft("opt001", "first ${NPub.create(dave.pubKey.toHex())}"))
            vm.pollOptions.add(PollOptionDraft("opt002", "second"))
            vm.pollDeadline = PollDeadline.Never
            // The account works out its relays in the background.
            accountViewModel.account.outboxRelays.flow
                .first { it.isNotEmpty() }

            val note = post()
            assertEquals(1068, note.kind)
            val tags = symbolic(note)
            assertTrue(tags.any { it.startsWith("[option, opt001, first nostr:nprofile") }, tags.toString())
            assertEquals(
                listOf("[polltype, singlechoice]", "[option, opt002, second]", "[p, DAVE]"),
                tags.filterNot { it.startsWith("[option, opt001") || it.startsWith("[relay, ") },
            )
            // The poll names where its responses go: the account's outbox.
            assertTrue(tags.any { it.startsWith("[relay, ") }, tags.toString())
        }

    @Test
    fun aPollTurnsOffPostOnceItsPickedClosingTimeGoesBy() =
        runTest {
            vm.load(replyingTo = null, quote = null, fork = null, version = null, draft = null)
            vm.wantsPoll = true
            vm.message.setTextAndPlaceCursorAtEnd("which one?")
            vm.pollOptions.clear()
            vm.pollOptions.add(PollOptionDraft("opt001", "first"))
            vm.pollOptions.add(PollOptionDraft("opt002", "second"))
            val closesAt = TimeUtils.now() + 3_600
            vm.pollDeadline = PollDeadline.At(closesAt)
            assertTrue(vm.canPost(), "an hour ahead is open")

            // The poll card's clock ticks past it while the composer stays open.
            vm.pollClockSec = closesAt
            assertTrue(vm.isPollDeadlinePassed())
            assertFalse(vm.canPost(), "Post turns off without the deadline being edited")
        }

    /** amy's `notes reply` (ReplyActions over the same cache) signs what the composer signs. */
    @Test
    fun amysReplyIsTheComposersReply() =
        runTest {
            val root = signed(alice, TextNoteEvent.build("parity root"))
            LocalCache.justConsume(root, real, true)
            val parent =
                signed(
                    carol,
                    TextNoteEvent.build("parity parent") {
                        markedETags(listOf(MarkedETag(root.id, relay("wss://stale.pin.example"), MarkedETag.MARKER.ROOT, null)))
                        pTags(listOf(PTag(alice.pubKey.toHex(), null), PTag(dave.pubKey.toHex(), null)))
                    },
                )
            LocalCache.justConsume(parent, carolHome, true)
            val parentNote = LocalCache.getNoteIfExists(parent.id)!!
            val text = "same words ${NPub.create(bob.pubKey.toHex())}"

            vm.load(replyingTo = parentNote, quote = null, fork = null, version = null, draft = null)
            vm.message.setTextAndPlaceCursorAtEnd(text)
            val app = post()

            val amy = ReplyActions.reply(ReplyActions.replyOptions(parentNote, text, LocalCache), signer, LocalCache)
            assertEquals(app.kind, amy.kind)
            assertEquals(app.content, amy.content)
            assertEquals(symbolic(app), symbolic(amy))
        }

    /** An anonymous quote is signed by a throwaway key: a zap share for the account would name who posted it. */
    @Test
    fun anAnonymousQuoteHasNoShareForUs() =
        runTest {
            val quoted = signed(alice, TextNoteEvent.build("quote me namelessly"))
            LocalCache.justConsume(quoted, real, true)

            vm.load(replyingTo = null, quote = LocalCache.getNoteIfExists(quoted.id)!!, fork = null, version = null, draft = null)
            vm.turnOnAnonymous()
            assertEquals(
                listOf(alice.pubKey.toHex()),
                vm.forwardZapTo.value.items
                    .map { it.key.pubkeyHex },
            )
            vm.turnOffAnonymous()
            assertEquals(
                setOf(alice.pubKey.toHex(), me.pubKey.toHex()),
                vm.forwardZapTo.value.items
                    .map { it.key.pubkeyHex }
                    .toSet(),
            )
        }

    /** amy's `notes quote` (the composer's quote text and zap splits through NotePostBuilder) signs what the composer signs. */
    @Test
    fun amysQuoteIsTheComposersQuote() =
        runTest {
            val quoted = signed(alice, TextNoteEvent.build("quote me"))
            LocalCache.justConsume(quoted, real, true)
            val quotedNote = LocalCache.getNoteIfExists(quoted.id)!!

            vm.load(replyingTo = null, quote = quotedNote, fork = null, version = null, draft = null)
            val app = post()

            val me = LocalCache.getOrCreateUser(this@ShortNoteTemplatePinTest.me.pubKey.toHex())
            val options = NotePostOptions(quoteMessage("", quotedNote).trim(), zapSplits = NotePostBuilder.quoteZapSplits(quotedNote.author, me))
            val amy = signer.signTemplate(NotePostBuilder(LocalCache).build(options)!!)
            assertEquals(app.content, amy.content)
            assertEquals(symbolic(app), symbolic(amy))
            assertTrue(symbolic(amy).any { it.startsWith("[zap, ALICE") }, symbolic(amy).toString())
        }

    private suspend fun post(): Event {
        signer.signed.clear()
        assertTrue(vm.tryStartPosting())
        assertTrue(vm.sendPostSync(), "the post was not sent")
        return signer.signed.first { it.kind == 1 || it.kind == 1111 || it.kind == 1068 }
    }

    private fun symbolic(
        event: Event,
        ids: Map<HexKey, String> = emptyMap(),
    ): List<String> {
        val all = names + ids
        return event.tags
            .filter { it[0] != "alt" && it[0] != "client" }
            .map { tag -> tag.joinToString(", ", "[", "]") { all[it] ?: it } }
    }

    private suspend fun signed(
        keys: KeyPair,
        template: EventTemplate<out Event>,
    ): Event = NostrSignerInternal(keys).sign(template)

    private fun keys(byte: String) = KeyPair(byte.repeat(32).hexToByteArray())

    private fun relay(url: String): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull(url)!!

    private fun ByteArray.toHex(): HexKey = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

/** Signs with a local key and remembers what it signed. */
private class RecordingSigner(
    private val inner: NostrSignerInternal,
) : NostrSigner(inner.pubKey) {
    val signed = CopyOnWriteArrayList<Event>()

    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T = inner.sign<T>(createdAt, kind, tags, content).also { signed.add(it) }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

    override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey): HexKey = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String): String = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = false
}

private fun accountViewModel(
    signer: NostrSigner,
    keyPair: KeyPair,
    scope: CoroutineScope,
): AccountViewModel {
    val client = EmptyNostrClient()
    val nwcFilters = NWCPaymentFilterAssembler(client)

    val account =
        Account(
            settings = AccountSettings(keyPair),
            signer = signer,
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
            nwcFilterAssembler = { nwcFilters },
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
        )

    return AccountViewModel(
        account = account,
        settings =
            UiSettingsState(
                uiSettingsFlow = UiSettingsFlow(),
                isMobileOrMeteredConnection = MutableStateFlow(false),
                scope = scope,
            ),
        torSettings = TorSettingsFlow(torType = MutableStateFlow(TorType.OFF)),
        httpClientBuilder = EmptyRoleBasedHttpClientBuilder(),
        dataSources = RelaySubscriptionsCoordinator(LocalCache, client, EmptyIAuthStatus, RelayOfflineTracker(client), scope),
        nip05ClientBuilder = { EmptyNip05Client() },
        host = PinTestHost,
    )
}

private object PinTestHost : AccountViewModelHost {
    override val memoryPressure: Flow<Unit> = emptyFlow()
    override val localBlossomCacheAvailable: Flow<Boolean> = flowOf(false)
    override val powPublishFailures: Flow<PoWJobFailure> = emptyFlow()
    override val relayStats = RelayStats(EmptyNostrClient())
    override val torRelayEvaluation: StateFlow<TorRelayEvaluation> = MutableStateFlow(TorRelayEvaluation(TorRelaySettings()))
    override val relayAuthState: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>> = MutableStateFlow(persistentMapOf())
    override val mediaUploader: MediaUploader = UnavailableMediaUploader
    override val websocketBuilder = BasicOkHttpWebSocket.Builder { OkHttpClient() }
    override val lnurlTransport = LnurlHttpTransport { throw IllegalStateException("Tests do not reach the network") }
    override val moneyOpRelays = MoneyOpRelayRouting.None
    override val savedAccounts: Flow<Set<HexKey>> = flowOf(emptySet())

    override fun dismissNotificationFor(eventId: HexKey) = Unit

    override fun openLightningWallet(invoice: String) = false
}
