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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Looking after a running server, one call at a time: what the settings screen's maintenance
 * section and the assistant's server tools both do. Nothing here waits for a screen or a step:
 * every call reads the saved [Deployment] (the newer of this device's copy and the relays'),
 * acts, and says what happened.
 *
 * Two kinds of calls. Those through the server itself (status, logs, an image update) need only
 * the owner's key, so any device of theirs can make them. Those through the host (restart,
 * snapshots, a new size) need the host's token, which lives on the device that signed in and
 * never anywhere else; elsewhere they fail with [Problem.SIGN_IN_HERE].
 */
class PersonalServerMaintenance(
    private val owner: HexKey,
    private val providers: List<HostingProvider>,
    private val secrets: HostingSecrets,
    private val sync: DeploymentSync,
    private val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus>,
    private val fetchLogs: suspend (PersonalServerAddresses, Int) -> Result<ServerLogs>,
    private val requestUpdate: suspend (PersonalServerAddresses, String) -> Result<Unit>,
    private val recipe: ServerRecipe = ServerRecipes.GEODE_PERSONAL,
    /** The server's health log since a time (unix seconds): samples and the runs that died. */
    private val fetchHealth: suspend (PersonalServerAddresses, Long) -> Result<ServerHealth> = { _, _ -> Result.failure(UnsupportedOperationException("no health")) },
    /** The owner-only calls that have no helper of their own: the domain's. */
    private val rpc: PersonalServerRpc = PersonalServerRpc.None,
    /** Plain HTTPS, to see whether an address answers from outside as this server. */
    private val http: HostingHttp? = null,
    /** The account's lists and file server, which follow the server to its domain and back. */
    private val lists: PersonalServerAccountLists = PersonalServerAccountLists.None,
    /** The recipe's image pinned to the digest its tag names now; the recipe as it is without one. */
    private val release: RecipeRelease? = null,
) {
    /** Why a call could not run; the text a tool or screen shows comes from the caller. */
    enum class Problem {
        /** The user has no server (or it isn't up yet). */
        NO_SERVER,

        /** A server connected by address: the app didn't rent it and can't reach its host. */
        NOT_MANAGED,

        /** The host's token is on another device. */
        SIGN_IN_HERE,

        /** No newer release than the one running, or the recipe isn't pinned to one. */
        NO_UPDATE,

        /** Not a size this server can move to. */
        BAD_PLAN,

        /** Not one of this server's snapshots. */
        NOT_ITS_SNAPSHOT,

        /** The server keeps its data on the machine's own disk, not on a volume that grows. */
        NO_VOLUME,

        /** A volume only grows: the size asked for isn't bigger than the one it has. */
        BAD_SIZE,

        /** Not a domain name: no IP, port or path. */
        BAD_DOMAIN,

        /** The server holds no domain the app doesn't already use. */
        NO_DOMAIN,
    }

    class MaintenanceException(
        val problem: Problem,
    ) : Exception(problem.name)

    /** The saved server, the newer of this device's record and the relays', or null when there is none. */
    suspend fun deployment(): Deployment? {
        val local = secrets.record(owner)
        val remote = sync.fetch()
        val newest = if (remote != null && (local == null || remote.at > local.at)) remote else local
        return newest?.deployment
    }

    fun provider(deployment: Deployment): HostingProvider? = providers.firstOrNull { it.id == deployment.providerId }

    /** Whether this device can act through the host: it rented the server and holds the token. */
    suspend fun signedInHere(deployment: Deployment): Boolean = deployment.isManaged && secrets.token(deployment.providerId, owner) != null

    private suspend fun running(): Pair<Deployment, PersonalServerAddresses> {
        val deployment = deployment() ?: throw MaintenanceException(Problem.NO_SERVER)
        val addresses = deployment.addresses ?: throw MaintenanceException(Problem.NO_SERVER)
        return deployment to addresses
    }

    private suspend fun host(): Triple<Deployment, HostingProvider, String> {
        val deployment = deployment() ?: throw MaintenanceException(Problem.NO_SERVER)
        if (!deployment.isManaged) throw MaintenanceException(Problem.NOT_MANAGED)
        val provider = provider(deployment) ?: throw MaintenanceException(Problem.NOT_MANAGED)
        val token = secrets.token(provider.id, owner) ?: throw MaintenanceException(Problem.SIGN_IN_HERE)
        return Triple(deployment, provider, token)
    }

    /**
     * What the host counted of [deployment]'s data transfer this billing period, or null when this
     * device holds no token for it or the host doesn't report it. Throws what the host said.
     */
    suspend fun transfer(deployment: Deployment): TransferUsage? {
        if (!deployment.isManaged) return null
        val provider = provider(deployment) ?: return null
        val token = secrets.token(provider.id, owner) ?: return null
        return provider.transfer(token, deployment)
    }

    suspend fun status(): PersonalServerStatus {
        val (_, addresses) = running()
        return fetchStatus(addresses).getOrThrow()
    }

    suspend fun logs(lines: Int = ServerLogs.DEFAULT_LINES): ServerLogs {
        val (_, addresses) = running()
        return fetchLogs(addresses, lines.coerceIn(1, MAX_LOG_LINES)).getOrThrow()
    }

    /** The server's health log for the last [seconds], up to the week it keeps. */
    suspend fun health(seconds: Long = WEEK_SECONDS): ServerHealth {
        val (_, addresses) = running()
        return fetchHealth(addresses, TimeUtils.now() - seconds.coerceIn(60, WEEK_SECONDS)).getOrThrow()
    }

    /**
     * Whether the server's address answers over HTTPS from here as this server ([self] its key):
     * DNS, the certificate, Caddy and geode all at once. Null when this can't be asked.
     */
    suspend fun answersFromOutside(self: String?): Boolean? {
        val client = http ?: return null
        val host = deployment()?.addresses?.host ?: throw MaintenanceException(Problem.NO_SERVER)
        return answers(client, host, self)
    }

    /**
     * Gives the server the owner's domain [raw], at its IP so it works before the record does.
     * The lists move only once the name answers ([useDomain]). Returns the name as kept.
     */
    suspend fun setDomain(raw: String): String {
        val deployment = deployment() ?: throw MaintenanceException(Problem.NO_SERVER)
        val ip = deployment.ipAddresses ?: throw MaintenanceException(Problem.NO_SERVER)
        val domain = PersonalServerDomain.parse(raw) ?: throw MaintenanceException(Problem.BAD_DOMAIN)
        rpc.call(ip.inbox, PersonalServerDomain.METHOD, JsonArray(listOf(JsonPrimitive(domain)))).onFailure { throw it }
        return domain
    }

    /** Where giving the server its domain stands, from [useDomain]. */
    data class DomainSwitch(
        val domain: String,
        /** True when the lists and the file server now use [domain]; false while it doesn't answer as this server yet. */
        val switched: Boolean,
    )

    /**
     * Looks once whether the domain the server holds answers as this server; when it does, points
     * the account's lists and file server at it and keeps it in the saved record.
     */
    suspend fun useDomain(): DomainSwitch {
        val deployment = deployment() ?: throw MaintenanceException(Problem.NO_SERVER)
        val addresses = deployment.addresses ?: throw MaintenanceException(Problem.NO_SERVER)
        val status = fetchStatus(addresses).getOrThrow()
        val name = status.domain ?: throw MaintenanceException(Problem.NO_DOMAIN)
        if (name == deployment.domain) return DomainSwitch(name, true)
        val client = http ?: return DomainSwitch(name, false)
        if (!answers(client, name, status.self)) return DomainSwitch(name, false)
        val to = PersonalServerAddresses(name)
        try {
            if (addresses != to) lists.move(addresses, to)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Pointing the lists at $name failed", e)
        }
        keep(deployment.copy(domain = name))
        return DomainSwitch(name, true)
    }

    /** Back to the IP: the lists first, so no one loses the server, then the server forgets the name. */
    suspend fun removeDomain() {
        val deployment = deployment() ?: throw MaintenanceException(Problem.NO_SERVER)
        val ip = deployment.ipAddresses ?: throw MaintenanceException(Problem.NO_SERVER)
        deployment.domain?.let { name ->
            try {
                lists.move(PersonalServerAddresses(name), ip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The lists still name the domain: the server keeps serving it until they don't.
                Log.w(TAG, "Pointing the lists back at ${ip.host} failed", e)
                throw e
            }
            keep(deployment.copy(domain = null))
        }
        rpc.call(ip.inbox, PersonalServerDomain.METHOD, JsonArray(listOf(JsonNull))).onFailure { throw it }
    }

    private suspend fun answers(
        client: HostingHttp,
        host: String,
        self: String?,
    ): Boolean =
        try {
            PersonalServerDomain.answersAs(client, host, self)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG) { "No answer at $host: ${e.message}" }
            false
        }

    private suspend fun keep(deployment: Deployment) {
        val record = DeploymentRecord(deployment, TimeUtils.nowMillis())
        secrets.saveRecord(owner, record)
        sync.publish(record)
    }

    /** The recipe's release when the server runs another one, else null. */
    suspend fun updateAvailable(status: PersonalServerStatus?): String? {
        val target = release?.resolve() ?: recipe
        val digest = target.imageDigest ?: return null
        val update = status?.update ?: return null
        if (ServerRecipes.isDowngrade(target, status.version)) return null
        return digest.takeIf { update.current != it }
    }

    /**
     * Asks the server to switch to the recipe's release. Returns the digest asked for; the host
     * switches within a few minutes, keeps a copy of the databases first, and goes back by itself
     * if the relay stops answering. [status] says how it went.
     */
    suspend fun update(): String {
        val (_, addresses) = running()
        val digest = updateAvailable(fetchStatus(addresses).getOrThrow()) ?: throw MaintenanceException(Problem.NO_UPDATE)
        requestUpdate(addresses, digest).getOrThrow()
        return digest
    }

    /** Restarts the machine through the host; the server answers again after a minute or two. */
    suspend fun reboot() {
        val (deployment, provider, token) = host()
        provider.reboot(token, deployment.machineId)
    }

    suspend fun snapshots(): List<MachineSnapshot> {
        val (deployment, provider, token) = host()
        return provider.snapshots(token, deployment.machineId)
    }

    /** Takes a snapshot of the running machine, named for the server and the day. Returns the name. */
    suspend fun snapshot(): String {
        val (deployment, provider, token) = host()
        val name = "amethyst-${deployment.host ?: deployment.machineId}-${TimeUtils.now()}"
        provider.snapshot(token, deployment.machineId, name)
        return name
    }

    suspend fun deleteSnapshot(snapshotId: String) {
        val (deployment, provider, token) = host()
        if (provider.snapshots(token, deployment.machineId).none { it.id == snapshotId }) throw MaintenanceException(Problem.NOT_ITS_SNAPSHOT)
        provider.deleteSnapshot(token, snapshotId)
    }

    /** The sizes this server can move to: in its region, with a disk at least as big as the one it has. */
    suspend fun sizes(): List<HostingPlan> {
        val (deployment, provider, token) = host()
        return sizesFor(deployment, provider.plans(token, recipe.minMemoryMb))
    }

    /**
     * Moves the server to [planId] (a few minutes offline) and keeps the new size and price in the
     * saved record, here and on the user's relays. Returns the plan it moved to.
     */
    suspend fun resize(planId: String): HostingPlan {
        val (deployment, provider, token) = host()
        val plan = sizesFor(deployment, provider.plans(token, recipe.minMemoryMb)).firstOrNull { it.id == planId } ?: throw MaintenanceException(Problem.BAD_PLAN)
        if (plan.id == deployment.planId) return plan
        provider.resize(token, deployment.machineId, plan.id)
        val resized = deployment.copy(planId = plan.id, monthlyPriceCents = plan.monthlyPriceCents, currency = plan.currency, transferGb = plan.transferGb)
        val record = DeploymentRecord(resized, TimeUtils.nowMillis())
        secrets.saveRecord(owner, record)
        sync.publish(record)
        return plan
    }

    /**
     * Grows the storage volume the server keeps its data on to [sizeGb], while it runs; the
     * server's file system catches up within five minutes. Never shrinks. Returns the new monthly
     * price of the volume, when the host says, and keeps both in the saved record.
     */
    suspend fun growStorage(sizeGb: Int): Long? {
        val (deployment, provider, token) = host()
        val volumeId = deployment.volumeId ?: throw MaintenanceException(Problem.NO_VOLUME)
        if (sizeGb <= (deployment.volumeGb ?: 0) || sizeGb > MAX_VOLUME_GB) throw MaintenanceException(Problem.BAD_SIZE)
        provider.resizeVolume(token, volumeId, sizeGb)
        val price = runCatching { provider.volumePriceCents(token, deployment.regionId, sizeGb) }.getOrNull()
        val grown = deployment.copy(volumeGb = sizeGb, volumeMonthlyCents = price)
        val record = DeploymentRecord(grown, TimeUtils.nowMillis())
        secrets.saveRecord(owner, record)
        sync.publish(record)
        return price
    }

    /** What [sizeGb] of storage would cost a month here, for the size picker; null when the host doesn't say. */
    suspend fun storagePrice(sizeGb: Int): Long? {
        val (deployment, provider, token) = host()
        return runCatching { provider.volumePriceCents(token, deployment.regionId, sizeGb) }.getOrNull()
    }

    private fun sizesFor(
        deployment: Deployment,
        plans: List<HostingPlan>,
    ): List<HostingPlan> {
        val inRegion = plans.filter { plan -> plan.regions.any { it.id == deployment.regionId } }
        // The disk stays as it is, so a size with a smaller one can't take it.
        val disk = plans.firstOrNull { it.id == deployment.planId }?.diskGb ?: 0
        return inRegion.filter { it.diskGb >= disk }
    }

    companion object {
        const val MAX_LOG_LINES = 500

        /** The most storage the app asks for: both hosts go past it, but a personal server shouldn't need to. */
        const val MAX_VOLUME_GB = 1000

        /** All the health the server keeps. */
        const val WEEK_SECONDS = 7 * 24 * 60 * 60L

        private const val TAG = "PersonalServerMaintenance"
    }
}
