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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.LogCapture
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The account's lines for its mute set writes: a lookup nobody answered, and a write the signer refused. */
class AccountMuteSetsLoggingTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keyPair = KeyPair()
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val log = LogCapture()

    @AfterTest
    fun tearDown() = scope.cancel()

    /** A new device with no relay reachable: the lookup says how many relays it asked, for which kind; the edit says why it signed nothing. */
    @Test
    fun aLookupNobodyAnsweredSaysHowManyRelaysItAsked() =
        runTest {
            client.relays = null
            val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), client, scope)

            log.capture {
                assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null, listOf("airdrop")))
            }

            val lines = log.muteSets.map { it.message }
            val lookup = log.lines.single { it.message.startsWith("Own kind ${SubscribedMuteSetsListEvent.KIND} not looked up") }
            assertEquals("OwnEventLookup", lookup.tag)
            assertTrue("relay list, kind ${AdvertisedRelayListEvent.KIND} (asked=" in lookup.message, lookup.message)
            assertEquals(1, lines.count { "no relay answered" in it && it.startsWith("Subscription list edit not signed") }, lines.joinToString("\n"))
            assertEquals(1, lines.count { it.startsWith("New own mute set published, but subscribing to it failed") }, lines.joinToString("\n"))
        }

    @Test
    fun anOwnSetEditTheSignerRefusesIsLoggedOnceAndStillThrows() =
        runTest {
            val signer = RefusingSigner(NostrSignerInternal(keyPair), refuseSignKinds = setOf(MuteSetEvent.KIND))
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)

            log.capture {
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { account.createMuteSet("Spam", null) }
            }

            val line = log.muteSets.single { it.message == "Own mute set edit not signed" }
            assertEquals(LogLevel.INFO, line.level)
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(line.throwable)
        }

    @Test
    fun anOwnSetEditWhoseSignatureDoesNotVerifyNamesOnlyTheExceptionsClass() =
        runTest {
            val signer = RefusingSigner(NostrSignerInternal(keyPair), signError = RefusingSigner.failsToVerify(setOf(MuteSetEvent.KIND)))
            val account = testAccount(AccountSettings(keyPair), signer, client, scope)

            val thrown =
                log.capture {
                    assertFailsWith<IllegalStateException> { account.createMuteSet("Spam", null, listOf("hwl-json-word")) }
                }

            assertTrue("hwl-json-word" in thrown.message.orEmpty(), "the exception does carry the set's JSON")
            val line = log.muteSets.single { it.message.startsWith("Own mute set edit not signed") }
            assertEquals("Own mute set edit not signed (IllegalStateException)", line.message)
            assertEquals(LogLevel.WARN, line.level)
            assertEquals(null, line.throwable)
            val json = thrown.message.orEmpty().substringAfter("Failed to verify event: ")
            assertEquals(emptyList(), log.lines.map { it.toString() }.filter { "hwl-json-word" in it || json in it })
        }

    /** "My subscriptions went away": a version signed elsewhere that drops an entry is held back, logged once. */
    @Test
    fun aListTheBackupGuardHoldsBackIsLoggedOnce() =
        runTest {
            val signer = NostrSignerInternal(keyPair)
            val curator = KeyPair().pubKey.toHexKey()
            val (setA, setB) = listOf("a", "b").map { AddressBookmark(MuteSetEvent.createAddress(curator, it)) }
            val settings = AccountSettings(keyPair)
            val saved = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(setA, setB), signer = signer, createdAt = 1_000)
            // Made after this device took its copy: an older one would only mean that copy was stale.
            val dropsOne = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(setA), signer = signer, createdAt = TimeUtils.now() + 60)

            log.capture {
                settings.updateSubscribedMuteSetsListTo(saved)
                settings.updateSubscribedMuteSetsListTo(dropsOne)
                settings.updateSubscribedMuteSetsListTo(dropsOne)
            }

            assertEquals(saved.id, settings.subscribedMuteSetsList()?.id, "the saved one stays")
            val lines = log.muteSets.map { it.message }
            assertEquals(1, lines.count { it.startsWith("Saved subscription list is now ${saved.id.take(8)}") }, lines.joinToString("\n"))
            assertEquals(1, lines.count { it.startsWith("Subscription list ${dropsOne.id.take(8)}") && "held back" in it }, lines.joinToString("\n"))
            assertTrue(lines.none { curator in it })
        }
}
