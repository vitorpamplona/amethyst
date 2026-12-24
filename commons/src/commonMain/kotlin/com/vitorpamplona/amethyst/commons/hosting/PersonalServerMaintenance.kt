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
import com.vitorpamplona.quartz.utils.TimeUtils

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

    /** The recipe's release when the server runs another one, else null. */
    fun updateAvailable(status: PersonalServerStatus?): String? {
        val digest = recipe.imageDigest ?: return null
        val update = status?.update ?: return null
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
    }
}
