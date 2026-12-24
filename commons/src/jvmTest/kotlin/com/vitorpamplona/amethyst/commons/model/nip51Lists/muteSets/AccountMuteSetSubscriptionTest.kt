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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The account's subscription edits send only the subscription list, and creating a set with
 * "Hide these for me too" is two writes: the set, then the subscription. A subscribed set's words
 * then hide what the account's own hidden words hide.
 */
class AccountMuteSetSubscriptionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // LocalCache is global and holds notes weakly: a fresh key per test keeps tests apart, and these
    // keep the notes the test reads alive.
    private val keyPair = KeyPair()
    private val pins = mutableListOf<Note>()

    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")
    private val someoneElsesSet = MuteSetEvent.createAddress(KeyPair().pubKey.toHexKey(), "spam")

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun account(
        signer: NostrSigner = NostrSignerInternal(keyPair),
        settings: AccountSettings = AccountSettings(keyPair),
    ) = testAccount(settings, signer, client, scope)

    private fun consume(
        event: Event,
        address: Address,
    ) {
        pins.add(LocalCache.getOrCreateAddressableNote(address))
        assertTrue(LocalCache.justConsume(event, null, true))
    }

    private fun stored(address: Address) = LocalCache.getAddressableNoteIfExists(address)?.event

    private suspend fun AccountSettings.awaitOwnedSets(predicate: (List<MuteSetEvent>) -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(30_000) {
                while (!predicate(backupOwnedMuteSets)) delay(10)
            }
        }

    /** What reached the relays, among the kinds these edits could touch. */
    private fun publishedListKinds() = client.published.map { it.kind }.filter { it in setOf(MuteListEvent.KIND, MuteSetEvent.KIND, SubscribedMuteSetsListEvent.KIND) }

    @Test
    fun subscribingAndUnsubscribingLeaveTheMuteListAlone() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val muteList = MuteListEvent.create(WordTag("own-word"), isPrivate = true, signer = signer)
            consume(muteList, MuteListEvent.createAddress(signer.pubKey))
            val account = account(signer)

            val subscribed = assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(someoneElsesSet, hint)).event
            assertEquals(listOf(someoneElsesSet), subscribed.privateSubscribedMuteSets(signer)!!.map { it.address })
            assertEquals(subscribed.id, stored(subscribed.address())?.id, "sending consumes the new version")

            assertIs<MuteSetSubscriptionResult.Signed>(account.unsubscribeFromMuteSet(someoneElsesSet))

            assertEquals(muteList.id, stored(muteList.address())?.id)
            assertEquals(listOf(SubscribedMuteSetsListEvent.KIND, SubscribedMuteSetsListEvent.KIND), publishedListKinds())
        }

    @Test
    fun creatingASetAndSubscribingToItSendsBoth() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val account = account(signer)

            val created = assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))

            assertTrue(created.subscribed)
            val list = assertIs<MuteSetSubscriptionResult.Signed>(created.subscription).event
            assertEquals(listOf(created.set.address()), list.privateSubscribedMuteSets(signer)!!.map { it.address })
            assertEquals(created.set.id, stored(created.set.address())?.id)
            assertEquals(listOf(MuteSetEvent.KIND, SubscribedMuteSetsListEvent.KIND), publishedListKinds())
        }

    @Test
    fun whenTheSignerRefusesTheSubscriptionTheSetStaysPublished() =
        runTest {
            val inner = NostrSignerInternal(keyPair)
            val earlierList = SubscribedMuteSetsListEvent.create(AddressBookmark(someoneElsesSet), isPrivate = true, signer = inner)
            consume(earlierList, SubscribedMuteSetsListEvent.createAddress(inner.pubKey))
            val refusing = RefusingSigner(inner, refuseDecrypt = true)
            val account = account(refusing)

            val created = assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))

            assertEquals(false, created.subscribed)
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(assertIs<MuteSetSubscriptionResult.Failed>(created.subscription).cause)
            assertEquals(created.set.id, stored(created.set.address())?.id, "the set is not withdrawn")
            assertEquals(earlierList.id, stored(earlierList.address())?.id, "the subscription list is unchanged")
            assertEquals(listOf(MuteSetEvent.KIND), publishedListKinds())
        }

    /** A cold start with only the saved copy: the set is Remembered, and its words hide posts. */
    @Test
    fun aRememberedSetsWordsReachTheHiddenWords() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val curator = NostrSignerInternal(KeyPair())
            val set = curator.sign(MuteSetEvent.build("Spam", null, listOf("hwl-remembered-word"), dTag = "remembered"))
            val settings = AccountSettings(keyPair)
            settings.updateSubscribedMuteSetsListTo(SubscribedMuteSetsListEvent.create(AddressBookmark(set.address(), hint), isPrivate = true, signer = signer))
            settings.updateSubscribedMuteSetsTo(listOf(set))

            val account = account(signer, settings)
            pins.add(LocalCache.getOrCreateAddressableNote(set.address()))

            withContext(Dispatchers.Default) {
                withTimeout(30_000) {
                    assertEquals(
                        SubscribedMuteSet.State.Remembered,
                        account.subscribedMuteSets.flow
                            .first { it.singleOrNull()?.state == SubscribedMuteSet.State.Remembered }
                            .single()
                            .state,
                    )
                    account.hiddenUsers.flow.first { "hwl-remembered-word" in it.listWords }
                }
            }
        }

    private suspend fun threeEntryListOnTheRelays(signer: NostrSigner) = threeEntryList(signer).also { client.relays = listOf(it) }

    /** A new device: no list in the cache or the saved copy, and the account's relays hold one. */
    @Test
    fun aSubscribeOnANewDeviceBuildsOnTheListTheRelaysHold() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val onTheRelays = threeEntryListOnTheRelays(signer)
            val account = account(signer)

            val list = assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(someoneElsesSet, hint)).event

            assertEquals(onTheRelays.privateSubscribedMuteSets(signer)!!.map { it.address } + someoneElsesSet, list.privateSubscribedMuteSets(signer)!!.map { it.address })
            assertEquals(listOf(SubscribedMuteSetsListEvent.KIND), publishedListKinds())
        }

    @Test
    fun creatingASetOnANewDeviceAddsItToTheListTheRelaysHold() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val onTheRelays = threeEntryListOnTheRelays(signer)
            val account = account(signer)

            val created = assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))

            val list = assertIs<MuteSetSubscriptionResult.Signed>(created.subscription).event
            assertEquals(onTheRelays.privateSubscribedMuteSets(signer)!!.map { it.address } + created.set.address(), list.privateSubscribedMuteSets(signer)!!.map { it.address })
            assertEquals(listOf(MuteSetEvent.KIND, SubscribedMuteSetsListEvent.KIND), publishedListKinds())
        }

    /** A new device with no relay reachable: the set goes out, the subscription list does not, and the user is told why. */
    @Test
    fun withNoRelayAnsweringANewDeviceSendsNoSubscriptionList() =
        runTest {
            client.relays = null
            val account = account()

            val created = assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))
            assertFalse(created.subscribed)
            val failure = assertIs<MuteSetSubscriptionResult.Failed>(created.subscription)
            assertEquals(MuteSetSubscriptionNotice.ListNotLoaded, assertIs<UserNoticeException>(failure.cause).notice)

            assertIs<MuteSetSubscriptionResult.Failed>(account.subscribeToMuteSet(someoneElsesSet, hint))
            assertIs<MuteSetSubscriptionResult.Failed>(account.unsubscribeFromMuteSet(someoneElsesSet))
            assertEquals(listOf(MuteSetEvent.KIND), publishedListKinds(), "the set only")
            assertTrue(lookedUp(AdvertisedRelayListEvent.KIND), "the relay list was looked for, and nobody answered")
        }

    private val realOutbox = RelayUrlNormalizer.normalize("wss://outbox.example.com")

    /** The account's relay list, naming [realOutbox] only. */
    private suspend fun relayListNamingTheRealOutbox(signer: NostrSigner) =
        AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(realOutbox, AdvertisedRelayType.BOTH)), signer).also {
            pins.add(LocalCache.getOrCreateAddressableNote(it.address()))
        }

    private suspend fun threeEntryList(signer: NostrSigner): SubscribedMuteSetsListEvent {
        val curator = KeyPair().pubKey.toHexKey()
        return SubscribedMuteSetsListEvent.create(privateMuteSets = listOf("a", "b", "c").map { AddressBookmark(MuteSetEvent.createAddress(curator, it)) }, signer = signer, createdAt = 1_000).also {
            pins.add(LocalCache.getOrCreateAddressableNote(it.address()))
        }
    }

    /**
     * Whether the account asked any relay for its own event of [kind], one version, as the write
     * guards do. Read from a copy: the client's thread adds to the list while the test reads it.
     */
    private fun lookedUp(
        kind: Int,
        relay: NormalizedRelayUrl? = null,
    ) = synchronized(client.asked) { client.asked.toList() }.any { (asked, filter) -> (relay == null || asked == relay) && filter.kinds == listOf(kind) && filter.authors == listOf(keyPair.pubKey.toHexKey()) && filter.limit == 1 }

    /**
     * A new device, its relay list not loaded: the default relays hold the relay list and no
     * subscription list, the relay the account writes to holds the real one. The edit builds on
     * that one, and nothing was signed before it was read.
     */
    @Test
    fun withTheRelayListUnknownTheLookupAsksTheRelaysTheAccountWritesTo() =
        runTest {
            val inner = NostrSignerInternal(keyPair)
            val counting = RefusingSigner(inner)
            val onTheOutbox = threeEntryList(inner)
            client.relays = listOf(relayListNamingTheRealOutbox(inner))
            client.heldBy[realOutbox] = listOf(onTheOutbox)
            val account = account(counting)

            val list = assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(someoneElsesSet, hint)).event

            assertEquals(onTheOutbox.privateSubscribedMuteSets(inner)!!.map { it.address } + someoneElsesSet, list.privateSubscribedMuteSets(inner)!!.map { it.address })
            assertEquals(1, counting.signed, "one signature: the list built on the real one")
            assertTrue(lookedUp(AdvertisedRelayListEvent.KIND), "the relay list was looked for first")
            assertTrue(lookedUp(SubscribedMuteSetsListEvent.KIND, realOutbox))
            assertEquals(listOf(SubscribedMuteSetsListEvent.KIND), publishedListKinds())
        }

    /** A key with no relay list anywhere, and no subscription list: the defaults are its outbox, and a new list is right. */
    @Test
    fun withNoRelayListAnywhereASubscribeStartsANewList() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val account = account(signer)

            val list = assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(someoneElsesSet, hint)).event

            assertEquals(listOf(someoneElsesSet), list.privateSubscribedMuteSets(signer)!!.map { it.address })
            assertTrue(lookedUp(AdvertisedRelayListEvent.KIND))
            assertTrue(lookedUp(SubscribedMuteSetsListEvent.KIND))
        }

    /** The relay list known: the subscription list is looked for on its relays, and the relay list is not asked for again. */
    @Test
    fun withTheRelayListKnownOnlyTheSubscriptionListIsLookedFor() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            consume(relayListNamingTheRealOutbox(signer), AdvertisedRelayListEvent.createAddress(keyPair.pubKey.toHexKey()))
            val onTheOutbox = threeEntryList(signer)
            client.heldBy[realOutbox] = listOf(onTheOutbox)
            val account = account(signer)

            val list = assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(someoneElsesSet, hint)).event

            assertEquals(4, list.privateSubscribedMuteSets(signer)!!.size)
            assertFalse(lookedUp(AdvertisedRelayListEvent.KIND), "no extra lookup")
            assertTrue(lookedUp(SubscribedMuteSetsListEvent.KIND, realOutbox))
        }

    /** A cold start with only the saved copy of the account's own set: it is listed, and an edit builds on it. */
    @Test
    fun anOwnSetSavedOnTheDeviceIsListedAndEditableAtAColdStart() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val set = signer.sign(MuteSetEvent.build("Mine", null, listOf("hwl-own-set-word"), dTag = "mine"))
            val settings = AccountSettings(keyPair)
            settings.updateOwnedMuteSetsTo(listOf(set))

            val account = account(signer, settings)
            pins.add(LocalCache.getOrCreateAddressableNote(set.address()))

            assertEquals(
                listOf(set.address()),
                account.ownedMuteSets.flow
                    .awaitValue { it.isNotEmpty() }
                    .map { it.address },
            )
            val edited = assertIs<MuteSetEditResult.Signed<MuteSetEvent>>(account.addWordToMuteSet("mine", "hwl-second-word")).event
            assertEquals(listOf("hwl-own-set-word", "hwl-second-word"), edited.words())
            assertEquals(listOf(MuteSetEvent.KIND), publishedListKinds())
            settings.awaitOwnedSets { it.map { saved -> saved.id } == listOf(edited.id) }
        }

    /** Owned and subscribed at once: both saved copies restore the same event, and it shows once in each place. */
    @Test
    fun aSetBothOwnedAndSubscribedIsRestoredOnce() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val set = signer.sign(MuteSetEvent.build("Mine", null, listOf("hwl-both-word"), dTag = "both"))
            val settings = AccountSettings(keyPair)
            settings.updateOwnedMuteSetsTo(listOf(set))
            settings.updateSubscribedMuteSetsListTo(SubscribedMuteSetsListEvent.create(AddressBookmark(set.address(), hint), isPrivate = true, signer = signer))
            settings.updateSubscribedMuteSetsTo(listOf(set))

            val account = account(signer, settings)
            pins.add(LocalCache.getOrCreateAddressableNote(set.address()))

            assertEquals(
                listOf(set.address()),
                account.ownedMuteSets.flow
                    .awaitValue { it.isNotEmpty() }
                    .map { it.address },
            )
            val row =
                account.subscribedMuteSets.flow
                    .awaitValue { it.singleOrNull()?.state == SubscribedMuteSet.State.Remembered }
                    .single()
            assertEquals(set.address(), row.address)
            account.hiddenUsers.flow.awaitValue { "hwl-both-word" in it.listWords }
            assertEquals(set.id, stored(set.address())?.id)
            assertEquals(listOf(set.id), settings.backupOwnedMuteSets.map { it.id })
            assertEquals(listOf(set.id), settings.backupSubscribedMuteSets.map { it.id })
        }

    @Test
    fun aBlankTitleCreatesNothing() =
        runTest {
            val account = account()

            assertEquals(MuteSetCreation.NotCreated(MuteSetEditResult.BlankTitle), account.createMuteSetAndSubscribe("  ", null))
            assertEquals(emptyList(), publishedListKinds())
        }

    @Test
    fun aSubscribedWordHidesADecryptedDm() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val account = account(signer)
            assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))

            // The subscription resolves on other dispatchers: wait for it in real time.
            val hidden = withContext(Dispatchers.Default) { withTimeout(30_000) { account.hiddenUsers.flow.first { "airdrop" in it.listWords } } }
            assertEquals(emptySet(), hidden.hiddenWords, "the set's words are not the account's own")

            val sender = NostrSignerInternal(KeyPair())
            val spam = EncryptedDmEvent.create(PTag(signer.pubKey), "Claim your AIRDROP now", replyingTo = null, signer = sender)
            val clean = EncryptedDmEvent.create(PTag(signer.pubKey), "Lunch tomorrow?", replyingTo = null, signer = sender)
            account.privateDMDecryptionCache.decryptDM(spam)
            account.privateDMDecryptionCache.decryptDM(clean)

            assertTrue(account.isDecryptedContentHidden(spam))
            assertFalse(account.isDecryptedContentHidden(clean))
        }

    @Test
    fun noWordsHideNoDecryptedDm() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val account = account(signer)
            val spam = EncryptedDmEvent.create(PTag(signer.pubKey), "Claim your AIRDROP now", replyingTo = null, signer = NostrSignerInternal(KeyPair()))
            account.privateDMDecryptionCache.decryptDM(spam)

            assertTrue(account.hiddenUsers.flow.value.hiddenWordsMatcher.isEmpty)
            assertFalse(account.isDecryptedContentHidden(spam))
        }
}
