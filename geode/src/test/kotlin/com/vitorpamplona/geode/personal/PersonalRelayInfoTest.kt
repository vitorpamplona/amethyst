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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The NIP-11 doc of each of a personal server's relays: its own name and description, the owner as
 * `pubkey`, truthful limits, and what the owner renames over NIP-86 kept per relay across restarts.
 */
class PersonalRelayInfoTest {
    private val owner = NostrSignerSync()
    private val stranger = NostrSignerSync()
    private val dir = Files.createTempDirectory("personal-info").toFile()

    private val port = ServerSocket(0).use { it.localPort }
    private val inboxUrl = "ws://127.0.0.1:$port/".normalizeRelayUrl()

    private val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path, blossom = false))

    /** The `[info]` doc `Main` hands a personal server: Geode's generic name and description. */
    private val shared = config.resolveInfo().document

    private val opened = mutableListOf<PersonalServer>()

    private fun boot() = PersonalServer(config, inboxUrl, verify = true, parallelVerify = true, fullTextSearch = true, shared, NegentropySettings.Default).also { opened += it }

    @AfterTest
    fun teardown() {
        opened.forEach { it.close() }
        dir.deleteRecursively()
    }

    @Test
    fun eachRelaySaysWhatItIsForAndWhoOwnsIt() {
        val personal = boot()
        val inbox = personal.inbox.info.document
        val dm = personal.dm.info.document
        val private = personal.private.info.document

        assertEquals(PersonalRelayInfo.INBOX.defaultName, inbox.name)
        assertEquals(PersonalRelayInfo.DM.defaultName, dm.name)
        assertEquals(PersonalRelayInfo.PRIVATE.defaultName, private.name)
        assertEquals(3, setOf(inbox.description, dm.description, private.description).size, "a description per relay")

        listOf(inbox, dm, private).forEach { doc ->
            assertEquals(owner.pubKey, doc.pubkey, "the owner is the admin contact")
            assertEquals(personal.relayKey.pubKey.toHexKey(), doc.self, "the server's own key")
            assertEquals(true, doc.limitation?.restricted_writes)
            assertEquals(shared.version, doc.version)
        }

        // Anyone reads the inbox and delivers DMs without signing in; the private relay does nothing before.
        assertEquals(false, inbox.limitation?.auth_required)
        assertEquals(false, dm.limitation?.auth_required)
        assertEquals(true, private.limitation?.auth_required)

        assertTrue("50" in inbox.supported_nips.orEmpty())
        assertFalse("50" in dm.supported_nips.orEmpty(), "wraps are ciphertext: the DM relay keeps no search index")
        assertTrue("50" in private.supported_nips.orEmpty())
    }

    @Test
    fun theOwnersNamesStayPerRelayAcrossRestarts() =
        runBlocking {
            val first = boot()
            val dm = first.dm.nip86Server
            assertEquals(
                true,
                dm
                    .dispatch(owner.pubKey, Nip86Request.changeRelayName("Alice's DMs"))
                    .result
                    ?.toString()
                    ?.toBoolean(),
            )
            assertNull(dm.dispatch(owner.pubKey, Nip86Request.changeRelayDescription("Write me here")).error)
            assertNull(dm.dispatch(owner.pubKey, Nip86Request.changeRelayIcon("https://example.com/me.png")).error)
            assertNull(
                first.private.nip86Server
                    .dispatch(owner.pubKey, Nip86Request.changeRelayName("Alice's vault"))
                    .error,
            )
            assertNotNull(dm.dispatch(stranger.pubKey, Nip86Request.changeRelayName("pwned")).error, "only the owner renames")
            assertEquals("Alice's DMs", first.dm.info.document.name, "served right away")
            first.close()

            val second = boot()
            val docs = listOf(second.inbox, second.dm, second.private).map { it.info.document }
            assertEquals(listOf(PersonalRelayInfo.INBOX.defaultName, "Alice's DMs", "Alice's vault"), docs.map { it.name })
            assertEquals("Write me here", docs[1].description)
            assertEquals("https://example.com/me.png", docs[1].icon)
            assertEquals(PersonalRelayInfo.PRIVATE.defaultDescription, docs[2].description, "only what the owner changed")
            assertEquals(null, docs[0].icon)
            assertEquals(owner.pubKey, docs[1].pubkey)
            assertEquals(false, docs[1].limitation?.auth_required, "the rules still come from this version")
        }

    @Test
    fun aStateFileFromBeforeTheRoutesHadNamesTakesTheDefaults() {
        // What a server saved after its owner's first ban, when all three relays shared the [info] doc.
        File(dir, "dm.state.json").writeText(
            """{"info":{"name":"Geode","description":"Nostr relay from Amethyst","software":"${shared.software}","version":"1.22.1","supported_nips":["1","11","50"]},"bannedPubkeys":[{"key":"${stranger.pubKey}"}]}""",
        )
        val personal = boot()
        val dm = personal.dm.info.document
        assertEquals(PersonalRelayInfo.DM.defaultName, dm.name)
        assertEquals(PersonalRelayInfo.DM.defaultDescription, dm.description)
        assertEquals(shared.version, dm.version, "the running version, not the saved one")
        assertFalse("50" in dm.supported_nips.orEmpty())
        assertTrue(personal.dm.banStore.isBanned(stranger.pubKey), "the rest of the state is kept")
    }

    @Test
    fun eachPathServesItsOwnDocOverHttp() {
        val personal = boot()
        val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts).start()
        val http = OkHttpClient()
        try {
            val names =
                listOf(personal.inboxUrl, personal.dmUrl, personal.privateUrl).map { url ->
                    http
                        .newCall(
                            Request
                                .Builder()
                                .url(url.toHttp())
                                .header("Accept", Nip11RelayInformation.CONTENT_TYPE)
                                .build(),
                        ).execute()
                        .use {
                            assertEquals(200, it.code)
                            Nip11RelayInformation.fromJson(it.body.string()).name
                        }
                }
            assertEquals(listOf(PersonalRelayInfo.INBOX.defaultName, PersonalRelayInfo.DM.defaultName, PersonalRelayInfo.PRIVATE.defaultName), names)
        } finally {
            server.stop()
        }
    }
}
