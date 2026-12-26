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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.ErrorDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.IRelayDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.NoticeDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStat
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.SpamDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.concurrent.Volatile

/**
 * Records what the app's own relay pool says to one relay and hears back, for the assistant to
 * diagnose it: every REQ, CLOSE, COUNT, EVENT, AUTH and NEG frame either way, and the
 * connection's news (connecting, connected, dropped, couldn't connect, gave up on an event).
 *
 * It records only between [start] and [stop]: nothing is kept for a relay nobody watches. It
 * listens to the pool, it doesn't drive it, so the app behaves exactly as it would unwatched.
 * EVENT frames are cut to their id, kind, author and size unless [fullEvents], so a busy feed
 * doesn't fill the buffer (and the model's context) with notes.
 */
class RelayWatch(
    val relay: NormalizedRelayUrl,
    private val client: INostrClient,
    val fullEvents: Boolean,
    maxFrames: Int = MAX_FRAMES,
    /** How long it records with nobody reading it: past that, the next frame or [RelayWatches.sweep] stops it. */
    private val idleStopMillis: Long = IDLE_STOP_MILLIS,
    private val now: () -> Long = TimeUtils::nowMillis,
    /** Called once it found itself idle while recording, for its owner to stop it. */
    private val onIdle: (RelayWatch) -> Unit = {},
) {
    /**
     * The longest frame kept, cut when recorded: a home feed's REQ can carry hundreds of KB of
     * author keys, and holding them whole would cost far more memory than a read ever shows.
     */
    val frameChars: Int = if (fullEvents) FULL_FRAME_CHARS else FRAME_CHARS

    val log = FrameLog(maxFrames, MAX_CHARS)

    private val stopped = MutableStateFlow(false)
    val isStopped: Boolean get() = stopped.value

    /** Orders [start] and [stop], so a stop that lands while starting can't leave the listener on the pool. */
    private val lifecycle = KmpLock()

    val startedAtMillis: Long = now()

    /** When the assistant last started, read or looked at it: a watch outlives the screen, not the assistant's interest. */
    @Volatile
    var lastTouchedMillis: Long = startedAtMillis
        private set

    fun touch() {
        lastTouchedMillis = now()
    }

    fun isIdle(nowMillis: Long = now()): Boolean = nowMillis - lastTouchedMillis >= idleStopMillis

    /** False when the frame must not be kept: stopped, or idle, which stops it. */
    private fun recording(): Boolean {
        if (stopped.value) return false
        if (isIdle()) {
            onIdle(this)
            return false
        }
        return true
    }

    // Frames arrive on relay threads; [tallyLock] guards both maps.
    private val tallyLock = KmpLock()
    private val sentByVerb = LinkedHashMap<String, Int>()
    private val receivedByVerb = LinkedHashMap<String, Int>()

    private val listener =
        object : RelayConnectionListener {
            override fun onConnecting(relay: IRelayClient) {
                if (relay.url == this@RelayWatch.relay && recording()) system("The app is connecting")
            }

            override fun onConnected(
                relay: IRelayClient,
                pingMillis: Int,
                compressed: Boolean,
            ) {
                if (relay.url == this@RelayWatch.relay && recording()) system("Connected in ${pingMillis}ms" + if (compressed) " (compressed)" else "")
            }

            override fun onSent(
                relay: IRelayClient,
                cmdStr: String,
                cmd: Command,
                success: Boolean,
            ) {
                if (relay.url != this@RelayWatch.relay || !recording()) return
                count(sentByVerb, cmd.label())
                val text = if (cmd is EventCmd && !fullEvents) eventSummary(cmd.label(), null, cmd.event, cmdStr.length) else clip(cmdStr, frameChars)
                log.append(SessionFrame.Direction.SENT, if (success) text else "$text (not sent: the socket wasn't open)")
            }

            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                if (relay.url != this@RelayWatch.relay || !recording()) return
                count(receivedByVerb, msg.label())
                val text = if (msg is EventMessage && !fullEvents) eventSummary(msg.label(), msg.subId, msg.event, msgStr.length) else clip(msgStr, frameChars)
                log.append(SessionFrame.Direction.RECEIVED, text)
            }

            override fun onDisconnected(relay: IRelayClient) {
                if (relay.url == this@RelayWatch.relay && recording()) system("Disconnected")
            }

            override fun onCannotConnect(
                relay: IRelayClient,
                errorMessage: String,
            ) {
                if (relay.url == this@RelayWatch.relay && recording()) system("Couldn't connect: $errorMessage")
            }

            override fun onEventGaveUp(
                relay: IRelayClient,
                event: Event,
            ) {
                if (relay.url == this@RelayWatch.relay && recording()) system("The app gave up sending event ${event.id} (kind ${event.kind}) after its retries, with no OK")
            }
        }

    fun start() =
        lifecycle.withLock {
            if (stopped.value) return@withLock
            system("Watching the app's traffic with ${relay.url}" + if (client.connectedRelaysFlow().value.contains(relay)) " (connected now)" else " (not connected now)")
            // relay_watch already said so: a first read waits for traffic instead of handing this line back.
            log.markRead(log.lastSeq())
            client.addConnectionListener(listener)
        }

    fun stop(reason: String? = null) =
        lifecycle.withLock {
            if (stopped.value) return@withLock
            stopped.value = true
            client.removeConnectionListener(listener)
            system("Stopped watching" + (reason?.let { ": $it" } ?: ""))
        }

    /** How long it has watched: `12 s`, `5 min`. */
    fun duration(nowMillis: Long = now()): String {
        val seconds = ((nowMillis - startedAtMillis) / 1000).coerceAtLeast(0)
        return if (seconds < 60) "$seconds s" else ageOf(startedAtMillis / 1000, nowMillis / 1000)
    }

    /** Waits up to [timeoutMs] for any frame after [after]; true when one came. */
    suspend fun awaitFrame(
        after: Long,
        timeoutMs: Long,
    ): Boolean = log.awaitFrame(after, timeoutMs, stopped, { stopped.value }) { true }

    /** "12 sent (REQ 8, CLOSE 4); 340 received (EVENT 320, EOSE 8, …)" since [start]. */
    fun tally(): String =
        tallyLock.withLock {
            "${verbs(sentByVerb)} sent; ${verbs(receivedByVerb)} received"
        }

    private fun verbs(byVerb: Map<String, Int>): String {
        val total = byVerb.values.sum()
        if (total == 0) return "0"
        return "$total (" + byVerb.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${it.value}" } + ")"
    }

    private fun count(
        byVerb: MutableMap<String, Int>,
        verb: String,
    ) = tallyLock.withLock { byVerb[verb] = (byVerb[verb] ?: 0) + 1 }

    private fun system(text: String) = log.append(SessionFrame.Direction.SYSTEM, text)

    companion object {
        const val MAX_FRAMES = 2_000

        /** A watch nobody read for this long stops: 15 minutes. */
        const val IDLE_STOP_MILLIS = 15 * 60 * 1000L

        /** How long a kept frame can be: what a read shows of one. */
        const val FRAME_CHARS = 4_000

        /** With whole events: room for a long note or a contact list, still bounded. */
        const val FULL_FRAME_CHARS = 16_000

        /** All of one watch's frames together, about 8 MB of text at most. */
        const val MAX_CHARS = 4_000_000L

        /** An EVENT frame without the event's content, tags and signature: what it is, and how big it was. */
        internal fun eventSummary(
            label: String,
            subId: String?,
            event: Event,
            chars: Int,
        ): String =
            buildString {
                append("[\"").append(label).append("\",")
                if (subId != null) append(JsonPrimitive(subId).toString()).append(',')
                append("{\"id\":\"").append(event.id)
                append("\",\"pubkey\":\"").append(event.pubKey)
                append("\",\"kind\":").append(event.kind)
                append(",\"created_at\":").append(event.createdAt)
                append("}] (").append(chars).append(" chars; content, tags and sig left out)")
            }
    }
}

/**
 * The assistant's [RelayWatch]es, one per relay, at most [max] at a time. A watch nobody read for
 * [idleStopMillis] stops by itself, and [active] tells a screen which relays are watched now.
 */
class RelayWatches(
    private val max: Int = MAX_WATCHES,
    private val idleStopMillis: Long = RelayWatch.IDLE_STOP_MILLIS,
    private val now: () -> Long = TimeUtils::nowMillis,
) {
    private val lock = KmpLock()
    private val watches = LinkedHashMap<NormalizedRelayUrl, RelayWatch>()

    private val _active = MutableStateFlow<List<NormalizedRelayUrl>>(emptyList())

    /** The relays watched now, in the order they started. */
    val active: StateFlow<List<NormalizedRelayUrl>> = _active.asStateFlow()

    fun all(): List<RelayWatch> = lock.withLock { watches.values.toList() }

    operator fun get(relay: NormalizedRelayUrl): RelayWatch? = lock.withLock { watches[relay] }

    /** Starts watching [relay] on [client], or null when [max] relays are watched already. A relay watched already keeps its watch. */
    fun start(
        relay: NormalizedRelayUrl,
        client: INostrClient,
        fullEvents: Boolean,
    ): RelayWatch? {
        val watch =
            lock.withLock {
                watches[relay]?.let {
                    it.touch()
                    return it
                }
                if (watches.size >= max) return null
                RelayWatch(relay, client, fullEvents, idleStopMillis = idleStopMillis, now = now, onIdle = ::stopIdle).also {
                    watches[relay] = it
                    publish()
                }
            }
        watch.start()
        return watch
    }

    fun stop(relay: NormalizedRelayUrl): RelayWatch? = remove(relay)?.also { it.stop() }

    fun stopAll() {
        lock
            .withLock {
                watches.values.toList().also {
                    watches.clear()
                    publish()
                }
            }.forEach { it.stop() }
    }

    /** Stops every watch nobody read for [idleStopMillis]; returns them. */
    fun sweep(): List<RelayWatch> {
        val nowMillis = now()
        return all().filter { it.isIdle(nowMillis) }.onEach(::stopIdle)
    }

    private fun stopIdle(watch: RelayWatch) {
        // Only the watch still registered: a newer one for the same relay keeps going.
        val removed = lock.withLock { if (watches[watch.relay] === watch) remove(watch.relay) else null }
        removed?.stop("no one read it for ${idleStopMillis / 60_000} min")
    }

    private fun remove(relay: NormalizedRelayUrl): RelayWatch? =
        lock.withLock {
            watches.remove(relay)?.also { publish() }
        }

    // Under [lock].
    private fun publish() {
        _active.value = watches.keys.toList()
    }

    /**
     * Sweeps every [everyMillis] while any watch runs, so a watch stops when idle even if its relay
     * went quiet and no screen or tool call looks at it (after a logout, say). Runs until [scope] ends.
     */
    suspend fun sweepWhileWatching(everyMillis: Long = SWEEP_EVERY_MILLIS) {
        active.collectLatest { relays ->
            while (relays.isNotEmpty()) {
                delay(everyMillis)
                sweep()
            }
        }
    }

    companion object {
        const val MAX_WATCHES = 6

        /** How often [sweepWhileWatching] looks: an idle watch stops within this much of its limit. */
        const val SWEEP_EVERY_MILLIS = 30_000L
    }
}

/** What the app knows about one relay right now, as the assistant reads it: [RelayToolServer]'s relay_diagnostics. */
internal object RelayDiagnostics {
    private const val MAX_FILTER_CHARS = 1_500

    fun report(
        relay: NormalizedRelayUrl,
        client: INostrClient,
        stat: RelayStat?,
        watch: RelayWatch?,
        now: Long = TimeUtils.now(),
    ): String =
        buildString {
            append(relay.url).append(" in the app's relay pool\n")
            val connected = relay in client.connectedRelaysFlow().value
            val inPool = relay in client.availableRelaysFlow().value
            append("Connection: ")
            append(
                when {
                    connected -> "connected" + (stat?.pingInMs?.takeIf { it > 0 }?.let { ", $it ms ping" } ?: "") + if (stat?.compression == true) ", compressed" else ""
                    inPool -> "in the pool, not connected now"
                    else -> "not in the pool now (the app connects only when something needs it)"
                },
            )
            append('\n')
            if (stat == null) {
                append("This session: the app hasn't used it\n")
            } else {
                append("This session: ${plural(stat.connectionTentatives, "connection attempt")}, ${stat.connectionCompleted} got through; ")
                append("about ${sizeOf(stat.sentBytes)} sent, ${sizeOf(stat.receivedBytes)} received; ")
                append("${plural(stat.errorCounter, "error")}, ${plural(stat.spamCounter, "spam hit")}\n")
            }

            val requests = client.activeRequests(relay)
            append("\nOpen subscriptions (REQ) the app has on it: ${requests.size}\n")
            requests.forEach { (subId, filters) ->
                append("- ")
                    .append(subId)
                    .append(": ")
                    .append(filtersText(filters))
                    .append('\n')
            }
            val counts = client.activeCounts(relay)
            if (counts.isNotEmpty()) {
                append("Open counts (COUNT): ${counts.size}\n")
                counts.forEach { (subId, filters) ->
                    append("- ")
                        .append(subId)
                        .append(": ")
                        .append(filtersText(filters))
                        .append('\n')
                }
            }
            val pending = client.activeOutboxEvents(relay)
            append("Events sent to it still waiting for its OK: ${pending.size}\n")
            pending.forEach { append("- ${it.id} (kind ${it.kind}, made ${agoOf(it.createdAt, now)})\n") }

            val messages =
                stat
                    ?.messages
                    ?.snapshot()
                    ?.keys
                    ?.sortedByDescending { it.time }
                    .orEmpty()
            append("\nWhat it told the app, newest first (the app keeps the last 100: NOTICEs, CLOSED and OK-false reasons, connection errors, spam): ${messages.size}\n")
            messages.forEach { append("- ").append(messageLine(it, now)).append('\n') }

            append('\n')
            if (watch == null) {
                append("Not watched: relay_watch records every frame the app and this relay exchange from now on.")
            } else {
                append("Watched for ${watch.duration()}: ${watch.tally()}. relay_watch_read shows the frames.")
            }
        }

    private fun filtersText(filters: List<Filter>): String = clip(filters.joinToString(",", "[", "]") { it.toJson() }, MAX_FILTER_CHARS)

    private fun messageLine(
        message: IRelayDebugMessage,
        now: Long,
    ): String {
        val at = "${AssistantTime.formatShort(message.time)} (${agoOf(message.time, now)})"
        return when (message) {
            is NoticeDebugMessage -> "$at ${message.message}"
            is ErrorDebugMessage -> "$at error: ${message.message}"
            is SpamDebugMessage -> "$at spam: the same links came twice (${message.link1}, ${message.link2})"
        }
    }

    internal fun sizeOf(bytes: Int): String =
        when {
            bytes < 1_024 -> "$bytes B"
            bytes < 1_024 * 1_024 -> "${bytes / 1_024} KB"
            else -> "${AssistantTime.oneDecimal(bytes / (1_024.0 * 1_024.0))} MB"
        }
}
