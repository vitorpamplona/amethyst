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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.relayClient.chatDelivery.ChatSendState
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.upload.SuccessfulUploads
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.previewAccountViewModel
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelAttachmentAcceptanceTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    @Test
    fun anAttachmentOnlySendKeepsItsDraftWithoutRelayAcceptance() =
        runBlocking {
            val fixture = fixture()
            val composer = fixture.composer()
            accountDraft(fixture.account, composer.draftTag.current)
            val originalDraft = assertIs<DraftWrapEvent>(fixture.account.getOrCreateDraftNote(composer.draftTag.current).event)
            assertFalse(originalDraft.isDeleted())
            val sentDraftTag = composer.draftTag.current
            composer.uploadsWaitingToBeSent = listOf(upload())

            composer.sendPostSync()

            val chat = fixture.account.chatroomList.getOrCreatePrivateChatroom(fixture.room)
            withTimeout(10_000) {
                while (chat.messages.none { it.event is ChatMessageEncryptedFileHeaderEvent }) delay(10)
            }
            val file = chat.messages.single { it.event is ChatMessageEncryptedFileHeaderEvent }
            withTimeout(10_000) {
                while (fixture.account.chatDeliveryTracker
                        .currentFor(file.idHex)
                        ?.sendState != ChatSendState.SENT
                ) {
                    delay(10)
                }
            }
            assertFalse(
                fixture.account.chatDeliveryTracker
                    .currentFor(file.idHex)
                    ?.isFullyAccepted == true,
            )
            delay(200)

            val draft = assertIs<DraftWrapEvent>(savedDraft(fixture.account, sentDraftTag)?.event)
            assertFalse(draft.isDeleted(), "relay-pool handoff deleted the attachment draft without any recipient OK")
        }

    @Test
    fun aQueuedAttachmentOnlySendKeepsItsDraftBeforeMining() =
        runBlocking {
            val queue = PoWPublishQueue(scope, maxConcurrent = 1)
            val fixture = fixture(queue)
            fixture.account.settings.syncedSettings.proofOfWork.difficulty.value = 1
            fixture.account.settings.syncedSettings.proofOfWork.enabledCategories.value = setOf(PoWCategory.GIFT_WRAPS)
            val workerStarted = CompletableDeferred<Unit>()
            val releaseWorker = CompletableDeferred<Unit>()
            queue.enqueueWork(kind = 1, difficulty = 1) {
                workerStarted.complete(Unit)
                releaseWorker.await()
            }
            withTimeout(10_000) { workerStarted.await() }

            try {
                val composer = fixture.composer()
                accountDraft(fixture.account, composer.draftTag.current)
                val originalDraft = assertIs<DraftWrapEvent>(fixture.account.getOrCreateDraftNote(composer.draftTag.current).event)
                assertFalse(originalDraft.isDeleted())
                val sentDraftTag = composer.draftTag.current
                composer.uploadsWaitingToBeSent = listOf(upload())

                composer.sendPostSync()

                withTimeout(10_000) { while (queue.jobs.value.count { it.kind == GiftWrapEvent.KIND } != 1) delay(10) }
                delay(200)
                val draft = assertIs<DraftWrapEvent>(savedDraft(fixture.account, sentDraftTag)?.event)
                assertFalse(draft.isDeleted(), "queueing wrap mining deleted the attachment draft before publication")
            } finally {
                releaseWorker.complete(Unit)
                queue.cancelAll()
            }
        }

    @Test
    fun aFreshAttachmentOnlySendSavesARestorableDraft() =
        runBlocking {
            val fixture = fixture()
            val composer = fixture.composer()
            val upload = upload()
            composer.uploadsWaitingToBeSent = listOf(upload)

            composer.sendPostSync()

            val draft = assertIs<DraftWrapEvent>(composer.draftNote?.event, "the forced send did not create an attachment draft")
            assertFalse(draft.isDeleted())
            val inner = assertIs<ChatMessageEvent>(fixture.accountViewModel.createTempDraftNote(draft)?.event)
            val imeta = inner.imetas().single()
            val cipher = assertNotNull(upload.cipher)
            assertEquals(upload.result.url, imeta.url)
            assertEquals(cipher.keyBytes.toHexKey(), imeta.properties["decryption-key"]?.single())
            assertEquals(cipher.nonce.toHexKey(), imeta.properties["decryption-nonce"]?.single())
            assertEquals("image/png", imeta.properties["m"]?.single())

            val restored = fixture.composer()
            restored.editFromDraft(assertNotNull(composer.draftNote))
            withTimeout(10_000) {
                while (restored.uploadsWaitingToBeSent.isEmpty()) delay(10)
            }
            val restoredUpload = restored.uploadsWaitingToBeSent.single()
            val restoredCipher = assertNotNull(restoredUpload.cipher)
            assertEquals(upload.result.url, restoredUpload.result.url)
            assertEquals(cipher.keyBytes.toHexKey(), restoredCipher.keyBytes.toHexKey())
            assertEquals(cipher.nonce.toHexKey(), restoredCipher.nonce.toHexKey())
            assertEquals(upload.caption, restoredUpload.caption)
            assertEquals(upload.contentWarningReason, restoredUpload.contentWarningReason)
            assertEquals(upload.result.mimeTypeBeforeEncryption, restoredUpload.result.mimeTypeBeforeEncryption)
            assertTrue(restored.iMetaAttachments.iMetaAttachments.isEmpty())
            assertTrue(restored.message.text.isBlank())

            // Prove this is not display-only imeta: the restored held upload goes back through
            // the encrypted kind-15 send path as a new message.
            val chat = fixture.account.chatroomList.getOrCreatePrivateChatroom(fixture.room)
            val firstIds =
                chat.messages
                    .filter { it.event is ChatMessageEncryptedFileHeaderEvent }
                    .map { it.idHex }
                    .toSet()
            assertEquals(1, firstIds.size)
            delay(1_100)
            restored.sendPostSync()
            withTimeout(10_000) {
                while (chat.messages.none { it.event is ChatMessageEncryptedFileHeaderEvent && it.idHex !in firstIds }) delay(10)
            }
        }

    @Test
    fun anAttachmentDraftIsDeletedOnlyAfterEveryFileReachesEveryRecipient() =
        runBlocking {
            val firstRecipient = KeyPair()
            val secondRecipient = KeyPair()
            val client = CapturingClient()
            val fixture = fixture(client = client, recipients = listOf(firstRecipient, secondRecipient))
            // Each peer needs a DM inbox: an OK only counts from a relay the wrap was routed to.
            fixture.giveDmInboxes(firstRecipient, secondRecipient)
            val composer = fixture.composer()
            val firstUrl = "https://files.example/first-encrypted-blob"
            val secondUrl = "https://files.example/second-encrypted-blob"
            composer.uploadsWaitingToBeSent = listOf(upload(firstUrl, "first image"), upload(secondUrl, "second image"))
            val sentDraftTag = composer.draftTag.current

            composer.sendPostSync()

            assertDraftSurvives(fixture.account, sentDraftTag)
            val restored = fixture.composer()
            restored.editFromDraft(assertNotNull(savedDraft(fixture.account, sentDraftTag)))
            withTimeout(10_000) { while (restored.uploadsWaitingToBeSent.size != 2) delay(10) }
            assertEquals(listOf(firstUrl, secondUrl), restored.uploadsWaitingToBeSent.map { it.result.url })

            val signers =
                mapOf(
                    firstRecipient.pubKey.toHexKey() to NostrSignerInternal(firstRecipient),
                    secondRecipient.pubKey.toHexKey() to NostrSignerInternal(secondRecipient),
                    fixture.account.signer.pubKey to fixture.account.signer,
                )
            val published = publishedFileWraps(client, fixture.room.users.size + 1, 2, signers)
            val firstFile = published.filter { it.message.url() == firstUrl }
            val secondFile = published.filter { it.message.url() == secondUrl }
            assertEquals(3, firstFile.size)
            assertEquals(3, secondFile.size)
            val firstMessageId = firstFile.first().message.id
            val secondMessageId = secondFile.first().message.id

            client.accept(firstFile.forRecipient(firstRecipient))
            awaitRecipientAcceptance(fixture.account, firstMessageId, firstRecipient)
            assertDraftSurvives(fixture.account, sentDraftTag)

            // Self-copies synchronize the sender's devices, but cannot deliver to either peer.
            (firstFile + secondFile).filter { it.recipient == fixture.account.signer.pubKey }.forEach { client.accept(it) }
            assertDraftSurvives(fixture.account, sentDraftTag)
            assertFalse(
                fixture.account.chatDeliveryTracker
                    .currentFor(firstMessageId)
                    ?.isFullyAccepted == true,
            )
            assertFalse(
                fixture.account.chatDeliveryTracker
                    .currentFor(secondMessageId)
                    ?.isFullyAccepted == true,
            )

            client.accept(firstFile.forRecipient(secondRecipient))
            awaitFullAcceptance(fixture.account, firstMessageId)
            assertDraftSurvives(fixture.account, sentDraftTag)

            client.accept(secondFile.forRecipient(firstRecipient))
            awaitRecipientAcceptance(fixture.account, secondMessageId, firstRecipient)
            assertDraftSurvives(fixture.account, sentDraftTag)
            assertFalse(
                fixture.account.chatDeliveryTracker
                    .currentFor(secondMessageId)
                    ?.isFullyAccepted == true,
            )

            client.accept(secondFile.forRecipient(secondRecipient))
            awaitFullAcceptance(fixture.account, secondMessageId)
            withTimeout(10_000) {
                while (savedDraft(fixture.account, sentDraftTag)?.event?.let { it is DraftWrapEvent && !it.isDeleted() } == true) delay(10)
            }
            assertTrue(
                fixture.account.chatDeliveryTracker
                    .currentFor(firstMessageId)
                    ?.isFullyAccepted == true,
            )
            assertTrue(
                fixture.account.chatDeliveryTracker
                    .currentFor(secondMessageId)
                    ?.isFullyAccepted == true,
            )
        }

    @Test
    fun withAutoDraftsOffAnOpenedDraftIsNotRepublishedButIsDeletedOnceDelivered() =
        runBlocking {
            val recipient = KeyPair()
            val client = CapturingClient()
            val fixture = fixture(client = client, recipients = listOf(recipient))
            fixture.giveDmInboxes(recipient)
            val composer = fixture.composer()
            val draftTag = composer.draftTag.current
            // A draft saved earlier, then opened from Drafts after the user turned drafts off.
            accountDraft(fixture.account, draftTag)
            val opened = assertIs<DraftWrapEvent>(assertNotNull(savedDraft(fixture.account, draftTag)).event)
            fixture.accountViewModel.settings.uiSettingsFlow.automaticallyCreateDrafts.value = BooleanType.NEVER
            composer.message.setTextAndPlaceCursorAtEnd("sent from an old draft")

            composer.sendPostSync()

            withTimeout(10_000) { while (client.published.none { it.event is GiftWrapEvent }) delay(10) }
            delay(200)
            assertTrue(client.published.none { it.event is DraftWrapEvent }, "a draft was published although automatic drafts are off")
            assertDraftSurvives(fixture.account, draftTag)
            assertEquals(opened.id, savedDraft(fixture.account, draftTag)?.event?.id)

            client.acceptAllGiftWraps()
            withTimeout(10_000) {
                while (savedDraft(fixture.account, draftTag)?.event?.let { it is DraftWrapEvent && !it.isDeleted() } == true) delay(10)
            }
        }

    private fun fixture(
        queue: PoWPublishQueue? = null,
        client: INostrClient = EmptyNostrClient(),
        recipients: List<KeyPair> = listOf(KeyPair()),
    ): Fixture {
        val accountViewModel = previewAccountViewModel(KeyPair(), scope, powQueue = queue, client = client)
        return Fixture(accountViewModel, ChatroomKey(persistentSetOf(*recipients.map { it.pubKey.toHexKey() }.toTypedArray())))
    }

    private suspend fun Fixture.giveDmInboxes(vararg recipients: KeyPair) {
        recipients.forEach { recipient ->
            val inbox = NormalizedRelayUrl("wss://dm-${recipient.pubKey.toHexKey().take(8)}.example.com/")
            val list: DmRelayListEvent =
                NostrSignerInternal(recipient).sign(TimeUtils.now(), DmRelayListEvent.KIND, DmRelayListEvent.createTagArray(listOf(inbox)), "")
            assertTrue(account.cache.justConsume(list, null, true))
        }
    }

    private fun Fixture.composer(): ChatNewMessageViewModel =
        ChatNewMessageViewModel().also {
            it.init(accountViewModel)
            it.load(room)
        }

    private suspend fun accountDraft(
        account: Account,
        draftTag: String,
    ) = account.createAndSendDraftInner(draftTag, TextNoteEvent.build("existing draft", createdAt = TimeUtils.now() - 10))

    private fun savedDraft(
        account: Account,
        draftTag: String,
    ) = account.cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(account.signer.pubKey, draftTag))

    private fun upload(
        url: String = "https://files.example/encrypted-blob",
        caption: String = "test image",
    ): SuccessfulUploads =
        SuccessfulUploads(
            result =
                UploadOrchestrator.OrchestratorResult.ServerResult(
                    FileHeader("application/octet-stream", "ab".repeat(32), 123, null, null),
                    url,
                    null,
                    null,
                    "image/png",
                    "cd".repeat(32),
                ),
            caption = caption,
            contentWarningReason = "test warning",
            cipher = AESGCM(ByteArray(32) { 7 }, ByteArray(12) { 9 }),
        )

    private suspend fun assertDraftSurvives(
        account: Account,
        draftTag: String,
    ) {
        // Let an incorrectly eager deletion coroutine run before checking the canonical cache.
        delay(200)
        val draft = assertIs<DraftWrapEvent>(assertNotNull(savedDraft(account, draftTag)).event)
        assertFalse(draft.isDeleted())
    }

    private suspend fun publishedFileWraps(
        client: CapturingClient,
        recipientsPerFile: Int,
        fileCount: Int,
        signers: Map<HexKey, NostrSigner>,
    ): List<PublishedFileWrap> {
        withTimeout(10_000) { while (client.published.count { it.event.kind == GiftWrapEvent.KIND } < recipientsPerFile * fileCount) delay(10) }
        return client.published.mapNotNull { published ->
            val wrap = published.event as? GiftWrapEvent ?: return@mapNotNull null
            val recipient = assertNotNull(wrap.recipientPubKey())
            val signer = assertNotNull(signers[recipient])
            val message = assertIs<ChatMessageEncryptedFileHeaderEvent>(wrap.unwrapAndUnsealOrNull(signer))
            PublishedFileWrap(wrap, recipient, message)
        }
    }

    private fun List<PublishedFileWrap>.forRecipient(recipient: KeyPair) = single { it.recipient == recipient.pubKey.toHexKey() }

    private suspend fun awaitRecipientAcceptance(
        account: Account,
        messageId: HexKey,
        recipient: KeyPair,
    ) {
        withTimeout(10_000) {
            while (
                account.chatDeliveryTracker
                    .currentFor(messageId)
                    ?.recipients
                    ?.single { it.recipient == recipient.pubKey.toHexKey() }
                    ?.acceptedRelays
                    ?.isEmpty() != false
            ) {
                delay(10)
            }
        }
    }

    private suspend fun awaitFullAcceptance(
        account: Account,
        messageId: HexKey,
    ) {
        withTimeout(10_000) {
            while (account.chatDeliveryTracker.currentFor(messageId)?.isFullyAccepted != true) delay(10)
        }
    }

    private data class PublishedFileWrap(
        val wrap: GiftWrapEvent,
        val recipient: HexKey,
        val message: ChatMessageEncryptedFileHeaderEvent,
    )

    private data class PublishedEvent(
        val event: Event,
        val relays: Set<NormalizedRelayUrl>,
    )

    private class CapturingClient : INostrClient by EmptyNostrClient() {
        private val publishedEvents = CopyOnWriteArrayList<PublishedEvent>()
        private val listeners = CopyOnWriteArrayList<RelayConnectionListener>()

        val published: List<PublishedEvent> get() = publishedEvents.toList()

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            publishedEvents += PublishedEvent(event, relayList)
        }

        override fun addConnectionListener(listener: RelayConnectionListener) {
            listeners += listener
        }

        override fun removeConnectionListener(listener: RelayConnectionListener) {
            listeners -= listener
        }

        suspend fun acceptAllGiftWraps() {
            published.filter { it.event is GiftWrapEvent && it.relays.isNotEmpty() }.forEach { publishedEvent ->
                val relay = FakeRelay(publishedEvent.relays.first())
                listeners.forEach { it.onIncomingMessage(relay, "", OkMessage.accepted(publishedEvent.event.id)) }
            }
        }

        suspend fun accept(published: PublishedFileWrap) {
            val publishedEvent = this.published.single { it.event.id == published.wrap.id }
            val relay = FakeRelay(publishedEvent.relays.firstOrNull() ?: NormalizedRelayUrl("wss://relay.test/"))
            listeners.forEach { it.onIncomingMessage(relay, "", OkMessage.accepted(published.wrap.id)) }
        }
    }

    private class FakeRelay(
        override val url: NormalizedRelayUrl,
    ) : IRelayClient {
        override fun connect() {}

        override fun needsToReconnect() = false

        override fun connectAndSyncFiltersIfDisconnected(ignoreRetryDelays: Boolean) {}

        override fun isConnected() = true

        override fun sendOrConnectAndSync(cmd: Command) {}

        override fun sendIfConnected(cmd: Command) {}

        override fun disconnect() {}
    }

    private data class Fixture(
        val accountViewModel: AccountViewModel,
        val room: ChatroomKey,
    ) {
        val account get() = accountViewModel.account
    }
}
