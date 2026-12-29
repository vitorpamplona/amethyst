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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.napplet

import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionLedger
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.DataStoreNappletStorage
import com.vitorpamplona.amethyst.commons.napplet.NappletAttendance
import com.vitorpamplona.amethyst.commons.napplet.NappletBroker
import com.vitorpamplona.amethyst.commons.napplet.NappletIncBus
import com.vitorpamplona.amethyst.commons.napplet.NappletLaunch
import com.vitorpamplona.amethyst.commons.napplet.NappletLiveSubscriptions
import com.vitorpamplona.amethyst.commons.napplet.NappletPromptQueues
import com.vitorpamplona.amethyst.commons.napplet.NappletThemeColors
import com.vitorpamplona.amethyst.commons.napplet.NappletThemeGateway
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletBlobCache
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletBlobPrefetch
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletHttp
import com.vitorpamplona.amethyst.commons.napplet.blobs.browserNappletHttp
import com.vitorpamplona.amethyst.commons.napplet.buildAccountNappletBroker
import com.vitorpamplona.amethyst.commons.napplet.gateways.KtorNappletUploadGateway
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionServices
import com.vitorpamplona.amethyst.commons.napplet.webxdc.BrowserWebxdcBundles
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcApp
import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import com.vitorpamplona.amethyst.web.WebAppModules
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop

/**
 * What the browser version keeps for napplets, nSites and webxdc apps, one per page: each account's
 * broker ([buildAccountNappletBroker], as the other apps build theirs), the consent questions it asks
 * ([consent]), what the apps stored, and the files fetched for them. The counterpart of
 * `IosNappletHost`; each app runs as a [WebNappletSession] in a sandboxed frame.
 *
 * The user's keys are in this page, so nothing of an app ever runs in it: `webApp/README.md` ("Napplets,
 * nSites and webxdc apps") has what holds it. No Tor, notifications or NAP-INTENT here.
 *
 * Built lazily by [WebAppModules]: nothing here runs, reads or connects until an app opens.
 */
internal class WebNappletHost(
    private val modules: WebAppModules,
) {
    val scope: CoroutineScope get() = modules.applicationIOScope

    /** The questions every broker here asks, for the screen to show and answer. */
    val consent = NappletPromptQueues()

    /** Every blob, resource and archive fetch. */
    val http: NappletHttp = browserNappletHttp(modules.httpClients)

    /** The verified blobs of every launch, per site and account, in this page's memory. */
    val blobCache = NappletBlobCache(NappletBlobCache.dirFor(PersistentFiles.cacheDirectory))

    val webxdcBundles = BrowserWebxdcBundles(BrowserWebxdcBundles.dirFor(PersistentFiles.cacheDirectory), http)

    /** What the sites and webxdc apps stored. */
    val storage = SandboxStorage(PersistentFiles.filesDirectory / "sandbox", scope)

    private var scripts: SandboxPages.Scripts? = null

    private val accountScope: () -> String = { modules.sessionManager.loggedInAccount()?.pubKey ?: "" }

    private val nappletStorage by lazy { DataStoreNappletStorage(modules.appStores.getDataStore("napplet_storage"), accountScope) }

    private val signerLedger by lazy { NostrSignerPermissionLedger(modules.signerPermissionStore) }

    // Each broker is tied to the Account it was built on: logging out and back in makes a new Account.
    // One thread: no lock.
    private val brokers = HashMap<String, Pair<Account, NappletBroker>>()

    /** What `theme.get` answers; the screen sets it from the app's theme as it changes ([updateTheme]). */
    private var themeColors = NappletThemeColors("#0E0E10", "#E6E6E6", "#9A82DB")

    private val attendance = NappletAttendance<WebNappletSession>()

    /** What every open napplet shares: attendance, live relay subscriptions and the NAP-INC bus. */
    val services =
        NappletSessionServices(
            attendance = attendance,
            liveSubscriptions = NappletLiveSubscriptions(modules.applicationIOScope, attendance),
            incBus = NappletIncBus(),
            intents = { null },
        )

    // The apps open as Route.NostrApp screens, and those running inside notes and the front page.
    private var screens = emptyList<WebNappletSession>()
    private var inlineSessions = emptyList<WebNappletSession>()

    // Webxdc apps have no event of their own to find again: the launch waits here for its screen.
    private val pendingWebxdc = HashMap<String, Pair<HexKey, NappletLaunch>>()

    // The post each readied webxdc screen came from, for its report menu.
    private val webxdcPosts = HashMap<String, HexKey>()

    init {
        // An app signs as the account that opened it. When that account is no longer the one logged in,
        // its apps close rather than keep acting for someone who left, and its broker goes too.
        scope.launch {
            modules.sessionManager.accountContent
                .map { (it as? AccountState.LoggedIn)?.account?.pubKey }
                .distinctUntilChanged()
                .collect { pubKey ->
                    screens.filter { it.accountPubKey != pubKey }.forEach(::closeScreen)
                    inlineSessions.filter { it.accountPubKey != pubKey }.forEach(::closeInline)
                    brokers.keys.retainAll(setOfNotNull(pubKey))
                }
        }
    }

    /** The scripts that run in the frames, fetched as text once: this page never runs them. */
    suspend fun sandboxScripts(): SandboxPages.Scripts =
        scripts ?: SandboxPages
            .Scripts(
                guard = readOwnFile("sandbox/guard.js"),
                frame = readOwnFile("sandbox/frame.js"),
                shell = readOwnFile("sandbox/shell.js"),
                site = readOwnFile("sandbox/site.js"),
            ).also { scripts = it }

    /** Downloads a card's files while it is on screen, so Open starts at once, unless images wait for a tap. */
    suspend fun prefetch(
        author: HexKey,
        identifier: String,
        paths: List<PathTag>,
        servers: List<String>,
    ) {
        val account = modules.sessionManager.loggedInAccount() ?: return
        if (!modules.uiState.showImages()) return
        val allowed = NappletBlobPrefetch.prefetchServers(servers)
        if (paths.isEmpty() || allowed.isEmpty()) return
        val partition = NappletBlobCache.partitionOf(account.pubKey, author, identifier)
        if (NappletBlobPrefetch.prefetchWith(paths, allowed, blobCache.forSite(partition), partition, http, viaTor = false)) trimBlobCache()
    }

    fun trimBlobCache() = blobCache.trimToSize(MAX_BLOB_BYTES)

    /** Whether [event] can run as an app screen here: a valid napplet or nSite, with someone logged in to act for it. */
    fun canRunAsScreen(event: Event): Boolean = modules.sessionManager.loggedInAccount() != null && launchOf(event).isSuccess

    private fun launchOf(event: Event): Result<NappletLaunch> =
        when (event) {
            is NappletManifest -> NappletLaunch.fromManifest(event)
            is RootSiteEvent, is NamedSiteEvent -> NappletLaunch.fromSite(event)
            else -> Result.failure(IllegalArgumentException("Not a napplet or an nSite"))
        }

    private fun loggedIn(): Account = modules.sessionManager.loggedInAccount() ?: throw IllegalStateException("Log in to run apps")

    /** The post a webxdc screen's app was attached to, or null when [routeId] is not one this page readied. */
    fun webxdcPostOf(routeId: String): HexKey? = webxdcPosts[routeId]

    /** Whether [routeId] names a webxdc screen rather than an event's coordinate. */
    fun isWebxdcRoute(routeId: String): Boolean = routeId.startsWith(WEBXDC_ROUTE_PREFIX)

    /** Readies the webxdc [app] attached to post [postId] by [poster] for a [Route.NostrApp] screen and returns that screen's id. */
    fun prepareWebxdc(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
    ): Result<String> =
        runCatching {
            val account = loggedIn()
            val launch = NappletLaunch.fromWebxdc(app, postId, poster, account.pubKey, account.userProfile().toBestDisplayName())
            val routeId = WEBXDC_ROUTE_PREFIX + app.stageKey(poster, postId)
            pendingWebxdc[routeId] = account.pubKey to launch
            webxdcPosts[routeId] = postId
            routeId
        }

    /** Starts the webxdc app [prepareWebxdc] readied for [routeId], for the account it was readied for. */
    fun openWebxdcScreen(routeId: String): Result<WebNappletSession> =
        runCatching {
            val account = loggedIn()
            val launch = pendingWebxdc[routeId]?.takeIf { it.first == account.pubKey }?.second ?: throw IllegalStateException("No webxdc app for $routeId")
            startScreen(launch, account, routeId)
        }

    /** Starts the app of a [Route.NostrApp] screen ([routeId], its coordinate) from its [event]. */
    fun openScreen(
        event: Event,
        routeId: String,
    ): Result<WebNappletSession> =
        runCatching {
            val account = loggedIn()
            startScreen(launchOf(event).getOrThrow(), account, routeId)
        }

    private fun startScreen(
        launch: NappletLaunch,
        account: Account,
        routeId: String,
    ): WebNappletSession {
        val session = WebNappletSession(launch, account.pubKey, account, brokerFor(account), this, routeId)
        screens = screens + session
        session.pushTheme(themeColors)
        session.start()
        return session
    }

    /** Starts a screen's app again, for Reload or after a failure. */
    fun reopenScreen(session: WebNappletSession): WebNappletSession? {
        val account = modules.sessionManager.loggedInAccount()?.takeIf { it.pubKey == session.accountPubKey } ?: return null
        closeScreen(session)
        return startScreen(session.launch, account, session.routeId)
    }

    /** Closes a screen's app: its questions go with it, and the session's grants with the last one. */
    fun closeScreen(session: WebNappletSession) {
        screens = screens - session
        session.close()
        val coordinate = session.launch.identity.coordinate
        if (screens.none { it.launch.identity.coordinate == coordinate }) consent.dismissApp(coordinate)
        if (screens.isEmpty()) modules.nappletPermissionLedger.endSession()
    }

    /** Runs [manifest] inside a note as instance [instanceId]: it uses what the user granted the app and never asks. */
    fun openInline(
        manifest: NappletManifest,
        instanceId: String,
    ): Result<WebNappletSession> = runCatching { startInline(NappletLaunch.fromManifest(manifest).getOrThrow().inline(instanceId), loggedIn()) }

    /** Runs the webxdc [app] posted in [postId] by [poster] inside its note, with the storage its screen has. */
    fun openInlineWebxdc(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
        instanceId: String,
    ): Result<WebNappletSession> =
        runCatching {
            val account = loggedIn()
            startInline(NappletLaunch.fromWebxdc(app, postId, poster, account.pubKey, account.userProfile().toBestDisplayName()).inline(instanceId), account)
        }

    /** Shows the reader's front page [html] (written and checked by commons `frontpage`): no script of it runs. */
    fun openInlinePaper(
        html: String,
        title: String,
        instanceId: String,
    ): Result<WebNappletSession> =
        runCatching {
            val account = loggedIn()
            startInline(NappletLaunch.forPaper(account.pubKey, title, html).inline(instanceId), account)
        }

    private fun startInline(
        launch: NappletLaunch,
        account: Account,
    ): WebNappletSession {
        val session = WebNappletSession(launch, account.pubKey, account, brokerFor(account), this, routeId = launch.identity.instanceId.orEmpty())
        inlineSessions = inlineSessions + session
        session.pushTheme(themeColors)
        session.start()
        return session
    }

    /** Ends a run inside a note (or the front page). */
    fun closeInline(session: WebNappletSession) {
        inlineSessions = inlineSessions - session
        session.close()
    }

    /** [pubKey]'s account was removed from this browser: its apps close, then what they stored goes. */
    fun removeAccount(pubKey: HexKey) {
        screens.filter { it.accountPubKey == pubKey }.forEach(::closeScreen)
        inlineSessions.filter { it.accountPubKey == pubKey }.forEach(::closeInline)
        storage.forget(pubKey)
    }

    /** The app's colors, for `theme.get` and the `theme.changed` push. */
    fun updateTheme(colors: NappletThemeColors) {
        if (colors == themeColors) return
        themeColors = colors
        (screens + inlineSessions).forEach { it.pushTheme(colors) }
    }

    /** The broker that answers [account]'s apps, built on first use. */
    private fun brokerFor(account: Account): NappletBroker =
        brokers[account.pubKey]?.takeIf { it.first === account }?.second
            ?: buildBroker(account).also { brokers[account.pubKey] = account to it }

    private fun buildBroker(account: Account): NappletBroker =
        buildAccountNappletBroker(
            account = account,
            browserIcons = modules.browserIcons,
            // The account's own grants and storage, whoever is logged in when it asks.
            ledger = modules.nappletPermissionLedger.forAccount(account.pubKey),
            signerLedger = signerLedger,
            storage = nappletStorage.forAccount(account.pubKey),
            http = http,
            useTor = { false },
            prompts = consent,
            theme = NappletThemeGateway { themeColors },
            upload = KtorNappletUploadGateway(account, modules.roleBasedHttpClientBuilder::ktorClientForUploads),
        )

    private companion object {
        /** A webxdc screen's [Route.NostrApp] id: its stage key, behind a prefix no coordinate has. */
        const val WEBXDC_ROUTE_PREFIX = "webxdc:"

        /** The cache is in the page's memory. */
        const val MAX_BLOB_BYTES = 96L * 1024 * 1024
    }
}

private suspend fun readOwnFile(path: String): String =
    suspendCancellableCoroutine { continuation ->
        fetchText(path) { text ->
            if (continuation.isActive) continuation.resume(text)
        }
    } ?: throw IllegalStateException("Could not read $path")

private fun fetchText(
    path: String,
    onDone: (String?) -> Unit,
): Unit = js("{ globalThis.fetch(path).then(response => response.ok ? response.text() : null).then(onDone, () => onDone(null)); }")
