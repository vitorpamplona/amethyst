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

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import com.vitorpamplona.amethyst.commons.hosting.lunanode.LunaNodeProvider
import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.AppServices

/** The hosts the app can rent a server from, in the order it offers them. */
fun hostingProviders(services: AppServices): List<HostingProvider> = listOf(DigitalOceanProvider(services.hostingHttp), HetznerProvider(services.hostingHttp), LunaNodeProvider(services.hostingHttp), SovereignHybridProvider(services.hostingHttp))

/** This account's settings for a new server: its owner key and its web of trust. */
fun Account.personalServerSettings(): PersonalServerSettings {
    val provider = trustProvider()
    return PersonalServerSettings(
        owner = signer.pubKey,
        trustProvider = provider?.pubkey,
        trustRelay = provider?.relayUrl?.url,
        minRank =
            settings.syncedSettings.security.minTrustScore.value
                .coerceIn(0, 100),
    )
}

/**
 * Setting up and watching this account's server, step by step: the settings screen's state, one per
 * account for as long as the app runs, so a setup or a move goes on, and shows in the popup, with
 * the screen closed ([PersonalServerHosting.start]). Asked for on the main thread only.
 */
fun Account.personalServerHosting(services: AppServices): PersonalServerHosting {
    val held = hostings[signer.pubKey]
    if (held != null && held.first === this) return held.second
    val hosting = newPersonalServerHosting(services)
    hostings[signer.pubKey] = this to hosting
    return hosting
}

private val hostings = HashMap<String, Pair<Account, PersonalServerHosting>>()

/**
 * Picks up a setup or a move this device left unfinished (the app was closed in it), so it goes on
 * and shows in the popup without opening the server's screen. A finished server waits for the screen.
 * Called from the main thread (a composition's effect), which it comes back to after the read.
 */
suspend fun Account.resumeUnfinishedServer(services: AppServices) {
    if (!services.hostingSecrets.isAvailable) return
    val saved = services.hostingSecrets.deployment(signer.pubKey) ?: return
    if (saved.setUp) return
    personalServerHosting(services).start(scope)
}

private fun Account.newPersonalServerHosting(services: AppServices): PersonalServerHosting =
    PersonalServerHosting(
        owner = signer.pubKey,
        providers = hostingProviders(services),
        secrets = services.hostingSecrets,
        http = services.hostingHttp,
        settings = ::personalServerSettings,
        fetchStatus = { addresses -> PersonalServerStatus.fetch(services.nip86Executor, addresses.inbox, signer) },
        requestUpdate = { addresses, digest -> PersonalServerStatus.requestUpdate(services.nip86Executor, addresses.inbox, signer, digest) },
        sync = AccountDeploymentSync(this),
        lists = AccountPersonalServerLists(this),
        rpc = { relay, method, params -> PersonalServerStatus.call(services.nip86Executor, relay, signer, method, params) },
        recipe = geodeRelease(services).recipe,
        release = geodeRelease(services),
    )

/**
 * The geode released with this app ([ServerRecipes.geodePersonal]), looked up once per app run and
 * shared by every account, so the setup, the update button and the assistant agree on it.
 */
private fun Account.geodeRelease(services: AppServices): RecipeRelease = geodeRelease ?: RecipeRelease(ServerRecipes.geodePersonal(appVersion), ImageRegistry(services.hostingHttp)).also { geodeRelease = it }

private var geodeRelease: RecipeRelease? = null

/** Looking after this account's running server: the maintenance section and the assistant's tools. */
fun Account.personalServerMaintenance(services: AppServices): PersonalServerMaintenance =
    PersonalServerMaintenance(
        owner = signer.pubKey,
        providers = hostingProviders(services),
        secrets = services.hostingSecrets,
        sync = AccountDeploymentSync(this),
        fetchStatus = { addresses -> PersonalServerStatus.fetch(services.nip86Executor, addresses.inbox, signer) },
        fetchLogs = { addresses, lines -> PersonalServerStatus.fetchLogs(services.nip86Executor, addresses.inbox, signer, lines) },
        requestUpdate = { addresses, digest -> PersonalServerStatus.requestUpdate(services.nip86Executor, addresses.inbox, signer, digest) },
        fetchHealth = { addresses, since -> ServerHealth.fetch(services.nip86Executor, addresses.inbox, signer, since) },
        rpc = { relay, method, params -> PersonalServerStatus.call(services.nip86Executor, relay, signer, method, params) },
        http = services.hostingHttp,
        lists = AccountPersonalServerLists(this),
        recipe = geodeRelease(services).recipe,
        release = geodeRelease(services),
    )

/**
 * The account's [PersonalServerWatch], one per account for as long as the app runs, so the loop
 * that checks ([AmethystApp]'s host), the notification card and the server screen share its alerts.
 * Asked for on the main thread only.
 */
fun Account.personalServerWatch(services: AppServices): PersonalServerWatch {
    val held = watches[signer.pubKey]
    if (held != null && held.first === this) return held.second
    val maintenance = personalServerMaintenance(services)
    val watch =
        PersonalServerWatch(
            owner = signer.pubKey,
            secrets = services.hostingSecrets,
            sync = AccountDeploymentSync(this),
            fetchStatus = { addresses -> PersonalServerStatus.fetch(services.nip86Executor, addresses.inbox, signer) },
            fetchHealth = { addresses, since -> ServerHealth.fetch(services.nip86Executor, addresses.inbox, signer, since) },
            fetchTransfer = { deployment -> maintenance.transfer(deployment) },
            canCheck = { signer.isWriteable() },
            deviceOnline = { addresses ->
                val own = setOf(addresses.inbox, addresses.dm, addresses.private)
                client.connectedRelaysFlow().value.any { it !in own }
            },
        )
    watches[signer.pubKey] = this to watch
    return watch
}

private val watches = HashMap<String, Pair<Account, PersonalServerWatch>>()
