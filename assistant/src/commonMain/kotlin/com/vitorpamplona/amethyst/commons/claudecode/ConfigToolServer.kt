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
import com.vitorpamplona.amethyst.commons.model.MyRelayList
import com.vitorpamplona.amethyst.commons.model.addRelayTo
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.amethyst.commons.model.relaysIn
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_AUTH_REFUSED
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isLocalHost
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServer
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProbeWriteTest
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.Rfc3986
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.TimeSource

/**
 * The account's configuration that lives on Nostr, as tools the assistant can call: every relay
 * list the relay settings screen edits, a live test of those relays, the user's profile (kind 0)
 * and their media servers. Each change runs the save the app's own screen runs, asks the user
 * every time ([alwaysAsks]), and [describe] shows the list or profile before and after. Reading
 * and testing only read, so they run without asking.
 */
class ConfigToolServer(
    private val accountViewModel: BaseAccountViewModel,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountViewModel.account

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in ALWAYS_ASK && !account.isWriteable()) return readOnlyRefusal("Nothing was changed.")
        return when (tool) {
            READ_RELAYS -> readRelayLists(arguments.string("list"))
            TEST_RELAYS -> testRelays(arguments)
            TEST_WRITE -> testWrites(arguments)
            ADD_RELAY -> changeRelay(arguments, add = true)
            REMOVE_RELAY -> changeRelay(arguments, add = false)
            READ_PROFILE -> HostToolResult(readProfile())
            EDIT_PROFILE -> editProfile(arguments)
            READ_MEDIA -> HostToolResult(readMediaServers())
            SET_MEDIA -> setMediaServers(arguments)
            SET_NESTS -> setNestsServers(arguments)
            else -> HostToolResult("No tool named $tool", isError = true)
        }
    }

    /** For the approval card: the list or profile as it is, and as it would be. */
    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? =
        when (tool) {
            ADD_RELAY, REMOVE_RELAY -> {
                val list = RelayList.of(arguments.string("list"))
                val relay = relayOf(arguments.string("relay"))
                if (list == null || relay == null) {
                    null
                } else {
                    val before = relaysIn(list)
                    val after = if (tool == ADD_RELAY) (before + relay).distinct() else before - relay
                    ApprovalCard(
                        listOfNotNull(
                            phrase(if (tool == ADD_RELAY) CardKey.RELAY_ADD else CardKey.RELAY_REMOVE, verbatim(relay.url), relayListCard(list)),
                            if (list.published) null else phrase(CardKey.RELAY_LIST_KEPT_HERE),
                        ) + beforeAfterCard(before.map { it.url }, after.map { it.url }),
                    )
                }
            }

            EDIT_PROFILE -> {
                val changes = profileChanges(currentProfile(), arguments)
                if (changes.isEmpty()) cardOf(phrase(CardKey.PROFILE_NO_CHANGE)) else ApprovalCard(listOf(phrase(CardKey.PROFILE_CHANGE)) + changes.map { it.card() })
            }

            SET_MEDIA -> {
                val lines =
                    (
                        serversArg(arguments)?.let { servers ->
                            listOf(phrase(CardKey.MEDIA_SERVERS_CHANGE)) + beforeAfterCard(account.blossomServers.flow.value, servers)
                        } ?: emptyList()
                    ) +
                        listOfNotNull(arguments.string("default")?.let { phrase(CardKey.MEDIA_DEFAULT_SERVER, verbatim(account.settings.defaultFileServer.name), verbatim(it)) })
                lines.takeIf { it.isNotEmpty() }?.let(::ApprovalCard)
            }

            TEST_WRITE -> {
                val targets = targetsOf(arguments, DEFAULT_WRITE_LISTS)
                if (targets.problem != null) {
                    null
                } else {
                    cardOf(
                        counted(
                            CardCountKey.TEST_WRITE,
                            minOf(targets.relays.size, MAX_TEST_RELAYS),
                            itemsOf(
                                targets.relays.keys
                                    .take(MAX_TEST_RELAYS)
                                    .map { it.url },
                            ),
                        ),
                        counted(CardCountKey.TEST_WRITE_EPHEMERAL, RelayProbeWriteTest.EXPIRATION_SECONDS, verbatim(RelayProbeWriteTest.KIND.toString())),
                    )
                }
            }

            SET_NESTS -> {
                nestsServersOf(arguments)?.let { after ->
                    val before = account.nestsServers.flow.value
                    cardOf(
                        phrase(CardKey.NESTS_SERVERS_CHANGE),
                        phrase(CardKey.BEFORE, CardText.Items(before.map(::nestsCard))),
                        phrase(CardKey.AFTER, CardText.Items(after.map(::nestsCard))),
                    )
                }
            }

            else -> {
                null
            }
        }

    // ---- Relay lists ----

    /** The relays in [list], read as its settings screen reads them: never the defaults it falls back to. */
    private fun relaysIn(list: RelayList): List<NormalizedRelayUrl> =
        list.my?.let { account.relaysIn(it).distinct() }
            ?: when (list) {
                RelayList.LOCAL -> {
                    account.localRelayList.flow.value
                        .toList()
                }

                RelayList.BLOCKED -> {
                    account.blockedRelayList.flow.value
                        .toList()
                }

                RelayList.KEY_PACKAGE -> {
                    account.keyPackageRelayList.getKeyPackageRelayList()?.allRelays() ?: emptyList()
                }

                else -> {
                    emptyList()
                }
            }

    /** Publishes [relays] as [list], through the save its settings screen calls. */
    private suspend fun save(
        list: RelayList,
        relays: List<NormalizedRelayUrl>,
    ) {
        when (list) {
            RelayList.OUTBOX -> account.sendNip65RelayList(nip65ListOf(relays.toSet(), relaysIn(RelayList.INBOX).toSet()))
            RelayList.INBOX -> account.sendNip65RelayList(nip65ListOf(relaysIn(RelayList.OUTBOX).toSet(), relays.toSet()))
            RelayList.DM -> account.saveDMRelayList(relays)
            RelayList.SEARCH -> account.saveSearchRelayList(relays)
            RelayList.INDEXER -> account.saveIndexerRelayList(relays)
            RelayList.PRIVATE -> account.savePrivateOutboxRelayList(relays)
            RelayList.LOCAL -> account.saveLocalRelayList(relays)
            RelayList.BROADCAST -> account.saveBroadcastRelayList(relays)
            RelayList.TRUSTED -> account.saveTrustedRelayList(relays)
            RelayList.PROXY -> account.saveProxyRelayList(relays)
            RelayList.BLOCKED -> account.saveBlockedRelayList(relays)
            RelayList.RELAY_FEEDS -> account.saveFavoriteRelayList(relays)
            RelayList.KEY_PACKAGE -> account.saveKeyPackageRelayList(relays)
        }
    }

    private fun readRelayLists(only: String?): HostToolResult {
        val lists =
            if (only.isNullOrBlank() || only == "all") {
                RelayList.entries
            } else {
                listOf(RelayList.of(only) ?: return HostToolResult("No relay list named $only. The lists are: ${RelayList.KEYS}.", isError = true))
            }
        val connected = account.client.connectedRelaysFlow().value
        return HostToolResult(
            lists.joinToString("\n\n") { list ->
                val relays = relaysIn(list)
                buildString {
                    append("${list.key}: ${list.title} — ${list.explainer}")
                    if (relays.isEmpty()) {
                        append("\n  none")
                        defaultsOf(list)?.takeIf { it.isNotEmpty() }?.let { append(" of your own; the app uses its defaults: ${it.joinToString(", ") { r -> r.url }}") }
                    } else {
                        relays.forEach { append("\n  ${it.url} — ${liveState(it, connected)}") }
                    }
                }
            },
        )
    }

    private fun defaultsOf(list: RelayList): Set<NormalizedRelayUrl>? =
        when (list) {
            RelayList.SEARCH -> account.searchRelayList.flow.value
            RelayList.INDEXER -> account.indexerRelayList.flow.value
            else -> null
        }

    /** How the app's own relay pool sees [relay] right now, and what the health tracker remembers. */
    private fun liveState(
        relay: NormalizedRelayUrl,
        connected: Set<NormalizedRelayUrl>,
    ): String {
        val stat = accountViewModel.host.relayStats.get(relay)
        val parts = mutableListOf<String>()
        if (relay in connected) {
            parts += "connected" + (stat.pingInMs.takeIf { it > 0 }?.let { ", $it ms ping" } ?: "")
        } else if (stat.hasNeverConnected) {
            parts += "not connected: ${plural(stat.connectionTentatives, "connection attempt")} this session, none got through"
        } else {
            parts += "not connected now (the app connects only when something needs it)"
        }
        if (stat.errorCounter > 0) parts += "${plural(stat.errorCounter, "error")} this session"
        healthNote(relay)?.let { parts += it }
        return parts.joinToString("; ")
    }

    private fun healthNote(relay: NormalizedRelayUrl): String? {
        val health = accountViewModel.host.relayHealth ?: return null
        health.unhealthy.value.firstOrNull { it.url == relay }?.let { bad ->
            val lastSeen = maxOf(bad.lastConnectAt, bad.lastIncomingAt)
            return if (lastSeen == 0L) "the app has never reached it" else "the app hasn't heard from it in ${ageOf(lastSeen)}"
        }
        health.slowRelays.value[relay]?.let { slow ->
            return "the app measures it as slow: ${slow.relayP50Ms} ms typical vs ${slow.cohortP50Ms} ms for your other relays"
        }
        return null
    }

    private suspend fun changeRelay(
        arguments: JsonObject,
        add: Boolean,
    ): HostToolResult {
        val list = RelayList.of(arguments.string("list")) ?: return HostToolResult("Name the list: one of ${RelayList.KEYS}.", isError = true)
        val relay = relayOf(arguments.string("relay")) ?: return HostToolResult("Give the relay's address, like wss://relay.example.com.", isError = true)
        val before = relaysIn(list)
        if (add) {
            if (relay in before) return HostToolResult("${relay.url} is already in your ${list.title}. Nothing changed.")
            if (list.my?.accepts(relay) == false || (list.my == null && list.published && relay.isLocalHost() && list != RelayList.BLOCKED)) {
                return HostToolResult("${relay.url} is on this device or local network: nobody else can reach it, so it doesn't belong in your public ${list.title}. Add it to the local list instead.", isError = true)
            }
        } else if (relay !in before) {
            return HostToolResult("${relay.url} isn't in your ${list.title}. Nothing changed. It has: ${before.joinToString(", ") { it.url }.ifEmpty { "none" }}.")
        }
        val after = if (add) before + relay else before - relay
        try {
            val my = list.my
            if (add && my != null) account.addRelayTo(my, relay) else save(list, after)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Saving the ${list.key} relay list failed", e)
            return HostToolResult("Not saved: ${e.message ?: e::class.simpleName}. The list is unchanged.", isError = true)
        }
        val verb = if (add) "Added ${relay.url} to" else "Removed ${relay.url} from"
        val where = if (list.published) "and published the new list" else "on this device"
        return HostToolResult("$verb your ${list.title} $where. It now has: ${after.joinToString(", ") { it.url }.ifEmpty { "none" }}.")
    }

    // ---- Relay test ----

    private suspend fun testRelays(arguments: JsonObject): HostToolResult {
        val picked = targetsOf(arguments, DEFAULT_TEST_LISTS)
        picked.problem?.let { return HostToolResult(it, isError = true) }
        val targets = picked.relays
        val unreadable = picked.unreadable
        val tested = targets.entries.take(MAX_TEST_RELAYS)
        val known = latestKnown()
        val results = runTests(tested.map { it.key to it.value }, known)
        return HostToolResult(
            buildString {
                append(results.joinToString("\n\n") { report(it) })
                append("\n\n")
                append(summary(results))
                if (targets.size > tested.size) append("\nOnly the first $MAX_TEST_RELAYS of ${targets.size} relays were tested.")
                if (unreadable.isNotEmpty()) append("\nNot relay addresses, skipped: ${unreadable.joinToString(", ")}.")
                append("\nThis test only reads; $TEST_WRITE checks whether the relays accept your posts.")
            },
        )
    }

    /** The relays a test covers: the `relays` given, or those of the `list` named (or of [defaults]), each with the lists it is in. */
    private fun targetsOf(
        arguments: JsonObject,
        defaults: List<RelayList>,
    ): Targets {
        val given = stringsArg(arguments, "relays")
        val targets = LinkedHashMap<NormalizedRelayUrl, MutableSet<RelayList>>()
        val unreadable = mutableListOf<String>()
        val rolesOf = RelayList.entries.associateWith { relaysIn(it).toSet() }
        if (!given.isNullOrEmpty()) {
            given.forEach { text ->
                val relay = relayOf(text)
                if (relay == null) {
                    unreadable += text
                } else {
                    targets.getOrPut(relay) { mutableSetOf() }.addAll(rolesOf.filterValues { relay in it }.keys)
                }
            }
        } else {
            val wanted = arguments.string("list")
            val lists =
                when {
                    wanted.isNullOrBlank() -> defaults
                    wanted == "all" -> RelayList.entries - RelayList.BLOCKED
                    else -> listOf(RelayList.of(wanted) ?: return Targets(problem = "No relay list named $wanted. The lists are: ${RelayList.KEYS}."))
                }
            lists.forEach { list -> relaysIn(list).forEach { targets.getOrPut(it) { mutableSetOf() }.add(list) } }
        }
        if (targets.isEmpty()) {
            return Targets(
                problem = if (unreadable.isNotEmpty()) "Couldn't read these as relay addresses: ${unreadable.joinToString(", ")}." else "Those lists have no relays to test.",
            )
        }
        return Targets(targets.mapValues { it.value.toSet() }, unreadable)
    }

    private class Targets(
        val relays: Map<NormalizedRelayUrl, Set<RelayList>> = emptyMap(),
        val unreadable: List<String> = emptyList(),
        val problem: String? = null,
    )

    // ---- Write test ----

    /**
     * Publishes one [RelayProbeWriteTest] event to each relay on a throwaway crawl client and
     * reports each relay's OK. That is quartz's NIP-66 write probe: an ephemeral kind, so relays
     * relay it without storing it, with a NIP-40 expiration for any that store it anyway, which
     * is why the test needs no NIP-09 deletion afterwards. A relay that asks to log in is asked
     * again once the client has answered its AUTH challenge.
     */
    private suspend fun testWrites(arguments: JsonObject): HostToolResult {
        val picked = targetsOf(arguments, DEFAULT_WRITE_LISTS)
        picked.problem?.let { return HostToolResult(it, isError = true) }
        val tested = picked.relays.entries.take(MAX_TEST_RELAYS)
        val skipped = HashMap<NormalizedRelayUrl, WriteVerdict>()
        tested.forEach { (relay, _) ->
            when {
                relay in account.blockedRelayList.flow.value -> skipped[relay] = WriteVerdict.BLOCKED

                // A socket the builder will not dial (Tor not up yet) never answers: it would read as dead.
                !accountViewModel.host.websocketBuilder.canConnect(relay) -> skipped[relay] = WriteVerdict.WAITING_FOR_TOR
            }
        }
        val asked = tested.map { it.key }.filter { it !in skipped }.toSet()
        val event =
            try {
                account.signer.sign(RelayProbeWriteTest.build(content = WRITE_TEST_CONTENT))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Signing the write test failed", e)
                return HostToolResult("The signer didn't sign the test event, so nothing was sent: ${e.message ?: e::class.simpleName}.", isError = true)
            }
        val results = HashMap<NormalizedRelayUrl, PublishResult>()
        val afterLogin = HashSet<NormalizedRelayUrl>()
        if (asked.isNotEmpty()) {
            val client = accountViewModel.buildCrawlClient()
            try {
                results.putAll(client.publishAndCollectResults(event, asked, WRITE_TIMEOUT_S))
                // The client answers the relay's AUTH challenge as it refuses: logged in, ask once more.
                val loginFirst = results.filterValues { writeVerdictOf(it, null) == WriteVerdict.AUTH_REQUIRED }.keys
                if (loginFirst.isNotEmpty()) {
                    delay(AUTH_SETTLE_MS)
                    client.publishAndCollectResults(event, loginFirst, WRITE_TIMEOUT_S).forEach { (relay, retry) ->
                        if (retry.accepted) {
                            results[relay] = retry
                            afterLogin += relay
                        }
                    }
                }
            } finally {
                client.close()
            }
        }
        // Whether a refusing relay says it charges, from its NIP-11.
        val paid =
            coroutineScope {
                results
                    .filterValues { !it.accepted && !it.isTransportFailure }
                    .keys
                    .map { relay -> async { relay to nip11(relay).first?.limitation?.payment_required } }
                    .awaitAll()
                    .toMap()
            }
        val tests =
            tested.map { (relay, roles) ->
                val result = results[relay]
                WriteTest(
                    url = relay.url,
                    roles = roles,
                    verdict = skipped[relay] ?: result?.let { writeVerdictOf(it, paid[relay]) } ?: WriteVerdict.NO_ANSWER,
                    message = result?.message?.takeIf { it.isNotBlank() && it != PublishResult.NO_RESPONSE },
                    elapsedMs = result?.elapsedMs?.takeIf { it >= 0 },
                    afterLogin = relay in afterLogin,
                    retryAfterMs = result?.retryAfterMs,
                )
            }
        return HostToolResult(
            buildString {
                append(tests.joinToString("\n") { writeReport(it) })
                append("\n\n")
                append(writeSummary(tests))
                if (picked.relays.size > tested.size) append("\nOnly the first $MAX_TEST_RELAYS of ${picked.relays.size} relays were tested.")
                if (picked.unreadable.isNotEmpty()) append("\nNot relay addresses, skipped: ${picked.unreadable.joinToString(", ")}.")
                append(
                    "\nThe test event was ephemeral (kind ${RelayProbeWriteTest.KIND}): relays don't store it. A relay that refuses it may still take " +
                        "regular posts if it limits kinds, and inbox or DM relays often take only events addressed to the user.",
                )
            },
        )
    }

    // ---- Nests servers ----

    /** The list the Edit Nests Servers screen saves (`NestsServersViewModel.save`): the whole list, each with its relay and auth URL. */
    private suspend fun setNestsServers(arguments: JsonObject): HostToolResult {
        val after = nestsServersOf(arguments) ?: return HostToolResult(NESTS_SHAPE, isError = true)
        if (after == account.nestsServers.flow.value) return HostToolResult("Your audio-room servers are already exactly that. Nothing changed.")
        try {
            account.sendNestsServersList(after)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Saving the Nests servers failed", e)
            return HostToolResult("Not saved: ${e.message ?: e::class.simpleName}. The list is unchanged.", isError = true)
        }
        return HostToolResult("Published your audio-room (Nests) servers: " + (if (after.isEmpty()) "none." else after.joinToString("; ") { nestsLine(it) } + "."))
    }

    /** The user's own latest profile, follow list and relay list, by kind, as `created_at`. */
    private fun latestKnown(): Map<Int, Long> =
        listOfNotNull<Event>(
            account.userMetadata.getUserMetadataEvent(),
            account.kind3FollowList.getFollowListEvent(),
            account.nip65RelayList.getNIP65RelayList(),
        ).associate { it.kind to it.createdAt }

    /**
     * Each relay in [relays], in parallel, on a throwaway client (the crawl client Event Sync uses:
     * it logs in where asked, skips blocked relays and keeps what it reads out of the cache).
     */
    private suspend fun runTests(
        relays: List<Pair<NormalizedRelayUrl, Set<RelayList>>>,
        known: Map<Int, Long>,
    ): List<RelayTest> {
        val client = accountViewModel.buildCrawlClient()
        val pings = HashMap<NormalizedRelayUrl, Int>()
        val pingsLock = KmpLock()
        val pingOf = { relay: NormalizedRelayUrl -> pingsLock.withLock { pings[relay] } }
        val listener =
            object : RelayConnectionListener {
                override fun onConnected(
                    relay: IRelayClient,
                    pingMillis: Int,
                    compressed: Boolean,
                ) {
                    pingsLock.withLock { pings[relay.url] = pingMillis }
                }
            }
        client.addConnectionListener(listener)
        try {
            val permits = Semaphore(PARALLEL_TESTS)
            return coroutineScope {
                relays
                    .map { (relay, roles) -> async { permits.withPermit { test(client, relay, roles, known, pingOf) } } }
                    .awaitAll()
            }
        } finally {
            client.removeConnectionListener(listener)
            client.close()
        }
    }

    private suspend fun test(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        roles: Set<RelayList>,
        known: Map<Int, Long>,
        pingOf: (NormalizedRelayUrl) -> Int?,
    ): RelayTest {
        if (relay in account.blockedRelayList.flow.value) return RelayTest(relay.url, roles, Reach.BLOCKED)
        // A socket the builder will not dial (Tor not up yet) never answers: it would read as dead.
        if (!accountViewModel.host.websocketBuilder.canConnect(relay)) return RelayTest(relay.url, roles, Reach.WAITING_FOR_TOR)
        return coroutineScope {
            val info = async { nip11(relay) }
            val me = account.pubKey
            val newest = HashMap<Int, Long>()
            var count = 0
            var error: String? = null
            val start = TimeSource.Monotonic.markNow()
            val result =
                try {
                    withTimeoutOrNull(RELAY_DEADLINE_MS) {
                        client.fetchAllWithHooks(mapOf(relay to readFilters(me)), idleTimeoutMs = IDLE_MS) { _, event ->
                            if (event.pubKey == me) {
                                count++
                                if (event.kind in TRACKED_KINDS) newest[event.kind] = maxOf(newest[event.kind] ?: 0, event.createdAt)
                            }
                            false
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: e::class.simpleName
                    null
                }
            val readMs = start.elapsedNow().inWholeMilliseconds
            val reason = result?.doneReasons?.get(relay)
            val reach =
                when {
                    error != null -> Reach.OFFLINE
                    reason == null -> if (count > 0) Reach.READ else Reach.TIMEOUT
                    reason == DONE_REASON_EOSE -> Reach.READ
                    reason.startsWith(DONE_REASON_AUTH_REFUSED) -> Reach.AUTH_REQUIRED
                    reason.startsWith("closed") -> Reach.REFUSED
                    else -> Reach.OFFLINE
                }
            val (doc, docError) = info.await()
            RelayTest(
                url = relay.url,
                roles = roles,
                reach = reach,
                connectMs = pingOf(relay),
                readMs = readMs.takeIf { reach == Reach.READ },
                message = error ?: reason?.substringAfter(':', "")?.ifBlank { null },
                events = count,
                found = newest,
                known = known,
                info = doc,
                infoError = docError,
            )
        }
    }

    /** The relay's NIP-11 document, from the cache the relay info screen fills, or why it has none. */
    private suspend fun nip11(relay: NormalizedRelayUrl): Pair<Nip11RelayInformation?, String?> {
        var info: Nip11RelayInformation? = null
        var error: String? = null
        val done =
            withTimeoutOrNull(NIP11_TIMEOUT_MS) {
                account.cache.appHost.nip11Cache.loadRelayInfo(
                    relay = relay,
                    onInfo = { info = it },
                    onError = { _, code, message -> error = message ?: code.name.lowercase().replace('_', ' ') },
                )
            }
        if (done == null && info == null) error = "no answer in ${NIP11_TIMEOUT_MS / 1000} s"
        return info to error
    }

    // ---- Profile ----

    private fun currentProfile(): Map<String, String?> {
        val info =
            account
                .userProfile()
                .metadataOrNull()
                ?.flow
                ?.value
                ?.info
        return mapOf(
            "name" to info?.name,
            "display_name" to info?.displayName,
            "about" to info?.about,
            "picture" to info?.picture,
            "banner" to info?.banner,
            "website" to info?.website,
            "nip05" to info?.nip05,
            "lud16" to info?.lud16,
        ).mapValues { it.value?.takeIf { v -> v.isNotBlank() } }
    }

    private fun readProfile(): String {
        val event = account.userMetadata.getUserMetadataEvent()
        val profile = currentProfile()
        return buildString {
            append(
                if (event == null) {
                    "Your profile (kind 0) hasn't loaded in the app yet."
                } else {
                    "Your profile (kind 0), last saved ${ageOf(event.createdAt)} ago:"
                },
            )
            PROFILE_FIELDS.forEach { field -> append("\n$field: ${profile[field] ?: "(empty)"}") }
        }
    }

    private suspend fun editProfile(arguments: JsonObject): HostToolResult {
        if (account.userMetadata.getUserMetadataEvent() == null) fetchOwnProfile()
        // Saving on top of nothing would publish a profile with only these fields.
        if (account.userMetadata.getUserMetadataEvent() == null && arguments.bool("new_profile") != true) {
            return HostToolResult(
                "Your current profile couldn't be loaded from your relays, so saving now would replace it with only these fields. " +
                    "Try again in a moment, or pass new_profile: true if the user has no profile yet.",
                isError = true,
            )
        }
        val changes = profileChanges(currentProfile(), arguments)
        if (changes.isEmpty()) return HostToolResult("Nothing to change: give at least one field with a new value (an empty string removes it).", isError = true)
        val given = changes.associate { it.field to (it.after ?: "") }
        try {
            val event =
                account.userMetadata.sendNewUserMetadata(
                    name = given["name"],
                    displayName = given["display_name"],
                    picture = given["picture"],
                    banner = given["banner"],
                    website = given["website"],
                    about = given["about"],
                    nip05 = given["nip05"],
                    lnAddress = given["lud16"],
                )
            account.sendLiterallyEverywhere(event)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Saving the profile failed", e)
            return HostToolResult("Not saved: ${e.message ?: e::class.simpleName}. The profile is unchanged.", isError = true)
        }
        return HostToolResult("Saved and published your profile: " + changes.joinToString("; ") { it.describe() } + ".")
    }

    private suspend fun fetchOwnProfile() {
        // Every relay's answer goes to the cache, which keeps the newest: the first to answer may be stale.
        val relays = (account.outboxRelays.flow.value + account.indexerRelayList.flow.value).take(MAX_FETCH_RELAYS)
        account.fetchIntoCache(relays, Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(account.pubKey), limit = 1))
    }

    // ---- Media servers ----

    private fun readMediaServers(): String {
        val servers = account.blossomServers.flow.value
        val default = account.settings.defaultFileServer
        val nests = account.nestsServers.flow.value
        return buildString {
            append("Media servers (Blossom, kind 10063), in upload order:")
            if (servers.isEmpty()) {
                append(" none of your own; uploads can go to the app's suggestions: ")
                append(account.blossomServers.mergeServerList(servers).joinToString(", ") { "${it.name} (${it.baseUrl})" })
            } else {
                servers.forEachIndexed { i, url -> append("\n${i + 1}. $url") }
            }
            append("\nDefault upload server: ${default.name} (${default.baseUrl})")
            append("\nAudio-room (Nests) servers: ")
            append(if (nests.isEmpty()) "none" else nests.joinToString("; ") { "relay ${it.relay}, auth ${it.auth}" })
        }
    }

    private suspend fun setMediaServers(arguments: JsonObject): HostToolResult {
        val servers = serversArg(arguments)
        val wanted = arguments.string("default")?.trim()?.takeIf { it.isNotEmpty() }
        if (servers == null && wanted == null) return HostToolResult("Give the servers (the whole list, in order), the default upload server, or both.", isError = true)
        val bad = stringsArg(arguments, "servers").orEmpty().filter { normalizeServerUrl(it) == null }
        if (bad.isNotEmpty()) return HostToolResult("Not web addresses: ${bad.joinToString(", ")}. Give each server as https://…", isError = true)
        // The default must be one the upload picker offers, or the app resets it on the next load.
        val choices = account.blossomServers.mergeServerList(servers ?: account.blossomServers.flow.value)
        val default: ServerName? =
            wanted?.let {
                pickServer(choices, it)
                    ?: return HostToolResult("The default upload server must be one of: ${choices.joinToString(", ") { c -> c.baseUrl }}.", isError = true)
            }
        try {
            if (servers != null) account.sendBlossomServersList(servers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Saving the media servers failed", e)
            return HostToolResult("Not saved: ${e.message ?: e::class.simpleName}. The list is unchanged.", isError = true)
        }
        default?.let { account.settings.changeDefaultFileServer(it) }
        return HostToolResult(
            listOfNotNull(
                servers?.let { "Published your media servers: ${it.joinToString(", ").ifEmpty { "none (the app's suggestions apply)" }}." },
                default?.let { "Uploads now go to ${it.name} (${it.baseUrl}) by default." },
            ).joinToString(" "),
        )
    }

    /** The `servers` argument, normalized and without repeats, or null when absent. */
    private fun serversArg(arguments: JsonObject): List<String>? = stringsArg(arguments, "servers")?.mapNotNull(::normalizeServerUrl)?.distinct()

    /** The relay lists the account has, as the relay settings screen shows them. */
    enum class RelayList(
        val key: String,
        val title: String,
        val explainer: String,
        val my: MyRelayList?,
        val published: Boolean = true,
        val aliases: List<String> = emptyList(),
    ) {
        OUTBOX("outbox", "outbox relays (NIP-65)", "where your posts go and where others look for them", MyRelayList.OUTBOX, aliases = listOf("write", "home", "nip65_write", "public_home")),
        INBOX("inbox", "inbox relays (NIP-65)", "where others send replies, reactions, zaps and mentions to you", MyRelayList.INBOX, aliases = listOf("read", "notifications", "nip65_read")),
        DM("dm", "DM inbox relays (kind 10050)", "where your private messages arrive", MyRelayList.DM_INBOX, aliases = listOf("dms", "messages", "dm_inbox", "nip17")),
        SEARCH("search", "search relays", "where the app searches notes and people (NIP-50)", MyRelayList.SEARCH),
        INDEXER("indexer", "indexer relays", "where the app looks up profiles and relay lists of people outside your lists", MyRelayList.INDEXER, aliases = listOf("indexers")),
        PRIVATE("private", "private home relays", "where your drafts and private app settings are stored", MyRelayList.PRIVATE_HOME, aliases = listOf("private_home", "private_outbox", "drafts")),
        LOCAL("local", "local relays", "relays running on this device; never published", null, published = false),
        BROADCAST("broadcast", "broadcast relays", "relays that push your notes to all other relays; added to every event you make", MyRelayList.BROADCAST),
        TRUSTED("trusted", "trusted relays", "relays reached without Tor", MyRelayList.TRUSTED),
        PROXY("proxy", "proxy relays", "aggregators the app downloads your feeds from instead of each author's relays", MyRelayList.PROXY),
        BLOCKED("blocked", "blocked relays", "the app never connects to these", null),
        RELAY_FEEDS("relay_feeds", "favorite relay feeds", "relays whose global feed you browse", MyRelayList.RELAY_FEEDS, aliases = listOf("favorite", "favorites", "feeds")),
        KEY_PACKAGE("key_package", "key package relays", "where your Marmot (MLS) key packages are published, so people can invite you to groups", null, aliases = listOf("keypackage", "key_packages", "mls", "marmot")),
        ;

        companion object {
            val KEYS = entries.joinToString(", ") { it.key }

            /** The list [text] names, by its key or a common word for it, in any case. */
            fun of(text: String?): RelayList? {
                val key =
                    text
                        ?.trim()
                        ?.lowercase()
                        ?.replace(Regex("[\\s-]+"), "_")
                        ?.removeSuffix("_relays")
                        ?.removeSuffix("_list")
                        ?.takeIf { it.isNotEmpty() } ?: return null
                return entries.firstOrNull { it.key == key || key in it.aliases }
            }
        }
    }

    /** What happened when the test asked a relay for the user's events. */
    enum class Reach {
        READ,
        AUTH_REQUIRED,
        REFUSED,
        OFFLINE,
        TIMEOUT,
        BLOCKED,
        WAITING_FOR_TOR,
    }

    enum class Verdict(
        val word: String,
    ) {
        GOOD("good"),
        SLOW("slow"),
        MISSING_DATA("missing your data"),
        RESTRICTED("restricted"),
        FAILING("failing"),
        NOT_TESTED("not tested"),
    }

    /** One relay's test: how it answered, how fast, which of the user's latest events it holds. */
    class RelayTest(
        val url: String,
        val roles: Set<RelayList>,
        val reach: Reach,
        val connectMs: Int? = null,
        val readMs: Long? = null,
        val message: String? = null,
        val events: Int = 0,
        /** Newest `created_at` this relay served per tracked kind. */
        val found: Map<Int, Long> = emptyMap(),
        /** Newest `created_at` the app holds per tracked kind. */
        val known: Map<Int, Long> = emptyMap(),
        val info: Nip11RelayInformation? = null,
        val infoError: String? = null,
    ) {
        /** Tracked kinds the app has and this relay lacks entirely. */
        val missing get() = known.keys.filter { it !in found }.sorted()

        /** Tracked kinds this relay holds only an older version of. */
        val stale get() = known.filter { (kind, at) -> found[kind]?.let { it < at } == true }.keys.sorted()
    }

    /** What a relay did with the write test's event. */
    enum class WriteVerdict(
        val word: String,
    ) {
        ACCEPTED("accepts your writes"),
        AUTH_REQUIRED("requires login (NIP-42) to write"),
        RATE_LIMITED("rate-limited"),
        PAYMENT_REQUIRED("paid relay"),
        RESTRICTED("doesn't take your writes"),
        POW("asks for proof of work"),
        REJECTED("rejected"),
        NO_ANSWER("no answer"),
        UNREACHABLE("couldn't connect"),
        BLOCKED("blocked by you, not tested"),
        WAITING_FOR_TOR("waiting for Tor, not tested"),
    }

    /** One relay's write test. */
    class WriteTest(
        val url: String,
        val roles: Set<RelayList>,
        val verdict: WriteVerdict,
        /** The relay's own words (or the transport's), when it said something. */
        val message: String? = null,
        val elapsedMs: Long? = null,
        /** Accepted only on the second try, after the client logged in. */
        val afterLogin: Boolean = false,
        val retryAfterMs: Long? = null,
    )

    /** A profile field the edit changes: [after] null removes it. */
    class ProfileChange(
        val field: String,
        val before: String?,
        val after: String?,
    ) {
        fun describe(): String =
            when {
                after == null -> "remove $field (was “${short(before)}”)"
                before == null -> "set $field to “${short(after)}”"
                else -> "$field: “${short(before)}” → “${short(after)}”"
            }

        /** [describe] for an approval card. */
        fun card(): CardText {
            val name = profileFieldCard(field)
            return when {
                after == null -> phrase(CardKey.PROFILE_FIELD_REMOVE, name, verbatim(short(before)))
                before == null -> phrase(CardKey.PROFILE_FIELD_SET, name, verbatim(short(after)))
                else -> phrase(CardKey.PROFILE_FIELD_CHANGE, name, verbatim(short(before)), verbatim(short(after)))
            }
        }
    }

    companion object {
        const val NAME = "amethyst-config"
        const val READ_RELAYS = "read_relay_lists"
        const val TEST_RELAYS = "test_relays"
        const val ADD_RELAY = "add_relay"
        const val REMOVE_RELAY = "remove_relay"
        const val READ_PROFILE = "read_profile_settings"
        const val EDIT_PROFILE = "edit_profile"
        const val READ_MEDIA = "read_media_servers"
        const val SET_MEDIA = "set_media_servers"
        const val TEST_WRITE = "test_relay_write"
        const val SET_NESTS = "set_nests_servers"
        private const val TAG = "ConfigToolServer"

        /** Every call that publishes (a list, the profile, a signed test event), or changes where uploads go. */
        val ALWAYS_ASK = setOf(ADD_RELAY, REMOVE_RELAY, EDIT_PROFILE, SET_MEDIA, TEST_WRITE, SET_NESTS)

        /** Reading and testing: they run without asking. */
        val READ_ONLY_TOOLS = listOf(READ_RELAYS, TEST_RELAYS, READ_PROFILE, READ_MEDIA)

        val PROFILE_FIELDS = listOf("name", "display_name", "about", "picture", "banner", "website", "nip05", "lud16")

        /** What test_relays checks when given no list: the lists other people use to reach the user. */
        val DEFAULT_TEST_LISTS = listOf(RelayList.OUTBOX, RelayList.INBOX, RelayList.DM)

        /** What test_relay_write checks when given no list: where the user's own events go. */
        val DEFAULT_WRITE_LISTS = listOf(RelayList.OUTBOX, RelayList.PRIVATE)

        private const val WRITE_TIMEOUT_S = 15L
        private const val AUTH_SETTLE_MS = 1_500L
        private const val WRITE_TEST_CONTENT = "Amethyst write test: checks that this relay accepts the user's events. Not stored (ephemeral)."
        private const val NESTS_SHAPE =
            "Give `servers`: the whole list, each as {\"relay\": the moq-relay URL like https://moq.example.com:4443, \"auth\": the moq-auth URL like https://moq-auth.example.com}. An empty list removes them all."

        /** The relay's answer as a verdict; [paidRelay] is its NIP-11 `payment_required`, when read. */
        fun writeVerdictOf(
            result: PublishResult,
            paidRelay: Boolean?,
        ): WriteVerdict {
            if (result.accepted) return WriteVerdict.ACCEPTED
            if (result.message == PublishResult.NO_RESPONSE) return WriteVerdict.NO_ANSWER
            if (result.isTransportFailure) return WriteVerdict.UNREACHABLE
            val message = result.message.trim().lowercase()
            val prefix = message.substringBefore(':').trim()
            return when {
                prefix == "auth-required" -> WriteVerdict.AUTH_REQUIRED
                prefix == "rate-limited" || result.retryAfterMs != null -> WriteVerdict.RATE_LIMITED
                prefix == "pow" -> WriteVerdict.POW
                PAYMENT_WORDS.any { it in message } -> WriteVerdict.PAYMENT_REQUIRED
                (prefix == "restricted" || prefix == "blocked") && paidRelay == true -> WriteVerdict.PAYMENT_REQUIRED
                prefix == "restricted" || prefix == "blocked" -> WriteVerdict.RESTRICTED
                else -> WriteVerdict.REJECTED
            }
        }

        private val PAYMENT_WORDS = listOf("payment", "paid", "pay ", "subscri", "invoice", "admission")

        /** One relay's write result for the model, with what to do about it. */
        fun writeReport(test: WriteTest): String {
            val lists = if (test.roles.isEmpty()) "" else " (${test.roles.joinToString(", ") { it.key }})"
            val said = test.message?.let { ": “${short(it)}”" } ?: ""
            val detail =
                when (test.verdict) {
                    WriteVerdict.ACCEPTED -> {
                        (if (test.afterLogin) "after logging in (NIP-42), " else "") + (test.elapsedMs?.let { "OK in $it ms" } ?: "OK")
                    }

                    WriteVerdict.AUTH_REQUIRED -> {
                        "it refused until login and didn't take the event after it$said. Posts sent there may not land."
                    }

                    WriteVerdict.RATE_LIMITED -> {
                        "it refused for now$said" + (test.retryAfterMs?.let { "; it asked to wait ${it / 1000} s" } ?: "") + ". Test again later."
                    }

                    WriteVerdict.PAYMENT_REQUIRED -> {
                        "it takes events only from paying users$said. Check the user's subscription there, or drop it from the list."
                    }

                    WriteVerdict.RESTRICTED -> {
                        "it refused the user's events$said. If it is in the outbox, people won't find the user's posts there: replace it."
                    }

                    WriteVerdict.POW -> {
                        "it wants proof of work on events$said. The user can turn on proof of work in Settings, or use another relay."
                    }

                    WriteVerdict.REJECTED -> {
                        "it refused the event$said."
                    }

                    WriteVerdict.NO_ANSWER -> {
                        "connected or not, it didn't answer within ${WRITE_TIMEOUT_S} s."
                    }

                    WriteVerdict.UNREACHABLE -> {
                        "the app couldn't reach it$said."
                    }

                    WriteVerdict.BLOCKED, WriteVerdict.WAITING_FOR_TOR -> {
                        ""
                    }
                }
            return "${test.url}$lists — ${test.verdict.word.uppercase()}" + if (detail.isEmpty()) "" else ": $detail"
        }

        /** How many accepted, and a warning when no relay of the user's outbox does. */
        fun writeSummary(tests: List<WriteTest>): String {
            val counted = tests.filter { it.verdict != WriteVerdict.BLOCKED && it.verdict != WriteVerdict.WAITING_FOR_TOR }
            val accepted = counted.count { it.verdict == WriteVerdict.ACCEPTED }
            val outbox = counted.filter { RelayList.OUTBOX in it.roles }
            val warning =
                if (outbox.isNotEmpty() && outbox.none { it.verdict == WriteVerdict.ACCEPTED }) {
                    "\nNone of the user's outbox relays accepted it: their posts may reach nobody. Add a relay that accepts them."
                } else {
                    ""
                }
            return "Summary: $accepted of ${plural(counted.size, "relay")} accepted the user's write." + warning
        }

        /** The `servers` argument as the Nests list, normalized like the edit screen does, first of each relay kept; null when malformed. */
        fun nestsServersOf(arguments: JsonObject): List<NestsServer>? {
            val given = arguments["servers"] as? JsonArray ?: return null
            val servers =
                given.map { item ->
                    val entry = item as? JsonObject ?: return null
                    val relay = normalizeNestsUrl(entry.string("relay")) ?: return null
                    val auth = normalizeNestsUrl(entry.string("auth")) ?: return null
                    NestsServer(relay = relay, auth = auth)
                }
            return servers.distinctBy { it.relay }
        }

        private fun normalizeNestsUrl(text: String?): String? {
            val trimmed = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return null
            return runCatching { Rfc3986.normalize(trimmed) }.getOrDefault(trimmed)
        }

        fun nestsLine(server: NestsServer) = "relay ${server.relay}, auth ${server.auth}"

        private val TRACKED_KINDS = setOf(MetadataEvent.KIND, ContactListEvent.KIND, AdvertisedRelayListEvent.KIND)
        private val KIND_NAMES = mapOf(MetadataEvent.KIND to "profile", ContactListEvent.KIND to "follow list", AdvertisedRelayListEvent.KIND to "relay list")

        private const val MAX_TEST_RELAYS = 30
        private const val PARALLEL_TESTS = 12
        private const val IDLE_MS = 6_000L
        private const val RELAY_DEADLINE_MS = 15_000L
        private const val NIP11_TIMEOUT_MS = 8_000L

        /** Above these a relay that works is called slow. */
        const val SLOW_CONNECT_MS = 2_000
        const val SLOW_READ_MS = 5_000L

        private const val SNIPPET = 80

        private fun readFilters(me: String) =
            listOf(
                Filter(kinds = TRACKED_KINDS.toList(), authors = listOf(me), limit = 10),
                Filter(authors = listOf(me), limit = 5),
            )

        /** A relay address as the tools take it: `wss://…`, `relay.example.com`, `nostr:`-less. */
        fun relayOf(text: String?): NormalizedRelayUrl? = text?.trim()?.takeIf { it.isNotEmpty() }?.let { RelayUrlNormalizer.normalizeOrNull(it) }

        /** A media server address: https (or http) only, normalized; null when it isn't one. */
        fun normalizeServerUrl(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            if (!withScheme.startsWith("https://") && !withScheme.startsWith("http://")) return null
            val normalized = runCatching { Rfc3986.normalize(withScheme) }.getOrNull() ?: return null
            return normalized.takeIf { runCatching { Rfc3986.host(it) }.getOrNull()?.contains('.') == true }
        }

        /** The server in [choices] that [wanted] names: its address (with or without the slash) or its name. */
        fun pickServer(
            choices: List<ServerName>,
            wanted: String,
        ): ServerName? {
            val url = normalizeServerUrl(wanted)?.trimEnd('/')
            return choices.firstOrNull { url != null && it.baseUrl.trimEnd('/') == url }
                ?: choices.firstOrNull { it.name.equals(wanted.trim(), ignoreCase = true) }
        }

        /** The fields [arguments] change, compared to [current]: an empty string removes one, an unchanged value is skipped. */
        fun profileChanges(
            current: Map<String, String?>,
            arguments: JsonObject,
        ): List<ProfileChange> =
            PROFILE_FIELDS.mapNotNull { field ->
                val given = arguments.string(field) ?: return@mapNotNull null
                val after = given.trim().takeIf { it.isNotEmpty() }
                val before = current[field]?.takeIf { it.isNotBlank() }
                if (after == before) null else ProfileChange(field, before, after)
            }

        /** A list before and after a change, one line each. */
        fun beforeAfterCard(
            before: List<String>,
            after: List<String>,
        ): List<CardText> = listOf(phrase(CardKey.BEFORE, itemsOf(before)), phrase(CardKey.AFTER, itemsOf(after)))

        /** One audio-room server for a card: its relay and its auth server. */
        fun nestsCard(server: NestsServer): CardText = phrase(CardKey.NESTS_SERVER, verbatim(server.relay), verbatim(server.auth))

        /** A relay list's name for a card. */
        fun relayListCard(list: RelayList): CardText =
            phrase(
                when (list) {
                    RelayList.OUTBOX -> CardKey.RELAY_LIST_OUTBOX
                    RelayList.INBOX -> CardKey.RELAY_LIST_INBOX
                    RelayList.DM -> CardKey.RELAY_LIST_DM
                    RelayList.SEARCH -> CardKey.RELAY_LIST_SEARCH
                    RelayList.INDEXER -> CardKey.RELAY_LIST_INDEXER
                    RelayList.PRIVATE -> CardKey.RELAY_LIST_PRIVATE
                    RelayList.LOCAL -> CardKey.RELAY_LIST_LOCAL
                    RelayList.BROADCAST -> CardKey.RELAY_LIST_BROADCAST
                    RelayList.TRUSTED -> CardKey.RELAY_LIST_TRUSTED
                    RelayList.PROXY -> CardKey.RELAY_LIST_PROXY
                    RelayList.BLOCKED -> CardKey.RELAY_LIST_BLOCKED
                    RelayList.RELAY_FEEDS -> CardKey.RELAY_LIST_RELAY_FEEDS
                    RelayList.KEY_PACKAGE -> CardKey.RELAY_LIST_KEY_PACKAGE
                },
            )

        /** A profile field's name for a card ([PROFILE_FIELDS]). */
        fun profileFieldCard(field: String): CardText =
            when (field) {
                "name" -> phrase(CardKey.PROFILE_FIELD_NAME)
                "display_name" -> phrase(CardKey.PROFILE_FIELD_DISPLAY_NAME)
                "about" -> phrase(CardKey.PROFILE_FIELD_ABOUT)
                "picture" -> phrase(CardKey.PROFILE_FIELD_PICTURE)
                "banner" -> phrase(CardKey.PROFILE_FIELD_BANNER)
                "website" -> phrase(CardKey.PROFILE_FIELD_WEBSITE)
                "nip05" -> phrase(CardKey.PROFILE_FIELD_NIP05)
                "lud16" -> phrase(CardKey.PROFILE_FIELD_LUD16)
                else -> verbatim(field)
            }

        fun verdictOf(test: RelayTest): Verdict =
            when (test.reach) {
                Reach.BLOCKED, Reach.WAITING_FOR_TOR -> {
                    Verdict.NOT_TESTED
                }

                Reach.OFFLINE, Reach.TIMEOUT, Reach.REFUSED -> {
                    Verdict.FAILING
                }

                // DM and private relays are meant to let only their owner read.
                Reach.AUTH_REQUIRED -> {
                    if (test.roles.any { it == RelayList.DM || it == RelayList.PRIVATE }) Verdict.RESTRICTED else Verdict.FAILING
                }

                Reach.READ -> {
                    when {
                        RelayList.OUTBOX in test.roles && (test.missing.isNotEmpty() || test.stale.isNotEmpty()) -> Verdict.MISSING_DATA
                        (test.connectMs ?: 0) > SLOW_CONNECT_MS || (test.readMs ?: 0) > SLOW_READ_MS -> Verdict.SLOW
                        else -> Verdict.GOOD
                    }
                }
            }

        /** What to do about [test], in a sentence, or null when nothing. */
        fun suggestionOf(test: RelayTest): String? {
            val lists = test.roles.joinToString(", ") { it.key }
            return when (verdictOf(test)) {
                Verdict.GOOD -> {
                    null
                }

                Verdict.NOT_TESTED -> {
                    null
                }

                Verdict.RESTRICTED -> {
                    "It asks you to log in, which is normal for a ${if (RelayList.DM in test.roles) "DM" else "private"} relay; keep it if your messages arrive."
                }

                Verdict.SLOW -> {
                    "It works but is slow; keep it if your other ${lists.ifEmpty { "relays" }} are fast, or swap it for a faster one."
                }

                Verdict.MISSING_DATA -> {
                    val what = (test.missing.map { "your ${KIND_NAMES[it]}" } + test.stale.map { "your latest ${KIND_NAMES[it]}" }).joinToString(", ")
                    "It lacks $what, so people reading your outbox there get an old or empty picture of you. Copy your events there with start_relay_sync."
                }

                Verdict.FAILING -> {
                    val paid = test.info?.limitation?.payment_required == true
                    when {
                        test.roles.isEmpty() -> "It isn't working right now."
                        paid && test.reach != Reach.OFFLINE && test.reach != Reach.TIMEOUT -> "It's a paid relay: check that the user's subscription is active, or remove it from your $lists."
                        else -> "Test again later: if it still fails, remove it from your $lists" + harm(test.roles) + "."
                    }
                }
            }
        }

        private fun harm(roles: Set<RelayList>): String =
            when {
                RelayList.OUTBOX in roles -> " (people can't read your posts there)"
                RelayList.INBOX in roles -> " (you miss replies and mentions sent there)"
                RelayList.DM in roles -> " (messages sent there don't reach you)"
                else -> ""
            }

        /** One relay's result for the model: verdict, what happened, its NIP-11, the suggestion. */
        fun report(test: RelayTest): String {
            val verdict = verdictOf(test)
            val lists = if (test.roles.isEmpty()) "" else " (${test.roles.joinToString(", ") { it.key }})"
            return buildString {
                append("${test.url}$lists — ${verdict.word.uppercase()}")
                append("\n  ")
                append(
                    when (test.reach) {
                        Reach.BLOCKED -> {
                            "You blocked this relay, so the app doesn't connect to it."
                        }

                        Reach.WAITING_FOR_TOR -> {
                            "It goes through Tor, and Tor isn't connected yet."
                        }

                        Reach.OFFLINE -> {
                            "Couldn't connect" + (test.message?.let { ": $it" } ?: ".")
                        }

                        Reach.TIMEOUT -> {
                            (if (test.connectMs != null) "Connected in ${test.connectMs} ms but" else "Didn't connect or") + " didn't answer within ${IDLE_MS / 1000} s."
                        }

                        Reach.REFUSED -> {
                            "It refused to serve your events" + (test.message?.let { ": $it" } ?: ".")
                        }

                        Reach.AUTH_REQUIRED -> {
                            "It requires login (NIP-42) to read" + (test.message?.let { ": $it" } ?: ".")
                        }

                        Reach.READ -> {
                            val speed = listOfNotNull(test.connectMs?.let { "connected in $it ms" }, test.readMs?.let { "answered in $it ms" }).joinToString(", ")
                            val data =
                                if (test.known.isEmpty()) {
                                    "${test.events} of your events"
                                } else {
                                    val has =
                                        test.known.keys
                                            .filter { it !in test.missing && it !in test.stale }
                                            .mapNotNull { KIND_NAMES[it] }
                                    "${test.events} of your events; " + (if (has.isEmpty()) "none of your latest profile, follow list or relay list" else "has your latest " + has.joinToString(", ")) +
                                        test.stale
                                            .takeIf { it.isNotEmpty() }
                                            ?.let { s -> "; an older " + s.mapNotNull { KIND_NAMES[it] }.joinToString(", ") }
                                            .orEmpty()
                                }
                            (if (speed.isEmpty()) "" else "${speed.replaceFirstChar { it.uppercase() }}; ") + data + "."
                        }
                    },
                )
                info(test)?.let { append("\n  $it") }
                suggestionOf(test)?.let { append("\n  Suggestion: $it") }
            }
        }

        private fun info(test: RelayTest): String? {
            if (test.reach == Reach.BLOCKED || test.reach == Reach.WAITING_FOR_TOR) return null
            val info = test.info ?: return test.infoError?.let { "NIP-11: none ($it)" }
            val limits = info.limitation
            val parts =
                listOfNotNull(
                    info.name?.let { "name “$it”" },
                    info.software?.let { s -> "software " + s.substringAfterLast('/') + (info.version?.let { " $it" } ?: "") },
                    info.supported_nips?.takeIf { it.isNotEmpty() }?.let { "NIPs " + it.joinToString(",") },
                    "login required: " + yesNo(limits?.auth_required),
                    "payment required: " + yesNo(limits?.payment_required),
                    limits?.restricted_writes?.takeIf { it }?.let { "only some people may write" },
                    limits?.max_limit?.let { "at most $it events per query" },
                    limits?.max_message_length?.let { "messages up to ${it / 1024} KB" },
                )
            return "NIP-11: " + parts.joinToString("; ")
        }

        private fun yesNo(value: Boolean?) =
            when (value) {
                true -> "yes"
                false -> "no"
                null -> "not said"
            }

        /** The verdict counts, and whether each list others use to reach the user still has a working relay. */
        fun summary(results: List<RelayTest>): String {
            val counts =
                results
                    .groupingBy { verdictOf(it) }
                    .eachCount()
                    .entries
                    .sortedBy { it.key.ordinal }
                    .joinToString(", ") { "${it.value} ${it.key.word}" }
            val warnings =
                DEFAULT_TEST_LISTS.mapNotNull { list ->
                    val inList = results.filter { list in it.roles }
                    if (inList.isEmpty()) return@mapNotNull null
                    val working = inList.count { verdictOf(it) in WORKING }
                    if (working == 0) "None of your ${list.title} works: ${list.explainer} stops. Add a working one." else null
                }
            return (listOf("Summary: $counts.") + warnings).joinToString("\n")
        }

        private val WORKING = setOf(Verdict.GOOD, Verdict.SLOW, Verdict.MISSING_DATA, Verdict.RESTRICTED)

        private fun short(text: String?) = text.orEmpty().replace(Regex("\\s+"), " ").let { if (it.length > SNIPPET) it.take(SNIPPET) + "…" else it }

        /** A list of strings given as a JSON array, or as one comma-separated string. */
        fun stringsArg(
            arguments: JsonObject,
            key: String,
        ): List<String>? =
            when (val value = arguments[key]) {
                is JsonArray -> {
                    value.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
                }

                is JsonPrimitive -> {
                    if (value.isString) {
                        value.content
                            .split(',', ' ', '\n')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    } else {
                        null
                    }
                }

                else -> {
                    null
                }
            }

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private val LIST_ARG = """"list":{"type":"string","enum":[${RelayList.entries.joinToString(",") { "\"${it.key}\"" }}]}"""
        private const val RELAY_ARG = """"relay":{"type":"string","description":"The relay's address, like wss://relay.example.com"}"""

        val TOOLS =
            listOf(
                HostTool(
                    READ_RELAYS,
                    "Reads the user's relay lists as the relay settings show them (outbox, inbox, DM, search, indexer, private, local, broadcast, " +
                        "trusted, proxy, blocked, relay feeds, key package), with each relay's live connection state in the app. Give `list` for just one.",
                    schema("""{"type":"object","properties":{"list":{"type":"string","description":"One list's name, or all of them when left out"}}}"""),
                ),
                HostTool(
                    TEST_RELAYS,
                    "Tests whether the user's relays work: connects to each (in parallel), times it, reads its NIP-11 info and asks it for the user's own " +
                        "latest events, then gives a verdict per relay (good, slow, failing, missing your data) and a suggestion. Only reads; safe to run whenever " +
                        "the user asks if their relays are fine. Tests outbox, inbox and DM relays unless given `relays` or a `list` (or \"all\"). Takes up to ~20 s.",
                    schema(
                        """{"type":"object","properties":{"relays":{"type":"array","items":{"type":"string"},"description":"Relay addresses to test instead of the user's lists"},"list":{"type":"string","description":"One list's name, or \"all\""}}}""",
                    ),
                ),
                HostTool(
                    ADD_RELAY,
                    "Adds a relay to one of the user's relay lists and publishes the list, as the relay settings do. The user approves each change.",
                    schema("""{"type":"object","properties":{$LIST_ARG,$RELAY_ARG},"required":["list","relay"]}"""),
                ),
                HostTool(
                    REMOVE_RELAY,
                    "Removes a relay from one of the user's relay lists and publishes the list, as the relay settings do. The user approves each change.",
                    schema("""{"type":"object","properties":{$LIST_ARG,$RELAY_ARG},"required":["list","relay"]}"""),
                ),
                HostTool(
                    READ_PROFILE,
                    "Reads the user's own public profile (kind 0): name, display name, about, picture, banner, website, NIP-05 address and Lightning address (lud16).",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    EDIT_PROFILE,
                    "Changes fields of the user's public profile and publishes it, as Edit Profile does. Only the fields given change; an empty string removes " +
                        "a field. The user approves each edit.",
                    schema(
                        """{"type":"object","properties":{"name":{"type":"string"},"display_name":{"type":"string"},"about":{"type":"string"},"picture":{"type":"string","description":"Image URL"},"banner":{"type":"string","description":"Image URL"},"website":{"type":"string"},"nip05":{"type":"string","description":"NIP-05 address, like name@example.com"},"lud16":{"type":"string","description":"Lightning address for zaps, like name@wallet.com"},"new_profile":{"type":"boolean","description":"Only when the user has no profile yet"}}}""",
                    ),
                ),
                HostTool(
                    READ_MEDIA,
                    "Reads the user's media servers (Blossom list, kind 10063) in upload order, the default upload server, and their audio-room (Nests) servers.",
                    schema("""{"type":"object","properties":{}}"""),
                ),
                HostTool(
                    SET_MEDIA,
                    "Replaces the user's media server list (Blossom, kind 10063; give the whole list, in upload order) and/or sets the default upload server, " +
                        "which must be one of them. The user approves each change.",
                    schema(
                        """{"type":"object","properties":{"servers":{"type":"array","items":{"type":"string"},"description":"Server URLs like https://blossom.example.com, first is tried first"},"default":{"type":"string","description":"The default upload server's URL or name"}}}""",
                    ),
                ),
                HostTool(
                    TEST_WRITE,
                    "Tests whether the user's relays accept their writes: publishes one short-lived test event signed by the user (ephemeral, not stored) to each " +
                        "relay and reports per relay accepted, login required, rate-limited, paid, or refused, with the relay's message. Outbox and private relays " +
                        "unless given `relays` or a `list`. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"relays":{"type":"array","items":{"type":"string"},"description":"Relay addresses to test instead of the user's lists"},"list":{"type":"string","description":"One list's name, or \"all\""}}}""",
                    ),
                ),
                HostTool(
                    SET_NESTS,
                    "Replaces the user's audio-room (Nests) server list (kind 10112) as Edit Nests Servers saves it: give the whole list, each with its moq-relay URL " +
                        "and its moq-auth URL. read_media_servers shows the current one. The user approves each change.",
                    schema(
                        """{"type":"object","properties":{"servers":{"type":"array","items":{"type":"object","properties":{"relay":{"type":"string","description":"The moq-relay URL, like https://moq.example.com:4443"},"auth":{"type":"string","description":"The moq-auth URL, like https://moq-auth.example.com"}},"required":["relay","auth"]}}},"required":["servers"]}""",
                    ),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can read and change the user's relay lists, profile, media and audio-room servers (amethyst-config). When they ask whether their relays " +
                        "work, run test_relays and explain each verdict plainly; when posts don't seem to land, test_relay_write checks that relays accept them. " +
                        "Read a list or the profile before changing it: every change is approved on a card that shows it before and after.",
            )
    }
}
