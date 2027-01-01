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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** `classified` when a relay takes only some of what one command sends: what it refused can be sent again. */
class ClassifiedVerbsTest {
    @Volatile
    private var refuses: (Event) -> Boolean = { false }

    @Volatile
    private var refusesToRead: (Filter) -> Boolean = { false }

    private val policy =
        object : PassThroughPolicy() {
            override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (refuses(cmd.event)) PolicyResult.Rejected("blocked: not now") else PolicyResult.Accepted(cmd)

            override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (cmd.filters.any { refusesToRead(it) }) PolicyResult.Rejected("blocked: not now") else PolicyResult.Accepted(cmd)
        }
    private val engine = RelayEngine(url = "ws://127.0.0.1:7785/".normalizeRelayUrl(), policyBuilder = { policy })
    private val relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()

    @AfterTest
    fun cleanup() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun run(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", "--account", "alice", *argv)

    private fun classified(vararg argv: String) = run("classified", *argv)

    private fun CliResult.json() = JsonNode.parse(stdoutLines.last())

    private fun CliResult.error() = JsonNode.parse(stderr.lines().last { it.startsWith("{") })

    private fun CliResult.ok() = also { assertEquals(0, it.exit, it.stderr) }

    private fun withSeller(body: () -> Unit) =
        withSharedAmyHome {
            run("init").ok()
            run("relay", "add", relay.url).ok()
            body()
        }

    private fun listings(): List<ClassifiedsEvent> = runBlocking { engine.store.query<Event>(Filter(kinds = listOf(ClassifiedsEvent.KIND))) }.filterIsInstance<ClassifiedsEvent>()

    private fun variations() = listings().filter { it.parentProduct() != null }

    private fun labels() = variations().map { listing -> listing.specs().joinToString("/") { it.value } }.toSet()

    private val options = arrayOf("--option", "Size=S,M", "--option", "Color=Red,Blue")

    private fun Event.isVariation(vararg values: String) = this is ClassifiedsEvent && specs().map { it.value } == values.toList()

    private fun shirt(vararg more: String): CliResult = classified("publish", "--title", "Shirt", "--price", "1000", *options, *more)

    @Test
    fun anEditSendsTheVariationAPublishCouldNot() =
        withSeller {
            refuses = { it.isVariation("M", "Blue") }
            val half = shirt()
            assertEquals(1, half.exit)
            assertEquals("partial", half.error()["error"].asText())
            val address = half.error()["address"].asText()
            // Running it again would be a second product.
            assertContains(half.error()["detail"].asText(), "classified edit $address")
            assertEquals(setOf("S/Red", "S/Blue", "M/Red"), labels())

            refuses = { false }
            val before = variations().map { it.dTag() }.toSet()
            classified("edit", address, *options).ok()
            assertEquals(setOf("S/Red", "S/Blue", "M/Red", "M/Blue"), labels())
            assertEquals(5, listings().size)
            assertEquals(before, variations().map { it.dTag() }.toSet().intersect(before), "the others stay the listings they were")
            assertEquals(false, classified("edit", address, *options).ok().json()["changed"].asBoolean())
        }

    @Test
    fun aRefusedStatusIsSentAgain() =
        withSeller {
            val address = shirt().ok().json()["address"].asText()
            refuses = { it.isVariation("M", "Blue") }
            assertEquals(1, classified("status", address, "sold").exit)
            refuses = { false }
            classified("status", address, "sold").ok()
            assertEquals(List(5) { "sold" }, listings().map { it.status() })
        }

    @Test
    fun aRefusedDeletionIsSentAgain() =
        withSeller {
            val address = shirt().ok().json()["address"].asText()
            refuses = { it is DeletionRequestEvent }
            assertEquals("rejected", classified("delete", address).error()["error"].asText())
            assertEquals(5, listings().size)
            refuses = { false }
            classified("delete", address).ok()
            assertEquals(emptyList(), listings())
        }

    @Test
    fun nothingChangesWhileTheVariationsCannotBeRead() =
        withSeller {
            val address = shirt().ok().json()["address"].asText()
            refusesToRead = { it.tags?.containsKey("a") == true }
            for (verb in listOf(listOf("delete", address), listOf("status", address, "sold"), listOf("edit", address, "--price", "5"))) {
                val r = classified(*verb.toTypedArray())
                assertEquals(1, r.exit, "$verb: ${r.stdout}")
                assertEquals("fetch_failed", r.error()["error"].asText())
            }
            assertEquals(5, listings().size)
            assertEquals(emptyList(), listings().filter { it.status() == "sold" })
        }

    @Test
    fun aCollectionThatMissedAProductGetsItInAnEdit() =
        withSeller {
            val collection = classified("collection", "create", "--title", "Summer").ok()
            assertEquals(0, collection.exit)
            val list = runBlocking { engine.store.query<Event>(Filter(kinds = listOf(ProductCollectionEvent.KIND))) }.single() as ProductCollectionEvent
            refuses = { it is ProductCollectionEvent }
            val half = classified("publish", "--title", "Mug", "--price", "5", "--collection", list.dTag())
            assertEquals(1, half.exit)
            val address = half.error()["address"].asText()
            refuses = { false }
            classified("edit", address, "--collection", list.dTag()).ok()

            fun filed() = (runBlocking { engine.store.query<Event>(Filter(kinds = listOf(ProductCollectionEvent.KIND))) }.single() as ProductCollectionEvent).products().map { it.toValue() }
            assertEquals(listOf(address), filed())

            refuses = { it is ProductCollectionEvent }
            val deleted = classified("delete", address)
            assertEquals(1, deleted.exit)
            assertEquals("partial", deleted.error()["error"].asText())
            assertEquals(1, deleted.error()["collections_failed"].size())
            assertEquals(listOf(address), filed())
            assertEquals(emptyList(), listings())
        }
}
