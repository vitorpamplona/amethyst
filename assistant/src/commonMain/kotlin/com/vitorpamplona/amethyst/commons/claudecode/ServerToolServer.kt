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
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerGuide
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerList
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.MaintenanceException
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMaintenance.Problem
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerWatch
import com.vitorpamplona.amethyst.commons.hosting.ServerAlert
import com.vitorpamplona.amethyst.commons.hosting.ServerHealth
import com.vitorpamplona.amethyst.commons.hosting.ServerHealthRules
import com.vitorpamplona.amethyst.commons.hosting.ServerLogs
import com.vitorpamplona.amethyst.commons.hosting.TransferRules
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.addPersonalServerTo
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.formatTransfer
import com.vitorpamplona.amethyst.commons.hosting.personalServerLists
import com.vitorpamplona.amethyst.commons.hosting.personalServerMaintenance
import com.vitorpamplona.amethyst.commons.hosting.personalServerWatch
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.AppServices
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 * Reading (a checkup, status, logs, the runbook, snapshots, the sizes it can move to) runs
 * without asking. Updating, restarting, snapshots, resizing, more storage, the domain, adding it
 * to lists, hiding an alert and deleting strangers' messages ask every time: they take the server
 * offline, cost money or can't be undone. Destroying it or moving it is never a tool: only the
 * screen does that. Nor is a shell: the owner's key reaches only the server's owner-only calls,
 * never root. The host's token never reaches the assistant; calls through the host run on the
 * device that holds it.
 */
class ServerToolServer(
    private val accountOf: () -> Account,
    private val maintenanceOf: (Account) -> PersonalServerMaintenance,
    /** The account's watch, whose alerts the notification card shows; null where there is none. */
    private val watchOf: suspend (Account) -> PersonalServerWatch? = { null },
    /** The conversations from outside the user's network that may be deleted now. */
    private val strangersOf: (Account) -> List<ChatroomKey> = { it.deletableStrangerChatrooms() },
    /** Deletes one of [strangersOf]'s conversations, if it still is one; how many messages went. */
    private val deleteStranger: suspend (Account, ChatroomKey) -> Int = { account, room -> account.deleteStrangerChatroom(room) },
) : HostToolServer,
    ApprovalCards {
    /** On the screen's account and the platform's hosting services. */
    constructor(
        accountViewModel: BaseAccountViewModel,
        services: AppServices,
    ) : this(
        { accountViewModel.account },
        { it.personalServerMaintenance(services) },
        // One watch per account, made on the main thread like the card's.
        { account -> withContext(Dispatchers.Main) { account.personalServerWatch(services) } },
    )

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

    /**
     * The conversations the last delete-strangers card counted: the approval covers those, not
     * whatever counts as strangers by the time it runs.
     */
    @Volatile
    private var shownStrangers: List<ChatroomKey>? = null

    /** Monthly storage prices server_sizes was asked for, by GB, for the storage card. */
    @Volatile
    private var knownStoragePrices: Map<Int, Long> = emptyMap()

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val (account, maintenance) = maintenance()
        if (tool in SIGNS && !account.isWriteable()) return readOnlyRefusal("Nothing was changed.")
        return try {
            known = maintenance.deployment()
            when (tool) {
                CHECKUP -> {
                    checkup(maintenance)
                }

                RUNBOOK -> {
                    runbook(account, maintenance)
                }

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
                    sizes(maintenance, arguments)
                }

                GROW_STORAGE -> {
                    val gb = (arguments["size_gb"] as? JsonPrimitive)?.intOrNull ?: return HostToolResult("Give size_gb, the storage's new size in GB.", isError = true)
                    val price = maintenance.growStorage(gb)
                    val currency = known?.currency ?: "USD"
                    HostToolResult("The storage grows to $gb GB while the server runs; its file system catches up within five minutes.${price?.let { " It now costs ${formatPrice(it, currency)} a month." }.orEmpty()}")
                }

                DOMAIN -> {
                    domain(maintenance, arguments)
                }

                DISMISS_ALERT -> {
                    dismissAlert(account, arguments)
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
            Problem.BAD_DOMAIN -> "That isn't a domain name: give a name like relay.example.com, with no https://, port or path."
            Problem.NO_DOMAIN -> "The server holds no domain yet: use action set with the user's domain first."
        }

    /**
     * One look at everything that can be wrong, by the same rules as the notification card
     * ([ServerHealthRules], [TransferRules]), each finding with its fix, then the numbers.
     */
    private suspend fun checkup(maintenance: PersonalServerMaintenance): HostToolResult {
        val deployment = known ?: return HostToolResult(explain(Problem.NO_SERVER))
        val host = deployment.addresses?.host ?: return HostToolResult("The server has no address yet: it is still being set up. Its screen, Settings, Your own server, shows how far it got.")
        val status = runCatching { maintenance.status() }
        val health = status.getOrNull()?.let { runCatching { maintenance.health() }.getOrNull() }
        val logs = status.getOrNull()?.let { runCatching { maintenance.logs(1) }.getOrNull() }
        val outside = runCatching { maintenance.answersFromOutside(status.getOrNull()?.self) }.getOrNull()
        val transfer = runCatching { maintenance.transfer(deployment) }.getOrNull()
        val now = TimeUtils.now()

        val findings = ArrayList<String>()
        status.onFailure {
            findings += "NOT ANSWERING: the server didn't answer its owner's status call (${it.message}). " +
                (if (outside == true) "Its address does answer over HTTPS, so the relay is up but refused or timed out: read server_logs. " else "") +
                "If this device reaches other relays, server_restart; if it still doesn't answer after a few minutes, the host's console (server_runbook) shows the machine."
        }
        status.onSuccess { s ->
            if (s.diskLow) {
                findings += "DISK NEARLY FULL: ${s.diskFree?.let(::formatFileSize) ?: "little"} free. " +
                    if (deployment.volumeId != null) "server_grow_storage adds room while it runs." else "Its data is on the machine's own disk: a move to a bigger server, on its screen, is the fix."
            }
            s.update?.result?.takeIf { !it.succeeded }?.let { r ->
                findings += "LAST UPDATE FAILED (${r.reason ?: r.state}): the server went back to the release before and runs. The Image updates log in server_logs says why; server_update tries again."
            }
            if (s.domain != null && s.domain != deployment.domain) {
                findings += "DOMAIN NOT IN USE YET: the server holds ${s.domain} but the lists still use $host. Once its A record points at the server's IP, server_domain with action use moves them."
            }
        }
        health?.let { h -> ServerHealthRules.incidents(h).groupBy { it.kind }.forEach { (kind, incidents) -> findings += finding(kind, incidents, deployment) } }
        transfer?.let { usage -> TransferRules.alert(usage, now)?.let { findings += finding(ServerAlert.Kind.TRANSFER, listOf(it), deployment) } }
        if (logs?.rebootRequired == true) findings += "RESTART PENDING: a security update waits for a restart. It restarts by itself at 04:00 UTC, or now with server_restart (a minute or two offline)."
        if (outside == false && status.isSuccess) findings += "NOT REACHABLE FROM OUTSIDE: the owner's call worked but https://$host/ didn't answer as this server from here: check the certificate and Caddy in server_logs."

        return HostToolResult(
            buildString {
                appendLine("Checkup of $host:")
                if (findings.isEmpty()) appendLine("Nothing wrong found.") else findings.forEach { appendLine("- $it") }
                appendLine()
                appendLine("== Details ==")
                outside?.let { appendLine("Answers from outside over HTTPS: ${if (it) "yes" else "no"}") }
                deployment.domain?.let { appendLine("Domain: $it") }
                health?.let { h ->
                    appendLine("Health log: ${h.samples.size} samples over the last week, ${h.deaths.size} crashes, ${h.events.count { it.kind != ServerHealth.DIED }} starts")
                }
                transfer?.let { appendLine(describe(it, now)) }
                status.onSuccess { appendStatus(it, maintenance.updateAvailable(it)) }
            }.trim(),
        )
    }

    private fun finding(
        kind: ServerAlert.Kind,
        incidents: List<ServerAlert>,
        deployment: Deployment,
    ): String {
        val last = incidents.maxOf { it.last }
        val ago = "${incidents.size} time${if (incidents.size == 1) "" else "s"} this week, the last ${(TimeUtils.now() - last) / 3600} hours ago"
        return when (kind) {
            ServerAlert.Kind.CRASHED -> "CRASHED $ago: geode stopped without shutting down, almost always the machine running out of memory. A bigger size (server_sizes, then server_resize) is the fix."
            ServerAlert.Kind.MEMORY -> "SHORT OF MEMORY $ago, for 15 minutes or more. A bigger size (server_sizes, then server_resize) is the fix."
            ServerAlert.Kind.CPU -> "OVERLOADED $ago, for 30 minutes or more. Read server_logs for a flood of requests; if it is just busy, a size with more processors."
            ServerAlert.Kind.TRANSFER -> "DATA TRANSFER: most of the month's allowance is used, or the pace runs past it. Past it the host bills extra; a bigger size includes more."
            ServerAlert.Kind.DISK -> "DISK NEARLY FULL. " + if (deployment.volumeId != null) "server_grow_storage adds room." else "A move to a bigger server, on its screen."
            ServerAlert.Kind.UNREACHABLE -> "NOT ANSWERING. server_restart, then the host's console."
            ServerAlert.Kind.UPDATE_FAILED -> "LAST UPDATE FAILED. server_logs says why; server_update tries again."
        }
    }

    private fun describe(
        usage: TransferUsage,
        at: Long,
    ): String =
        buildString {
            append("Data transfer this period: ${formatTransfer(usage.usedBytes, usage.binaryUnits)}")
            usage.includedBytes?.let { append(" of ${formatTransfer(it, usage.binaryUnits)} included") }
            if (usage.pooled) append(" (pooled over every server on the host account)")
            usage.projectedShare(at)?.let { append(", on pace for ${(it * 100).toInt()}% by the period's end") }
            usage.overagePerTb?.let { append("; past it, $it per TB") }
        }

    /** What the user's own guide says, then what to do for each kind of trouble. */
    private suspend fun runbook(
        account: Account,
        maintenance: PersonalServerMaintenance,
    ): HostToolResult {
        val deployment = known ?: return HostToolResult(explain(Problem.NO_SERVER))
        val status = if (account.isWriteable()) runCatching { maintenance.status() }.getOrNull() else null
        val npub = Hex.decode(account.signer.pubKey).toNpub()
        val guide = PersonalServerGuide.render(deployment, npub, maintenance.provider(deployment)?.name, status)
        return HostToolResult(guide.trimEnd() + "\n\n" + TROUBLESHOOTING)
    }

    private suspend fun domain(
        maintenance: PersonalServerMaintenance,
        arguments: JsonObject,
    ): HostToolResult {
        val ip = known?.ipAddresses?.host ?: "the server's IP"
        return when (arguments.string("action")) {
            "set" -> {
                val name = maintenance.setDomain(arguments.string("domain").orEmpty())
                if (maintenance.useDomain().switched) {
                    HostToolResult("$name already answers as the server: the lists and the file server now use it.")
                } else {
                    HostToolResult("The server now answers to $name. The user adds an A record for $name pointing at $ip at their domain's registrar; once it has spread (minutes to an hour), call server_domain with action use to move the lists.")
                }
            }

            "use" -> {
                val switch = maintenance.useDomain()
                if (switch.switched) {
                    HostToolResult("${switch.domain} answers as the server: the lists and the file server now use it.")
                } else {
                    HostToolResult("${switch.domain} doesn't answer as the server yet: its A record may not point at $ip, or hasn't spread. Nothing was changed; try again later.")
                }
            }

            "remove" -> {
                maintenance.removeDomain()
                HostToolResult("The lists and the file server are back on $ip, and the server forgot the domain.")
            }

            else -> {
                HostToolResult("Give action: set (with domain), use or remove.", isError = true)
            }
        }
    }

    private suspend fun dismissAlert(
        account: Account,
        arguments: JsonObject,
    ): HostToolResult {
        val kind = alertKind(arguments) ?: return HostToolResult("Give kind: one of ${ALERT_NAMES.keys.joinToString()}.", isError = true)
        val watch = watchOf(account) ?: return HostToolResult("This app shows no server alerts.", isError = true)
        val alert = watch.alerts.value.firstOrNull { it.kind == kind } ?: return HostToolResult("No ${arguments.string("kind")} alert is showing.")
        watch.dismiss(alert)
        return HostToolResult("Hid the alert. It comes back if it happens again.")
    }

    private fun alertKind(arguments: JsonObject): ServerAlert.Kind? = arguments.string("kind")?.lowercase()?.let { ALERT_NAMES[it] }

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

    private suspend fun sizes(
        maintenance: PersonalServerMaintenance,
        arguments: JsonObject,
    ): HostToolResult {
        val sizes = maintenance.sizes().distinctBy { it.id }
        knownSizes = sizes
        val current = known?.planId
        val storage =
            (arguments["storage_gb"] as? JsonPrimitive)
                ?.intOrNull
                ?.let { gb ->
                    val price = maintenance.storagePrice(gb)
                    if (price != null) knownStoragePrices = knownStoragePrices + (gb to price)
                    "\n$gb GB of storage: " + (price?.let { "${formatPrice(it, known?.currency ?: "USD")} a month" } ?: "the host doesn't say its price") +
                        (known?.volumeGb?.let { " (now $it GB)" } ?: " (this server keeps its data on the machine's own disk)")
                }.orEmpty()
        return HostToolResult(
            (
                if (known?.let { maintenance.provider(it) }?.resizeKeepsDisk != false) {
                    "Sizes this server can move to (the disk stays, so it can always come back down):\n"
                } else {
                    "Sizes this server can move to (its host grows the disk with the size, so a move up can't be undone):\n"
                }
            ) +
                sizes.joinToString("\n") { "${it.id}: ${describe(it)}, ${formatPrice(it.monthlyPriceCents, it.currency)} a month${if (it.id == current) " (now)" else ""}" } +
                storage,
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
        // Only what the approval card counted, and of those only the ones still outside the network.
        val shown = shownStrangers ?: return HostToolResult("Nothing was deleted: the approval didn't say which conversations. Ask again.", isError = true)
        shownStrangers = null
        val still = strangersOf(account).toSet()
        val rooms = shown.filter { it in still }
        if (rooms.isEmpty()) return HostToolResult("No conversations from outside the user's network to delete (or the network isn't loaded yet, in which case nothing is deleted).")
        val deleted = rooms.sumOf { deleteStranger(account, it) }
        val newer = still.size - rooms.size
        val more = if (newer > 0) " $newer more arrived or were found after the user approved; they were left alone." else ""
        return HostToolResult("Asked the relays to delete $deleted messages from ${rooms.size} people outside the user's network.$more")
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
                val rooms = strangersOf(accountOf())
                shownStrangers = rooms
                cardOf(counted(CardCountKey.SERVER_DELETE_STRANGERS, rooms.size))
            }

            GROW_STORAGE -> {
                val gb = (arguments["size_gb"] as? JsonPrimitive)?.intOrNull ?: return null
                val price = knownStoragePrices[gb]
                cardOf(
                    phrase(CardKey.SERVER_GROW_STORAGE, server, verbatim((known?.volumeGb ?: 0).toString()), verbatim(gb.toString())),
                    price?.let { phrase(CardKey.SERVER_GROW_STORAGE_PRICE, verbatim(formatPrice(it, known?.currency ?: "USD"))) },
                )
            }

            DOMAIN -> {
                when (arguments.string("action")) {
                    "set" -> cardOf(phrase(CardKey.SERVER_DOMAIN_SET, server, verbatim(arguments.string("domain").orEmpty())))
                    "use" -> cardOf(phrase(CardKey.SERVER_DOMAIN_USE, server))
                    "remove" -> cardOf(phrase(CardKey.SERVER_DOMAIN_REMOVE, server))
                    else -> null
                }
            }

            DISMISS_ALERT -> {
                val kind = alertKind(arguments) ?: return null
                cardOf(phrase(CardKey.SERVER_DISMISS_ALERT, phrase(kind.cardKey()), server))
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

    private fun ServerAlert.Kind.cardKey(): CardKey =
        when (this) {
            ServerAlert.Kind.MEMORY -> CardKey.SERVER_ALERT_MEMORY
            ServerAlert.Kind.CPU -> CardKey.SERVER_ALERT_CPU
            ServerAlert.Kind.CRASHED -> CardKey.SERVER_ALERT_CRASHED
            ServerAlert.Kind.DISK -> CardKey.SERVER_ALERT_DISK
            ServerAlert.Kind.UNREACHABLE -> CardKey.SERVER_ALERT_UNREACHABLE
            ServerAlert.Kind.UPDATE_FAILED -> CardKey.SERVER_ALERT_UPDATE_FAILED
            ServerAlert.Kind.TRANSFER -> CardKey.SERVER_ALERT_TRANSFER
        }

    private fun listsOf(arguments: JsonObject): Set<PersonalServerList>? {
        val names = (arguments["lists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() } ?: return null
        val lists = names.map { LIST_NAMES[it] ?: return null }.toSet()
        return lists.ifEmpty { null }
    }

    companion object {
        const val NAME = "amethyst-server"
        const val CHECKUP = "server_checkup"
        const val RUNBOOK = "server_runbook"
        const val GROW_STORAGE = "server_grow_storage"
        const val DOMAIN = "server_domain"
        const val DISMISS_ALERT = "server_dismiss_alert"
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

        val READ_ONLY_TOOLS = listOf(CHECKUP, RUNBOOK, STATUS, LOGS, SNAPSHOTS, SIZES)
        val ALWAYS_ASK = setOf(UPDATE, RESTART, SNAPSHOT, DELETE_SNAPSHOT, RESIZE, GROW_STORAGE, DOMAIN, DISMISS_ALERT, ADD_TO_LISTS, DELETE_STRANGERS)

        /** The ones that sign as the user: through the server (NIP-98) or on Nostr. The host calls use its token. */
        private val SIGNS = setOf(CHECKUP, STATUS, LOGS, UPDATE, DOMAIN, ADD_TO_LISTS, DELETE_STRANGERS)

        private val ALERT_NAMES =
            mapOf(
                "memory" to ServerAlert.Kind.MEMORY,
                "cpu" to ServerAlert.Kind.CPU,
                "crashed" to ServerAlert.Kind.CRASHED,
                "disk" to ServerAlert.Kind.DISK,
                "unreachable" to ServerAlert.Kind.UNREACHABLE,
                "update_failed" to ServerAlert.Kind.UPDATE_FAILED,
                "transfer" to ServerAlert.Kind.TRANSFER,
            )

        /** What to do for each kind of trouble, after the guide in server_runbook. */
        private val TROUBLESHOOTING =
            """
            ## Troubleshooting (for the assistant)

            Start with server_checkup: it applies the same rules as the alert card. Propose one fix at a time, and check again after it.

            | Symptom | Look at | Fix |
            |---|---|---|
            | Doesn't answer | server_checkup (does it answer from outside?), test_relays | server_restart; then the host's console (above) if it stays down |
            | Crashes, or slow | server_checkup's crashes and memory, server_logs | A bigger size: server_sizes, then server_resize (a few minutes offline) |
            | Disk filling | server_status's database and file sizes | server_grow_storage on a volume; else a move to a bigger server, on its screen |
            | Update failed | server_logs, Image updates | It already went back by itself; server_update tries again |
            | Restart pending | server_logs (machine report) | It restarts at 04:00 UTC by itself, or server_restart now |
            | Certificate errors | server_logs (the TLS proxy's lines) | The IP's certificate renews every few days by itself; a restart retries. A domain needs its A record pointing at the server |
            | Friends' replies missing | server_status's web of trust (follows, ranked people, min rank) | Only people in the user's web of trust reach the inbox: the user lowers the minimum rank in Settings, Security, or picks another trust provider |
            | Spam in private messages | New Requests | server_delete_stranger_messages |
            | Near the transfer allowance | server_checkup's data transfer | A bigger size includes more; past it the host bills extra, it never cuts off |
            | Can't act through the host here | The error says so | The user signs in to the host once on this device, in Settings, Your own server |
            | Wants another host, or a full move | | Only the server's screen moves it: send the user there |

            You have no shell on the machine: the owner's key reaches only the server's owner-only calls. The user can SSH in with their own key and their own tools, as the guide above says.
            """.trimIndent()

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
                    CHECKUP,
                    "A health check of the user's own server in one call: whether it answers (to its owner and from outside over HTTPS), crashes, memory and processor " +
                        "trouble over the last week, a nearly full disk, a failed update, a pending restart, the host's data transfer count and a domain not in use yet, " +
                        "each with its fix, then the numbers. Call it first whenever the user asks how the server is or says something is wrong.",
                    NO_ARGS,
                ),
                HostTool(
                    RUNBOOK,
                    "The server's full guide, filled in for this machine: what runs on it, how to reach it (SSH with the user's key, or the host's console), files, " +
                        "the owner-only calls, updating, exporting and moving by hand, then a troubleshooting table. Read it when the checkup doesn't make the cause obvious, " +
                        "or the user asks how something works or how to run it without Amethyst.",
                    NO_ARGS,
                ),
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
                        "With storage_gb, also what that much storage costs a month (call it before server_grow_storage). Needs this device to be signed in to the host.",
                    schema("""{"type":"object","properties":{"storage_gb":{"type":"integer","description":"A storage size to price, in GB"}}}"""),
                ),
                HostTool(
                    GROW_STORAGE,
                    "Grows the storage volume the server keeps its data on, while it runs; it never shrinks back, and the host bills the bigger size monthly. Only for a " +
                        "server on a volume (server_status says). Price it first with server_sizes and storage_gb. Needs this device to be signed in to the host. The user approves it.",
                    schema("""{"type":"object","properties":{"size_gb":{"type":"integer","description":"The new size in GB, more than now, up to 1000"}},"required":["size_gb"]}"""),
                ),
                HostTool(
                    DOMAIN,
                    "The user's own domain for the server, instead of its IP: set (gives the server the name; the user then points an A record at the IP at their registrar), " +
                        "use (moves the lists and the file server to the name once it answers as the server; nothing changes before), remove (back to the IP). " +
                        "server_checkup says whether a domain waits. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"action":{"type":"string","enum":["set","use","remove"]},"domain":{"type":"string","description":"For set: the name, like relay.example.com"}},"required":["action"]}""",
                    ),
                ),
                HostTool(
                    DISMISS_ALERT,
                    "Hides one of the server alerts the app shows on top of the notifications, until it happens again. Only once the user saw it and says it is handled. The user approves it.",
                    schema(
                        """{"type":"object","properties":{"kind":{"type":"string","enum":["memory","cpu","crashed","disk","unreachable","update_failed","transfer"]}},"required":["kind"]}""",
                    ),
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
                    "You can look after the user's own server (amethyst-server). For a health check or a problem, call server_checkup first and explain what it " +
                        "found in plain words; read server_runbook when the cause isn't obvious, and server_logs for the details. Then propose one fix at a time (an " +
                        "update, a restart, a snapshot before something risky, a bigger size or more storage), each approved on a card, and check again after it. " +
                        "You have no shell on it, and can't destroy or move it: send the user to its screen for those.",
            )
    }
}
