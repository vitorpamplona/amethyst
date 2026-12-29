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

import com.vitorpamplona.amethyst.commons.keystorage.PrivateKeyVault
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One server the app created on the user's account, enough to find it again after a restart. */
@Serializable
data class Deployment(
    val providerId: String,
    val machineId: String,
    val planId: String,
    val regionId: String,
    val recipeId: String,
    val recipeVersion: String,
    val monthlyPriceCents: Long,
    val currency: String,
    val createdAt: Long,
    /** The machine's address, once the host has given it one. */
    val host: String? = null,
    /**
     * Set on a server this device just created, until it first answers: then the app adds it to
     * the account's lists and makes it the default file server, once. A server connected by
     * address, or made before this existed, is never joined on its own.
     */
    val joinOnFirstAnswer: Boolean = false,
    /**
     * Set while the setup still has to go on the machine, for a host that takes it only once the
     * machine is up ([HostingProvider.installsAfterCreate]).
     */
    val installPending: Boolean = false,
    /** The storage volume the data lives on ([HostingProvider.volumes]), deleted with the machine; null on the machine's own disk. */
    val volumeId: String? = null,
    val volumeGb: Int? = null,
    /** What the volume costs a month on top of [monthlyPriceCents], when the host said. */
    val volumeMonthlyCents: Long? = null,
    /**
     * The server this one replaces, while the move goes on ([moveStage]) and after, until the user
     * destroys or keeps it: it is still billed, so the record never loses it.
     */
    val movingFrom: Deployment? = null,
    val moveStage: MoveStage? = null,
    /** The plan's monthly data transfer allowance, in GB, when the host lists one ([HostingPlan.transferGb]). */
    val transferGb: Int? = null,
    /**
     * The owner's own domain, once it answers for this server ([PersonalServerHosting.setDomain]):
     * every address and list then names it instead of [host], so it survives a move.
     */
    val domain: String? = null,
    /** The public SSH key the setup let sign in as root ([SshPublicKey]); null when port 22 is closed. */
    val sshKey: String? = null,
) {
    /** Where the server answers: at the owner's domain once it has one, else at its IP. */
    val addresses: PersonalServerAddresses? get() = (domain ?: host)?.let(::PersonalServerAddresses)

    /** The server at its IP, which always answers too: where the domain's A record points. */
    val ipAddresses: PersonalServerAddresses? get() = host?.let(::PersonalServerAddresses)

    /**
     * Whether the server answered once: it has its address, and no install, first join or move is
     * left, which each clear only after it answers (a created server joins on its first answer, a
     * moved one finishes its move, a connected one answered to be kept). It opens as running then.
     */
    val setUp: Boolean get() = host != null && !installPending && !joinOnFirstAnswer && (movingFrom == null || moveStage == MoveStage.DONE)

    /** False for a server connected by address, which this app didn't rent and can't destroy. */
    val isManaged: Boolean get() = providerId != EXISTING

    companion object {
        /** [providerId] of a server connected by address ([PersonalServerHosting.connect]). */
        const val EXISTING = "existing"
    }
}

/** How far a move ([Deployment.movingFrom]) got; each stage starts over cleanly when the app stops in it. */
@Serializable
enum class MoveStage {
    /** The new server copies the old one. */
    COPYING,

    /** The account's lists and file server point at the new server; it copies what arrived at the old one meanwhile. */
    SWITCHED,

    /** Everything is on the new server; the old one waits for the user to destroy or keep it. */
    DONE,
}

/**
 * The latest word on an account's server: its [deployment], or null once it was destroyed or
 * forgotten, as of [at] (unix milliseconds). Each device keeps one and the account's relays keep
 * one ([DeploymentSync]); the later one wins, so an old copy never erases a newer record of a
 * machine that is still billed, and a server destroyed on one device is gone on the others.
 */
@Serializable
data class DeploymentRecord(
    val deployment: Deployment?,
    val at: Long,
)

/**
 * The provider token and the [DeploymentRecord] of each account, in the device's secure storage.
 * The token is never synced, logged or shown; it lives only here.
 */
class HostingSecrets(
    private val vault: PrivateKeyVault?,
    /** Where the vault is read and written: it touches files, and the screen calls in from the main thread. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val isAvailable: Boolean get() = vault != null

    suspend fun token(
        providerId: String,
        owner: HexKey,
    ): String? = io { vault?.get(tokenKey(providerId, owner)) }

    suspend fun saveToken(
        providerId: String,
        owner: HexKey,
        token: String,
    ) {
        val vault = requireNotNull(vault) { "No secure storage on this platform" }
        io { vault.save(tokenKey(providerId, owner), token) }
    }

    suspend fun deleteToken(
        providerId: String,
        owner: HexKey,
    ) {
        io { vault?.delete(tokenKey(providerId, owner)) }
    }

    suspend fun record(owner: HexKey): DeploymentRecord? = io { vault?.get(deploymentKey(owner)) }?.let(::decodeRecord)

    suspend fun saveRecord(
        owner: HexKey,
        record: DeploymentRecord,
    ) {
        val vault = requireNotNull(vault) { "No secure storage on this platform" }
        io { vault.save(deploymentKey(owner), encodeRecord(record)) }
    }

    suspend fun deployment(owner: HexKey): Deployment? = record(owner)?.deployment

    /** What [PersonalServerWatch] last saw of the owner's server: not secret, but kept beside the record. */
    suspend fun watchState(owner: HexKey): WatchState? = io { vault?.get(watchKey(owner)) }?.let { runCatching { JSON.decodeFromString(WatchState.serializer(), it) }.getOrNull() }

    suspend fun saveWatchState(
        owner: HexKey,
        state: WatchState,
    ) {
        val vault = vault ?: return
        io { vault.save(watchKey(owner), JSON.encodeToString(WatchState.serializer(), state)) }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(dispatcher) { block() }

    companion object {
        val None = HostingSecrets(null)
        private val JSON = Json { ignoreUnknownKeys = true }

        fun encodeRecord(record: DeploymentRecord): String = JSON.encodeToString(DeploymentRecord.serializer(), record)

        /** A record, or a bare [Deployment] as the first builds saved it (as old as can be: at 0). */
        fun decodeRecord(json: String): DeploymentRecord? =
            runCatching { JSON.decodeFromString(DeploymentRecord.serializer(), json) }.getOrNull()
                ?: runCatching { DeploymentRecord(JSON.decodeFromString(Deployment.serializer(), json), 0) }.getOrNull()

        private fun tokenKey(
            providerId: String,
            owner: HexKey,
        ) = "hosting-token-$providerId-$owner"

        private fun deploymentKey(owner: HexKey) = "hosting-deployment-$owner"

        private fun watchKey(owner: HexKey) = "hosting-watch-$owner"
    }
}
