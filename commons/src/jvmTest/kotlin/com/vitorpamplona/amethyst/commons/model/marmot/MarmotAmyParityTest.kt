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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.marmot.EncryptedKeyPackageBundleStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedMlsGroupStateStore
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.BroadcastRelaySource
import com.vitorpamplona.amethyst.commons.model.MarmotCustomEmojiAttacher
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotEmojiMediaPort
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The Marmot choices the app (`AccountMarmotActions`) and amy (`marmot key-package publish`,
 * `marmot group create|add|reset`) now make through the same commons functions: where a Welcome
 * goes, which suite a new chat starts on, and what KeyPackage upkeep publishes.
 */
class MarmotAmyParityTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val me = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000008".hexToByteArray()))

    private fun relay(name: String): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull("wss://$name.example.com")!!

    private val myOutbox = setOf(relay("my-outbox"))
    private val bobRead = relay("bob-read")
    private val bobDm = relay("bob-dm")
    private val bobSeen = relay("bob-seen")

    private fun planner(cache: EventCache): BroadcastRelayPlanner {
        val myUser = cache.getOrCreateUser(me.pubKey)
        return BroadcastRelayPlanner(
            cache,
            object : BroadcastRelaySource {
                override fun userProfile() = myUser

                override fun notificationRelays() = setOf(relay("my-inbox"))

                override fun broadcastRelays() = emptySet<NormalizedRelayUrl>()

                override fun outboxRelays() = myOutbox

                override fun personalOutboxRelays() = myOutbox

                override fun everywhereRelays() = emptySet<NormalizedRelayUrl>()
            },
        )
    }

    private suspend fun welcomeTo(recipient: NostrSignerInternal) = WelcomeDelivery(GiftWrapEvent.create(me.sign(TextNoteEvent.build("welcome")), recipient.pubKey), recipient.pubKey, 444)

    private suspend fun welcomeRelays(cache: EventCache): Set<NormalizedRelayUrl> {
        val planner = planner(cache)
        return MarmotWelcomeRelays.choose(welcomeTo(bob), planner::computeRelayListToBroadcast, cache, myOutbox)
    }

    @Test
    fun aWelcomeGoesToTheInviteesDmInboxAndOurOutbox() =
        runTest {
            val cache = EventCache()
            cache.justConsume(AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(bobRead, AdvertisedRelayType.READ)), bob), null, true)
            cache.justConsume(DmRelayListEvent.create(listOf(bobDm), bob), null, true)
            assertEquals(setOf(bobDm) + myOutbox, welcomeRelays(cache))
        }

    @Test
    fun withoutADmInboxAWelcomeGoesToTheInviteesNip65Read() =
        runTest {
            val cache = EventCache()
            cache.justConsume(AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(bobRead, AdvertisedRelayType.READ)), bob), null, true)
            assertEquals(setOf(bobRead) + myOutbox, welcomeRelays(cache))
        }

    @Test
    fun anInviteeWhoAdvertisedNothingGetsItWhereTheyWereSeenNotOnAPublicDefaultSet() =
        runTest {
            val cache = EventCache()
            assertEquals(myOutbox, welcomeRelays(cache))
            cache.relayHints.addKey(bob.pubKey, bobSeen)
            assertEquals(setOf(bobSeen) + myOutbox, welcomeRelays(cache))
        }

    @Test
    fun aNewChatStartsOnTheSuiteTheAppPicks() {
        val all = MarmotCiphersuites.DEFAULT
        // amy and the app: alone (no device groups, none linked, or disappearing messages) on 0x0001.
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.foundingForNewChat(all, deviceGroupsOn = false, devicesLinked = false, retention = false))
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.foundingForNewChat(all, deviceGroupsOn = true, devicesLinked = false, retention = false))
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.foundingForNewChat(all, deviceGroupsOn = true, devicesLinked = true, retention = true))
        // With linked devices in it, on the strongest suite: 0x0020.
        assertEquals(MlsCiphersuite.PQ, MarmotCiphersuites.foundingForNewChat(all, deviceGroupsOn = true, devicesLinked = true, retention = false))
        assertEquals(MlsCiphersuite.DEFAULT, MarmotCiphersuites.foundingForNewChat(MarmotCiphersuites.CLASSICAL_ONLY, deviceGroupsOn = true, devicesLinked = true, retention = false))
    }

    /** Records what upkeep asked to publish, confirming each KeyPackage as a relay would. */
    private class Recorder(
        val manager: MarmotManager,
    ) : MarmotKeyPackageUpkeep.Publisher {
        val keyPackages = mutableListOf<KeyPackageEvent>()
        val deletions = mutableListOf<DeletionRequestEvent>()

        override suspend fun publishKeyPackage(
            event: KeyPackageEvent,
            relays: Set<NormalizedRelayUrl>,
        ) {
            keyPackages.add(event)
            manager.confirmKeyPackagePublished(event)
        }

        override suspend fun publishSlotDeletion(
            deletion: DeletionRequestEvent,
            relays: Set<NormalizedRelayUrl>,
        ): Boolean {
            deletions.add(deletion)
            return true
        }
    }

    private fun manager(dir: File) =
        MarmotManager(
            me,
            EncryptedMlsGroupStateStore(dir.toOkioPath(), SecretEncryption(File(folder.root, "secret.key"))),
            null,
            EncryptedKeyPackageBundleStore(dir.toOkioPath(), SecretEncryption(File(folder.root, "secret.key"))),
            publisher = MarmotPublisher { _, _ -> true },
        ).also { it.supportedCiphersuites = MarmotCiphersuites.DEFAULT }

    @Test
    fun upkeepPublishesOneKeyPackagePerSuiteOnceAndNothingWhileCurrent() =
        runTest {
            val manager = manager(folder.newFolder("a"))
            val first = Recorder(manager)
            MarmotKeyPackageUpkeep.ensurePublished(manager, myOutbox, first)
            assertEquals("primary first, then the 0x0020 slot", listOf("0x0001", "0x0020"), first.keyPackages.map { it.mlsCiphersuite() })

            val again = Recorder(manager)
            MarmotKeyPackageUpkeep.ensurePublished(manager, myOutbox, again)
            assertTrue("current KeyPackages are left alone", again.keyPackages.isEmpty())
            assertTrue(again.deletions.isEmpty())
        }

    @Test
    fun turningThePostQuantumSuiteOffDeletesItsSlotThenReplacesThePrimary() =
        runTest {
            val manager = manager(folder.newFolder("b"))
            MarmotKeyPackageUpkeep.ensurePublished(manager, myOutbox, Recorder(manager))

            MarmotPostQuantumSuite.apply(manager, false)
            val off = Recorder(manager)
            MarmotKeyPackageUpkeep.ensurePublished(manager, myOutbox, off)
            assertNotNull("the 0x0020 slot is deleted", off.deletions.singleOrNull())
            assertEquals("the primary no longer lists 0x0020", listOf("0x0001"), off.keyPackages.map { it.mlsCiphersuite() })
        }

    @Test
    fun resettingAGroupDropsItRunsTheHookAndKeepsAKeyPackageOut() =
        runTest {
            val manager = manager(folder.newFolder("c"))
            val gid = "a".repeat(64)
            manager.createCurrentProfileGroup(nostrGroupId = gid, relays = myOutbox.map { it.url }, profile = null)
            assertTrue(manager.isMember(gid))

            var hookRan = false
            val recorder = Recorder(manager)
            MarmotKeyPackageUpkeep.resetOutOfSyncGroup(manager, gid, { myOutbox }, recorder) { hookRan = true }

            assertTrue(hookRan)
            assertTrue("the group is gone from this device", !manager.isMember(gid))
            assertEquals("no KeyPackage was out yet, so a fresh one per suite is", 2, recorder.keyPackages.size)
        }

    @Test
    fun aCustomEmojiIsAttachedEncryptedAndTheMessagePinnedToItsEpoch() =
        runTest {
            val manager = manager(folder.newFolder("d"))
            val gid = "b".repeat(64)
            manager.createCurrentProfileGroup(nostrGroupId = gid, relays = myOutbox.map { it.url }, profile = null)
            val uploads = mutableListOf<ByteArray>()
            val port =
                object : MarmotEmojiMediaPort {
                    override suspend fun download(url: String) = MarmotEmojiMediaPort.Image(byteArrayOf(1, 2, 3, 4), "image/png")

                    override suspend fun uploadCiphertext(ciphertext: ByteArray): String {
                        uploads.add(ciphertext)
                        return "https://blossom.example.com/${uploads.size}"
                    }
                }
            // One attacher per front end, the same class: the app's AccountMarmotActions.customEmoji, amy's MarmotSendSupport.
            val attacher = MarmotCustomEmojiAttacher({ manager }, { port }, me.pubKey)
            val rumor = manager.buildTextRumor("hi :dog:")
            val pinned = attacher.attach(gid, rumor, listOf(EmojiUrlTag("dog", "https://pack.example.com/dog.png")))

            assertEquals(manager.groupEpoch(gid), pinned.epoch)
            val emoji = pinned.rumor.tags.single { it[0] == "emoji" }
            assertEquals(listOf("emoji", "dog", "https://blossom.example.com/1"), emoji.toList())
            assertEquals(1, pinned.rumor.tags.count { it[0] == "imeta" })
            assertEquals("ciphertext only: the picture is never uploaded in the clear", 1, uploads.size)
            assertTrue(!uploads[0].contentEquals(byteArrayOf(1, 2, 3, 4)))

            // A second message in the same epoch reuses the upload.
            attacher.attach(gid, manager.buildTextRumor(":dog: again"), listOf(EmojiUrlTag("dog", "https://pack.example.com/dog.png")))
            assertEquals(1, uploads.size)
        }
}
