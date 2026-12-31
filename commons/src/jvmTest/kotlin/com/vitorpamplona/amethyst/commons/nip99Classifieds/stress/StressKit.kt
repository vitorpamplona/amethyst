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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.stress

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * What the marketplace's stress runs share. The heavy ones need `-PmarketStress=<folder>` with
 * recorded events as `*.jsonl`; without it they return at once and only the small ones run.
 */
object StressKit {
    val corpusFolder: String? = System.getProperty("marketStress")

    fun corpus(vararg files: String): List<Event> = files.flatMap { name -> File(corpusFolder!!, name).readLines().filter { it.isNotBlank() }.map { Event.fromJson(it) } }

    fun listings(): List<ClassifiedsEvent> = corpus("30402.jsonl").filterIsInstance<ClassifiedsEvent>()

    fun report(line: String) = println("STRESS $line")

    /** Megabytes in use once everything unreachable is gone. */
    fun usedMb(): Double {
        repeat(4) {
            System.gc()
            Thread.sleep(60)
        }
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576.0
    }

    /** Median and worst of [runs] after [warmUp], in milliseconds. */
    fun time(
        runs: Int = 15,
        warmUp: Int = 5,
        action: () -> Unit,
    ): String {
        repeat(warmUp) { action() }
        val took =
            List(runs) {
                val start = System.nanoTime()
                action()
                (System.nanoTime() - start) / 1e6
            }.sorted()
        return "median %.1f ms, max %.1f ms".format(took[runs / 2], took.last())
    }

    fun EventCache.put(event: Event): AddressableNote {
        justConsume(event, null, true)
        return getOrCreateAddressableNote((event as AddressableEvent).address())
    }

    fun id(n: Int) = n.toString(16).padStart(64, '0')

    fun listing(
        n: Int,
        vararg tags: Array<String>,
        by: String = "aa".repeat(32),
        at: Long = n.toLong(),
        d: String = "$n",
        content: String = "",
    ) = ClassifiedsEvent(id(n), by, at, arrayOf(arrayOf("d", d), arrayOf("title", "Thing $d"), arrayOf("price", "${n % 97}", "USD"), *tags), content, "22".repeat(64))
}

/** Relays that answer newest first, and can be slow, closed, or silent. */
class StressRelays(
    private val scope: CoroutineScope,
    private val stored: Map<NormalizedRelayUrl, List<Event>>,
    private val cap: Int = 100,
    private val behaviour: (NormalizedRelayUrl) -> Answer = { Answer.SERVES },
) : INostrClient by EmptyNostrClient() {
    enum class Answer { SERVES, SLOW, CLOSES, SILENT }

    val asked = ArrayList<Pair<NormalizedRelayUrl, Filter>>()

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) = filters.forEach { (relay, list) ->
        list.forEach { asked.add(relay to it) }
        val answer = behaviour(relay)
        if (answer == Answer.SILENT || listener == null) return@forEach
        scope.launch {
            if (answer == Answer.SLOW) delay(4_000)
            if (answer == Answer.CLOSES) {
                listener.onClosed("error: busy", relay, null)
                return@launch
            }
            list.forEach { filter ->
                val any = filter.copy(limit = null)
                stored[relay]
                    .orEmpty()
                    .filter { any.match(it) }
                    .sortedByDescending { it.createdAt }
                    .take(minOf(cap, filter.limit ?: cap))
                    .forEach { listener.onEvent(it, false, relay, null) }
            }
            listener.onEose(relay, null)
        }
    }
}
