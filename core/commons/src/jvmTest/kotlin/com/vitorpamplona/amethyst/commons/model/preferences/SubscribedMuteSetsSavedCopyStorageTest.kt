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
package com.vitorpamplona.amethyst.commons.model.preferences

import com.vitorpamplona.amethyst.commons.cashu.UnavailableCashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The saved copies of the subscription list, the subscribed sets and the account's own sets survive a save and a load. */
class SubscribedMuteSetsSavedCopyStorageTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val keyPair = KeyPair()
    private val account = NostrSignerInternal(keyPair)
    private val curator = NostrSignerInternal(KeyPair())
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")

    private fun stores(): AccountSettingsStores {
        val root = File(folder.root, "stores").apply { mkdirs() }
        return AccountSettingsStores(AccountPreferenceStores(rootFilesDir = { root.toOkioPath() }))
    }

    private suspend fun AccountSettingsStores.saveAndLoad(settings: AccountSettings): AccountSettings {
        save(settings)
        return AccountSettingsSource(
            keyPair = keyPair,
            externalSignerPackageName = null,
            stores = load(keyPair.pubKey.toNpub()),
            secrets = AccountSecrets(),
            pendingAttestationsJson = null,
            lastReadPerRouteJson = null,
            cashuCounters = UnavailableCashuKeysetCounterStore,
        ).toAccountSettings()
    }

    @Test
    fun theSavedListAndSetsSurviveSaveAndLoad() =
        runTest {
            val first = curator.sign(MuteSetEvent.build("Spam", "Crypto spam", listOf("airdrop", "giveaway"), dTag = "spam"))
            val second = curator.sign(MuteSetEvent.build("Phishing", null, listOf("claim-airdrop.example"), dTag = "phishing"))
            val list = SubscribedMuteSetsListEvent.create(privateMuteSets = listOf(AddressBookmark(first.address(), hint), AddressBookmark(second.address(), hint)), signer = account)

            val settings = AccountSettings(keyPair)
            settings.updateSubscribedMuteSetsListTo(list)
            settings.updateSubscribedMuteSetsTo(listOf(first, second))

            val loaded = stores().saveAndLoad(settings)

            assertEquals(list.id, loaded.backupSubscribedMuteSetsList?.id)
            assertEquals(list.content, loaded.backupSubscribedMuteSetsList?.content)
            assertEquals(listOf(first.id, second.id), loaded.backupSubscribedMuteSets.map { it.id })
            assertEquals(listOf("airdrop", "giveaway"), loaded.backupSubscribedMuteSets[0].words())
        }

    @Test
    fun theOwnSetsSurviveSaveAndLoad() =
        runTest {
            val spam = account.sign(MuteSetEvent.build("Spam", "Crypto spam", listOf("airdrop", "giveaway"), dTag = "spam"))
            val untitled = account.sign(MuteSetEvent.build(null, null, emptyList(), dTag = "untitled"))

            val settings = AccountSettings(keyPair)
            settings.updateOwnedMuteSetsTo(listOf(spam, untitled))

            val loaded = stores().saveAndLoad(settings)

            assertEquals(listOf(spam.id, untitled.id), loaded.backupOwnedMuteSets.map { it.id })
            assertEquals(listOf("airdrop", "giveaway"), loaded.backupOwnedMuteSets[0].words())
            assertEquals("Crypto spam", loaded.backupOwnedMuteSets[0].description())
            assertNull(loaded.backupSubscribedMuteSetsList, "the copies are separate")
            assertEquals(emptyList(), loaded.backupSubscribedMuteSets)
        }

    @Test
    fun anEmptyCopyLoadsEmpty() =
        runTest {
            val loaded = stores().saveAndLoad(AccountSettings(keyPair))

            assertNull(loaded.backupSubscribedMuteSetsList)
            assertEquals(emptyList(), loaded.backupSubscribedMuteSets)
            assertEquals(emptyList(), loaded.backupOwnedMuteSets)
        }
}
