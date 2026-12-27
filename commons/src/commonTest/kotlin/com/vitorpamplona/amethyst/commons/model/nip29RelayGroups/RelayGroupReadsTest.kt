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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RelayGroupReadsTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://groups.example.com")!!
    private val relayKey = NostrSignerInternal(KeyPair())
    private val forger = NostrSignerInternal(KeyPair())

    private suspend fun metadata(
        by: NostrSignerInternal,
        name: String,
        at: Long = 1_700_000_000,
        id: String = "abc",
    ): Event = by.sign(at, GroupMetadataEvent.KIND, arrayOf(arrayOf("d", id), arrayOf("name", name), arrayOf("private")), "")

    private fun eose(vararg events: Event) = FetchAllResult(events.map { relay to it }, stalled = emptySet(), doneReasons = mapOf(relay to "eose"))

    private fun info(
        self: String? = null,
        pubkey: String? = null,
        nip29: Boolean = false,
    ) = Nip11RelayInformation(self = self, pubkey = pubkey, supported_nips = if (nip29) listOf("1", "29") else listOf("1"))

    private fun read(
        result: FetchAllResult,
        info: Nip11RelayInformation?,
    ) = RelayGroupRead.of(result, relay, "abc", info)

    /** Case 1: the relay names its key, so only that key speaks for it, however new a forgery is. */
    @Test
    fun withASelfKeyOnlyItsEventsCount() =
        runTest {
            val real = metadata(relayKey, "Real")
            val forged = metadata(forger, "Forged", at = 1_800_000_000)
            val info = info(self = relayKey.pubKey, nip29 = true)

            val found = assertIs<RelayGroupRead.Found>(read(eose(forged, real), info)).state
            assertEquals("Real", found.metadata?.name())
            assertTrue(found.verified)

            assertEquals(setOf(forger.pubKey), assertIs<RelayGroupRead.Unverified>(read(eose(forged), info)).signers)

            val directory = RelayGroupDirectory.of(listOf(forged, real), info)
            assertEquals(listOf("Real"), directory.groups.map { it.name() })
            assertEquals(1, directory.dropped)
        }

    /** Case 2: NIP-11 `pubkey` is the operator's contact, but where it did sign the group it is the relay's key too. */
    @Test
    fun theContactKeyVerifiesWhatItSigned() =
        runTest {
            val real = metadata(relayKey, "Real")
            val forged = metadata(forger, "Forged", at = 1_800_000_000)
            val info = info(pubkey = relayKey.pubKey)

            val found = assertIs<RelayGroupRead.Found>(read(eose(forged, real), info)).state
            assertEquals("Real", found.metadata?.name())
            assertTrue(found.verified)
            assertEquals(1, RelayGroupDirectory.of(listOf(forged, real), info).groups.size)
        }

    /** Case 3: a NIP-29 relay that names no key matching the signer: usable, not proven. */
    @Test
    fun aGroupRelayWithoutAKeyIsUnproven() =
        runTest {
            val group = metadata(relayKey, "Real")
            for (info in listOf(info(nip29 = true), info(pubkey = forger.pubKey, nip29 = true))) {
                val found = assertIs<RelayGroupRead.Found>(read(eose(group), info)).state
                assertEquals("Real", found.metadata?.name())
                assertEquals(false, found.verified)
                val directory = RelayGroupDirectory.of(listOf(group), info)
                assertEquals(1, directory.groups.size)
                assertEquals(false, directory.verified)
            }
        }

    /** Case 4: nothing says the relay hosts groups: one asked for by name is shown, a directory lists none. */
    @Test
    fun aGeneralRelayHasNoDirectory() =
        runTest {
            val group = metadata(forger, "Made up")
            for (info in listOf(null, info())) {
                assertEquals(false, assertIs<RelayGroupRead.Found>(read(eose(group), info)).state.verified)
                val directory = RelayGroupDirectory.of(listOf(group), info)
                assertEquals(0, directory.groups.size)
                assertEquals(1, directory.dropped)
            }
        }

    /** Whoever wrote an address chose the key in it: it narrows the read and proves nothing. */
    @Test
    fun theAddressKeyOnlyNarrows() =
        runTest {
            val base = Filter(kinds = listOf(GroupMetadataEvent.KIND))
            for (info in listOf(null, info(), info(nip29 = true))) {
                val signers = RelayGroupSigners(info, forger.pubKey)
                assertEquals(false, signers.trustOf(forger.pubKey) == RelayGroupTrust.VERIFIED)
                assertEquals(RelayGroupTrust.FOREIGN, signers.trustOf(relayKey.pubKey))
                assertEquals(listOf(listOf(forger.pubKey)), signers.filters(base).map { it.authors })

                // An edit through a stranger's address must not start from their forged metadata.
                val read = RelayGroupRead.of(eose(metadata(forger, "Forged")), relay, "abc", info, forger.pubKey)
                assertEquals(false, assertIs<RelayGroupRead.Found>(read).state.verified)
                assertEquals(RelayGroupEditBase.Why.UNVERIFIED, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(read)).why)
            }
            // The relay's own word still counts: its contact key, and a `self` over any address.
            assertEquals(RelayGroupTrust.VERIFIED, RelayGroupSigners(info(pubkey = relayKey.pubKey), relayKey.pubKey).trustOf(relayKey.pubKey))
            assertEquals(RelayGroupTrust.FOREIGN, RelayGroupSigners(info(self = relayKey.pubKey), forger.pubKey).trustOf(forger.pubKey))
            assertEquals(RelayGroupTrust.VERIFIED, RelayGroupSigners(info(self = relayKey.pubKey), forger.pubKey).trustOf(relayKey.pubKey))
        }

    /** "None of these is the relay's" is not a verified empty directory. */
    @Test
    fun aDirectoryThatLeftEverythingOutIsNotVerified() =
        runTest {
            val group = metadata(forger, "Made up")
            assertEquals(false, RelayGroupDirectory.of(listOf(group), null).verified)
            assertEquals(false, RelayGroupDirectory.of(emptyList(), null).verified)
            assertEquals(false, RelayGroupDirectory.of(listOf(group), info(self = relayKey.pubKey)).verified)
            assertTrue(RelayGroupDirectory.of(emptyList(), info(self = relayKey.pubKey)).verified)
        }

    /** One relay that answered says nothing of what the others hold. */
    @Test
    fun everyRelayThatDidNotFinishIsNamed() {
        val other = "wss://other.example/".normalizeRelayUrl()
        val result = FetchAllResult(emptyList(), stalled = emptySet(), doneReasons = mapOf(relay to "eose", other to "cannot:refused"))
        assertEquals(setOf(other), RelayReadFailure.allOf(result, listOf(relay, other)).keys)
        assertEquals(emptyMap(), RelayReadFailure.allOf(result, listOf(relay)))
    }

    /** Only an answer that reached its end may say a group is missing. */
    @Test
    fun anUnfinishedAnswerIsNeverMissing() =
        runTest {
            val info = info(self = relayKey.pubKey)
            assertEquals(RelayGroupRead.Missing, read(eose(), info))

            fun reasonOf(result: FetchAllResult) = assertIs<RelayGroupRead.Failed>(read(result, info)).failure
            assertEquals(RelayReadFailure.Reason.TIMEOUT, reasonOf(FetchAllResult(emptyList(), emptyMap(), setOf(relay))).reason)
            assertEquals(RelayReadFailure.Reason.UNREACHABLE, reasonOf(FetchAllResult(emptyList(), emptyMap(), emptySet())).reason)
            assertEquals(RelayReadFailure.Reason.UNREACHABLE, reasonOf(FetchAllResult(emptyList(), mapOf(relay to "cannot:refused"), emptySet())).reason)
            val closed = reasonOf(FetchAllResult(emptyList(), mapOf(relay to "closed:restricted: members only"), emptySet()))
            assertEquals(RelayReadFailure.Reason.CLOSED, closed.reason)
            assertEquals("restricted: members only", closed.message)
            assertEquals(RelayReadFailure.Reason.AUTH_REQUIRED, reasonOf(FetchAllResult(emptyList(), mapOf(relay to "auth-refused:auth-required: log in"), emptySet())).reason)
            // Half an answer is not one: a roster cut short looks like a whole one.
            assertEquals(RelayReadFailure.Reason.TIMEOUT, reasonOf(FetchAllResult(listOf(relay to metadata(relayKey, "Real")), emptyMap(), setOf(relay))).reason)
        }

    @Test
    fun anEditNeedsMetadataItCanTrust() =
        runTest {
            val group = metadata(relayKey, "Real")
            val proven = read(eose(group), info(self = relayKey.pubKey))
            val unproven = read(eose(group), info(nip29 = true))
            val forged = read(eose(metadata(forger, "Forged")), info(self = relayKey.pubKey))
            val failed = read(FetchAllResult(emptyList(), emptyMap(), setOf(relay)), null)

            assertEquals(group.id, assertIs<RelayGroupEditBase.Use>(RelayGroupEditBase.of(proven)).metadata?.id)

            assertEquals(RelayGroupEditBase.Why.UNVERIFIED, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(unproven)).why)
            // --force writes from the flags alone: never over metadata that is there.
            assertEquals(RelayGroupEditBase.Why.UNVERIFIED, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(unproven, force = true)).why)
            assertEquals(group.id, assertIs<RelayGroupEditBase.Use>(RelayGroupEditBase.of(unproven, acceptUnverified = true)).metadata?.id)
            assertEquals(RelayGroupEditBase.Why.UNVERIFIED, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(forged, acceptUnverified = true, force = true)).why)

            assertEquals(RelayGroupEditBase.Why.READ_FAILED, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(failed, acceptUnverified = true, force = true)).why)

            assertEquals(RelayGroupEditBase.Why.MISSING, assertIs<RelayGroupEditBase.Refused>(RelayGroupEditBase.of(RelayGroupRead.Missing)).why)
            assertEquals(null, assertIs<RelayGroupEditBase.Use>(RelayGroupEditBase.of(RelayGroupRead.Missing, force = true)).metadata)
        }

    /** The relay's own copies are asked for by its key, so `limit` can't be filled with forgeries. */
    @Test
    fun theFiltersNameTheKeysWorthAsking() {
        assertEquals(listOf(listOf(relayKey.pubKey)), RelayGroupRead.filters("abc", info(self = relayKey.pubKey)).map { it.authors })
        assertEquals(listOf(listOf(relayKey.pubKey), null), RelayGroupRead.filters("abc", info(pubkey = relayKey.pubKey)).map { it.authors })
        assertEquals(listOf(null), RelayGroupRead.filters("abc", null).map { it.authors })
    }
}
