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
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The inbox's web of trust: a provider's NIP-85 cards downloaded from a real relay, then cached. */
class PersonalTrustWorkerTest {
    private val provider = NostrSignerInternal(KeyPair())
    private val owner = KeyPair().pubKey.toHexKey()

    private suspend fun card(
        subject: String,
        rank: Int,
    ): Event = provider.sign(TimeUtils.now() - 60, UserAssertionEvent.KIND, arrayOf(arrayOf("d", subject), arrayOf("rank", rank.toString())), "")

    @Test
    fun downloadsTheProvidersSetAndKeepsItAcrossARestart() =
        runBlocking {
            val ranked = KeyPair().pubKey.toHexKey()
            val lowRanked = KeyPair().pubKey.toHexKey()
            val nobody = KeyPair().pubKey.toHexKey()

            val engine = RelayEngine(url = "ws://127.0.0.1:7774/".normalizeRelayUrl())
            engine.store.batchInsert(listOf(card(ranked, 50), card(lowRanked, 2)))
            val server = KtorRelay(engine, port = 0).start()
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val client = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)
            val cache = Files.createTempDirectory("personal-trust").toFile()
            val inbox = EventStore(null)

            try {
                val trust = PersonalTrust(owner, minRank = 5)
                assertFalse(trust.isTrusted(ranked), "nobody but the owner before the set arrives")
                PersonalTrustWorker(trust, inbox, client, provider.pubKey, server.url.normalizeRelayUrl(), cache, refreshMs = 3_600_000).start(scope)
                withTimeout(20_000) { while (trust.network == null) delay(100) }

                assertTrue(trust.isTrusted(ranked))
                assertFalse(trust.isTrusted(lowRanked), "ranked under the minimum")
                assertFalse(trust.isTrusted(nobody))

                // A restart with no relay to reach filters from the saved set at once.
                // The worker filters with a new set before it has saved it; the index file is written last.
                withTimeout(20_000) { while (!cache.resolve(PersonalTrustWorker.INDEX_FILE).exists()) delay(100) }
                val restarted = PersonalTrust(owner, minRank = 5)
                PersonalTrustWorker(restarted, inbox, client = null, provider.pubKey, relay = null, cache, refreshMs = 3_600_000).loadCache()
                assertNotNull(restarted.network)
                assertTrue(restarted.isTrusted(ranked))

                // Another provider's cache is not this one's.
                val other = PersonalTrust(owner, minRank = 5)
                PersonalTrustWorker(other, inbox, client = null, NostrSignerInternal(KeyPair()).pubKey, relay = null, cache, refreshMs = 3_600_000).loadCache()
                assertNull(other.network)
            } finally {
                client.disconnect()
                scope.cancel()
                server.stop()
                engine.close()
                inbox.close()
                cache.deleteRecursively()
            }
        }
}
