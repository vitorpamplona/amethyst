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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FakeRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relay
import com.vitorpamplona.amethyst.commons.relayClient.softwareapps.ZAPSTORE_APP_RELAY
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SoftwareCatalogQueryTest {
    private val access = FakeRelayAccess()
    private val query = SoftwareCatalogQuery(access, 1_000)
    private val dev = NostrSignerInternal(KeyPair())
    private val coDev = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val devHome = relay("dev")
    private val coDevHome = relay("codev")

    private suspend fun NostrSignerInternal.post(
        on: NormalizedRelayUrl,
        kind: Int,
        at: Long,
        vararg tags: Array<String>,
    ): Event = sign<Event>(at, kind, arrayOf(*tags), "").also { access.publish(on, it) }

    private suspend fun NostrSignerInternal.release(
        on: NormalizedRelayUrl,
        version: String,
        at: Long,
        vararg assets: String,
    ) = post(on, 30063, at, arrayOf("d", "org.app@$version"), arrayOf("i", "org.app"), arrayOf("version", version), arrayOf("c", "main"), arrayOf("a", "32267:${dev.pubKey}:org.app"), *assets.map { arrayOf("e", it) }.toTypedArray())

    private suspend fun publishAll() {
        dev.post(relay("bootstrap"), 10002, 1, arrayOf("r", devHome.url))
        coDev.post(relay("bootstrap"), 10002, 1, arrayOf("r", coDevHome.url))
        dev.post(devHome, 32267, 5, arrayOf("d", "org.app"), arrayOf("name", "App"), arrayOf("p", coDev.pubKey))
    }

    @Test
    fun releasesComeFromTrustedSignersOnTheirOwnRelaysInVersionOrder() =
        runTest {
            publishAll()
            val asset = dev.post(devHome, 3063, 6, arrayOf("i", "org.app"), arrayOf("url", "https://x.example/a.apk"), arrayOf("x", "ab"), arrayOf("m", "application/zip"), arrayOf("version", "1.9.0"))
            val gone = "f".repeat(64)
            dev.release(devHome, "1.9.0", 100, asset.id, gone)
            coDev.release(coDevHome, "1.10.0", 50)
            stranger.release(devHome, "9.0.0", 200)

            val app = assertIs<SoftwareAppMatch.Found>(query.resolveApp("nostr:" + NAddress.create(32267, dev.pubKey, "org.app", devHome)))
            val releases = query.releases(app.app, app.relays, 10)
            assertEquals(listOf("1.10.0", "1.9.0"), releases.map { it.event.tags.first { tag -> tag[0] == "version" }[1] })
            assertEquals(listOf(asset.id), releases[1].assets.map { it.id })
            assertEquals(listOf(gone), releases[1].missingAssets)
        }

    @Test
    fun aBareIdTwoPeoplePublishIsAmbiguous() =
        runTest {
            dev.post(ZAPSTORE_APP_RELAY, 32267, 5, arrayOf("d", "org.app"))
            dev.post(ZAPSTORE_APP_RELAY, 32267, 9, arrayOf("d", "org.app"))
            assertIs<SoftwareAppMatch.Found>(query.resolveApp("org.app"))
            stranger.post(ZAPSTORE_APP_RELAY, 32267, 7, arrayOf("d", "org.app"))
            assertEquals(2, assertIs<SoftwareAppMatch.Ambiguous>(query.resolveApp("org.app")).apps.size)
            assertIs<SoftwareAppMatch.NotFound>(query.resolveApp("org.other"))
        }

    @Test
    fun anAuthorsCatalogRelaysAreAskedToo() =
        runTest {
            publishAll()
            val shop = relay("shop")
            dev.post(devHome, 10067, 3, arrayOf("r", shop.url, "read"), arrayOf("r", relay("writeonly").url, "write"))
            val relays = query.relaysOf(dev.pubKey)
            assertEquals(setOf(devHome, shop, ZAPSTORE_APP_RELAY), relays)
            assertTrue(query.apps(relays, dev.pubKey, 10).single().name() == "App")
        }

    /** The relays of ten co-publishers take the requests one of them does. */
    @Test
    fun manySignersAreLookedUpTogether() =
        runTest {
            val signers = List(9) { NostrSignerInternal(KeyPair()) }
            signers.forEachIndexed { i, signer -> signer.post(relay("bootstrap"), 10002, 1, arrayOf("r", relay("home$i").url)) }
            dev.post(relay("bootstrap"), 10002, 1, arrayOf("r", devHome.url))
            dev.post(devHome, 32267, 5, arrayOf("d", "org.app"), *signers.map { arrayOf("p", it.pubKey) }.toTypedArray())
            signers.last().release(relay("home8"), "2.0.0", 50)

            val app = assertIs<SoftwareAppMatch.Found>(query.resolveApp(NAddress.create(32267, dev.pubKey, "org.app", devHome)))
            val before = access.requests.size
            assertEquals(1, query.releases(app.app, app.relays, 10).size)
            assertTrue(access.requests.size - before <= 3, "${access.requests.size - before} requests")
        }
}
