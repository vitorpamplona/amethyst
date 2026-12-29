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

package com.vitorpamplona.amethyst.web

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.dock.DockLayout
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.RouteUrlCodec
import com.vitorpamplona.amethyst.commons.moderation.notifications.DataStoreNotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.KindToggles
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClick
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClickRouter
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSubject
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.notifications.AccountNotifier
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop

/**
 * The browser's notifications for the account in use, while its tab is open but not looked at.
 * They stop with the tab: without a push server nothing runs once it is closed. Off until the
 * user turns them on.
 */
class WebNotifications(
    private val scope: CoroutineScope,
    store: DataStore<Preferences>,
    private val accountContent: Flow<AccountState>,
    privateMessagesLocked: () -> Boolean,
    userFinder: () -> UserFinderFilterAssembler?,
) {
    // What the switch promises: replies, mentions, reactions, zaps and messages.
    val settings: NotificationSettings = DataStoreNotificationSettings(store, scope, KindToggles(dm = true, reaction = true))

    /** Clicks on the notifications, for the logged-in shell to open. */
    val clicks = NotificationClickRouter()

    val dispatcher = BrowserNotificationDispatcher(clicks::onClick, onUnanswered = { settings.setEnabled(false) })

    private val notifier =
        AccountNotifier(
            scope = scope,
            settings = settings,
            dispatcher = { dispatcher.also { it.refreshPermission() } },
            newsForSec = NEWS_FOR_SEC,
            privateMessagesLocked = privateMessagesLocked,
            userFinder = userFinder,
        )

    /** Where the account reports a private group's messages and invites. */
    val groups: MarmotGroupNotifier get() = notifier.groups

    fun start() {
        if (!canNotify()) return
        dispatcher.listen()
        val isLookedAt =
            merge(visibilityChanges(), focusChanges())
                .map { isPageFocused() }
                .stateIn(scope, SharingStarted.Eagerly, isPageFocused())
        scope.launch {
            accountContent
                .map { (it as? AccountState.LoggedIn)?.account }
                .distinctUntilChanged { old, new -> old === new }
                .collectLatest { account ->
                    if (account == null) return@collectLatest
                    val watch = notifier.watch(account, LocalCache, holdBack = isLookedAt)
                    try {
                        watch.join()
                    } finally {
                        watch.cancel()
                    }
                }
        }
    }

    private companion object {
        /** A browser runs a hidden tab's timers once a minute, so an event can sit that long before the app sees it. */
        const val NEWS_FOR_SEC = 180L
    }
}

/** The browser's Notification API, through a service worker where there is one: a phone's browser takes no other way. */
class BrowserNotificationDispatcher(
    private val onClick: (NotificationClick) -> Unit,
    /** The user closed the browser's prompt without an answer: nothing can be shown. */
    private val onUnanswered: () -> Unit,
) : NotificationDispatcher {
    private val permissionState = MutableStateFlow(currentPermission())
    override val permission: StateFlow<PermissionState> = permissionState.asStateFlow()

    override val nativeAvailable: StateFlow<Boolean> = MutableStateFlow(canNotify())

    /** What each notification was about, by the id it carries: the newest [MAX_POSTED]. */
    private val posted = LinkedHashMap<String, NotificationClick>()
    private var lastId = 0

    override suspend fun requestPermission(): PermissionState {
        if (canNotify()) {
            suspendCancellableCoroutine { continuation -> askToNotify { if (continuation.isActive) continuation.resume(Unit) } }
        }
        return refreshPermission().also { if (it == PermissionState.NotRequested) onUnanswered() }
    }

    override suspend fun refreshPermission(): PermissionState = currentPermission().also { permissionState.value = it }

    /** Clicks that come through the service worker, on notifications from before a reload too. */
    fun listen() {
        listenForClicks(::clicked)
        takeKeptClick(::clicked)
    }

    override suspend fun send(spec: NotificationSpec): SendResult {
        // The page's start time keeps these ids apart from a former visit's, whose notifications may still show.
        val id = "${pageStart()}-${++lastId}"
        posted[id] = NotificationClick.of(spec)
        if (posted.size > MAX_POSTED) posted.remove(posted.keys.first())
        // A note's id, or a link, which opens in a new tab only if it names a place with an address there.
        val link = (spec.target as? NotificationTarget.Link)?.uri
        val screen = (spec.target as? NotificationTarget.Screen)?.let { DockLayout.encodeRoute(it.route) }
        val note = link ?: screen ?: (spec.target as? NotificationTarget.Note)?.id.orEmpty()
        val place = if (link == null) RouteUrlCodec.encode(Route.Note(note)) else link.removePrefix(LINK_PREFIX).takeIf { RouteUrlCodec.decode(it) != null }
        val address = place?.let { "#/$it" } ?: ""
        val error =
            suspendCancellableCoroutine { continuation ->
                showNotification(spec.title, spec.body, spec.threadId ?: id, id, address, note, spec.account.orEmpty(), NotificationSubject.of(spec).encode(), ::clicked) { if (continuation.isActive) continuation.resume(it) }
            }
        return if (error == null) SendResult.Delivered else SendResult.Failed(IllegalStateException(error))
    }

    /** What was read since the browser was last asked for its notifications, which it is once for all of it. */
    private val read = ArrayList<NotificationDismissal>()

    override fun dismiss(what: NotificationDismissal) {
        if (notificationPermission() != "granted") return
        read.add(what)
        if (read.size == 1) later(DISMISS_DELAY_MS, ::dismissRead)
    }

    private fun dismissRead() {
        val dismissals = read.toList()
        read.clear()
        closeNotifications { subject ->
            NotificationSubject.decode(subject)?.let { about -> dismissals.any { it.covers(about) } } == true
        }
    }

    private fun clicked(
        id: String,
        note: String,
        account: String,
    ) = onClick(posted.remove(id) ?: NotificationClick(targetOf(note), account.ifEmpty { null }))

    private fun targetOf(note: String): NotificationTarget? =
        when {
            note.isEmpty() -> null
            note.startsWith(SCREEN_PREFIX) -> DockLayout.decodeRoute(note)?.let(NotificationTarget::Screen)
            note.startsWith(LINK_PREFIX) -> NotificationTarget.Link(note)
            else -> NotificationTarget.Note(note)
        }

    override fun release() {}

    private fun currentPermission(): PermissionState =
        when (notificationPermission()) {
            "granted" -> PermissionState.Granted
            "denied" -> PermissionState.Denied
            else -> PermissionState.NotRequested
        }

    private companion object {
        const val MAX_POSTED = 100
        const val LINK_PREFIX = "nostr:"

        /** A screen travels as its route's JSON. */
        const val SCREEN_PREFIX = "{"

        /** Long enough for a screen of notes to be marked read together. */
        const val DISMISS_DELAY_MS = 300
    }
}

/** False on an iPhone's browser, except for a site added to the home screen, and on a page not served over HTTPS. */
internal fun canNotify(): Boolean = js("typeof globalThis.Notification === 'function' && globalThis.isSecureContext === true")

private fun notificationPermission(): String = js("typeof globalThis.Notification === 'function' ? globalThis.Notification.permission : 'denied'")

private fun askToNotify(onAnswer: () -> Unit): Unit = js("{ globalThis.Notification.requestPermission().then(() => onAnswer(), () => onAnswer()); }")

private fun pageStart(): String = js("String(Math.round(globalThis.performance.timeOrigin))")

private fun listenForClicks(onClick: (id: String, note: String, account: String) -> Unit): Unit =
    js(
        """{
            const workers = globalThis.navigator.serviceWorker
            if (workers) workers.addEventListener('message', event => {
                if (event.data && event.data.amethystNotification) onClick(event.data.amethystNotification, event.data.note || '', event.data.account || '')
            })
        }""",
    )

/** The click that opened this tab, which the service worker keeps when it was on something without an address. */
private fun takeKeptClick(onClick: (id: String, note: String, account: String) -> Unit): Unit =
    js(
        """{
            const take = async () => {
                if (!globalThis.caches || !await caches.has('amethyst-clicked')) return
                const kept = await (await caches.open('amethyst-clicked')).match('notification-click')
                await caches.delete('amethyst-clicked')
                const data = kept && await kept.json()
                if (data && Date.now() - data.clickedAt < 600000) onClick(data.id, data.note, data.account)
            }
            take().catch(() => {})
        }""",
    )

// The worker is asked for at each notification: registering one already there returns it.
private fun showNotification(
    title: String,
    body: String,
    tag: String,
    id: String,
    address: String,
    note: String,
    account: String,
    subject: String,
    onClick: (id: String, note: String, account: String) -> Unit,
    onDone: (String?) -> Unit,
): Unit =
    js(
        """{
            const options = { body: body, tag: tag, renotify: true, icon: 'icon.svg', data: { id: id, address: address, note: note, account: account, subject: subject } }
            const showFromPage = () => {
                const notification = new Notification(title, options)
                const shown = globalThis.amethystNotifications || (globalThis.amethystNotifications = new Set())
                shown.add(notification)
                notification.onclose = () => shown.delete(notification)
                notification.onclick = () => {
                    globalThis.focus()
                    notification.close()
                    onClick(id, note, account)
                }
            }
            const workers = globalThis.navigator.serviceWorker
            const shown = workers
                ? workers.register('service-worker.js').then(() => workers.ready).then(worker => worker.showNotification(title, options)).catch(showFromPage)
                : Promise.resolve().then(showFromPage)
            shown.then(() => onDone(null), error => onDone(String(error)))
        }""",
    )

private fun later(
    millis: Int,
    run: () -> Unit,
): Unit = js("{ setTimeout(() => run(), millis) }")

// The worker knows its notifications from before a reload and from another tab too; the page's own
// objects are for a browser that took no worker.
private fun closeNotifications(isRead: (subject: String) -> Boolean): Unit =
    js(
        """{
            const closeRead = notifications => notifications.forEach(notification => {
                if (notification.data && notification.data.subject && isRead(notification.data.subject)) notification.close()
            })
            closeRead(Array.from(globalThis.amethystNotifications || []))
            const workers = globalThis.navigator.serviceWorker
            if (workers) workers.getRegistration()
                .then(worker => worker && worker.getNotifications ? worker.getNotifications().then(closeRead) : null)
                .catch(() => {})
        }""",
    )
