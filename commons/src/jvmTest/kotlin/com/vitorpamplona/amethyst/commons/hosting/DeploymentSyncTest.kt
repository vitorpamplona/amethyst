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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The server record follows the user to every device; the host token never does. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeploymentSyncTest {
    private val owner = "a".repeat(64)
    private val settings = PersonalServerSettings(owner, null, null, 5)
    private val status = PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.24.0"}""").jsonObject)

    private class FakeSync(
        var remote: DeploymentRecord? = null,
    ) : DeploymentSync {
        val published = mutableListOf<DeploymentRecord>()
        val arriving = MutableSharedFlow<DeploymentRecord?>()

        override val updates: Flow<DeploymentRecord?> = arriving

        override suspend fun fetch() = remote

        override suspend fun publish(record: DeploymentRecord) {
            published += record
            remote = record
        }
    }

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

    private fun http(onDelete: () -> Unit = {}) =
        ScriptedHttp { method, url, _ ->
            when {
                url == "https://203.0.113.7/" -> HostingHttpResponse(200, "{}")
                url.endsWith("/account") -> HostingHttpResponse(200, """{"account":{"status":"active","email":"me@example.com","droplet_limit":10}}""")
                method == "DELETE" && url.endsWith("/droplets/42") -> HostingHttpResponse(204, "").also { onDelete() }
                else -> HostingHttpResponse(404, "")
            }
        }

    private fun hosting(
        vault: InMemoryVault,
        sync: DeploymentSync,
        http: ScriptedHttp,
        // Unconfined runs the vault inline, on the test's scheduler, so runCurrent() covers it too.
    ) = PersonalServerHosting(owner, listOf(DigitalOceanProvider(http)), HostingSecrets(vault, Dispatchers.Unconfined), http, { settings }, { Result.success(status) }, sync = sync, pollMs = 1)

    @Test
    fun aSecondDeviceFollowsTheServerAndSignsInOnlyToDestroyIt() =
        runTest {
            var destroyed = false
            val http = http { destroyed = true }
            val sync = FakeSync(DeploymentRecord(made, at = 100))
            val vault = InMemoryVault()
            val other = hosting(vault, sync, http)

            other.load()
            val running = assertIs<PersonalServerHosting.Step.Running>(other.step.value)
            assertEquals("203.0.113.7", running.deployment.host)
            assertEquals(false, running.signedInHere, "no token on this device")
            assertEquals(made, HostingSecrets(vault).deployment(owner), "kept here too")
            assertTrue(vault.values.keys.none { it.startsWith("hosting-token") })

            // Destroy needs the host: the sign-in comes first, then back to the same server.
            other.destroy()
            assertIs<PersonalServerHosting.Step.SignIn>(other.step.value)
            assertTrue(!destroyed)
            other.signIn(other.provider(DigitalOceanProvider.ID)!!, "tok")
            assertEquals(true, assertIs<PersonalServerHosting.Step.Running>(other.step.value).signedInHere)

            other.destroy()
            assertTrue(destroyed)
            assertIs<PersonalServerHosting.Step.PickProvider>(other.step.value)
            val cleared = sync.published.last()
            assertNull(cleared.deployment, "the other devices learn it is gone")
            assertTrue(cleared.at > 100)
        }

    @Test
    fun aServerDestroyedElsewhereIsGoneHere() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(made, at = 100))
            val sync = FakeSync(DeploymentRecord(null, at = 200))
            val here = hosting(vault, sync, http())
            here.load()
            assertIs<PersonalServerHosting.Step.PickProvider>(here.step.value)
            assertNull(HostingSecrets(vault).deployment(owner))
            assertTrue(sync.published.isEmpty())
        }

    @Test
    fun aNewerRecordHereWinsAndIsRepublished() =
        runTest {
            // Made here while the relays held an older "nothing" (or the publish failed).
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(made, at = 300))
            val sync = FakeSync(DeploymentRecord(null, at = 200))
            val here = hosting(vault, sync, http())
            here.load()
            assertIs<PersonalServerHosting.Step.Running>(here.step.value)
            assertEquals(made, sync.published.single().deployment)

            // Nothing from the relays yet: this device's copy stands, but isn't pushed over a copy
            // that may still be on its way.
            val nothingYet = FakeSync(null)
            val later = hosting(vault, nothingYet, http())
            later.load()
            assertIs<PersonalServerHosting.Step.Running>(later.step.value)
            assertTrue(nothingYet.published.isEmpty())
        }

    @Test
    fun aRecordThatArrivesLateTakesOver() =
        runTest {
            // The screen opened before the startup subscription brought the record in.
            val sync = FakeSync(null)
            val here = hosting(InMemoryVault(), sync, http())
            backgroundScope.launch { here.run() }
            runCurrent()
            assertIs<PersonalServerHosting.Step.PickProvider>(here.step.value)

            sync.arriving.emit(DeploymentRecord(made, at = 100))
            runCurrent()
            assertEquals(made, assertIs<PersonalServerHosting.Step.Running>(here.step.value).deployment)

            // Destroyed on the other device while this one watches it.
            sync.arriving.emit(DeploymentRecord(null, at = 200))
            runCurrent()
            assertIs<PersonalServerHosting.Step.PickProvider>(here.step.value)
            assertTrue(sync.published.isEmpty())
        }

    @Test
    fun aLateRecordWaitsWhileTheUserIsInAStep() =
        runTest {
            val vault = InMemoryVault()
            val sync = FakeSync(null)
            val here = hosting(vault, sync, http())
            backgroundScope.launch { here.run() }
            runCurrent()
            here.pickProvider(here.provider(DigitalOceanProvider.ID)!!)

            sync.arriving.emit(DeploymentRecord(made, at = 100))
            runCurrent()
            assertIs<PersonalServerHosting.Step.SignIn>(here.step.value, "not pulled out of the sign-in")
            assertNull(HostingSecrets(vault).record(owner), "the next open picks it up")
        }

    @Test
    fun anOlderRecordThatArrivesGetsThisDevicesCopy() =
        runTest {
            val vault = InMemoryVault()
            HostingSecrets(vault).saveRecord(owner, DeploymentRecord(made, at = 300))
            val sync = FakeSync(null)
            val here = hosting(vault, sync, http())
            backgroundScope.launch { here.run() }
            runCurrent()
            assertTrue(sync.published.isEmpty())

            sync.arriving.emit(DeploymentRecord(null, at = 200))
            runCurrent()
            assertEquals(DeploymentRecord(made, at = 300), sync.published.single())
            assertIs<PersonalServerHosting.Step.Running>(here.step.value)
        }

    @Test
    fun everySaveIsPublishedWithATimeThatMovesForward() =
        runTest {
            val sync = FakeSync()
            val here = hosting(InMemoryVault(), sync, http())
            here.connect("203.0.113.7")
            here.forget()
            assertEquals(2, sync.published.size)
            assertNotNull(sync.published[0].deployment)
            assertNull(sync.published[1].deployment)
            assertTrue(sync.published[1].at >= sync.published[0].at)
        }

    @Test
    fun aRecordSavedByTheFirstBuildsStillReads() {
        val bare = Json.encodeToString(Deployment.serializer(), made)
        assertEquals(DeploymentRecord(made, 0), HostingSecrets.decodeRecord(bare))
        val record = DeploymentRecord(made, 5)
        assertEquals(record, HostingSecrets.decodeRecord(HostingSecrets.encodeRecord(record)))
        assertNull(HostingSecrets.decodeRecord("not json"))
    }
}
