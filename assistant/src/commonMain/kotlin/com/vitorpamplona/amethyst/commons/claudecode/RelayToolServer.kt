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

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.devtools.RelayConsoleViewModel
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAwaitingOkThroughAuth
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.streamAllPagesFromPoolWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip04Dm.crypto.EncryptedInfo
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Nostr relays at two levels, for the assistant.
 *
 * High level, on the app's own relay pool, so the user's NIP-42 policy, Tor routing and the
 * outbox's retries all apply: [FETCH] any NIP-01 filters from any relays (paging past a relay's
 * cap on request), [COUNT] them (NIP-45), [SIGN] an event as the user without sending it, and
 * [PUBLISH] an event with each relay's OK, through an AUTH challenge. [ENCRYPT] and [DECRYPT] run
 * the user's signer on a text (NIP-44, or NIP-04 for old payloads) for what the dedicated tools
 * don't cover: a payload pasted in, an encrypted tag or content to build.
 *
 * Low level, a raw WebSocket per [RelaySession] like the Relay Console: [OPEN] one, [SEND] any
 * REQ / CLOSE / COUNT / NEG-* frame and [READ] exactly what the relay answers, [AUTH] answers
 * the relay's challenge with the user's key, [SESSION_PUBLISH] puts an EVENT on that socket, and
 * [CLOSE]. Nothing on these sockets is automatic.
 *
 * Reading, counting and raw REQs run without asking. Everything that signs as the user asks
 * every time ([ALWAYS_ASK]); logging in to a relay asks once ([AUTH] is neither).
 */
class RelayToolServer(
    private val accountOf: () -> Account,
    private val websocketBuilder: () -> WebsocketBuilder,
    private val sessions: RelaySessions = RelaySessions(),
    private val maxCollect: Int = MAX_COLLECT,
    private val relayStatsOf: () -> RelayStats? = { null },
) : HostToolServer,
    ApprovalCards {
    /** On the screen's account, with sockets from the app's builder (Tor, proxies) like the Relay Console. */
    constructor(
        accountViewModel: BaseAccountViewModel,
        sessions: RelaySessions = RelaySessions(),
    ) : this({ accountViewModel.account }, { accountViewModel.host.websocketBuilder }, sessions, relayStatsOf = { accountViewModel.host.relayStats })

    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountOf()

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in SIGNS && !account.isWriteable()) return readOnlyRefusal("Nothing was signed.")
        return try {
            when (tool) {
                FETCH -> fetch(arguments)
                COUNT -> count(arguments)
                SIGN -> sign(arguments)
                ENCRYPT -> encrypt(arguments)
                DECRYPT -> decrypt(arguments)
                PUBLISH -> publish(arguments)
                OPEN -> open(arguments)
                SEND -> send(arguments)
                READ -> read(arguments)
                AUTH -> auth(arguments)
                SESSION_PUBLISH -> sessionPublish(arguments)
                CLOSE -> close(arguments)
                SESSIONS -> HostToolResult(sessionsText())
                DIAGNOSE -> diagnose(arguments)
                WATCH -> watch(arguments)
                WATCH_READ -> watchRead(arguments)
                WATCH_STOP -> watchStop(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    // ---- high level: the app's relay pool ----

    private suspend fun fetch(arguments: JsonObject): HostToolResult {
        val filters = filtersOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val relays = relaysOrDefault(arguments) { account.lookupRelays().toList() }.let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val maxEvents = arguments.longIn("max_events", DEFAULT_MAX_EVENTS.toLong(), 1L..MAX_EVENTS.toLong()).toInt()
        val timeoutMs = arguments.longIn("timeout_seconds", DEFAULT_TIMEOUT_S, 1L..MAX_TIMEOUT_S) * 1000
        val allPages = arguments.bool("all_pages") == true
        val store = arguments.bool("store") != false
        val brief = arguments.string("format") == "brief"

        val byRelay = relays.associateWith { filters }
        // Relays answer on their own threads: [lock] guards these four and [capped].
        val lock = KmpLock()
        val found = HashMap<String, Event>()
        val seenOn = HashMap<String, MutableSet<NormalizedRelayUrl>>()
        val invalid = HashSet<String>()
        val status = HashMap<NormalizedRelayUrl, String>()

        // Stops the walk once MAX_COLLECT events are in: a filter without a limit would otherwise
        // page through a relay's whole history, holding every event, until the timeout.
        var capped = false
        var stopWalk: () -> Unit = {}

        val accept: suspend (NormalizedRelayUrl, Event) -> Boolean = { relay, event ->
            val known =
                lock.withLock {
                    when {
                        event.id in invalid -> Seen.INVALID
                        event.id in found -> Seen.FOUND.also { seenOn.getOrPut(event.id) { HashSet() }.add(relay) }
                        found.size >= maxCollect -> if (capped) Seen.FULL else Seen.FILLED.also { capped = true }
                        else -> Seen.NEW
                    }
                }
            when (known) {
                Seen.INVALID, Seen.FULL -> {
                    false
                }

                Seen.FILLED -> {
                    stopWalk()
                    false
                }

                Seen.FOUND -> {
                    // Files the extra relay on the note too, as the feeds do.
                    if (store) account.cache.justConsume(event, relay, wasVerified = true)
                    true
                }

                Seen.NEW -> {
                    if (!event.verify()) {
                        lock.withLock { invalid.add(event.id) }
                        false
                    } else {
                        lock.withLock {
                            found[event.id] = event
                            seenOn.getOrPut(event.id) { HashSet() }.add(relay)
                        }
                        if (store) account.cache.justConsume(event, relay, wasVerified = true)
                        true
                    }
                }
            }
        }

        val finished =
            withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val walk =
                        launch(start = CoroutineStart.LAZY) {
                            if (allPages) {
                                // The streaming walk keeps only the ids it has seen, not a second copy of every event.
                                account.client.streamAllPagesFromPoolWithHooks(
                                    filters = byRelay,
                                    idleTimeoutMs = PAGE_IDLE_MS,
                                    onRelayResult = { relay, result -> lock.withLock { status[relay] = result.end.name.lowercase() + (result.message?.let { ": $it" } ?: "") } },
                                ) { relay, event -> accept(relay, event) }
                            } else {
                                val result = account.client.fetchAllWithHooks(filters = byRelay, idleTimeoutMs = FETCH_TIMEOUT_MS) { relay, event -> accept(relay, event) }
                                lock.withLock { result.doneReasons.forEach { (relay, reason) -> status[relay] = reason } }
                                lock.withLock { result.stalled.forEach { status[it] = "no answer (went silent)" } }
                            }
                        }
                    stopWalk = { walk.cancel() }
                    walk.start()
                    walk.join()
                }
                true
            } != null || lock.withLock { capped }

        // The walk is over: nothing writes these any more.
        val events = lock.withLock { found.values.toList() }.sortedByDescending { it.createdAt }
        val perRelay = HashMap<NormalizedRelayUrl, Int>()
        seenOn.values.forEach { on -> on.forEach { perRelay[it] = (perRelay[it] ?: 0) + 1 } }
        val shown = events.take(maxEvents)
        val text = StringBuilder()
        text.append("Found ${plural(events.size, "event")} on ${plural(relays.size, "relay")}")
        if (capped) {
            text.append(" (stopped at $maxCollect: give the filters a limit, a since or until, or narrow them)")
        } else if (!finished) {
            text.append(" before the ${timeoutMs / 1000}s limit (some relays were still sending)")
        }
        if (events.size > shown.size) text.append("; showing the newest ${shown.size} (raise max_events, up to $MAX_EVENTS, or narrow the filter)")
        text.append(".\n")
        if (invalid.isNotEmpty()) text.append("Dropped ${plural(invalid.size, "event")} whose signature didn't verify.\n")
        text.append("Relays:\n")
        relays.forEach { relay ->
            val count = perRelay[relay] ?: 0
            text.append(
                "- ${relay.url}: ${status[relay] ?: if (capped) {
                    "stopped"
                } else if (finished) {
                    "no answer"
                } else {
                    "still running"
                }}, $count\n",
            )
        }
        text.append(if (brief) "Events (newest first):\n" else "Events (newest first, one JSON per line):\n")
        appendWithinBudget(text, shown.map { event -> if (brief) briefLine(event) else event.toJson() }, "events")
        return HostToolResult(text.toString())
    }

    private suspend fun count(arguments: JsonObject): HostToolResult {
        val filters = filtersOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val relays = relaysOrDefault(arguments) { account.lookupRelays().toList() }.let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val results = account.client.count(relays.associateWith { filters }, idleTimeoutMs = COUNT_TIMEOUT_MS)
        val text = StringBuilder("NIP-45 counts (relays count on their own; the same event on two relays counts twice):\n")
        relays.forEach { relay ->
            val result = results[relay]
            text.append("- ${relay.url}: ")
            text.append(if (result == null) "no count (the relay doesn't support COUNT, refused it, or didn't answer)" else "${result.count}${if (result.approximate) " (approximate)" else ""}")
            text.append("\n")
        }
        return HostToolResult(text.toString())
    }

    private suspend fun sign(arguments: JsonObject): HostToolResult {
        val input = eventInputOf(arguments["event"]).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val template = (input as? EventInput.Template)?.template ?: return HostToolResult("That event is signed already: nothing to sign.", isError = true)
        val event = account.signer.sign<Event>(template)
        return HostToolResult("Signed (not published):\n${event.toJson()}")
    }

    private suspend fun encrypt(arguments: JsonObject): HostToolResult {
        val text = arguments.string("text")?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give `text`: what to encrypt.", isError = true)
        val to = pubkeyOf(arguments.string("to")) ?: return HostToolResult(peerShape("to"), isError = true)
        val scheme = schemeOf(arguments.string("scheme")) ?: return HostToolResult(SCHEME_SHAPE, isError = true)
        val ciphertext =
            when (scheme) {
                Scheme.NIP44 -> account.signer.nip44Encrypt(text, to)
                Scheme.NIP04 -> account.signer.nip04Encrypt(text, to)
            }
        return HostToolResult("Encrypted with ${scheme.label} for ${Hex.decode(to).toNpub()} (not sent):\n$ciphertext")
    }

    private suspend fun decrypt(arguments: JsonObject): HostToolResult {
        val ciphertext = arguments.string("ciphertext")?.trim()?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give `ciphertext`: what to decrypt.", isError = true)
        val from = pubkeyOf(arguments.string("from")) ?: return HostToolResult(peerShape("from"), isError = true)
        val scheme = if (EncryptedInfo.isNIP04(ciphertext)) Scheme.NIP04 else Scheme.NIP44
        val text = account.signer.decrypt(ciphertext, from)
        val shown = if (text.length > OUTPUT_BUDGET) text.take(OUTPUT_BUDGET) + "\n(${text.length - OUTPUT_BUDGET} more characters left out)" else text
        return HostToolResult("Decrypted (${scheme.label}), between the user and ${Hex.decode(from).toNpub()}:\n$shown")
    }

    private suspend fun publish(arguments: JsonObject): HostToolResult {
        val input = eventInputOf(arguments["event"]).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val given = relaysOf(arguments)?.let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val event =
            when (input) {
                is EventInput.Signed -> input.event
                is EventInput.Template -> account.signer.sign(input.template)
            }
        val relays = given?.toSet() ?: account.computeRelayListToBroadcast(event)
        if (relays.isEmpty()) return HostToolResult("There's no relay to send it to: give `relays`.", isError = true)
        account.cache.justConsume(event, null, wasVerified = true)
        val results = account.client.publishAwaitingOkThroughAuth(event, relays, timeoutInSeconds = PUBLISH_TIMEOUT_S)
        val accepted = results.count { it.value.accepted }
        val text = StringBuilder("Event ${event.id} (kind ${event.kind}): $accepted of ${plural(relays.size, "relay")} accepted it.\n")
        relays.forEach { relay -> text.append("- ${relay.url}: ${verdictOf(results[relay])}\n") }
        if (input is EventInput.Template) text.append("The signed event:\n${event.toJson()}")
        return HostToolResult(text.toString(), isError = accepted == 0)
    }

    // ---- low level: raw sockets ----

    private suspend fun open(arguments: JsonObject): HostToolResult {
        val text = arguments.string("relay") ?: return HostToolResult("Give `relay`: the relay's address (wss://…).", isError = true)
        val relay = RelayUrlNormalizer.normalizeOrNull(text.trim()) ?: return HostToolResult("$text isn't a relay address.", isError = true)
        val session =
            sessions.open(relay, websocketBuilder())
                ?: return HostToolResult("${RelaySessions.MAX_SESSIONS} sessions are open already: close one with $CLOSE first.\n${sessionsText()}", isError = true)
        val state = session.awaitConnected(CONNECT_TIMEOUT_MS)
        // A relay may send its AUTH challenge right away: let it land before answering.
        if (state == RelaySession.State.OPEN) session.awaitFrame(session.lastSeq(), GREETING_MS) { it.direction == SessionFrame.Direction.RECEIVED }
        val frames = drain(session)
        val head =
            when (state) {
                RelaySession.State.OPEN -> "Session ${session.id} is open to ${relay.url} (${session.pingMillis}ms)."
                RelaySession.State.CONNECTING -> "Session ${session.id} is still connecting to ${relay.url} after ${CONNECT_TIMEOUT_MS / 1000}s; $READ will show when it opens."
                RelaySession.State.CLOSED -> "Session ${session.id} couldn't connect to ${relay.url}."
            }
        return HostToolResult(head + "\n" + frames, isError = state == RelaySession.State.CLOSED)
    }

    private suspend fun send(arguments: JsonObject): HostToolResult {
        val session = sessionOf(arguments) ?: return noSession(arguments)
        val frame = frameOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val label = RelayConsoleViewModel.labelOf(frame)
        when (label) {
            "EVENT" -> return HostToolResult("EVENT frames go through $SESSION_PUBLISH, which the user approves.", isError = true)
            "AUTH" -> return HostToolResult("AUTH frames go through $AUTH, which signs the relay's challenge with the user's key.", isError = true)
        }
        val before = session.lastSeq()
        if (!session.send(frame)) return HostToolResult("Not sent: session ${session.id} is ${session.state.value.name.lowercase()}.\n" + drain(session), isError = true)
        val subId = RelayConsoleViewModel.subIdOf(frame)
        val waitMs = arguments.longIn("wait_ms", DEFAULT_SEND_WAIT_MS, 0L..MAX_WAIT_MS)
        if (waitMs > 0) {
            session.awaitFrame(before, waitMs) { f ->
                f.direction == SessionFrame.Direction.RECEIVED && (subId == null || endsSub(f, subId))
            }
        }
        return HostToolResult("Sent ${label ?: "the frame"}.\n" + drain(session))
    }

    private suspend fun read(arguments: JsonObject): HostToolResult {
        val session = sessionOf(arguments) ?: return noSession(arguments)
        val waitMs = arguments.longIn("wait_ms", DEFAULT_READ_WAIT_MS, 0L..MAX_WAIT_MS)
        if (session.unread().none { it.direction != SessionFrame.Direction.SENT } && waitMs > 0) {
            session.awaitFrame(session.cursor, waitMs) { it.direction != SessionFrame.Direction.SENT }
        }
        val max = arguments.longIn("max_frames", DEFAULT_MAX_FRAMES.toLong(), 1L..MAX_FRAMES_PER_READ.toLong()).toInt()
        return HostToolResult(stateLine(session) + "\n" + drain(session, max))
    }

    private suspend fun auth(arguments: JsonObject): HostToolResult {
        val session = sessionOf(arguments) ?: return noSession(arguments)
        val challenge = session.challenge ?: return HostToolResult("${session.relay.url} hasn't sent an AUTH challenge on session ${session.id} (or it was answered already).", isError = true)
        val event = RelayAuthEvent.create(session.relay, challenge, account.signer)
        val before = session.lastSeq()
        if (!session.send(AuthCmd(event).toJson())) return HostToolResult("Not sent: session ${session.id} is ${session.state.value.name.lowercase()}.", isError = true)
        session.awaitFrame(before, OK_WAIT_MS) { it.direction == SessionFrame.Direction.RECEIVED && isOkFor(it, event.id) }
        return HostToolResult("Answered the challenge as ${Hex.decode(account.signer.pubKey).toNpub()} (AUTH event ${event.id}).\n" + drain(session))
    }

    private suspend fun sessionPublish(arguments: JsonObject): HostToolResult {
        val session = sessionOf(arguments) ?: return noSession(arguments)
        val input = eventInputOf(arguments["event"]).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val event =
            when (input) {
                is EventInput.Signed -> input.event
                is EventInput.Template -> account.signer.sign(input.template)
            }
        val before = session.lastSeq()
        if (!session.send(EventCmd(event).toJson())) return HostToolResult("Not sent: session ${session.id} is ${session.state.value.name.lowercase()}.", isError = true)
        session.awaitFrame(before, OK_WAIT_MS) { it.direction == SessionFrame.Direction.RECEIVED && isOkFor(it, event.id) }
        val signed = if (input is EventInput.Template) "\nThe signed event:\n${event.toJson()}" else ""
        return HostToolResult("Sent EVENT ${event.id} to ${session.relay.url}. A relay that answers auth-required wants $AUTH first, then the event again.\n" + drain(session) + signed)
    }

    private fun close(arguments: JsonObject): HostToolResult {
        val id = arguments.string("session")?.trim()
        if (id == "all") {
            sessions.closeSessions()
            return HostToolResult("Closed every session.")
        }
        val session = sessionOf(arguments) ?: return noSession(arguments)
        val rest = drain(session)
        sessions.close(session.id)
        return HostToolResult("Closed session ${session.id} to ${session.relay.url}.\n$rest")
    }

    private fun sessionsText(): String {
        val all = sessions.all()
        if (all.isEmpty()) return "No sessions are open. $OPEN opens one."
        return "Sessions:\n" + all.joinToString("\n") { "- ${it.id}: ${it.relay.url}, ${it.state.value.name.lowercase()}, ${it.unread().count { f -> f.direction != SessionFrame.Direction.SENT }} unread" + (it.challenge?.let { " (AUTH challenge waiting)" } ?: "") }
    }

    // ---- the app's own traffic with one relay ----

    private fun diagnose(arguments: JsonObject): HostToolResult {
        val relay = relayArg(arguments) ?: return HostToolResult(RELAY_SHAPE, isError = true)
        // A peek: RelayStats.get would make an entry for a relay the app never used.
        val stat = relayStatsOf()?.snapshot()?.get(relay)
        sessions.watches.sweep()
        val watch = sessions.watches[relay]?.also { it.touch() }
        return HostToolResult(clip(RelayDiagnostics.report(relay, account.client, stat, watch), OUTPUT_BUDGET))
    }

    private suspend fun watch(arguments: JsonObject): HostToolResult {
        val relay = relayArg(arguments) ?: return HostToolResult(RELAY_SHAPE, isError = true)
        val full = arguments.bool("full_events") == true
        sessions.watches.sweep()
        sessions.watches[relay]?.let {
            it.touch()
            val mode = if (it.fullEvents) "with whole events" else "with events cut to id, kind and author"
            val change = if (it.fullEvents != full) " To change that, $WATCH_STOP it and watch it again." else ""
            return HostToolResult("Already watching ${relay.url} $mode, for ${it.duration()}. $WATCH_READ shows what came since.$change")
        }
        val watch =
            sessions.watches.start(relay, account.client, full)
                ?: return HostToolResult("${RelayWatches.MAX_WATCHES} relays are watched already: stop one with $WATCH_STOP first.\n${watchesText()}", isError = true)
        return HostToolResult(
            "Watching the app's traffic with ${relay.url}" + (if (watch.fullEvents) ", whole events included" else ", events cut to id, kind and author") +
                ". Nothing is resent: subscriptions already open show in $DIAGNOSE, and only what the app sends or hears from now on is recorded. " +
                "Ask the user to do what goes wrong, then call $WATCH_READ.",
        )
    }

    private suspend fun watchRead(arguments: JsonObject): HostToolResult {
        sessions.watches.sweep()
        val watch = watchOf(arguments) ?: return noWatch(arguments)
        watch.touch()
        val waitMs = arguments.longIn("wait_ms", DEFAULT_READ_WAIT_MS, 0L..MAX_WAIT_MS)
        if (watch.log.unread().isEmpty() && waitMs > 0) watch.awaitFrame(watch.log.cursor, waitMs)
        val max = arguments.longIn("max_frames", DEFAULT_MAX_FRAMES.toLong(), 1L..MAX_FRAMES_PER_READ.toLong()).toInt()
        return HostToolResult(watchHead(watch) + "\n" + drainWatch(watch, max))
    }

    private fun watchStop(arguments: JsonObject): HostToolResult {
        if (arguments.string("relay")?.trim() == "all") {
            sessions.watches.stopAll()
            return HostToolResult("Stopped every watch.")
        }
        val watch = watchOf(arguments) ?: return noWatch(arguments)
        sessions.watches.stop(watch.relay)
        val head = watchHead(watch)
        return HostToolResult("Stopped watching ${watch.relay.url}. $head\n" + drainWatch(watch, DEFAULT_MAX_FRAMES))
    }

    private fun relayArg(arguments: JsonObject): NormalizedRelayUrl? = arguments.string("relay")?.trim()?.let { RelayUrlNormalizer.normalizeOrNull(it) }

    private fun watchOf(arguments: JsonObject): RelayWatch? {
        if (arguments.string("relay") == null) return sessions.watches.all().singleOrNull()
        return relayArg(arguments)?.let { sessions.watches[it] }
    }

    private fun noWatch(arguments: JsonObject): HostToolResult =
        HostToolResult(
            (arguments.string("relay")?.let { "${it.trim()} isn't watched (a watch stops after $IDLE_STOP_MINUTES min with no $WATCH_READ, or when the user stops it). " } ?: "Give `relay`. ") +
                watchesText(),
            isError = true,
        )

    private fun watchesText(): String {
        val all = sessions.watches.all()
        if (all.isEmpty()) return "No relay is watched. $WATCH starts one."
        return "Watched:\n" + all.joinToString("\n") { "- ${it.relay.url}, for ${it.duration()}, ${it.log.unread().size} unread" }
    }

    private fun watchHead(watch: RelayWatch): String = "${watch.relay.url}, watched for ${watch.duration()}: ${watch.tally()}."

    /**
     * The unread frames of [watch], at most [max], marked read: → the app sent, ← the relay sent,
     * • the connection; each with its time since the watch began.
     */
    private fun drainWatch(
        watch: RelayWatch,
        max: Int,
    ): String {
        val dropped = watch.log.droppedUnread()
        val unread = watch.log.unread()
        val text = StringBuilder()
        if (dropped > 0) text.append("($dropped older frames were dropped before this read: a watch keeps the last ${RelayWatch.MAX_FRAMES}; read more often)\n")
        if (unread.isEmpty()) return text.append("(nothing new)").toString()
        var last = 0L
        var shown = 0
        for (frame in unread) {
            if (shown >= max) break
            val arrow =
                when (frame.direction) {
                    SessionFrame.Direction.SENT -> "→ "
                    SessionFrame.Direction.RECEIVED -> "← "
                    SessionFrame.Direction.SYSTEM -> "• "
                }
            // Frames were cut to the watch's frameChars when recorded.
            val line = "+" + secondsSince(watch.startedAtMillis, frame.atMillis) + " " + arrow + frame.text
            if (text.length + line.length > OUTPUT_BUDGET && shown > 0) break
            text.append(line).append('\n')
            last = frame.seq
            shown++
        }
        watch.log.markRead(last)
        val left = unread.count { it.seq > last }
        if (left > 0) text.append("($left more frames: call $WATCH_READ again)\n")
        return text.toString().trimEnd()
    }

    // ---- helpers ----

    private fun sessionOf(arguments: JsonObject): RelaySession? = sessions[arguments.string("session")] ?: sessions.all().singleOrNull()?.takeIf { arguments.string("session") == null }

    private fun noSession(arguments: JsonObject): HostToolResult =
        HostToolResult(
            (arguments.string("session")?.let { "There's no session $it. " } ?: "Give `session`. ") + sessionsText(),
            isError = true,
        )

    private fun stateLine(session: RelaySession): String =
        "Session ${session.id} (${session.relay.url}) is ${session.state.value.name.lowercase()}" +
            (session.challenge?.let { "; the relay's AUTH challenge is waiting ($AUTH answers it)" } ?: "") + "."

    /** The unread frames the relay sent and the connection's own lines, at most [max], marked read. */
    private fun drain(
        session: RelaySession,
        max: Int = DEFAULT_MAX_FRAMES,
    ): String {
        val unread = session.unread()
        val received = unread.filter { it.direction != SessionFrame.Direction.SENT }
        if (received.isEmpty()) {
            unread.lastOrNull()?.let { session.markRead(it.seq) }
            return "(no frames from the relay yet)"
        }
        val text = StringBuilder()
        var used = 0
        var last = 0L
        var shown = 0
        for (frame in received) {
            if (shown >= max) break
            val line = (if (frame.direction == SessionFrame.Direction.SYSTEM) "• " else "← ") + clip(frame.text, MAX_FRAME_CHARS)
            if (used + line.length > OUTPUT_BUDGET && shown > 0) break
            text.append(line).append('\n')
            used += line.length
            last = frame.seq
            shown++
        }
        // Sent frames before the last shown one count as read too.
        session.markRead(last)
        val left = received.count { it.seq > last }
        if (left > 0) text.append("($left more frames: call $READ again)\n")
        return text.toString().trimEnd()
    }

    /** Whether [frame] ends the subscription or query [subId]: its EOSE, CLOSED, COUNT or NEG answer. */
    private fun endsSub(
        frame: SessionFrame,
        subId: String,
    ): Boolean = frame.label in SUB_ENDS && RelayConsoleViewModel.subIdOf(frame.text) == subId

    private fun isOkFor(
        frame: SessionFrame,
        eventId: String,
    ): Boolean = frame.label == "OK" && frame.text.contains(eventId)

    private fun relaysOrDefault(
        arguments: JsonObject,
        default: () -> List<NormalizedRelayUrl>,
    ): Parsed<List<NormalizedRelayUrl>> {
        val relays =
            when (val given = relaysOf(arguments)) {
                null -> default()
                is Parsed.Problem -> return given
                is Parsed.Ok -> given.value
            }
        return when {
            relays.isEmpty() -> Parsed.Problem("The account has no relays to ask: give `relays`.")
            relays.size > MAX_RELAYS -> Parsed.Problem("At most $MAX_RELAYS relays per call.")
            else -> Parsed.Ok(relays)
        }
    }

    private fun briefLine(event: Event): String {
        val author = account.cache.getUserIfExists(event.pubKey)?.toBestDisplayName() ?: event.pubKey.take(12)
        return "${event.id} · kind ${event.kind} · $author · ${agoOf(event.createdAt)} · ${shorten(event.content, BRIEF_CHARS)}"
    }

    // ---- approval cards ----

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? =
        when (tool) {
            SIGN -> {
                (eventInputOf(arguments["event"]) as? Parsed.Ok)?.value?.let { input ->
                    ApprovalCard(listOfNotNull(phrase(CardKey.EVENT_SIGN_ONLY, verbatim(kindText(input)))) + detailLines(input))
                }
            }

            ENCRYPT -> {
                val to = pubkeyOf(arguments.string("to"))
                val scheme = schemeOf(arguments.string("scheme"))
                val text = arguments.string("text")
                if (to == null || scheme == null || text.isNullOrEmpty()) {
                    null
                } else {
                    cardOf(phrase(CardKey.ENCRYPT_TEXT, personOf(to), verbatim(scheme.label)), phrase(CardKey.EVENT_CONTENT, quoted(shorten(text, CARD_CONTENT_CHARS))))
                }
            }

            DECRYPT -> {
                pubkeyOf(arguments.string("from"))?.let { cardOf(phrase(CardKey.DECRYPT_TEXT, personOf(it))) }
            }

            PUBLISH -> {
                (eventInputOf(arguments["event"]) as? Parsed.Ok)?.value?.let { input ->
                    val relays = (relaysOf(arguments) as? Parsed.Ok)?.value
                    val where =
                        when {
                            relays != null -> itemsOf(relays.map { it.url })
                            input is EventInput.Signed -> itemsOf(account.computeRelayListToBroadcast(input.event).map { it.url })
                            else -> phrase(CardKey.THE_APPS_PICK)
                        }
                    publishCard(input, where)
                }
            }

            SESSION_PUBLISH -> {
                val session = sessionOf(arguments)
                (eventInputOf(arguments["event"]) as? Parsed.Ok)?.value?.let { input ->
                    publishCard(input, verbatim(session?.relay?.url ?: arguments.string("session").orEmpty()))
                }
            }

            AUTH -> {
                val session = sessionOf(arguments)
                cardOf(phrase(CardKey.RELAY_AUTH, verbatim(session?.relay?.url ?: arguments.string("session").orEmpty())))
            }

            else -> {
                null
            }
        }

    /** The user themselves, a known person's name, or the start of their key. */
    private fun personOf(pubkey: HexKey): CardText =
        if (pubkey == account.signer.pubKey) {
            phrase(CardKey.YOURSELF)
        } else {
            personCard(account.cache.getOrCreateUser(pubkey))
        }

    private fun publishCard(
        input: EventInput,
        where: CardText,
    ): ApprovalCard =
        when (input) {
            is EventInput.Template -> {
                ApprovalCard(listOf(phrase(CardKey.EVENT_PUBLISH, verbatim(kindText(input)), where)) + detailLines(input))
            }

            is EventInput.Signed -> {
                val author = if (input.event.pubKey == account.signer.pubKey) phrase(CardKey.YOURSELF) else personCard(account.cache.getOrCreateUser(input.event.pubKey))
                ApprovalCard(listOf(phrase(CardKey.EVENT_SEND_SIGNED, author, verbatim(input.kind.toString()), where)) + detailLines(input))
            }
        }

    /** What the event says, and a warning when it overwrites one of the user's own replaceable events. */
    private fun detailLines(input: EventInput): List<CardText> {
        val mine = input is EventInput.Template || (input as EventInput.Signed).event.pubKey == account.signer.pubKey
        val replaces = mine && kindClassOf(input.kind).let { it == KindClass.REPLACEABLE || it == KindClass.ADDRESSABLE }
        return listOfNotNull(
            if (replaces) phrase(CardKey.EVENT_REPLACES, verbatim(kindText(input))) else null,
            input.content.takeIf { it.isNotBlank() }?.let { phrase(CardKey.EVENT_CONTENT, quoted(shorten(it, CARD_CONTENT_CHARS))) },
            input.tags.takeIf { it.isNotEmpty() }?.let { tags ->
                val shown = tags.take(CARD_TAGS).map { tag -> shorten(tag.joinToString(" "), CARD_TAG_CHARS) }
                phrase(CardKey.EVENT_TAGS, itemsOf(if (tags.size > CARD_TAGS) shown + "+${tags.size - CARD_TAGS}" else shown))
            },
        )
    }

    private fun kindText(input: EventInput): String = if (kindClassOf(input.kind) == KindClass.ADDRESSABLE) "${input.kind} “${dTagOf(input.tags)}”" else input.kind.toString()

    companion object {
        const val NAME = "amethyst-relays"
        const val FETCH = "fetch_events"
        const val COUNT = "count_events"
        const val SIGN = "sign_event"
        const val ENCRYPT = "encrypt_text"
        const val DECRYPT = "decrypt_text"
        const val PUBLISH = "publish_event"
        const val OPEN = "relay_open"
        const val SEND = "relay_send"
        const val READ = "relay_read"
        const val AUTH = "relay_auth"
        const val SESSION_PUBLISH = "relay_publish"
        const val CLOSE = "relay_close"
        const val SESSIONS = "relay_sessions"
        const val DIAGNOSE = "relay_diagnostics"
        const val WATCH = "relay_watch"
        const val WATCH_READ = "relay_watch_read"
        const val WATCH_STOP = "relay_watch_stop"
        private const val IDLE_STOP_MINUTES = RelayWatch.IDLE_STOP_MILLIS / 60_000

        private const val RELAY_SHAPE = "Give `relay`: the relay's address, like wss://relay.example.com."

        /** "12.345s": how long after [startMillis] [atMillis] was. */
        internal fun secondsSince(
            startMillis: Long,
            atMillis: Long,
        ): String {
            val ms = (atMillis - startMillis).coerceAtLeast(0)
            return "${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')}s"
        }

        private const val TAG = "RelayToolServer"

        /**
         * Every call that signs an event as the user and hands it out, or runs the user's key on a
         * text: an encryption speaks as the user, a decryption sends private text to the model.
         */
        val ALWAYS_ASK = setOf(SIGN, ENCRYPT, DECRYPT, PUBLISH, SESSION_PUBLISH)

        /** The calls that need the user's key. */
        private val SIGNS = ALWAYS_ASK + AUTH

        /** Reading, counting, raw REQs and the sockets themselves: they run without asking. */
        val READ_ONLY_TOOLS = listOf(FETCH, COUNT, OPEN, SEND, READ, CLOSE, SESSIONS, DIAGNOSE, WATCH, WATCH_READ, WATCH_STOP)

        /** How a text is encrypted: NIP-44 v2, or NIP-04 for the old DMs and lists that still use it. */
        internal enum class Scheme(
            val label: String,
        ) {
            NIP44("NIP-44"),
            NIP04("NIP-04"),
        }

        /** The scheme `scheme` names, NIP-44 when left out; null when it names neither. */
        internal fun schemeOf(text: String?): Scheme? =
            when (
                text
                    ?.trim()
                    ?.lowercase()
                    ?.replace("-", "")
                    ?.replace("_", "")
            ) {
                null, "", "nip44", "44" -> Scheme.NIP44
                "nip04", "04", "4" -> Scheme.NIP04
                else -> null
            }

        private fun peerShape(argument: String) = "Give `$argument`: the other person's npub1…, nprofile1… or hex key (the user's own key for something encrypted to themselves)."

        private const val SCHEME_SHAPE = "`scheme` is \"nip44\" (the default) or \"nip04\"."

        private val SUB_ENDS = setOf("EOSE", "CLOSED", "COUNT", "NEG-MSG", "NEG-ERR")

        const val DEFAULT_MAX_EVENTS = 50
        const val MAX_EVENTS = 500
        const val MAX_RELAYS = 30

        /** How many events one fetch collects at most before it stops asking. */
        const val MAX_COLLECT = 5_000
        private const val DEFAULT_TIMEOUT_S = 20L
        private const val MAX_TIMEOUT_S = 120L
        private const val PAGE_IDLE_MS = 15_000L
        private const val COUNT_TIMEOUT_MS = 10_000L
        private const val PUBLISH_TIMEOUT_S = 15L
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val GREETING_MS = 700L
        private const val OK_WAIT_MS = 10_000L
        private const val DEFAULT_SEND_WAIT_MS = 5_000L
        private const val DEFAULT_READ_WAIT_MS = 3_000L
        private const val MAX_WAIT_MS = 30_000L
        private const val DEFAULT_MAX_FRAMES = 200
        private const val MAX_FRAMES_PER_READ = 1_000
        private const val MAX_FRAME_CHARS = 4_000
        private const val BRIEF_CHARS = 160
        private const val CARD_CONTENT_CHARS = 280
        private const val CARD_TAGS = 12
        private const val CARD_TAG_CHARS = 80

        /** How much text one answer carries at most, so a large fetch doesn't flood the model's context. */
        const val OUTPUT_BUDGET = 60_000

        /** Appends [items] one per line while they fit in [OUTPUT_BUDGET], then says how many were left out. */
        internal fun appendWithinBudget(
            text: StringBuilder,
            items: List<String>,
            noun: String,
        ) {
            var shown = 0
            for (item in items) {
                if (text.length + item.length > OUTPUT_BUDGET && shown > 0) break
                text.append(item).append('\n')
                shown++
            }
            if (shown < items.size) text.append("(${items.size - shown} more $noun left out to keep this answer short: narrow the filter or use format \"brief\")\n")
        }

        /** A relay's answer to a publish, in a few words. */
        internal fun verdictOf(result: PublishResult?): String =
            when {
                result == null -> "no answer"
                result.accepted -> "accepted" + (result.message.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                result.elapsedMs < 0 && result.message.isBlank() -> "no answer"
                else -> "refused: ${result.message.ifBlank { "no reason given" }}"
            }

        /** The frame in `frame`: a JSON array, given as one or as its text, with a string verb first. */
        internal fun frameOf(arguments: JsonObject): Parsed<String> {
            val value = jsonValueOf(arguments["frame"]) ?: return Parsed.Problem(FRAME_SHAPE)
            val array = value as? JsonArray ?: return Parsed.Problem(FRAME_SHAPE)
            val verb = (array.firstOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return Parsed.Problem(FRAME_SHAPE)
            if (verb.isBlank()) return Parsed.Problem(FRAME_SHAPE)
            return Parsed.Ok(array.toString())
        }

        private const val FRAME_SHAPE =
            "Give `frame`: a NIP-01 message as a JSON array, like [\"REQ\",\"sub1\",{\"kinds\":[1],\"limit\":5}], [\"CLOSE\",\"sub1\"], [\"COUNT\",\"c1\",{…}] or NIP-77's NEG-OPEN."

        private const val FILTERS_SCHEMA =
            """"filters":{"type":"array","items":{"type":"object"},"description":"NIP-01 filters: ids, authors (hex), kinds, #e/#p/#t/#d/... (arrays of tag values), since, until (unix seconds), limit, search (NIP-50)"}"""
        private const val RELAYS_SCHEMA = """"relays":{"type":"array","items":{"type":"string"},"description":"Relay addresses (wss://...)"}"""
        private const val RELAY_ARG_SCHEMA = """"relay":{"type":"string","description":"The relay's address (wss://...)"}"""
        private const val SESSION_SCHEMA = """"session":{"type":"string","description":"The session id relay_open gave; may be left out when only one is open"}"""
        private const val EVENT_SCHEMA =
            """"event":{"type":"object","description":"A signed event (id, pubkey, created_at, kind, tags, content, sig), or a template for the user to sign: kind, content, tags, optional created_at"}"""

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        val TOOLS =
            listOf(
                HostTool(
                    FETCH,
                    "Downloads events matching any NIP-01 filters from any relays, through the app's relay pool: the app answers relays' NIP-42 AUTH " +
                        "challenges under the user's login settings and routes over Tor as it does. Without `relays` it asks the user's home relays and " +
                        "the default global ones. Returns each relay's outcome (eose, closed: reason, auth-refused, no answer) and the events, newest first, " +
                        "as raw JSON (or one line each with format \"brief\"). Signatures are verified; invalid events are dropped. `all_pages` walks past " +
                        "a relay's per-request cap (bound it with each filter's limit). Events go into the app's cache unless `store` is false, so " +
                        "open_note and read_thread find them.",
                    schema(
                        """{"type":"object","properties":{$FILTERS_SCHEMA,$RELAYS_SCHEMA,"max_events":{"type":"integer","description":"How many to show, newest first (default 50, at most 500)"},"all_pages":{"type":"boolean","description":"Page past each relay's cap"},"timeout_seconds":{"type":"integer","description":"Give up after this long (default 20, at most 120)"},"format":{"type":"string","enum":["json","brief"]},"store":{"type":"boolean","description":"Keep them in the app's cache (default true)"}},"required":["filters"]}""",
                    ),
                ),
                HostTool(
                    COUNT,
                    "Asks relays how many events match NIP-01 filters (NIP-45 COUNT), each relay on its own. Relays that don't support COUNT say nothing.",
                    schema("""{"type":"object","properties":{$FILTERS_SCHEMA,$RELAYS_SCHEMA},"required":["filters"]}"""),
                ),
                HostTool(
                    SIGN,
                    "Signs an event template with the user's key and returns the signed event, without publishing it: for a relay_publish, a Blossom " +
                        "or HTTP auth, or anything that needs a signed event. The user approves each one. Prefer the dedicated tools (post_note, " +
                        "react_to_note, edit_profile...) when one fits: they build the tags the app expects.",
                    schema("""{"type":"object","properties":{$EVENT_SCHEMA},"required":["event"]}"""),
                ),
                HostTool(
                    ENCRYPT,
                    "Encrypts a text with the user's key for one person, NIP-44 by default (NIP-04 only for the old DMs and lists that still " +
                        "use it), and returns the ciphertext without sending anything: for an encrypted content or tag of an event to sign, or " +
                        "a payload someone asked for. Give the user's own key in `to` for something only the user can read (private list " +
                        "items). Prefer the dedicated tools (send_message, add_to_people_list with private...) when one fits: they encrypt " +
                        "for you. The user approves each one.",
                    schema(
                        """{"type":"object","properties":{"text":{"type":"string","description":"The plain text to encrypt"},"to":{"type":"string","description":"Who can read it with the user: npub1…, nprofile1… or hex key"},"scheme":{"type":"string","enum":["nip44","nip04"],"description":"Default nip44"}},"required":["text","to"]}""",
                    ),
                ),
                HostTool(
                    DECRYPT,
                    "Decrypts a NIP-44 or NIP-04 ciphertext (told apart by its shape) with the user's key and returns the text. `from` is the " +
                        "other side of it: the sender of something encrypted to the user, the recipient of something the user encrypted, or " +
                        "the user's own key for their private list items. For reading conversations use read_conversation and read_private, " +
                        "which decrypt for you. The user approves each one, since the text comes to you.",
                    schema(
                        """{"type":"object","properties":{"ciphertext":{"type":"string","description":"The encrypted text, as in an event's content"},"from":{"type":"string","description":"The other person's npub1…, nprofile1… or hex key"}},"required":["ciphertext","from"]}""",
                    ),
                ),
                HostTool(
                    PUBLISH,
                    "Publishes an event through the app's relay pool and reports each relay's OK. Give a template to have it signed as the user, or an " +
                        "event someone already signed to rebroadcast it. Without `relays` the app picks them as for its own posts (the user's outbox " +
                        "relays plus the inboxes of people tagged). It gets through NIP-42 AUTH. The user approves each one. A replaceable event (kind 0, " +
                        "3, 10000-19999) or addressable one (30000-39999) replaces the user's current one: read it first and keep what should stay.",
                    schema("""{"type":"object","properties":{$EVENT_SCHEMA,$RELAYS_SCHEMA},"required":["event"]}"""),
                ),
                HostTool(
                    OPEN,
                    "Opens a raw WebSocket session to one relay, outside the app's pool: nothing automatic, no AUTH, no reconnects, so you see exactly " +
                        "what the relay sends. Returns the session id and the relay's first frames (an AUTH challenge, if it sends one). For " +
                        "testing and debugging relays; fetch_events is simpler for just getting events. At most 6 sessions at once.",
                    schema("""{"type":"object","properties":{"relay":{"type":"string","description":"The relay's address (wss://...)"}},"required":["relay"]}"""),
                ),
                HostTool(
                    SEND,
                    "Sends one raw frame on a session (REQ, CLOSE, COUNT, NEG-OPEN, NEG-MSG, NEG-CLOSE, or any other verb) and returns what the relay " +
                        "answers: for a REQ or COUNT it waits up to `wait_ms` for that subscription's EOSE, CLOSED or COUNT. EVENT frames go through " +
                        "relay_publish and AUTH through relay_auth.",
                    schema(
                        """{"type":"object","properties":{$SESSION_SCHEMA,"frame":{"type":"array","description":"The message as a JSON array, like [\"REQ\",\"sub1\",{\"kinds\":[1],\"limit\":5}]"},"wait_ms":{"type":"integer","description":"How long to wait for the answer (default 5000, at most 30000; 0 to not wait)"}},"required":["frame"]}""",
                    ),
                ),
                HostTool(
                    READ,
                    "Returns the frames a session's relay sent since the last read (and connection news), waiting up to `wait_ms` for one when none " +
                        "are waiting. Says whether an AUTH challenge is pending.",
                    schema("""{"type":"object","properties":{$SESSION_SCHEMA,"wait_ms":{"type":"integer","description":"Default 3000, at most 30000"},"max_frames":{"type":"integer","description":"Default 200"}}}"""),
                ),
                HostTool(
                    AUTH,
                    "Answers the AUTH challenge a session's relay sent (NIP-42) by signing it with the user's key, and returns the relay's OK. The " +
                        "relay learns who the user is. The user approves it.",
                    schema("""{"type":"object","properties":{$SESSION_SCHEMA}}"""),
                ),
                HostTool(
                    SESSION_PUBLISH,
                    "Sends an EVENT on a session and returns the relay's OK. Give a template to have it signed as the user, or an already-signed " +
                        "event. The user approves each one.",
                    schema("""{"type":"object","properties":{$SESSION_SCHEMA,$EVENT_SCHEMA},"required":["event"]}"""),
                ),
                HostTool(
                    CLOSE,
                    "Closes a session's socket (\"all\" closes every session), returning any frames still unread.",
                    schema("""{"type":"object","properties":{"session":{"type":"string"}},"required":["session"]}"""),
                ),
                HostTool(
                    SESSIONS,
                    "Lists the open raw relay sessions: id, relay, state, unread frames, a pending AUTH challenge.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    DIAGNOSE,
                    "Everything the app knows right now about one relay in its own pool, for diagnosing it: connected or not, ping, connection " +
                        "attempts, bytes and errors this session; the subscriptions (REQ with filters) and counts the app has open on it; the events " +
                        "still waiting for its OK; and the last 100 things the relay told the app, with their times: NOTICEs, CLOSED and OK-false " +
                        "reasons, connection errors, spam. Says whether the relay is watched (relay_watch).",
                    schema("""{"type":"object","properties":{$RELAY_ARG_SCHEMA},"required":["relay"]}"""),
                ),
                HostTool(
                    WATCH,
                    "Starts recording every frame the app's own pool exchanges with one relay while the user uses the app: each REQ, CLOSE, " +
                        "COUNT, EVENT, AUTH, NEG frame it sends and each EVENT, EOSE, CLOSED, OK, NOTICE, AUTH the relay answers, plus connects, " +
                        "drops and failures. It only listens: the app behaves as it would unwatched. Events are cut to id, kind and author unless " +
                        "`full_events`. Read with relay_watch_read; stop with relay_watch_stop. At most 6 relays at once. It keeps recording " +
                        "while the user goes to other screens; it stops when they stop it, on a new conversation, and by itself after " +
                        "$IDLE_STOP_MINUTES min with no relay_watch_read. Unlike relay_open, this " +
                        "is the app's real traffic, not your own socket.",
                    schema(
                        """{"type":"object","properties":{$RELAY_ARG_SCHEMA,"full_events":{"type":"boolean","description":"Keep whole events (content, tags, sig); default false"}},"required":["relay"]}""",
                    ),
                ),
                HostTool(
                    WATCH_READ,
                    "Returns the frames a watched relay exchanged with the app since the last read, oldest first, each with its time since the " +
                        "watch began (→ the app sent, ← the relay sent, • the connection), and a tally by verb. Waits up to `wait_ms` when nothing is new.",
                    schema(
                        """{"type":"object","properties":{"relay":{"type":"string","description":"The watched relay; may be left out when only one is watched"},"wait_ms":{"type":"integer","description":"Default 3000, at most 30000"},"max_frames":{"type":"integer","description":"Default 200"}}}""",
                    ),
                ),
                HostTool(
                    WATCH_STOP,
                    "Stops watching a relay (\"all\" stops every watch), returning its frames still unread. The recording is dropped.",
                    schema("""{"type":"object","properties":{"relay":{"type":"string","description":"The watched relay, or \"all\""}}}"""),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                privateReads = setOf(DECRYPT),
                brief =
                    "You can talk Nostr to any relay directly (amethyst-relays). fetch_events and count_events take raw NIP-01 filters for anything " +
                        "the other tools don't cover; publish_event and sign_event handle any event kind, and encrypt_text and decrypt_text run " +
                        "the user's key on a text (NIP-44, NIP-04), approved by the user each time. For " +
                        "testing or debugging a relay, open a raw session (relay_open) and drive it frame by frame with relay_send and relay_read, " +
                        "answering its AUTH with relay_auth. To diagnose a relay the app itself is having trouble with, relay_diagnostics shows what the " +
                        "app knows of it (open REQs, its NOTICEs and CLOSED reasons, errors) and relay_watch records the app's real traffic with it " +
                        "while the user reproduces the problem; read it with relay_watch_read.",
            )
    }
}

/** What [RelayToolServer]'s fetch already knew of an event when a relay sent it. */
private enum class Seen { INVALID, FOUND, FULL, FILLED, NEW }
