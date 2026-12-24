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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MuteSetActionsTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    private fun <T : Event> MuteSetEditResult<T>.signed(): T = assertIs<MuteSetEditResult.Signed<T>>(this).event

    private fun MuteSetSubscriptionResult.signed(): SubscribedMuteSetsListEvent = assertIs<MuteSetSubscriptionResult.Signed>(this).event

    private suspend fun aliceSet(
        words: List<String> = emptyList(),
        dTag: String = "spam",
    ) = MuteSetActions.create(alice, "Spam", "Giveaways", words, dTag).signed()

    /** [count] words, each long enough for the rules: "word-a-0", "word-a-1", … */
    private fun words(
        count: Int,
        prefix: String,
    ) = List(count) { "word-$prefix-$it" }

    @Test
    fun createCleansTheTitleAndWordsAndKeepsTheDTag() =
        runTest {
            val set = MuteSetActions.create(alice, "  Spam  ", " Giveaways ", listOf(" Airdrop ", "ab", "airdrop", "Free BTC"), dTag = "spam").signed()

            assertEquals("spam", set.dTag())
            assertEquals("Spam", set.title())
            assertEquals("Giveaways", set.description())
            assertEquals(listOf("airdrop", "free btc"), set.words())
        }

    @Test
    fun createWithABlankTitleSignsNothing() =
        runTest {
            assertSame(MuteSetEditResult.BlankTitle, MuteSetActions.create(alice, "   ", "About", listOf("airdrop")))
        }

    @Test
    fun renameToTheSameValuesSignsNothing() =
        runTest {
            val set = aliceSet()

            assertSame(MuteSetEditResult.Unchanged, MuteSetActions.rename(alice, set, " Spam ", "Giveaways"))
            assertSame(MuteSetEditResult.BlankTitle, MuteSetActions.rename(alice, set, " ", null))
        }

    @Test
    fun renameWithABlankDescriptionRemovesIt() =
        runTest {
            val set = aliceSet()

            val renamed = MuteSetActions.rename(alice, set, "Scams", "  ").signed()

            assertEquals("Scams", renamed.title())
            assertNull(renamed.description())
            assertTrue(renamed.createdAt > set.createdAt)
        }

    @Test
    fun addWordRefusesEachWayTheRulesDo() =
        runTest {
            val set = aliceSet(listOf("airdrop"))
            val full = aliceSet(words(MuteSetWordRules.MAX_WORDS_PER_SET, "w"), dTag = "full")

            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.TooShort), MuteSetActions.addWord(alice, set, " ab "))
            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.AlreadyThere), MuteSetActions.addWord(alice, set, "AIRDROP"))
            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.ListFull), MuteSetActions.addWord(alice, full, "another"))
            assertEquals(listOf("airdrop", "free btc"), MuteSetActions.addWord(alice, set, " Free BTC ").signed().words())
        }

    @Test
    fun addWordsSignsOneVersionAndReportsEachRefusal() =
        runTest {
            val set = aliceSet(listOf("airdrop"))

            val result = MuteSetActions.addWords(alice, set, listOf("Giveaway", "ab", "airdrop", "giveaway", "claim now"))

            assertEquals(listOf("giveaway", "claim now"), result.added)
            assertEquals(listOf("ab" to MuteSetWordCheck.TooShort, "airdrop" to MuteSetWordCheck.AlreadyThere, "giveaway" to MuteSetWordCheck.AlreadyThere), result.refused)
            assertEquals(listOf("airdrop", "giveaway", "claim now"), assertNotNull(result.event).words())
            assertEquals("Spam", result.event.title())
        }

    @Test
    fun addWordsFillsTheSetPartWay() =
        runTest {
            val set = aliceSet(words(MuteSetWordRules.MAX_WORDS_PER_SET - 1, "w"))

            val result = MuteSetActions.addWords(alice, set, listOf("last", "over"))

            assertEquals(listOf("last"), result.added)
            assertEquals(listOf("over" to MuteSetWordCheck.ListFull), result.refused)
            assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, assertNotNull(result.event).words().size)
        }

    @Test
    fun addWordsWithEveryWordRefusedSignsNothing() =
        runTest {
            val result = MuteSetActions.addWords(alice, aliceSet(listOf("airdrop")), listOf("airdrop", "x"))

            assertNull(result.event)
            assertTrue(result.added.isEmpty())
            assertEquals(2, result.refused.size)
        }

    @Test
    fun removeAWordTheSetDoesNotHoldSignsNothing() =
        runTest {
            val set = aliceSet(listOf("airdrop"))

            assertSame(MuteSetEditResult.Unchanged, MuteSetActions.removeWord(alice, set, "giveaway"))
            assertEquals(emptyList(), MuteSetActions.removeWord(alice, set, "airdrop").signed().words())
        }

    @Test
    fun removeWordsMatchesExactlyAndReportsTheMissingOnes() =
        runTest {
            val set = bob.sign(MuteSetEvent.build("Set", null, listOf("Airdrop", "giveaway", "claim"), dTag = "x", createdAt = 1_000))

            val result = MuteSetActions.removeWords(bob, set, listOf("Airdrop", "claim", "airdrop", "nothing"))

            assertEquals(listOf("Airdrop", "claim"), result.removed)
            assertEquals(listOf("airdrop", "nothing"), result.missing)
            assertEquals(listOf("giveaway"), assertNotNull(result.event).words())
            assertNull(MuteSetActions.removeWords(bob, set, listOf("nothing")).event)
        }

    @Test
    fun deleteNamesTheAddressAndTheVersion() =
        runTest {
            val set = aliceSet()

            val deletion = MuteSetActions.delete(alice, set)

            assertTrue(deletion.deleteAddressesWithKind(MuteSetEvent.KIND))
            assertTrue(deletion.deletesAnyEventIn(setOf(set.id)))
        }

    @Test
    fun subscribeWithNoListStartsAPrivateOne() =
        runTest {
            val address = MuteSetEvent.createAddress(bob.pubKey, "spam")
            val hint = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")

            val list = MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, address, hint).signed()

            assertTrue(list.publicSubscribedMuteSets().isEmpty())
            val entry = assertNotNull(list.privateSubscribedMuteSets(alice)).single()
            assertEquals(address, entry.address)
            assertEquals(hint, entry.relayHint)
        }

    @Test
    fun subscribeTwiceSignsNothingTheSecondTime() =
        runTest {
            val address = MuteSetEvent.createAddress(bob.pubKey, "spam")
            val list = MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, address, null).signed()

            assertSame(MuteSetSubscriptionResult.AlreadySubscribed, MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), list, address, null))
        }

    @Test
    fun aPublicEntryCountsAsSubscribedAndIsKept() =
        runTest {
            val public = MuteSetEvent.createAddress(bob.pubKey, "public")
            val other = MuteSetEvent.createAddress(bob.pubKey, "other")
            val list = SubscribedMuteSetsListEvent.create(AddressBookmark(public), isPrivate = false, signer = alice)

            assertSame(MuteSetSubscriptionResult.AlreadySubscribed, MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), list, public, null))

            val decryption = SubscribedMuteSetsListDecryptionCache(alice)
            val next = MuteSetActions.subscribe(alice, decryption, list, other, null).signed()
            assertEquals(listOf(public), next.publicSubscribedMuteSets().map { it.address })
            assertEquals(listOf(other), assertNotNull(next.privateSubscribedMuteSets(alice)).map { it.address })
            // The next version's private part is kept: reading it asks the signer nothing.
            assertEquals(listOf(public, other), assertNotNull(decryption.cachedIfReadInFull(next)).map { it.address })
            assertTrue(next.createdAt > list.createdAt)
        }

    @Test
    fun unsubscribeWhenNotSubscribedSignsNothing() =
        runTest {
            val address = MuteSetEvent.createAddress(bob.pubKey, "spam")
            val list = MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, MuteSetEvent.createAddress(bob.pubKey, "other"), null).signed()

            assertSame(MuteSetSubscriptionResult.NotSubscribed, MuteSetActions.unsubscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), list, address))
            assertSame(MuteSetSubscriptionResult.NotSubscribed, MuteSetActions.unsubscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, address))
        }

    @Test
    fun unsubscribeRemovesPublicAndPrivateEntries() =
        runTest {
            val address = MuteSetEvent.createAddress(bob.pubKey, "spam")
            val list = SubscribedMuteSetsListEvent.create(listOf(AddressBookmark(address)), listOf(AddressBookmark(address)), alice)

            val next = MuteSetActions.unsubscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), list, address).signed()

            assertTrue(next.publicSubscribedMuteSets().isEmpty())
            assertEquals(emptyList(), next.privateSubscribedMuteSets(alice))
        }

    @Test
    fun aRefusedDecryptionFailsAndSignsNothing() =
        runTest {
            val list = MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, MuteSetEvent.createAddress(bob.pubKey, "other"), null).signed()
            val refusing = RefusingSigner(alice, refuseDecrypt = true)

            assertIs<MuteSetSubscriptionResult.Failed>(MuteSetActions.subscribe(refusing, SubscribedMuteSetsListDecryptionCache(refusing), list, MuteSetEvent.createAddress(bob.pubKey, "spam"), null))
            assertIs<MuteSetSubscriptionResult.Failed>(MuteSetActions.unsubscribe(refusing, SubscribedMuteSetsListDecryptionCache(refusing), list, MuteSetEvent.createAddress(bob.pubKey, "other")))
            assertEquals(0, refusing.signed)
        }

    @Test
    fun removeWordMatchesTheCaseTheSetHolds() =
        runTest {
            val set = bob.sign(MuteSetEvent.build("Set", null, listOf("Airdrop"), dTag = "x", createdAt = 1_000))

            assertSame(MuteSetEditResult.Unchanged, MuteSetActions.removeWord(bob, set, "airdrop"))
            assertEquals(emptyList(), MuteSetActions.removeWord(bob, set, "Airdrop").signed().words())
        }

    @Test
    fun unsubscribeFromAPublicOnlyListKeepsItPublic() =
        runTest {
            val address = MuteSetEvent.createAddress(bob.pubKey, "spam")
            val other = MuteSetEvent.createAddress(bob.pubKey, "other")
            val list = alice.sign(SubscribedMuteSetsListEvent.build(listOf(AddressBookmark(address), AddressBookmark(other)), signer = alice))
            val publicOnly = SubscribedMuteSetsListEvent.resign(content = "", tags = list.tags, signer = alice, createdAt = list.createdAt)

            val next = MuteSetActions.unsubscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), publicOnly, address).signed()

            assertEquals(listOf(other), next.publicSubscribedMuteSets().map { it.address })
            assertEquals("", next.content)
        }

    @Test
    fun subscribingToAnotherKindIsRefused() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                MuteSetActions.subscribe(alice, SubscribedMuteSetsListDecryptionCache(alice), null, Address(30_030, bob.pubKey, "pack"), null)
            }
        }

    @Test
    fun aNewSetTakesEntriesToo() =
        runTest {
            val set = aliceSet(listOf("Airdrop", "#Spam", "#spam", bob.pubKey.hexToByteArray().toNpub()))

            assertEquals(listOf("airdrop"), set.words())
            assertEquals(listOf("spam"), set.mutedHashtags())
            assertEquals(listOf(bob.pubKey), set.mutedUserIds())
        }

    @Test
    fun aHashtagAProfileAndANoteAreAddedAsEntriesNotWords() =
        runTest {
            val npub = bob.pubKey.hexToByteArray().toNpub()
            val thread = "e".repeat(64)
            val note = NNote.create(thread)

            val result = MuteSetActions.addWords(alice, aliceSet(listOf("airdrop")), listOf("#Bitcoin", "nostr:$npub", note, "giveaway", "#bitcoin"))
            val next = assertNotNull(result.event)

            assertEquals(listOf("airdrop", "giveaway"), next.words())
            assertEquals(listOf("bitcoin"), next.mutedHashtags())
            assertEquals(listOf(bob.pubKey), next.mutedUserIds())
            assertEquals(listOf(thread), next.mutedThreadIds())
            assertEquals(listOf("#bitcoin" to MuteSetWordCheck.AlreadyThere), result.refused)

            val removal = MuteSetActions.removeWords(alice, next, listOf("#BITCOIN", npub, "#gone"))
            val after = assertNotNull(removal.event)
            assertEquals(emptyList(), after.mutedHashtags())
            assertEquals(emptyList(), after.mutedUserIds())
            assertEquals(listOf(thread), after.mutedThreadIds())
            assertEquals(listOf("airdrop", "giveaway"), after.words())
            assertEquals(listOf("#gone"), removal.missing)
        }

    @Test
    fun aHashtagAnotherClientWroteWithSpacesCanBeRemoved() =
        runTest {
            val set = bob.sign(MuteSetEvent.build("Set", null, dTag = "x", createdAt = 1_000) { hashtags(listOf("Free Money", "a#b", "spam")) })

            val next = MuteSetActions.removeWords(bob, set, listOf("#free money", "#a#b")).event

            assertEquals(listOf("spam"), assertNotNull(next).mutedHashtags())
        }
}
