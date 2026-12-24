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
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerList
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.MaintenanceException
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.Problem
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.hosting.ServerHealthRules
import com.vitorpamplona.amethyst.commons.hosting.ServerLogs
import com.vitorpamplona.amethyst.commons.hosting.addPersonalServerTo
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.personalServerLists
import com.vitorpamplona.amethyst.commons.hosting.personalServerMaintenance
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.AppServices
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.concurrent.Volatile

/**
 * The user's own server (the one the settings' "Your own server" screen sets up), for the
 * assistant: read its health and its logs, then look after it. The calls are the screen's own
 * ([PersonalServerMaintenance]), so whatever the assistant does the user can do by hand.
 *
 * Reading (status, logs, snapshots, the sizes it can move to) runs without asking. Updating,
 * restarting, snapshots, resizing, adding it to lists and deleting strangers' messages ask every
 * time: they take the server offline, cost money or can't be undone. Destroying it is never a
 * tool: only the screen does that. The host's token never reaches the assistant; calls through
 * the host run on the device that holds it.
 */
class ServerToolServer(
    private val accountOf: () -> Account,
    private val maintenanceOf: (Account) -> PersonalServerMaintenance,
) : HostToolServer,
    ApprovalCards {
    /** On the screen's account and the platform's hosting services. */
    constructor(
        accountViewModel: BaseAccountViewModel,
        services: AppServices,
    ) : this({ accountViewModel.account }, { it.personalServerMaintenance(services) })

    override val name = NAME
    override val tools = TOOLS

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    private var bound: Pair<Account, PersonalServerMaintenance>? = null

    /** One [PersonalServerMaintenance] per account, made on first use. */
    private fun maintenance(): Pair<Account, PersonalServerMaintenance> {
        val account = accountOf()
        bound?.let { if (it.first === account) return it }
        return (account to maintenanceOf(account)).also { bound = it }
    }

    /** What the last call saw, for the cards, which can't wait on secure storage. */
    @Volatile
    private var known: Deployment? = null

    @Volatile
    private var knownSizes: List<HostingPlan> = emptyList()

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val (account, maintenance) = maintenance()
        if (tool in SIGNS && !account.isWriteable()) return readOnlyRefusal("Nothing was changed.")
        return try {
            known = maintenance.deployment()
            when (tool) {
                STATUS -> {
                    status(maintenance)
                }

                LOGS -> {
                    logs(maintenance, arguments)
                }

                UPDATE -> {
                    HostToolResult("Asked the server for ${maintenance.update()}. It switches within a few minutes, keeping a copy of its databases, and goes back by itself if the new release doesn't answer. Check server_status in a few minutes for the result.")
                }

                RESTART -> {
                    maintenance.reboot()
                    HostToolResult("The host restarted the machine. The server answers again in a minute or two.")
                }

                SNAPSHOTS -> {
                    snapshots(maintenance)
                }

                SNAPSHOT -> {
                    HostToolResult("Took the snapshot ${maintenance.snapshot()}. ${costLine(maintenance)}")
                }

                DELETE_SNAPSHOT -> {
                    val id = arguments.string("id") ?: return HostToolResult("Give the snapshot's id, from server_snapshots.", isError = true)
                    maintenance.deleteSnapshot(id)
                    HostToolResult("Deleted the snapshot $id.")
                }

                SIZES -> {
                    sizes(maintenance)
                }

                RESIZE -> {
                    val plan = arguments.string("plan") ?: return HostToolResult("Give the size's id, from server_sizes.", isError = true)
                    val moved = maintenance.resize(plan)
                    HostToolResult("The server now runs on ${describe(moved)}, at ${formatPrice(moved.monthlyPriceCents, moved.currency)} a month. It is back online.")
                }

                ADD_TO_LISTS -> {
                    addToLists(account, arguments)
                }

                DELETE_STRANGERS -> {
                    deleteStrangers(account)
                }

                else -> {
                    HostToolResult("No tool named $tool", isError = true)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MaintenanceException) {
            HostToolResult(explain(e.problem), isError = true)
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    private fun explain(problem: Problem): String =
        when (problem) {
            Problem.NO_SERVER -> "The user has no server of their own yet, or it isn't up. Offer to open Settings, Your own server."
            Problem.NOT_MANAGED -> "This server was connected by its address: the app didn't rent it, so restarts, snapshots and sizes are done at its host, not here."
            Problem.SIGN_IN_HERE -> "The host's token is on the device that set the server up. On this device the user signs in to the host once, in Settings, Your own server; then this works."
            Problem.NO_UPDATE -> "The server already runs the newest release the app knows."
            Problem.BAD_PLAN -> "That isn't a size this server can move to. Use server_sizes for the ones it can."
            Problem.NOT_ITS_SNAPSHOT -> "That isn't one of this server's snapshots. Use server_snapshots for their ids."
            Problem.NO_VOLUME -> "This server keeps its data on the machine's own disk, not on a storage volume. To get more room, the user moves it to a new server on its screen."
            Problem.BAD_SIZE -> "Storage only grows, up to 1000 GB: ask for more than it has now."
        }

    private suspend fun status(maintenance: PersonalServerMaintenance): HostToolResult {
        val deployment = known ?: return HostToolResult(explain(Problem.NO_SERVER))
        val status = runCatching { maintenance.status() }
        return HostToolResult(
            buildString {
                appendLine("Server: ${deployment.host ?: "no address yet"}")
                val provider = maintenance.provider(deployment)
                if (deployment.isManaged) {
                    appendLine("Host: ${provider?.name ?: deployment.providerId}, size ${deployment.planId} in ${deployment.regionId}, ${formatPrice(deployment.monthlyPriceCents, deployment.currency)} a month")
                    deployment.volumeGb?.let { gb ->
                        appendLine("Data on a $gb GB storage volume${deployment.volumeMonthlyCents?.let { ", ${formatPrice(it, deployment.currency)} a month more" }.orEmpty()}: the user adds storage on the server's screen, without a restart.")
                    }
                    appendLine(if (maintenance.signedInHere(deployment)) "This device is signed in to the host: restart, snapshots and sizes work here." else "This device has no host token: restart, snapshots and sizes need a sign-in to the host here first.")
                } else {
                    appendLine("Connected by address: its host is managed outside the app.")
                }
                status
                    .onSuccess { appendStatus(it, maintenance.updateAvailable(it)) }
                    .onFailure { append("The server didn't answer its owner's status call: ${it.message}") }
            }.trim(),
        )
    }

    private fun StringBuilder.appendStatus(
        status: PersonalServerStatus,
        update: String?,
    ) {
        status.version?.let { appendLine("geode version: $it") }
        status.startedAt?.let { appendLine("Running for ${(TimeUtils.now() - it) / 3600} hours") }
        val free = status.diskFree
        val total = status.diskTotal
        if (free != null && total != null) appendLine("Disk: ${formatFileSize(free)} free of ${formatFileSize(total)}${if (status.diskLow) " (LOW)" else ""}")
        status.health?.let { h ->
            val memTotal = h.memTotal
            val memFree = h.memAvailable
            if (memTotal != null && memFree != null) appendLine("Memory: ${formatFileSize(memFree)} available of ${formatFileSize(memTotal)}${if (ServerHealthRules.memoryShort(h)) " (SHORT)" else ""}")
            val load = h.load5
            val cores = h.cores
            if (load != null && cores != null) appendLine("Load (5 min): $load on $cores processors${if (ServerHealthRules.overloaded(h)) " (OVERLOADED)" else ""}")
            h.gcShare?.let { appendLine("Garbage collection: ${(it * 100).toInt()}% of the time") }
        }
        status.storeBytes.forEach { (store, bytes) -> appendLine("Database $store: ${formatFileSize(bytes)}") }
        status.blobCount?.let { appendLine("Files: $it, ${formatFileSize(status.blobBytes ?: 0)}") }
        status.follows?.let { appendLine("Web of trust: $it follows, ${status.network ?: "no"} ranked people (min rank ${status.minRank})") }
        status.update?.let { u ->
            appendLine("Image: ${u.current ?: "unknown"}")
            u.result?.let { r -> appendLine("Last update: ${r.state} to ${r.digest}${r.reason?.let { ", $it" }.orEmpty()}") }
        }
        appendLine(if (update != null) "A newer release is available: $update (server_update)." else "No newer release than the one running.")
    }

    private suspend fun logs(
        maintenance: PersonalServerMaintenance,
        arguments: JsonObject,
    ): HostToolResult {
        val lines = (arguments["lines"] as? JsonPrimitive)?.intOrNull ?: ServerLogs.DEFAULT_LINES
        val logs = maintenance.logs(lines)
        return HostToolResult(
            buildString {
                if (logs.rebootRequired) appendLine("The machine waits for a restart to finish a security update; it restarts by itself at 04:00 UTC.\n")
                section("Machine report (rewritten every five minutes)", logs.host)
                section("Relay (geode), info and up, since it started", logs.geode)
                section("Image updates", logs.updates)
                section("First boot (setup)", logs.setup)
            }.trim(),
        )
    }

    private fun StringBuilder.section(
        title: String,
        lines: List<String>?,
    ) {
        appendLine("== $title ==")
        appendLine(
            when {
                lines == null -> "(this server was set up before it kept this)"
                lines.isEmpty() -> "(empty)"
                else -> lines.joinToString("\n")
            },
        )
        appendLine()
    }

    private suspend fun snapshots(maintenance: PersonalServerMaintenance): HostToolResult {
        val list = maintenance.snapshots()
        if (list.isEmpty()) return HostToolResult("No snapshots. ${costLine(maintenance)}")
        return HostToolResult(
            list.joinToString("\n") { s ->
                "${s.id}: ${s.name}, ${s.sizeGb?.let { "$it GB" } ?: "size not known yet"}${if (s.ready) "" else ", still being made"}"
            } + "\n" + costLine(maintenance),
        )
    }

    private fun costLine(maintenance: PersonalServerMaintenance): String {
        val provider = known?.let { maintenance.provider(it) } ?: return ""
        val price = provider.snapshotPricePerGbMonth?.let { " at $it per GB" }.orEmpty()
        return "${provider.name} bills each snapshot every month$price until it is deleted."
    }

    private suspend fun sizes(maintenance: PersonalServerMaintenance): HostToolResult {
        val sizes = maintenance.sizes().distinctBy { it.id }
        knownSizes = sizes
        val current = known?.planId
        return HostToolResult(
            (
                if (known?.let { maintenance.provider(it) }?.resizeKeepsDisk != false) {
                    "Sizes this server can move to (the disk stays, so it can always come back down):\n"
                } else {
                    "Sizes this server can move to (its host grows the disk with the size, so a move up can't be undone):\n"
                }
            ) +
                sizes.joinToString("\n") { "${it.id}: ${describe(it)}, ${formatPrice(it.monthlyPriceCents, it.currency)} a month${if (it.id == current) " (now)" else ""}" },
        )
    }

    private fun describe(plan: HostingPlan) = "${plan.cpus} CPU, ${plan.memoryMb} MB memory, ${plan.diskGb} GB disk"

    private suspend fun addToLists(
        account: Account,
        arguments: JsonObject,
    ): HostToolResult {
        val addresses = known?.addresses ?: return HostToolResult(explain(Problem.NO_SERVER), isError = true)
        val lists = listsOf(arguments) ?: return HostToolResult("Name the lists: any of ${LIST_NAMES.keys.joinToString()}.", isError = true)
        val missing = lists - account.personalServerLists(addresses).present
        if (missing.isEmpty()) return HostToolResult("The server is already in those lists.")
        account.addPersonalServerTo(addresses, missing)
        return HostToolResult("Added the server to: ${missing.joinToString { it.name.lowercase() }}. What was in those lists stays.")
    }

    private suspend fun deleteStrangers(account: Account): HostToolResult {
        val rooms = account.deletableStrangerChatrooms()
        if (rooms.isEmpty()) return HostToolResult("No conversations from outside the user's network to delete (or the network isn't loaded yet, in which case nothing is deleted).")
        val deleted = rooms.sumOf { account.deleteStrangerChatroom(it) }
        return HostToolResult("Asked the relays to delete $deleted messages from ${rooms.size} people outside the user's network.")
    }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val server = nameOr(known?.host, CardKey.YOUR_SERVER)
        return when (tool) {
            UPDATE -> {
                cardOf(phrase(CardKey.SERVER_UPDATE, server))
            }

            RESTART -> {
                cardOf(phrase(CardKey.SERVER_RESTART, server))
            }

            SNAPSHOT -> {
                cardOf(phrase(CardKey.SERVER_SNAPSHOT, server))
            }

            DELETE_SNAPSHOT -> {
                cardOf(phrase(CardKey.SERVER_DELETE_SNAPSHOT, verbatim(arguments.string("id").orEmpty()), server))
            }

            RESIZE -> {
                val planId = arguments.string("plan").orEmpty()
                val plan = knownSizes.firstOrNull { it.id == planId }
                cardOf(
                    phrase(CardKey.SERVER_RESIZE, server, verbatim(plan?.let { "$planId (${describe(it)})" } ?: planId)),
                    plan?.let { phrase(CardKey.SERVER_RESIZE_PRICE, verbatim(formatPrice(it.monthlyPriceCents, it.currency))) },
                )
            }

            ADD_TO_LISTS -> {
                val lists = listsOf(arguments) ?: return null
                cardOf(phrase(CardKey.SERVER_ADD_TO_LISTS, server, CardText.Items(lists.map { phrase(it.cardKey()) })))
            }

            DELETE_STRANGERS -> {
                cardOf(counted(CardCountKey.SERVER_DELETE_STRANGERS, accountOf().deletableStrangerChatrooms().size))
            }

            else -> {
                null
            }
        }
    }

    private fun PersonalServerList.cardKey(): CardKey =
        when (this) {
            PersonalServerList.HOME -> CardKey.SERVER_LIST_HOME
            PersonalServerList.INBOX -> CardKey.SERVER_LIST_INBOX
            PersonalServerList.DM -> CardKey.SERVER_LIST_DM
            PersonalServerList.PRIVATE -> CardKey.SERVER_LIST_PRIVATE
            PersonalServerList.BLOSSOM -> CardKey.SERVER_LIST_BLOSSOM
        }

    private fun listsOf(arguments: JsonObject): Set<PersonalServerList>? {
        val names = (arguments["lists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() } ?: return null
        val lists = names.map { LIST_NAMES[it] ?: return null }.toSet()
        return lists.ifEmpty { null }
    }

    companion object {
        const val NAME = "amethyst-server"
        const val STATUS = "server_status"
        const val LOGS = "server_logs"
        const val UPDATE = "server_update"
        const val RESTART = "server_restart"
        const val SNAPSHOTS = "server_snapshots"
        const val SNAPSHOT = "server_snapshot"
        const val DELETE_SNAPSHOT = "server_delete_snapshot"
        const val SIZES = "server_sizes"
        const val RESIZE = "server_resize"
        const val ADD_TO_LISTS = "server_add_to_lists"
        const val DELETE_STRANGERS = "server_delete_stranger_messages"
        private const val TAG = "ServerToolServer"

        val READ_ONLY_TOOLS = listOf(STATUS, LOGS, SNAPSHOTS, SIZES)
        val ALWAYS_ASK = setOf(UPDATE, RESTART, SNAPSHOT, DELETE_SNAPSHOT, RESIZE, ADD_TO_LISTS, DELETE_STRANGERS)

        /** The ones that sign as the user: through the server (NIP-98) or on Nostr. The host calls use its token. */
        private val SIGNS = setOf(STATUS, LOGS, UPDATE, ADD_TO_LISTS, DELETE_STRANGERS)

        private val LIST_NAMES =
            mapOf(
                "home" to PersonalServerList.HOME,
                "inbox" to PersonalServerList.INBOX,
                "dm" to PersonalServerList.DM,
                "private" to PersonalServerList.PRIVATE,
                "blossom" to PersonalServerList.BLOSSOM,
            )

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private val NO_ARGS = schema("""{"type":"object","properties":{}}""")

        val TOOLS =
            listOf(
                HostTool(
                    STATUS,
                    "The user's own server (set up in Settings, Your own server): its address, host, size and price, whether this device can act through the host, " +
                        "and the server's own report: version, uptime, disk, database and file sizes, web of trust, the running image and the last update's result, " +
                        "and whether a newer release is available.",
                    NO_ARGS,
                ),
                HostTool(
                    LOGS,
                    "The server's logs, newest last: the machine's report (uptime, a pending reboot, memory, disk, containers, security updates, the TLS proxy's and the " +
                        "relay's recent output), the relay's own recent lines, the image updates and the first boot. Read them to explain a problem before proposing a fix.",
                    schema("""{"type":"object","properties":{"lines":{"type":"integer","description":"Lines of each log, 1 to 500; 100 when left out"}}}"""),
                ),
                HostTool(
                    UPDATE,
                    "Updates the server to the newest release the app knows (server_status says whether there is one). The server keeps a copy of its databases and " +
                        "goes back by itself if the new release doesn't answer. The user approves it.",
                    NO_ARGS,
                ),
                HostTool(
                    RESTART,
                    "Restarts the server's machine through its host, gracefully; it is offline for a minute or two. For a server that stopped answering, or one " +
                        "waiting for a restart after a security update. Needs this device to be signed in to the host. The user approves it.",
                    NO_ARGS,
                ),
                HostTool(
                    SNAPSHOTS,
                    "Lists the server's snapshots at its host, with their ids and sizes. Needs this device to be signed in to the host.",
                    NO_ARGS,
                ),
                HostTool(
                    SNAPSHOT,
                    "Takes a snapshot of the server's whole disk at its host, a restore point before a risky change. It takes minutes, and the host bills it every month " +
                        "until it is deleted. Needs this device to be signed in to the host. The user approves it.",
                    NO_ARGS,
                ),
                HostTool(
                    DELETE_SNAPSHOT,
                    "Deletes one of the server's snapshots and its monthly bill; it can't be brought back. The user approves it.",
                    schema("""{"type":"object","properties":{"id":{"type":"string","description":"The snapshot's id, from server_snapshots"}},"required":["id"]}"""),
                ),
                HostTool(
                    SIZES,
                    "The sizes the server can move to at its host, in its region, with their price. Most hosts keep the disk, so it can come back down; the answer says when the host grows it. " +
                        "Needs this device to be signed in to the host.",
                    NO_ARGS,
                ),
                HostTool(
                    RESIZE,
                    "Moves the server to another size (more or less memory and processors): the host shuts it down, changes it and starts it, a few minutes " +
                        "offline, and bills the new price from then on. Use an id from server_sizes. The user approves it.",
                    schema("""{"type":"object","properties":{"plan":{"type":"string","description":"The size's id, from server_sizes"}},"required":["plan"]}"""),
                ),
                HostTool(
                    ADD_TO_LISTS,
                    "Adds the server's addresses to the user's lists, keeping what is there: home (where posts go), inbox (where others reach them), dm, private " +
                        "(what only they read) and blossom (their media server). The user approves it.",
                    schema(
                        """{"type":"object","properties":{"lists":{"type":"array","items":{"type":"string","enum":["home","inbox","dm","private","blossom"]}}},"required":["lists"]}""",
                    ),
                ),
                HostTool(
                    DELETE_STRANGERS,
                    "Deletes every private conversation from people outside the user's web of trust (New Requests), from the relays that hold it: the server's DM relay " +
                        "accepts everyone, so spam lands there. Nothing is deleted while the network isn't fully loaded. Can't be undone. The user approves it.",
                    NO_ARGS,
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can look after the user's own server (amethyst-server): read server_status and server_logs first and explain what you see in plain words, " +
                        "then propose one fix at a time (an update, a restart, a snapshot before something risky, a bigger size when memory or disk run out). Each " +
                        "of those is approved on a card. test_relays checks its addresses from outside. You can't destroy it: send the user to its screen for that.",
            )
    }
}
