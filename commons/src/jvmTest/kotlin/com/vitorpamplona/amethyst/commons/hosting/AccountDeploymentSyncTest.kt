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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.RelaySettingsState
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata.filterAccountInfoAndListsFromKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [AccountDeploymentSync] on a real [Account], against a client that records instead of sending. */
class AccountDeploymentSyncTest {
    private val harness = MuteSetScreenHarness()

    @AfterTest
    fun close() = harness.close()

    private val made =
        Deployment(
            providerId = DigitalOceanProvider.ID,
            machineId = "42",
            planId = "s-1vcpu-1gb",
            regionId = "nyc3",
            recipeId = "geode-personal",
            recipeVersion = "1",
            monthlyPriceCents = 600,
            currency = "USD",
            createdAt = 1,
            host = "203.0.113.7",
        )

    @Test
    fun theStartupSubscriptionAsksForTheRecord() {
        val me = harness.keyPair.pubKey.toHexKey()
        val filters = filterAccountInfoAndListsFromKey(RelayUrlNormalizer.normalize("wss://relay.example/"), listOf(me), null)
        val asked = filters.map { it.filter }.filter { AppSpecificDataEvent.KIND in it.kinds.orEmpty() }
        assertEquals(1, asked.size, "one filter for Amethyst's own app data")
        assertEquals(listOf("AmethystSettings", AccountDeploymentSync.D_TAG, RelaySettingsState.D_TAG), asked.single().tags?.get("d"))
        assertEquals(3, asked.single().limit, "room for every one of those events")
    }

    @Test
    fun aPublishedRecordIsEncryptedAndMovesForward() =
        runBlocking {
            val sync = AccountDeploymentSync(harness.account())
            sync.publish(DeploymentRecord(made, 1000))
            sync.publish(DeploymentRecord(made.copy(recipeVersion = "2"), 2000))

            val sent = harness.published(AppSpecificDataEvent.KIND)
            assertEquals(2, sent.size)
            sent.forEach { event ->
                assertEquals(AccountDeploymentSync.D_TAG, event.tags.first { it[0] == "d" }[1])
                assertEquals(harness.keyPair.pubKey.toHexKey(), event.pubKey)
                // Encrypted: the relay can't read the address, the host or the machine.
                assertFalse("203.0.113.7" in event.content)
                assertFalse("digitalocean" in event.content)
            }
            assertTrue(sent[1].createdAt > sent[0].createdAt)
        }

    @Test
    fun aRecordFromTheRelaysIsReadFromTheCache() =
        runBlocking {
            // Made on the other device: signed with the same key, then arriving as relays deliver it.
            val signer = NostrSignerInternal(harness.keyPair)
            val record = DeploymentRecord(made, 2000)
            val event =
                signer.sign(
                    AppSpecificDataEvent.build(
                        dTag = AccountDeploymentSync.D_TAG,
                        description = signer.nip44Encrypt(HostingSecrets.encodeRecord(record), signer.pubKey),
                    ),
                )

            val sync = AccountDeploymentSync(harness.account())
            assertNull(sync.fetch(), "nothing has arrived yet")
            assertTrue(LocalCache.justConsume(event, null, false))
            assertEquals(record, withTimeout(10_000) { sync.updates.filterNotNull().first() })
            assertEquals(record, sync.fetch())
        }

    @Test
    fun anotherKeysRecordIsNotRead() =
        runBlocking {
            AccountDeploymentSync(harness.account()).publish(DeploymentRecord(made, 1000))

            val stranger = NostrSignerInternal(KeyPair())
            assertNull(AccountDeploymentSync(harness.account(signer = stranger, settings = AccountSettings(stranger.keyPair))).fetch())
        }
}
