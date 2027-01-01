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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.commons.model.marmot.devices

import androidx.lifecycle.ViewModelStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedDeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceGroupAttention
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceLinkRole
import com.vitorpamplona.amethyst.commons.marmot.devices.MarmotDeviceLinkViewModel
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotInvitationBlobStore
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSettings
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupList
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.marmot.client.MarmotInvitation
import com.vitorpamplona.marmot.client.MarmotInvitationState
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.client.ingest
import com.vitorpamplona.marmot.features.accountSync.BackupPointerTransport
import com.vitorpamplona.marmot.features.accountSync.BackupRestoreOutcome
import com.vitorpamplona.marmot.features.accountSync.BackupWriteOutcome
import com.vitorpamplona.marmot.features.accountSync.PointerFetch
import com.vitorpamplona.marmot.features.accountSync.SmallStateItem
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupMembership
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupTrust
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWork
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import com.vitorpamplona.marmot.features.deviceGroup.SignInCheckSchedule
import com.vitorpamplona.marmot.features.devicePairing.CancelReason
import com.vitorpamplona.marmot.features.devicePairing.ConfirmedLink
import com.vitorpamplona.marmot.features.devicePairing.PairingDelivery
import com.vitorpamplona.marmot.features.devicePairing.PairingMessage
import com.vitorpamplona.marmot.groups.MarmotMessageStore
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * [MarmotDevices] end to end in one process: two devices of one account pair with the seven
 * emoji over a fake relay (every gift wrap reaches both devices, echoes included, as on Nostr),
 * link, and agree on the roster; the device group stays out of the chat list; the stores
 * round-trip through encryption at rest.
 */
class MarmotDevicesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var clock = 1_800_000_000L

    /** Everything published, delivered later by [pump] so no device's lock is held across a hop. */
    private val mailbox = ArrayDeque<Pair<Device, () -> Event>>()

    /** Where a device keeps its imported-history read times; a save throws while [failSaves]. */
    private class ReadBlobs : DeviceGroupBlobs {
        val saved = HashMap<String, ByteArray>()
        var failSaves = false
        var refused = 0

        fun record() = saved[MarmotImportedHistoryReads.RECORD]?.decodeToString()

        override suspend fun load(name: String) = saved[name]

        override suspend fun save(
            name: String,
            bytes: ByteArray,
        ) {
            if (failSaves) {
                refused++
                throw IllegalStateException("disk full")
            }
            saved[name] = bytes
        }

        override suspend fun delete(name: String) {
            saved.remove(name)
        }

        override suspend fun names() = saved.keys.toSet()
    }

    /** A message store that notes, per chat, what [reads] held when the chat's first message was stored. */
    private class Messages(
        val reads: ReadBlobs,
    ) : MarmotMessageStore {
        val logs = HashMap<String, MutableList<String>>()
        val epochs = HashMap<String, MutableMap<String, Long>>()
        val recordAtFirstAppend = HashMap<String, String?>()

        override suspend fun appendMessage(
            nostrGroupId: String,
            innerEventJson: String,
        ) {
            val log = logs.getOrPut(nostrGroupId) { ArrayList() }
            if (log.isEmpty()) recordAtFirstAppend[nostrGroupId] = reads.record()
            if (innerEventJson !in log) log.add(innerEventJson)
        }

        override suspend fun loadMessages(nostrGroupId: String) = logs[nostrGroupId].orEmpty().toList()

        override suspend fun delete(nostrGroupId: String) {
            logs.remove(nostrGroupId)
            epochs.remove(nostrGroupId)
        }

        override suspend fun recordEpoch(
            nostrGroupId: String,
            innerEventId: String,
            epoch: Long,
        ) {
            epochs.getOrPut(nostrGroupId) { HashMap() }[innerEventId] = epoch
        }

        override suspend fun loadEpochs(nostrGroupId: String) = epochs[nostrGroupId].orEmpty().toMap()

        fun texts(nostrGroupId: String) = loadMessagesNow(nostrGroupId).filter { it.kind == 9 }.map { it.content }

        private fun loadMessagesNow(nostrGroupId: String) = logs[nostrGroupId].orEmpty().mapNotNull { Event.fromJsonOrNull(it) }
    }

    private inner class Device(
        keys: KeyPair,
        val dir: File,
        withMessages: Boolean = false,
    ) {
        val readBlobs = ReadBlobs()
        val messages = if (withMessages) Messages(readBlobs) else null
        val importedReads = MarmotImportedHistoryReads(readBlobs)
        val imported = ArrayList<MarmotDeviceGroupManager.ImportedHistory>()

        /** Pin, mute and archive as this device's app holds them, fed from the device group. */
        val chatSettings = MarmotChatSettings(null)

        /** This device's chat list, in the order it shows them; null leaves the order to marmot-kmp. */
        var chatOrder: List<HexKey>? = null

        /** The chats a sibling added this device to, in the order it joined them. */
        val joined = ArrayList<HexKey>()
        val signer = NostrSignerInternal(keys)
        lateinit var peer: Device
        val keyPackages = HashMap<HexKey, KeyPackageEvent>()

        /** False: no relay confirms this device's group Commits. */
        var relaysUp = true

        /** Set: group-event publishes wait on it, as on a slow relay. */
        var slowRelay: CompletableDeferred<Unit>? = null
        var publishesWaiting = 0

        /** False: no relay accepts the group events this device's transport publishes. */
        var groupEventsAccepted = true

        /** Every group event a relay accepted from this device's transport, in order. */
        val groupEventsPublished = ArrayList<HexKey>()
        val ownEvents = ArrayList<Event>()

        /** Set: KeyPackage publishes wait on it. */
        var keyPackageGate: CompletableDeferred<Unit>? = null

        /** Every KeyPackage publish this device's transport was asked for, finished or not. */
        var keyPackagePublishes = 0

        /** False: no relay accepts this device's own events (deletions). */
        var ownEventsAccepted = true
        val stores = DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key"))))
        val manager =
            MarmotManager(
                signer,
                InMemoryMlsGroupStateStore(),
                messages,
                null,
                // The manager publishes commits itself (publish-before-apply): onto the same relay.
                MarmotPublisher { event, _ ->
                    if (relaysUp) mailbox.addLast(peer to { event })
                    relaysUp
                },
                deviceGroupConfig = stores.config(listOf("wss://relay.invalid")),
            )
        val transport =
            object : MarmotDevicesTransport {
                override suspend fun publishGroupEvent(event: OutboundGroupEvent): Boolean {
                    slowRelay?.let {
                        publishesWaiting++
                        it.await()
                    }
                    if (!groupEventsAccepted) return false
                    groupEventsPublished.add(event.signedEvent.id)
                    mailbox.addLast(peer to { event.signedEvent })
                    return true
                }

                override suspend fun publishToSelf(wrap: GiftWrapEvent): Boolean {
                    mailbox.addLast(peer to { wrap })
                    mailbox.addLast(this@Device to { wrap })
                    return true
                }

                override suspend fun publishWelcome(delivery: WelcomeDelivery) = true

                override suspend fun publishKeyPackage(event: KeyPackageEvent): Boolean {
                    keyPackagePublishes++
                    keyPackageGate?.await()
                    keyPackages[event.id] = event
                    peer.keyPackages[event.id] = event
                    return true
                }

                override suspend fun fetchOwnKeyPackage(eventId: HexKey) = keyPackages[eventId]

                override suspend fun ownKeyPackages() = keyPackages.values.toList()

                override suspend fun publishOwnEvent(event: Event): Boolean {
                    if (!ownEventsAccepted) return false
                    ownEvents.add(event)
                    return true
                }
            }
        val devices: MarmotDevices =
            MarmotDevices(
                manager,
                signer,
                transport,
                { emptySet() },
                { clock },
                signInAnswers = stores.blobs,
                onSmallState = { state ->
                    chatSettings.applySmallState(state, manager, onLocalChange = { id, setting, value -> this@Device.devices.changeSetting(id, setting, value) })
                },
                onHistoryImported = { imported.addAll(it) },
                importedReads = importedReads,
                chatListOrder = { chatOrder.orEmpty() },
                onChatsJoined = { joined.addAll(it) },
                // No jitter: the first check comes STARTUP_MIN_SECS after start, each later one exactly on its period.
                signInRandom = NoJitter,
            )

        suspend fun receive(event: Event) {
            if (event is GiftWrapEvent && devices.onGiftWrap(event)) return
            manager.ingest(event)
            devices.afterIngest()
        }
    }

    private suspend fun pump() {
        var guard = 0
        while (mailbox.isNotEmpty() && guard++ < 500) {
            val (to, event) = mailbox.removeFirst()
            to.receive(event())
        }
    }

    private suspend fun pair(
        startExisting: Boolean = true,
        withMessages: Boolean = false,
        beforeLink: suspend (existing: Device, fresh: Device) -> Unit = { _, _ -> },
    ): Pair<Device, Device> {
        val keys = KeyPair()
        val existing = Device(keys, folder.newFolder(), withMessages)
        val fresh = Device(keys, folder.newFolder(), withMessages)
        existing.peer = fresh
        fresh.peer = existing
        existing.manager.restoreAll()
        fresh.manager.restoreAll()
        if (startExisting) existing.devices.start()
        fresh.devices.start()
        pump()
        beforeLink(existing, fresh)
        return existing to fresh
    }

    /**
     * Two devices of one account, linked and agreeing on the roster; [beforeLink] runs on both
     * once they are started, before the link.
     */
    private suspend fun linked(
        withMessages: Boolean = false,
        beforeLink: suspend (existing: Device, fresh: Device) -> Unit = { _, _ -> },
    ): Pair<Device, Device> {
        val (existing, fresh) = pair(withMessages = withMessages, beforeLink = beforeLink)
        fresh.devices.startLinkAsNewDevice()
        pump()
        val prompt =
            existing.devices.state.value.prompts
                .single()
        fresh.devices.confirmMatch()
        existing.devices.approveLink(prompt.sessionId, "phone")
        pump()
        existing.devices.tick()
        pump()
        fresh.devices.tick()
        pump()
        assertTrue(existing.devices.state.value.linked && fresh.devices.state.value.linked)
        return existing to fresh
    }

    @Before
    fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    /** Runs [cancel] on a link screen's view model, then closes the screen at once, as Cancel does. */
    private suspend fun cancelAndClose(
        devices: MarmotDevices,
        role: DeviceLinkRole,
        sessionId: HexKey?,
    ) {
        val accountScope = CoroutineScope(SupervisorJob())
        val viewModel = MarmotDeviceLinkViewModel(devices, role, sessionId, null, accountScope, { clock })
        val store = ViewModelStore()
        store.put("link", viewModel)
        viewModel.cancel()
        store.clear()
        accountScope.coroutineContext.job.children
            .toList()
            .joinAll()
    }

    @Test
    fun cancelOnTheNewDevicesLinkScreenReachesTheExistingDevice() =
        runBlocking<Unit> {
            val (existing, fresh) = pair()
            fresh.devices.startLinkAsNewDevice()
            pump()
            assertTrue(
                existing.devices.state.value.prompts
                    .single()
                    .state is DeviceLinkPrompt.State.Comparing,
            )

            cancelAndClose(fresh.devices, DeviceLinkRole.NEW_DEVICE, null)
            pump()

            assertEquals(NewDeviceLinkState.Ended(DeviceLinkEndReason.CANCELLED), fresh.devices.state.value.newDevice)
            assertEquals(
                DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.CANCELLED_ELSEWHERE),
                existing.devices.state.value.prompts
                    .single()
                    .state,
            )
        }

    @Test
    fun cancelOnTheExistingDevicesLinkScreenReachesTheNewDevice() =
        runBlocking<Unit> {
            val (existing, fresh) = pair()
            fresh.devices.startLinkAsNewDevice()
            pump()
            val prompt =
                existing.devices.state.value.prompts
                    .single()

            cancelAndClose(existing.devices, DeviceLinkRole.EXISTING_DEVICE, prompt.sessionId)
            pump()

            assertTrue(
                existing.devices.state.value.prompts
                    .single()
                    .state is DeviceLinkPrompt.State.Ended,
            )
            val ended = fresh.devices.state.value.newDevice
            assertTrue("the new device's screen ends too: $ended", ended is NewDeviceLinkState.Ended)
            assertFalse(
                fresh.devices.groups
                    .trust()
                    .trustsDeviceGroup,
            )
        }

    @Test
    fun pinMuteAndArchiveReachTheOtherDeviceAndBack() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            // The siblings hand each other private KeyPackages, so a new chat includes both.
            existing.devices.tick()
            fresh.devices.tick()
            pump()
            val chat = "c7".repeat(32)
            existing.devices.createChat(chat, listOf("wss://relay.invalid"), null)
            pump()
            assertTrue("the sibling joined the chat", fresh.manager.groupManager.isMember(chat))

            existing.devices.changeSetting(chat, MarmotChatSetting.PIN, true)
            pump()
            assertTrue(
                fresh.chatSettings.state.value
                    .isPinned(chat),
            )
            // An archive from the sibling unpins here (as in White Noise), and that unpin goes back.
            existing.devices.changeSetting(chat, MarmotChatSetting.ARCHIVE, true)
            pump()
            assertFalse(
                fresh.chatSettings.state.value
                    .isPinned(chat),
            )
            assertTrue(
                fresh.chatSettings.state.value
                    .isArchived(chat),
            )
            assertEquals(
                "false",
                (
                    existing.devices.groups
                        .smallState()
                        .held("${existing.manager.mlsGroupIdHex(chat)}/pin") as SmallStateItem.Versioned
                ).value,
            )

            fresh.devices.changeSetting(chat, MarmotChatSetting.MUTE, true)
            fresh.devices.changeSetting(chat, MarmotChatSetting.PIN, false)
            pump()
            assertTrue(
                existing.chatSettings.state.value
                    .isMuted(chat),
            )
            assertFalse(
                existing.chatSettings.state.value
                    .isPinned(chat),
            )
            assertTrue(
                existing.chatSettings.state.value
                    .isArchived(chat),
            )
        }

    /** Built with the account, so a device with no screen open still sends and fetches Blossom history. */
    @Test
    fun historyBlobsGivenAtConstructionReachTheDeviceGroup() {
        val device = Device(KeyPair(), folder.newFolder())
        assertTrue("none by default", device.devices.groups.historyBlobFetcher == null)
        val blobs =
            object : MarmotHistoryBlobs {
                override suspend fun upload(ciphertext: ByteArray) = listOf("https://blossom.invalid")

                override suspend fun fetch(
                    url: String,
                    maxBytes: Long,
                ) = byteArrayOf(1)
            }
        val withBlobs = MarmotDevices(device.manager, device.signer, device.transport, { emptySet() }, { clock }, historyBlobs = blobs)
        assertTrue(withBlobs.groups.historyBlobFetcher != null && withBlobs.groups.historyBlobUploader != null)
    }

    /** One account's Blossom server and write relays, for the backups: blobs by hash, pointers by address. */
    private class BackupNetwork :
        MarmotHistoryBlobs,
        BackupPointerTransport {
        val blobs = HashMap<String, ByteArray>()
        val pointers = HashMap<HexKey, Pair<String, Long>>()

        override suspend fun upload(ciphertext: ByteArray) = emptyList<String>()

        override suspend fun uploadAsAccount(bytes: ByteArray): String {
            blobs[sha256(bytes).toHexString()] = bytes
            return SERVER
        }

        override suspend fun fetch(
            url: String,
            maxBytes: Long,
        ) = blobs[url.removePrefix("$SERVER/")]

        override suspend fun deleteAsAccount(
            server: String,
            sha256: HexKey,
        ): Boolean {
            blobs.remove(sha256)
            return true
        }

        override suspend fun fetch(address: HexKey) = pointers[address].let { PointerFetch.Complete(it?.first, it?.second) }

        override suspend fun publish(
            address: HexKey,
            content: String,
            createdAt: Long,
        ): Boolean {
            pointers[address] = content to createdAt
            return true
        }

        companion object {
            const val SERVER = "https://blossom.invalid"
        }
    }

    /**
     * The account's backups through the same actions the screen and `amy` call: the typed words are
     * checked, a device that trusts no device group keeps the key and writes, and the words restore
     * what it wrote; other words open nothing, and turning backups off is shown.
     */
    @Test
    fun backupsTurnOnWriteRestoreAndTurnOff() =
        runBlocking<Unit> {
            val device = Device(KeyPair(), folder.newFolder(), withMessages = true)
            chatBeforeTheLink(device)
            val network = BackupNetwork()
            val transport =
                object : MarmotDevicesTransport by device.transport {
                    override val backupPointers = network
                }
            val devices =
                MarmotDevices(device.manager, device.signer, transport, { emptySet() }, { clock }, historyBlobs = network, backupLedger = ReadBlobs())
            devices.start(announce = false)
            assertFalse(
                "off until words are confirmed",
                devices.state.value.backups!!
                    .enabled,
            )

            val setup = RecoveryWordsSetup.fresh()
            val wrong = setup.positions.map { setup.words[(it + 1) % setup.words.size] }
            assertEquals(BackupEnableResult.MISMATCH, devices.enableBackups(setup, wrong))
            assertEquals(BackupEnableResult.ENABLED, devices.enableBackups(setup, setup.positions.map { " " + setup.words[it].uppercase() }))
            val on = devices.state.value.backups!!
            assertTrue("on, kept here, written here: $on", on.enabled && on.keptLocally && on.isWriter && on.lastBackupAt == null)

            val written = devices.backupNow()
            assertTrue("a backup of the earlier chat: $written", written is BackupWriteOutcome.Written && written.chats == 1)
            assertEquals(1, network.pointers.size)
            assertTrue(
                devices.state.value.backups!!
                    .lastBackupAt != null,
            )

            val restored = devices.restoreFromBackup(setup.words.joinToString(" "))
            assertTrue("the backup opens: $restored", restored is BackupRestoreOutcome.Restored && restored.complete && restored.backupsRead == 1)
            assertEquals(BackupRestoreOutcome.NoBackup, devices.restoreFromBackup(RecoveryWordsSetup.fresh().words.joinToString(" ")))
            assertEquals(BackupRestoreOutcome.InvalidWords, devices.restoreFromBackup("not recovery words"))

            assertTrue(devices.disableBackups())
            assertFalse(
                devices.state.value.backups!!
                    .enabled,
            )
        }

    @Test
    fun theFirstSignInCheckWaitsItsStartupJitter() =
        runBlocking<Unit> {
            val (device, _) = linked()
            val runtime = MarmotDevices(device.manager, device.signer, device.transport, { emptySet() }, { clock }, signInRandom = NoJitter)
            runtime.start(announce = false)
            // MDK #4459: 5 to 45 s after start, not at once; the timer comes back for it.
            assertEquals(SignInCheckSchedule.STARTUP_MIN_SECS * 1000, runtime.nextTickDelayMs(60_000))
            clock += SignInCheckSchedule.STARTUP_MIN_SECS
            assertEquals(1_000, runtime.nextTickDelayMs(60_000))
            runtime.tick()
            // Checked: the next is a period (and its jitter) away, past the timer's longest wait.
            assertEquals(60_000, runtime.nextTickDelayMs(60_000))
        }

    @Test
    fun anUnlinkedDeviceTicksAtTheFullInterval() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            val slot = checkNotNull(fresh.devices.state.value.ownSlot)
            assertTrue(existing.devices.removeDevice(slot))
            pump()
            assertTrue(fresh.devices.state.value.unlinked)
            // The first sign-in check comes due, but an unlinked device never runs it: no tick acts on it.
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            assertEquals(60_000, fresh.devices.nextTickDelayMs(60_000))
            fresh.devices.tick()
            assertEquals(60_000, fresh.devices.nextTickDelayMs(60_000))
        }

    /** A chat the existing device had with someone else before the link, with one message in it. */
    private val earlierChat = "c9".repeat(32)

    private suspend fun chatBeforeTheLink(existing: Device) {
        // marmot-kmp dates a kept delivery by the wall clock and expires it a week later by the
        // tick's: the two must agree, or the first tick drops the delivery as two months old.
        clock = TimeUtils.now()
        // The founding Add of another account is what makes the chat require account devices.
        val other = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore(), null, null, MarmotPublisher { _, _ -> true })
        val kp = other.generateKeyPackageEvent(relays = emptyList())
        existing.manager.createCurrentProfileGroup(earlierChat, listOf("wss://relay.invalid"), null)
        existing.manager.addMemberInvites(earlierChat, listOf(MarmotManager.MemberInvite(other.signer.pubKey, Base64.decode(kp.content), kp.id)), emptyList())
        existing.manager.buildTextMessage(earlierChat, "before the link")
        pump()
    }

    /** The approver adds a device it linked to its chats in the order its chat list shows them (MDK `linked_device_chats.rs`). */
    @Test
    fun aLinkedDeviceIsAddedToTheChatsInTheChatListsOrder() =
        runBlocking<Unit> {
            val second = "ca".repeat(32)
            val (existing, fresh) =
                linked(beforeLink = { e, _ ->
                    chatBeforeTheLink(e)
                    val other = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore(), null, null, MarmotPublisher { _, _ -> true })
                    val kp = other.generateKeyPackageEvent(relays = emptyList())
                    e.manager.createCurrentProfileGroup(second, listOf("wss://relay.invalid"), null)
                    e.manager.addMemberInvites(second, listOf(MarmotManager.MemberInvite(other.signer.pubKey, Base64.decode(kp.content), kp.id)), emptyList())
                    pump()
                    // The chat list's order is the reverse of the library's own.
                    e.chatOrder =
                        e.manager
                            .activeGroupIds()
                            .filter { it == earlierChat || it == second }
                            .reversed()
                })
            val order = checkNotNull(existing.chatOrder)
            repeat(4) {
                existing.devices.tick()
                pump()
                fresh.devices.tick()
                pump()
            }
            val first = fresh.joined.firstOrNull { it in order }
            assertEquals("the chat the user sees first gets the new device first", order.first(), first)
        }

    /** Runs both devices' timers until the new device holds [earlierChat]. */
    private suspend fun untilTheChatReaches(
        fresh: Device,
        existing: Device,
    ) {
        repeat(4) {
            existing.devices.tick()
            pump()
            fresh.devices.tick()
            pump()
        }
        assertTrue("the new device was added to the earlier chat", fresh.manager.groupManager.isMember(earlierChat))
    }

    /**
     * Imported history is old news: it must never light the badge, so its read-up-to time is on
     * disk before marmot-kmp stores the first of its messages. A process death in between restores
     * the messages as read.
     */
    @Test
    fun importedHistoryIsRecordedAsReadBeforeItIsStored() =
        runBlocking<Unit> {
            val (existing, fresh) = linked(withMessages = true, beforeLink = { e, _ -> chatBeforeTheLink(e) })
            untilTheChatReaches(fresh, existing)
            val messages = fresh.messages!!
            assertEquals(listOf("before the link"), messages.texts(earlierChat))
            val record = messages.recordAtFirstAppend[earlierChat]
            assertTrue("the read time was saved before the first message: $record", record?.contains(earlierChat) == true)
            assertEquals(setOf(earlierChat), fresh.importedReads.load().keys)
            assertEquals("the app is still handed the import to show", listOf(earlierChat), fresh.imported.map { it.nostrGroupId })
        }

    /** A read time that cannot be saved holds the import back; the next pass after the disk recovers imports it. */
    @Test
    fun aReadTimeThatCannotBeSavedHoldsTheImportBack() =
        runBlocking<Unit> {
            // From before the link: the history is delivered and imported while the devices link.
            val (existing, fresh) =
                linked(withMessages = true, beforeLink = { e, f ->
                    f.readBlobs.failSaves = true
                    chatBeforeTheLink(e)
                })
            untilTheChatReaches(fresh, existing)
            val messages = fresh.messages!!
            assertEquals("nothing of the history is stored", emptyList<String>(), messages.texts(earlierChat))
            assertTrue("nor shown", fresh.imported.isEmpty())
            assertTrue(fresh.importedReads.load().isEmpty())
            assertTrue("the read time was refused", fresh.readBlobs.refused > 0)
            assertEquals("the delivery waits", 1, fresh.devices.groups.keptHistoryCount())

            fresh.readBlobs.failSaves = false
            fresh.devices.tick()
            pump()
            assertEquals(listOf("before the link"), messages.texts(earlierChat))
            assertTrue(messages.recordAtFirstAppend[earlierChat]?.contains(earlierChat) == true)
            assertEquals(0, fresh.devices.groups.keptHistoryCount())
            assertEquals(listOf(earlierChat), fresh.imported.map { it.nostrGroupId })
        }

    @Test
    fun aReadPositionReachesTheOtherDevice() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            existing.devices.tick()
            fresh.devices.tick()
            pump()
            val chat = "c8".repeat(32)
            existing.devices.createChat(chat, listOf("wss://relay.invalid"), null)
            pump()
            val reads = ArrayList<Long>()
            existing.devices.markRead(chat, 1, clock - 5, "ab".repeat(32))
            pump()
            fresh.devices.groups
                .smallState()
                .items
                .forEach { if (it.name == "read") reads.add((it as SmallStateItem.Read).at) }
            assertEquals(listOf(clock - 5), reads)
        }

    @Test
    fun thatWasMeIsKeptAcrossARestart() =
        runBlocking<Unit> {
            // KeyPackages are judged valid and fresh against the clock: run it at the real time.
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            // First check, 5 to 45 s after start: only the two linked devices publish.
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            // Later, a third device of the account signs in.
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val kp = third.manager.generateKeyPackageEvent(emptyList())
            existing.keyPackages[kp.id] = kp
            clock += signInInterval
            existing.devices.tick()
            val signIn =
                existing.devices.state.value.signIns
                    .single()
            assertEquals(MarmotDeviceGroupManager.SignInClass.NEW_SIGN_IN, signIn.kind)
            assertFalse(signIn.confirmed)

            assertTrue(existing.devices.acceptSignIn(signIn.slot))
            assertTrue(
                existing.devices.state.value.signIns
                    .single()
                    .confirmed,
            )
            assertEquals(null, DeviceGroupAttention.of(existing.devices.state.value, emptySet(), emptySet(), false, false).signIn)

            // A restart: a new runtime over the same stores still knows the answer.
            val restarted = Device(KeyPair(existing.signer.keyPair.privKey), existing.dir)
            restarted.peer = fresh
            restarted.keyPackages.putAll(existing.keyPackages)
            restarted.manager.restoreAll()
            restarted.devices.start()
            clock += signInInterval
            restarted.devices.tick()
            val again =
                restarted.devices.state.value.signIns
                    .single { it.slot == signIn.slot }
            assertEquals(signIn.slot, again.slot)
            assertTrue("the answer survived the restart", again.confirmed)
            // This test's group state is in memory, so the restart lost the roster: the sibling's slot may
            // ask "do you still have it?", but the answered sign-in never asks again.
            assertTrue(DeviceGroupAttention.of(restarted.devices.state.value, emptySet(), emptySet(), false, false).signIn?.slot != signIn.slot)
        }

    /**
     * A Welcome for another device of the account (here a sign-in no device linked, invited by a
     * person) brings the sign-in check forward, as MDK's nudge does (`sync.rs` `ingest_delivery`):
     * the device reads the account's KeyPackages a minute after its last check instead of six hours.
     */
    @Test
    fun aWelcomeForAnotherDeviceOfTheAccountBringsTheSignInCheckForward() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            assertTrue(
                existing.devices.state.value.signIns
                    .isEmpty(),
            )

            // A third device of the account signs in; a person invites the account and reaches only it.
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val kp = third.manager.generateKeyPackageEvent(emptyList())
            existing.keyPackages[kp.id] = kp
            val person = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore(), null, null, MarmotPublisher { _, _ -> true })
            val chat = "cb".repeat(32)
            person.createCurrentProfileGroup(chat, listOf("wss://relay.invalid"), null)
            val welcome =
                person
                    .addMemberInvites(chat, listOf(MarmotManager.MemberInvite(third.signer.pubKey, Base64.decode(kp.content), kp.id)), emptyList())
                    .second
                    .single()
            existing.receive(welcome.giftWrapEvent)

            // Not the six-hour period: the next check is a minute after the last one.
            clock += SignInCheckSchedule.NUDGE_MIN_SECS
            existing.devices.tick()
            pump()
            assertEquals(
                MarmotDeviceGroupManager.SignInClass.NEW_SIGN_IN,
                existing.devices.state.value.signIns
                    .single()
                    .kind,
            )
        }

    /**
     * A front end that runs a process per command (`amy marmot devices sync`) never lives past the
     * first check's 5 to 45 s startup delay, so it asks for the check, as MDK's host does
     * (`check_sign_ins_now`): each run's check takes the baseline or lists what appeared since.
     */
    @Test
    fun aCheckTheHostAsksForRunsAtOnceInEachShortRun() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            // One short run: no time passes, the scheduled check is not due yet.
            existing.devices.tick()
            assertTrue(existing.devices.checkSignInsNow())
            pump()
            assertTrue(
                existing.devices.state.value.signIns
                    .isEmpty(),
            )

            // A third device of the account signs in between two runs.
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val kp = third.manager.generateKeyPackageEvent(emptyList())
            existing.keyPackages[kp.id] = kp

            // The next short run, a few seconds later, lists it as new: still inside the startup delay.
            clock += 10
            existing.devices.tick()
            assertTrue(existing.devices.checkSignInsNow())
            pump()
            val signIn =
                existing.devices.state.value.signIns
                    .single()
            assertEquals(kp.dTag(), signIn.slot)
            assertEquals(MarmotDeviceGroupManager.SignInClass.NEW_SIGN_IN, signIn.kind)
        }

    /** Past any sign-in check's wait, jitter included. */
    private val signInInterval = SignInCheckSchedule.INTERVAL_SECS + SignInCheckSchedule.INTERVAL_JITTER_SECS + 1

    @Test
    fun thisWasntMeRaisesTheCompromiseWarningUntilDismissed() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val kp = third.manager.generateKeyPackageEvent(emptyList())
            existing.keyPackages[kp.id] = kp
            clock += signInInterval
            existing.devices.tick()
            val signIn =
                existing.devices.state.value.signIns
                    .single()
            assertEquals(signIn, DeviceGroupAttention.of(existing.devices.state.value, emptySet(), emptySet(), false, false).signIn)

            existing.devices.rejectSignIn(signIn.slot)
            pump()
            val warning = existing.devices.state.value.compromiseWarning
            assertEquals(listOf(signIn.slot), warning.map { it.slot })
            assertTrue(warning.single().rejectedSignIn)
            // The warning comes first, and no sign-in prompt for the rejected slot.
            val attention = DeviceGroupAttention.of(existing.devices.state.value, emptySet(), emptySet(), false, false)
            assertEquals(warning, attention.compromise)
            assertEquals(null, attention.signIn)
            // The sibling that got the rejection through the roster warns too.
            fresh.devices.tick()
            assertEquals(
                listOf(signIn.slot),
                fresh.devices.state.value.compromiseWarning
                    .map { it.slot },
            )

            existing.devices.dismissCompromiseWarning()
            assertTrue(
                existing.devices.state.value.compromiseWarning
                    .isEmpty(),
            )
            assertEquals(1, fresh.devices.state.value.compromiseWarning.size)
        }

    @Test
    fun aKeyPackagePlantedInThisDevicesSlotIsReplacedAndWarns() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            val ownSlot = checkNotNull(existing.devices.state.value.ownSlot)
            val ownBefore =
                existing.keyPackages.values
                    .filter { it.dTag() == ownSlot }
                    .maxOfOrNull { it.createdAt } ?: TimeUtils.now()
            // Someone with the account key publishes another device's KeyPackage into this device's slot.
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val theirs = third.manager.generateKeyPackageEvent(emptyList())
            val planted: KeyPackageEvent =
                third.signer.sign(
                    ownBefore + 1,
                    theirs.kind,
                    theirs.tags.map { if (it[0] == "d") arrayOf("d", ownSlot) else it }.toTypedArray(),
                    theirs.content,
                )
            existing.keyPackages[planted.id] = planted
            val publishedBefore = existing.keyPackages.size
            clock += signInInterval
            existing.devices.tick()
            pump()
            assertTrue("this device published a replacement", existing.keyPackages.size > publishedBefore)
            assertTrue(existing.keyPackages.values.any { it.dTag() == ownSlot && it.id != planted.id && existing.manager.ownsKeyPackage(it) })
            assertEquals(
                listOf(false),
                existing.devices.state.value.compromiseWarning
                    .map { it.rejectedSignIn },
            )
            assertTrue(
                "no sign-in for its own slot",
                existing.devices.state.value.signIns
                    .isEmpty(),
            )
        }

    /**
     * While this device's replacement for a publication it did not make is still on its way, a second
     * check mints no other KeyPackage (nor stages another announcement): it waits for that one.
     */
    @Test
    fun aReplacementOnItsWayIsNotMintedAgain() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            val ownSlot = checkNotNull(existing.devices.state.value.ownSlot)
            val ownBefore =
                existing.keyPackages.values
                    .filter { it.dTag() == ownSlot }
                    .maxOfOrNull { it.createdAt } ?: TimeUtils.now()
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val theirs = third.manager.generateKeyPackageEvent(emptyList())
            val planted: KeyPackageEvent =
                third.signer.sign(
                    ownBefore + 1,
                    theirs.kind,
                    theirs.tags.map { if (it[0] == "d") arrayOf("d", ownSlot) else it }.toTypedArray(),
                    theirs.content,
                )
            existing.keyPackages[planted.id] = planted
            val gate = CompletableDeferred<Unit>()
            existing.keyPackageGate = gate
            val before = existing.keyPackagePublishes
            val first = launch { existing.devices.checkSignInsNow() }
            withTimeout(5_000) { while (existing.keyPackagePublishes == before) delay(1) }
            val second = launch { existing.devices.checkSignInsNow() }
            withTimeoutOrNull(1_000) { second.join() }
            assertEquals("one replacement on its way", before + 1, existing.keyPackagePublishes)
            gate.complete(Unit)
            first.join()
            second.join()
            existing.keyPackageGate = null
            assertTrue(existing.keyPackages.values.any { it.dTag() == ownSlot && it.id != planted.id && existing.manager.ownsKeyPackage(it) })
        }

    /**
     * A KeyPackage planted in this device's slot dated too far ahead to outrank is deleted by id, and
     * this device's replacement goes out only once a relay accepted the deletion (MDK
     * `replace_foreign_slot_publications_for`): before that it would change nothing.
     */
    @Test
    fun aFarFutureKeyPackageInThisDevicesSlotIsReplacedOnlyOnceItsDeletionLands() =
        runBlocking<Unit> {
            clock = TimeUtils.now()
            val (existing, fresh) = linked()
            clock += SignInCheckSchedule.STARTUP_MAX_SECS + 1
            existing.devices.tick()
            pump()
            val ownSlot = checkNotNull(existing.devices.state.value.ownSlot)
            val third = Device(KeyPair(fresh.signer.keyPair.privKey), folder.newFolder())
            third.manager.restoreAll()
            val theirs = third.manager.generateKeyPackageEvent(emptyList())
            val ahead: KeyPackageEvent =
                third.signer.sign(
                    clock + 24 * 3600,
                    theirs.kind,
                    theirs.tags.map { if (it[0] == "d") arrayOf("d", ownSlot) else it }.toTypedArray(),
                    theirs.content,
                )
            existing.keyPackages[ahead.id] = ahead

            suspend fun ours() = existing.keyPackages.values.count { it.dTag() == ownSlot && existing.manager.ownsKeyPackage(it) }

            fun deletionsOfAhead() = existing.ownEvents.count { e -> e.kind == DeletionRequestEvent.KIND && e.tags.any { it.size > 1 && it[0] == "e" && it[1] == ahead.id } }
            val oursBefore = ours()

            existing.ownEventsAccepted = false
            clock += signInInterval
            existing.devices.tick()
            pump()
            assertEquals("no relay took the deletion", 0, deletionsOfAhead())
            assertEquals("nothing is republished while the far-future one stands", oursBefore, ours())

            existing.ownEventsAccepted = true
            clock += signInInterval
            existing.devices.tick()
            pump()
            assertEquals(1, deletionsOfAhead())
            assertEquals("a replacement once the deletion landed", oursBefore + 1, ours())
        }

    @Test
    fun deviceSettingsReachEveryDevice() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            val slot = checkNotNull(fresh.devices.state.value.ownSlot)
            assertEquals(true, existing.devices.changeDeviceSettings(slot, keepWhileInactive = true, bringHistory = false))
            pump()
            for (d in listOf(existing, fresh)) {
                val row =
                    d.devices.state.value.devices
                        .single { it.slot == slot }
                assertTrue(row.keepWhileInactive)
                assertFalse(row.bringHistory)
                assertTrue(row.addToAllChats)
            }
            assertEquals(null, existing.devices.changeDeviceSettings(slot, keepWhileInactive = true))
        }

    @Test
    fun resettingTheLocalCopyLetsTheDeviceLinkAgain() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            fresh.devices.resetLocalCopy()
            val after = fresh.devices.state.value
            assertFalse(after.linked)
            assertTrue(after.devices.isEmpty())
            // It links again as a new device, and the sibling still lists it under its slot.
            assertTrue(
                existing.devices.state.value.devices
                    .any { it.slot == after.ownSlot },
            )
            fresh.devices.startLinkAsNewDevice()
            pump()
            assertTrue(
                existing.devices.state.value.prompts
                    .isNotEmpty(),
            )
        }

    @Test
    fun theUnlinkedNoticeAndTheLinkOfferStayDismissedAcrossARestart() =
        runBlocking<Unit> {
            val (_, fresh) = pair()
            fresh.devices.dismissUnlinked()
            fresh.devices.dismissLinkOffer()
            assertTrue(fresh.devices.state.value.unlinkedSeen && fresh.devices.state.value.linkOfferDismissed)
            val restarted = Device(KeyPair(fresh.signer.keyPair.privKey), fresh.dir)
            restarted.peer = fresh.peer
            restarted.manager.restoreAll()
            restarted.devices.start()
            assertTrue(restarted.devices.state.value.unlinkedSeen)
            assertTrue(restarted.devices.state.value.linkOfferDismissed)
            assertEquals(listOf<Byte>(1, 3), DeviceNotices(unlinkedSeen = true, linkOfferDismissed = true).encode().toList())
            assertEquals(DeviceNotices(true, false), DeviceNotices.decode(byteArrayOf(1, 1)))
        }

    @Test
    fun aRemovalNoRelayConfirmedKeepsTheDeviceAndItsSlot() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            val slot = checkNotNull(fresh.devices.state.value.ownSlot)
            existing.relaysUp = false

            assertFalse(existing.devices.removeDevice(slot))
            assertTrue("no KeyPackage deletion went out", existing.ownEvents.isEmpty())
            assertTrue(
                existing.devices.state.value.devices
                    .any { it.slot == slot },
            )

            existing.relaysUp = true
            assertTrue(existing.devices.removeDevice(slot))
            assertFalse(
                existing.devices.state.value.devices
                    .any { it.slot == slot },
            )
        }

    @Test
    fun anUnlinkedDeviceCreatesAChatWithNoOneElseInIt() =
        runBlocking<Unit> {
            // The app's "Create group" with device groups on and no other device linked yet: a
            // founding Add with no invitee and no sibling has nothing to add, and must not throw.
            val (existing, _) = pair()
            assertFalse(existing.devices.state.value.linked)
            val chat = "a1".repeat(32)
            val add = existing.devices.createChat(chat, listOf("wss://relay.invalid"), GroupProfileV1("alone", ""))
            assertTrue("the creator is in the chat", existing.manager.groupManager.isMember(chat))
            assertTrue(add.result.welcomes.isEmpty() && add.missing.isEmpty())
        }

    @Test
    fun aSlowPublishDoesNotHoldTheDeviceLock() =
        runBlocking<Unit> {
            val (existing, _) = linked()
            val gate = CompletableDeferred<Unit>()
            existing.slowRelay = gate
            // A day later: heartbeat and broadcasts are due.
            clock += 24 * 60 * 60
            val tick = launch { existing.devices.tick() }
            withTimeout(5_000) { while (existing.publishesWaiting == 0) delay(10) }
            // Another chat's event meanwhile: handled without waiting for the tick's publishes.
            withTimeout(2_000) { existing.devices.afterIngest("ef".repeat(32)) }
            gate.complete(Unit)
            tick.join()
        }

    /** The slots a kind 5 deletion of this account's KeyPackages names. */
    private fun deletedSlots(events: List<Event>): Set<String> =
        events
            .filter { it.kind == DeletionRequestEvent.KIND }
            .flatMap { e -> e.tags.filter { it.size >= 2 && it[0] == "a" && it[1].startsWith("${KeyPackageEvent.KIND}:") }.map { it[1].substringAfterLast(':') } }
            .toSet()

    @Test
    fun aRemovedDevicesSlotsAreDeletedAgainUntilARelayAcceptsTheDeletion() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            val slot = checkNotNull(fresh.devices.state.value.ownSlot)
            existing.ownEventsAccepted = false
            assertTrue(existing.devices.removeDevice(slot))
            assertTrue("nothing accepted yet", existing.ownEvents.isEmpty())
            // The next pass after the retry backoff sends it again; once accepted it is not sent any more.
            existing.ownEventsAccepted = true
            clock += MarmotDeviceGroupManager.SLOT_DELETION_RETRY_MIN_SECS
            existing.devices.tick()
            val deletion = existing.ownEvents.single { it.kind == DeletionRequestEvent.KIND }
            assertTrue(slot in deletedSlots(listOf(deletion)))
            assertTrue("derived secondary slots go too", deletedSlots(listOf(deletion)).size > 1)
            assertTrue("stamped ahead of the clock", deletion.createdAt > clock)
            existing.devices.tick()
            assertEquals(1, existing.ownEvents.count { it.kind == DeletionRequestEvent.KIND })
        }

    @Test
    fun anUnlinkedDeviceLinksNoMoreAndPublishesNoKeyPackage() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            val slot = checkNotNull(fresh.devices.state.value.ownSlot)
            assertTrue(existing.devices.removeDevice(slot))
            pump()
            assertTrue(fresh.devices.state.value.unlinked)
            assertTrue(fresh.manager.isUnlinkedDevice())
            assertTrue(
                MarmotKeyPackageUpkeep
                    .ensurePublished(
                        fresh.manager,
                        emptySet(),
                        object : MarmotKeyPackageUpkeep.Publisher {
                            override suspend fun publishKeyPackage(
                                event: KeyPackageEvent,
                                relays: Set<NormalizedRelayUrl>,
                            ) = throw AssertionError("an unlinked device publishes no KeyPackage")

                            override suspend fun publishSlotDeletion(
                                deletion: DeletionRequestEvent,
                                relays: Set<NormalizedRelayUrl>,
                            ) = throw AssertionError("an unlinked device publishes nothing")
                        },
                    ).isEmpty(),
            )
            assertTrue(runCatching { fresh.devices.startLinkAsNewDevice() }.isFailure)
            // Signing out an unlinked device leaves nothing and deletes nothing.
            val report = fresh.devices.signOut()
            assertEquals(MarmotDeviceGroupManager.SignOutRoute.UNLINKED, report.route)
            assertTrue(fresh.ownEvents.isEmpty())
        }

    @Test
    fun aCancelAfterARestartEndsThePendingLink() =
        runBlocking<Unit> {
            val (_, fresh) = pair()
            val session = "51".repeat(32)
            // The Confirm went out and the link was recorded; then the process restarted, so no session is held.
            fresh.devices.groups.recordLink(ConfirmedLink(session, "52".repeat(32), "53".repeat(32), "54".repeat(16), "55".repeat(32), "56".repeat(32)), clock)
            assertTrue(
                fresh.devices.groups
                    .trust()
                    .pendingLink != null,
            )
            fresh.devices.onGiftWrap(PairingDelivery.wrap(PairingMessage.Cancel(session, CancelReason.USER), fresh.signer, clock))
            assertEquals(
                null,
                fresh.devices.groups
                    .trust()
                    .pendingLink,
            )
        }

    @Test
    fun signingOutThroughASiblingLeavesTheOtherChatsAndDeletesItsSlots() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            // A chat only this device is in: no sibling can take it out of it, so it leaves it itself.
            val solo = "a7".repeat(32)
            fresh.manager.createCurrentProfileGroup(solo, listOf("wss://relay.invalid"), GroupProfileV1("solo", ""))
            val report = fresh.devices.signOut()
            assertEquals(MarmotDeviceGroupManager.SignOutRoute.THROUGH_SIBLINGS, report.route)
            assertTrue(report.leavingConfirmed)
            assertTrue(solo in report.left)
            assertFalse(fresh.manager.groupManager.isMember(solo))
            assertTrue(report.slotsDeleted)
            assertTrue(checkNotNull(fresh.devices.state.value.ownSlot) in deletedSlots(fresh.ownEvents))
            pump()
            // The sibling removes the leaving device after its random wait of up to 30 s.
            existing.devices.tick()
            clock += MarmotDevices.LEAVING_JITTER_SECS
            existing.devices.tick()
            assertFalse(
                existing.devices.state.value.devices
                    .any { it.slot == fresh.devices.state.value.ownSlot },
            )
        }

    /**
     * Signing out deletes this device's slots before it leaves its chats, and leaves them side by
     * side: a few chats on dead relays, each publish waiting out its timeout, must not use up the
     * caller's bound before the slots go.
     */
    @Test
    fun aSignOutDeletesItsSlotsFirstAndLeavesItsChatsTogether() =
        runBlocking<Unit> {
            val (_, fresh) = linked()
            // Chats with someone else in them, so leaving each publishes a SelfRemove.
            val other = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore(), null, null, MarmotPublisher { _, _ -> true })
            val chats = listOf("b1", "b2", "b3").map { it.repeat(32) }
            chats.forEach { chat ->
                fresh.manager.createCurrentProfileGroup(chat, listOf("wss://relay.invalid"), GroupProfileV1("duo", ""))
                val kp = other.generateKeyPackageEvent(relays = emptyList())
                fresh.manager.addMemberInvites(chat, listOf(MarmotManager.MemberInvite(other.signer.pubKey, Base64.decode(kp.content), kp.id)), emptyList())
            }
            pump()
            val slow = CompletableDeferred<Unit>()
            fresh.slowRelay = slow
            val signingOut = async { fresh.devices.signOut() }
            withTimeout(5_000) { while (fresh.publishesWaiting < chats.size) delay(1) }
            assertTrue("the slots went before any chat was left", checkNotNull(fresh.devices.state.value.ownSlot) in deletedSlots(fresh.ownEvents))
            slow.complete(Unit)
            val report = signingOut.await()
            assertTrue(report.slotsDeleted)
            assertTrue(report.left.containsAll(chats))
        }

    @Test
    fun aSignOutWhoseLeavingCommitNoRelayConfirmedLeavesEveryChat() =
        runBlocking<Unit> {
            val (_, fresh) = linked()
            val solo = "a8".repeat(32)
            fresh.manager.createCurrentProfileGroup(solo, listOf("wss://relay.invalid"), GroupProfileV1("solo", ""))
            fresh.relaysUp = false
            val report = fresh.devices.signOut(leavingWaitMs = 2_000)
            assertFalse(report.leavingConfirmed)
            assertTrue(report.leftToSiblings.isEmpty())
            assertTrue(solo in report.left)
        }

    @Test
    fun aSignOutNoRelayConfirmedSaysSo() =
        runBlocking<Unit> {
            val (_, fresh) = linked()
            fresh.relaysUp = false
            assertFalse(fresh.devices.signOutThroughSiblings())
        }

    @Test
    fun aLinkRequestThatArrivesBeforeStartIsAnsweredOnceStarted() =
        runBlocking<Unit> {
            // The app opens gift wraps while restoreAll still runs, and never sees the wrap again.
            val (existing, fresh) = pair(startExisting = false)
            fresh.devices.startLinkAsNewDevice()
            pump()
            assertTrue(
                existing.devices.state.value.prompts
                    .isEmpty(),
            )

            existing.devices.start()
            pump()

            val prompt =
                existing.devices.state.value.prompts
                    .single()
            assertTrue(prompt.state is DeviceLinkPrompt.State.Comparing)
            assertTrue(fresh.devices.state.value.newDevice is NewDeviceLinkState.Comparing)
        }

    @Test
    fun twoDevicesPairWithTheSameSevenEmojiAndAgreeOnTheRoster() =
        runBlocking<Unit> {
            val (existing, fresh) = pair()

            fresh.devices.startLinkAsNewDevice()
            pump()

            val newSide = fresh.devices.state.value.newDevice as NewDeviceLinkState.Comparing
            val prompt =
                existing.devices.state.value.prompts
                    .single()
            val existingSide = prompt.state as DeviceLinkPrompt.State.Comparing
            assertEquals(7, newSide.code.size)
            assertEquals("both screens show the same code", newSide.code, existingSide.code)
            assertTrue(existingSide.canLink)
            assertEquals(fresh.devices.state.value.ownSlot, prompt.slot)

            fresh.devices.confirmMatch()
            assertEquals(NewDeviceLinkState.WaitingForOtherDevice, fresh.devices.state.value.newDevice)
            existing.devices.approveLink(prompt.sessionId, "phone")
            pump()

            assertEquals(NewDeviceLinkState.Linked, fresh.devices.state.value.newDevice)
            existing.devices.tick()
            pump()
            val a = existing.devices.state.value
            val b = fresh.devices.state.value
            assertTrue(a.linked && b.linked)
            assertEquals(setOf(a.ownSlot, b.ownSlot), a.devices.map { it.slot }.toSet())
            assertEquals(a.devices.map { it.slot }.toSet(), b.devices.map { it.slot }.toSet())
            assertEquals("phone", a.devices.single { it.slot == b.ownSlot }.label)
            assertEquals(
                DeviceGroupTrust.Outcome.MADE,
                existing.devices.groups
                    .trust()
                    .approvals
                    .single()
                    .outcome,
            )

            // The device group is never a chat on either device.
            val deviceGroupId = checkNotNull(fresh.devices.groups.deviceGroupNostrId())
            val list = MarmotGroupList(fresh.signer.pubKey)
            list.isHidden = fresh.devices::isDeviceGroup
            list.getOrCreateGroup(deviceGroupId)
            assertFalse(list.rooms.containsKey(deviceGroupId))
            assertTrue(existing.devices.isDeviceGroup(deviceGroupId))

            // A restart reads the trust record back through the encrypted store.
            val reloaded = checkNotNull(fresh.stores.trust.load())
            assertEquals(deviceGroupId, reloaded.trustedNostrGroupId)
        }

    @Test
    fun codesThatDifferEndTheLinkOnBothDevices() =
        runBlocking<Unit> {
            val (existing, fresh) = pair()
            fresh.devices.startLinkAsNewDevice()
            pump()
            fresh.devices.rejectMatch()
            pump()
            assertEquals(NewDeviceLinkState.Ended(DeviceLinkEndReason.CODES_DIFFER), fresh.devices.state.value.newDevice)
            assertEquals(
                DeviceLinkPrompt.State.Ended(DeviceLinkEndReason.CODES_DIFFER),
                existing.devices.state.value.prompts
                    .single()
                    .state,
            )
            assertFalse(existing.devices.state.value.linked)
            assertFalse(
                fresh.devices.groups
                    .trust()
                    .trustsDeviceGroup,
            )
        }

    @Test
    fun aDeviceDoesNotAnswerItsOwnRequest() =
        runBlocking<Unit> {
            val (_, fresh) = pair()
            fresh.devices.startLinkAsNewDevice()
            // Only the echo reaches the requester: nothing must answer it.
            mailbox.removeAll { it.first !== fresh }
            pump()
            assertEquals(NewDeviceLinkState.WaitingForAnswer, fresh.devices.state.value.newDevice)
            assertTrue(
                fresh.devices.state.value.prompts
                    .isEmpty(),
            )
        }

    @Test
    fun anInvitationAcceptedOnOneDeviceStopsAskingOnTheOtherAndIsKeptEncrypted() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            existing.manager.invitationStore = MarmotInvitationBlobStore(existing.stores.blobs)
            // Another account invites this one: one Welcome per device, both join and both ask.
            val outsider = MarmotManager(NostrSignerInternal(KeyPair()), InMemoryMlsGroupStateStore(), null, null, MarmotPublisher { _, _ -> true })
            val chat = "c9".repeat(32)
            outsider.createCurrentProfileGroup(chat, listOf("wss://relay.invalid"), null)
            val invites =
                listOf(existing, fresh).map { d ->
                    val kp = d.manager.generateKeyPackageEvent(relays = emptyList())
                    MarmotManager.MemberInvite(d.signer.pubKey, Base64.decode(kp.content), kp.id)
                }
            val (_, welcomes) = outsider.addMemberInvites(chat, invites, emptyList())
            existing.receive(welcomes[0].giftWrapEvent)
            fresh.receive(welcomes[1].giftWrapEvent)
            assertTrue(existing.manager.invitation(chat)!!.isPending)
            assertEquals(outsider.signer.pubKey, fresh.manager.invitation(chat)!!.inviter)

            // Accepted on one device: the account's acceptance reaches the other, which stops asking.
            existing.devices.acceptInvitation(chat)
            pump()
            assertEquals(MarmotInvitation.State.ACCEPTED, existing.manager.invitation(chat)!!.state)
            val there = fresh.manager.invitation(chat)!!
            assertEquals(MarmotInvitation.State.ACCEPTED, there.state)
            assertTrue("the other device says where it was accepted", there.acceptedOnOtherDevice)

            // Who invited the account is not written in the clear, and reads back after a restart.
            val onDisk = File(existing.dir, "${EncryptedDeviceGroupBlobs.DIR}/${MarmotInvitationBlobStore.NAME}.bin").readBytes()
            assertFalse(onDisk.toHexString().contains(outsider.signer.pubKey))
            val reopened = MarmotInvitationBlobStore(EncryptedDeviceGroupBlobs(existing.dir.toOkioPath(), SecretEncryption(File(existing.dir, "secret.key")))).load()
            val record = MarmotInvitationState.decode(reopened!!).invitations[chat]!!
            assertEquals(outsider.signer.pubKey, record.inviter)
            assertEquals(MarmotInvitation.State.ACCEPTED, record.state)
        }

    @Test
    fun deviceGroupRecordsAreEncryptedAtRest() =
        runBlocking<Unit> {
            val dir = folder.newFolder()
            val blobs = EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))
            val trust = DeviceGroupTrust("ab".repeat(32), tagSigningSeed = "cd".repeat(32))
            DeviceGroupBlobStores(blobs).trust.save(trust)

            val onDisk = File(dir, "${EncryptedDeviceGroupBlobs.DIR}/${DeviceGroupBlobStores.TRUST}.bin").readBytes()
            val plain = trust.encode()
            assertFalse("the seed is not written in the clear", onDisk.toHexString().contains("cd".repeat(32)))
            assertFalse(onDisk.contentEquals(plain))

            val reopened = DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))).trust.load()
            assertEquals(trust.encode().toList(), reopened?.encode()?.toList())
        }

    @Test
    fun theChatMembershipRecordIsEncryptedAtRestAndReloads() =
        runBlocking<Unit> {
            val dir = folder.newFolder()
            val blobs = EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))
            val record = DeviceGroupMembership(links = listOf(DeviceGroupMembership.Link("ab".repeat(32), "ce".repeat(32), 1_800_000_000)))
            DeviceGroupBlobStores(blobs).membership.save(record)
            val onDisk = File(dir, "${EncryptedDeviceGroupBlobs.DIR}/${DeviceGroupBlobStores.MEMBERSHIP}.bin").readBytes()
            assertFalse("the link is not written in the clear", onDisk.toHexString().contains("ce".repeat(32)))
            val reopened = DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))).membership.load()
            assertEquals(record, reopened)
            // The config a MarmotManager takes uses it.
            assertEquals(record, DeviceGroupBlobStores(blobs).config(emptyList()).membershipStore.load())
        }

    @Test
    fun anUnreadableRecordIsAnErrorNotAMissingOne() =
        runBlocking<Unit> {
            val dir = folder.newFolder()
            val blobs = EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "secret.key")))
            DeviceGroupBlobStores(blobs).trust.save(DeviceGroupTrust("ab".repeat(32)))
            // Another key: the record is there but cannot be read.
            val otherKey = EncryptedDeviceGroupBlobs(dir.toOkioPath(), SecretEncryption(File(dir, "other.key")))
            val failure = runCatching { DeviceGroupBlobStores(otherKey).trust.load() }
            assertTrue("a record that does not decrypt must not read as absent", failure.isFailure)
            assertEquals(null, DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(folder.newFolder().toOkioPath(), SecretEncryption(File(dir, "secret.key")))).trust.load())
        }

    /**
     * The device group's outbox is published and acknowledged, never drained: what no relay accepts
     * stays in the encrypted store and goes out on a later pass, and a pass that runs while the
     * outbox publishes does not send it twice.
     */
    @Test
    fun outboxEventsStayQueuedUntilARelayAcceptsThem() =
        runBlocking<Unit> {
            val (existing, fresh) = linked()
            existing.devices.tick()
            fresh.devices.tick()
            pump()
            val chat = "c8".repeat(32)
            existing.devices.createChat(chat, listOf("wss://relay.invalid"), null)
            pump()
            existing.devices.changeSetting(chat, MarmotChatSetting.PIN, true)
            pump()

            // A rewound device group owes its small state again: marmot-kmp queues it on the outbox.
            existing.groupEventsAccepted = false
            val deviceGroup = checkNotNull(existing.devices.groups.deviceGroupNostrId())
            existing.devices.groups.onDeviceGroupRewound(deviceGroup)
            val owed =
                existing.devices.groups
                    .peekOutbox()
                    .map { it.signedEvent.id }
            assertTrue("the rewind queued the pin again", owed.isNotEmpty())

            existing.devices.tick()
            // The tick may owe more (a KeyPackage request no relay took stays queued too).
            assertTrue(
                "no relay accepted them: still queued",
                existing.devices.groups
                    .peekOutbox()
                    .map { it.signedEvent.id }
                    .containsAll(owed),
            )
            val stored = DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(existing.dir.toOkioPath(), SecretEncryption(File(existing.dir, "secret.key")))).outbox.load()
            assertTrue(
                "and kept in the encrypted store for a restart",
                stored
                    ?.events
                    .orEmpty()
                    .map { it.signedEvent.id }
                    .containsAll(owed),
            )
            // The outbox keeps entries one by one ([DeviceGroupOutboxBlobStore]): none of its files holds them in the clear.
            val onDisk = File(existing.dir, EncryptedDeviceGroupBlobs.DIR).listFiles().orEmpty().filter { it.name.startsWith(DeviceGroupBlobStores.OUTBOX) }
            assertTrue(onDisk.isNotEmpty())
            onDisk.forEach { assertFalse("the signed events are not written in the clear", it.readBytes().toHexString().contains(owed.first()) || it.readBytes().decodeToString().contains(owed.first())) }

            // A relay is back, but slow: a tick and an ingest overlap while the outbox publishes.
            existing.groupEventsAccepted = true
            val slow = CompletableDeferred<Unit>()
            existing.slowRelay = slow
            val ticking = launch { existing.devices.tick() }
            withTimeout(5_000) { while (existing.publishesWaiting == 0) delay(1) }
            existing.devices.afterIngest(deviceGroup)
            slow.complete(Unit)
            ticking.join()
            existing.slowRelay = null

            assertEquals("each owed event went out once", owed, existing.groupEventsPublished.filter { it in owed })
            assertTrue(
                "accepted events are acknowledged",
                existing.devices.groups
                    .peekOutbox()
                    .isEmpty(),
            )
            val after = DeviceGroupBlobStores(EncryptedDeviceGroupBlobs(existing.dir.toOkioPath(), SecretEncryption(File(existing.dir, "secret.key")))).outbox.load()
            assertTrue("and gone from the store", after?.events.orEmpty().isEmpty())
            pump()
            assertTrue(
                fresh.chatSettings.state.value
                    .isPinned(chat),
            )
        }

    /** A work record that cannot be read shows on the devices screen, and the user can start it over. */
    @Test
    fun anUnreadableWorkRecordIsShownAndCanBeCleared() =
        runBlocking<Unit> {
            val keys = KeyPair()
            val device = Device(keys, folder.newFolder())
            device.peer = Device(keys, folder.newFolder())
            // Encrypted and readable, but not a device-group work record marmot-kmp can decode.
            device.stores.blobs.save(DeviceGroupBlobStores.WORK, byteArrayOf(0x7f, 0x01, 0x02))
            device.manager.restoreAll()
            device.devices.start()
            assertTrue(device.devices.state.value.workUnreadable)
            assertTrue(device.devices.groups.isWorkLoadFailed)

            assertTrue(device.devices.clearUnreadableWork())
            assertFalse(device.devices.state.value.workUnreadable)
            assertFalse(device.devices.groups.isWorkLoadFailed)
            assertEquals(
                DeviceGroupWork().encode().toList(),
                device.stores.work
                    .load()
                    ?.encode()
                    ?.toList(),
            )
        }

    private fun ByteArray.toHexString() = joinToString("") { "%02x".format(it) }
}

/** A [Random] whose every draw is 0: the sign-in schedule's shortest waits. */
private object NoJitter : Random() {
    override fun nextBits(bitCount: Int): Int = 0
}
