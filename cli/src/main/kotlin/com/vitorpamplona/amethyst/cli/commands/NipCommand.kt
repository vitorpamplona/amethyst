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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.RelaySockets
import com.vitorpamplona.amethyst.cli.TerminalMarkdown
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.nipsOnNostr.NipLinks
import com.vitorpamplona.amethyst.commons.nipsOnNostr.NipTextView
import com.vitorpamplona.amethyst.commons.nipsOnNostr.OfficialNips
import com.vitorpamplona.quartz.experimental.nipsOnNostr.NipTextEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.TcpNoDelaySocketFactory
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.UNLIMITED
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * `amy nip <N>` / `amy nip list` / `amy nip open <N>` — look up a NIP (nak's `nip`).
 * Local-ish and accountless.
 *
 * Resolution order, per request: the canonical `nostr-protocol/nips` git repo
 * **first**, then a fallback search on Nostr (NIP-50 over the NipText kind:30817,
 * wiki kind:30818 and long-form kind:30023) for relays/clients that publish NIPs
 * natively.
 *
 *   nip 46     fetch NIP-46 from the repo (falls back to Nostr on a miss)
 *   nip 7D     hex-suffixed NIPs work too (case-insensitive)
 *   nip list   the repo's NIP index (README), as data; bare `amy nip` is the same
 *   nip open 5 show the NIP in the browser
 */
object NipCommand {
    // Amethyst's default NIP-50-capable search relays (search isn't universal).
    private val SEARCH_RELAYS = DefaultSearchRelayList

    // Quartz's canonical "NIP published on Nostr" kind (NipTextEvent), plus the
    // wiki + long-form kinds clients also use to mirror NIP text.
    private const val NIPTEXT_KIND = NipTextEvent.KIND
    private const val WIKI_KIND = 30818
    private const val LONGFORM_KIND = 30023

    val USAGE: String =
        """
        |amy nip — look up a NIP (stateless)
        |
        |  nip N                        show a NIP (repo first, then a Nostr wiki/long-form fallback)
        |    [--timeout SECS]            (N: decimal or hex-suffixed, e.g. 46 or 7D; default timeout 8s).
        |                                Laid out for reading on a terminal, raw Markdown in a pipe
        |  nip [list]                   list the NIPs of the repo's index, with their titles
        |  nip open N                   open a NIP's page in the browser
        """.trimMargin()

    suspend fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest)
        val word = args.positionalOrNull(0)?.trim() ?: "list"
        if (word == "list") {
            args.rejectUnknown()
            return list()
        }
        if (word == "open") {
            val number = numberOf(args.positional(1, "nip-number"))
            args.rejectUnknown()
            return open(number)
        }
        val slug = numberOf(word)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        // 1. Canonical repo first.
        val url = NipLinks.rawUrl(slug)
        val page = fetch(url)
        if (page is Page.Text) {
            Output.emit(mapOf("nip" to slug, "source" to "repo", "url" to url, "title" to titleOf(page.text), "text" to page.text)) { ansi ->
                val width = System.getenv("COLUMNS")?.toIntOrNull() ?: TerminalMarkdown.DEFAULT_WIDTH
                if (ansi.enabled) TerminalMarkdown(ansi, width).render(page.text) else page.text.trimEnd()
            }
            return 0
        }

        // 2. Fall back to Nostr.
        val repoError = (page as? Page.Failed)?.reason
        val candidates = searchNostr(slug, timeoutMs)
        if (candidates.isEmpty()) {
            return if (repoError != null) {
                Output.error("http_error", "could not read NIP-$slug from the repo ($repoError), and found no matching event on Nostr")
            } else {
                Output.error("not_found", "NIP-$slug not in the repo and no matching wiki/long-form event on Nostr")
            }
        }
        if (repoError != null) System.err.println("warning: could not read the NIPs repo ($repoError)")
        Output.emit(mapOf("nip" to slug, "source" to "nostr", "count" to candidates.size, "events" to candidates))
        return 0
    }

    /** `1` -> `01`, `7d` -> `7D`, `NIP-46` -> `46` (shared with the app). */
    private fun numberOf(input: String): String = NipLinks.normalize(input) ?: throw BadArgs("not a NIP number: '$input' (like 46, 7D or NIP-05; `amy nip list` shows them all)")

    private fun list(): Int {
        val url = NipLinks.INDEX_RAW_URL
        val text =
            when (val page = fetch(url)) {
                is Page.Text -> page.text
                is Page.Missing -> return Output.error("http_error", "the NIP index is not at $url")
                is Page.Failed -> return Output.error("http_error", "could not fetch the NIP index from $url (${page.reason})")
            }
        val nips = OfficialNips.parseIndex(text)
        val result =
            mapOf(
                "source" to "repo",
                "url" to url,
                "nips" to nips.map { mapOf("nip" to it.number, "title" to it.title, "unrecommended" to it.unrecommended, "url" to NipLinks.repoUrl(it.number)) },
                "text" to text,
            )
        Output.emit(result) { ansi ->
            nips.joinToString("\n") { nip ->
                ansi.bold(nip.number) + "  " + nip.title + (nip.unrecommended?.let { ansi.dim(" (unrecommended: $it)") } ?: "")
            }
        }
        return 0
    }

    private fun open(number: String): Int {
        val page = NipLinks.repoUrl(number)
        val opened = launchBrowser(page)
        Output.emit(mapOf("nip" to number, "page_url" to page, "opened" to opened))
        if (opened) return 0
        System.err.println("warning: no browser could be started; the page is $page")
        return 1
    }

    /** The desktop's own opener, as a process: amy runs headless, where `java.awt.Desktop` has none. */
    private fun launchBrowser(url: String): Boolean {
        val os = System.getProperty("os.name").lowercase()
        val command =
            when {
                "mac" in os -> listOf("open", url)
                "win" in os -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
                else -> listOf("xdg-open", url)
            }
        return try {
            val opener =
                ProcessBuilder(command)
                    .withoutKeys()
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            // Some openers stay with the browser they started: still running counts as opened.
            !opener.waitFor(OPENER_SECS, TimeUnit.SECONDS) || opener.exitValue() == 0
        } catch (_: IOException) {
            false
        }
    }

    /**
     * The NIP's descriptive title: the heading under `NIP-46` (`Nostr Remote Signing`), as the app's
     * reader shows it, else the first heading.
     */
    private fun titleOf(markdown: String): String? =
        NipTextView.ofMarkdown("", markdown).title
            ?: markdown
                .lines()
                .firstOrNull { it.startsWith("# ") || it.startsWith("## ") }
                ?.trimStart('#', ' ')
                ?.trim()

    private sealed interface Page {
        class Text(
            val text: String,
        ) : Page

        /** The repo answered that there is no such file. */
        data object Missing : Page

        /** Nothing can be said about the file: the repo was not reached, or refused. */
        class Failed(
            val reason: String,
        ) : Page
    }

    private fun fetch(url: String): Page =
        try {
            LocalOnly
                .httpClient()
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build(),
                ).execute()
                .use { response ->
                    when {
                        response.isSuccessful -> Page.Text(response.body.string())
                        response.code == 404 -> Page.Missing
                        else -> Page.Failed("HTTP ${response.code}")
                    }
                }
        } catch (e: IOException) {
            Page.Failed(e.message ?: "no connection")
        }

    /** NIP-50 search across wiki + long-form for events that document the NIP. */
    private suspend fun searchNostr(
        slug: String,
        timeoutMs: Long,
    ): List<Map<String, Any?>> {
        if (SEARCH_RELAYS.isEmpty()) return emptyList()
        val okhttp = RelaySockets.over(LocalOnly.httpClientBuilder().socketFactory(TcpNoDelaySocketFactory).build())
        val client = RelaySockets.traced(NostrClient(websocketBuilder = BasicOkHttpWebSocket.Builder { okhttp }))
        val filter = Filter(kinds = listOf(NIPTEXT_KIND, WIKI_KIND, LONGFORM_KIND), search = "NIP-$slug", limit = 10)
        val subId = newSubId()
        val events = Channel<Event>(UNLIMITED)
        val done = Channel<NormalizedRelayUrl>(UNLIMITED)
        val remaining = SEARCH_RELAYS.toMutableSet()
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    events.trySend(event)
                }

                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    done.trySend(relay)
                }
            }
        val collected = mutableListOf<Event>()
        try {
            client.connect()
            client.subscribe(subId, SEARCH_RELAYS.associateWith { listOf(filter) }, listener)
            withTimeoutOrNull(timeoutMs) {
                while (remaining.isNotEmpty()) {
                    select<Unit> {
                        events.onReceive { collected.add(it) }
                        done.onReceive { remaining.remove(it) }
                    }
                }
            }
        } finally {
            client.unsubscribe(subId)
            client.close()
            events.close()
            done.close()
        }
        return collected
            .distinctBy { it.id }
            .filter { namesNip(it, slug) }
            .take(10)
            .map { ev ->
                mapOf(
                    "id" to ev.id,
                    "kind" to ev.kind,
                    "pubkey" to ev.pubKey,
                    "title" to (ev.tags.firstOrNull { it.size > 1 && (it[0] == "title" || it[0] == "d") }?.get(1)),
                )
            }
    }

    /** Relays answer a search for `NIP-46` with anything that has a 46 in it: only a title or `d` that names the NIP counts. */
    internal fun namesNip(
        event: Event,
        number: String,
    ): Boolean {
        val named = Regex("(?<![0-9A-Za-z])NIP[-_ ]?0?${number.removePrefix("0")}(?![0-9A-Za-z])", RegexOption.IGNORE_CASE)
        return event.tags.any { tag ->
            tag.size > 1 && (tag[0] == "title" || tag[0] == "d") && (named.containsMatchIn(tag[1]) || tag[1].equals(number, ignoreCase = true))
        }
    }

    private const val OPENER_SECS = 3L
}
