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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckup
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RemovalPlan
import com.vitorpamplona.amethyst.commons.relays.checkup.RemovalResult
import com.vitorpamplona.amethyst.commons.relays.checkup.SendListsResult
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log

/**
 * Everything a Checkup screen can do, so the screens render from a state and these callbacks
 * alone (and render in tests with [RelayCheckupActions.None]). [rememberRelayCheckupActions]
 * wires them to the account's [RelayCheckup] and the app's routes.
 */
@Immutable
class RelayCheckupActions(
    /** Runs the checks on the relays of these lists; every list for a full run. */
    val start: (Set<RelayRole>) -> Unit,
    val stop: () -> Unit,
    val recheck: (NormalizedRelayUrl) -> Unit,
    /** Sends the latest lists to every stale indexer, search and outbox relay, then reads them again. */
    val republish: suspend () -> SendListsResult,
    /** Sends one relay the lists it lacks in a role, then reads it again. */
    val sendLatestLists: suspend (NormalizedRelayUrl, RelayRole) -> SendListsResult,
    val copyMissing: (NormalizedRelayUrl, RelayRole) -> Unit,
    val findReplacement: (RelayRole, NormalizedRelayUrl) -> Unit,
    val findRelay: (RelayRole) -> Unit,
    val keep: (NormalizedRelayUrl, RelayRole) -> Unit,
    val logIn: (NormalizedRelayUrl) -> Unit,
    val openReport: (NormalizedRelayUrl) -> Unit,
    val openInfo: (NormalizedRelayUrl) -> Unit,
    val openUrl: (String) -> Unit,
    val gatherAll: () -> Unit,
    val openRelaySettings: () -> Unit,
    /** What removing these relays from every list would do, for the confirmation. */
    val planRemoval: (Set<NormalizedRelayUrl>) -> RemovalPlan,
    /** Saves the lists without the plan's relays and takes them out of the report. */
    val removeRelays: suspend (RemovalPlan) -> RemovalResult,
) {
    /** The same actions with [start] replaced, e.g. to ask about mobile data first. */
    fun withStart(start: (Set<RelayRole>) -> Unit) = RelayCheckupActions(start, stop, recheck, republish, sendLatestLists, copyMissing, findReplacement, findRelay, keep, logIn, openReport, openInfo, openUrl, gatherAll, openRelaySettings, planRemoval, removeRelays)

    /** The same actions with [openReport] replaced, e.g. to show a relay in the wide layout's side pane. */
    fun withOpenReport(openReport: (NormalizedRelayUrl) -> Unit) = RelayCheckupActions(start, stop, recheck, republish, sendLatestLists, copyMissing, findReplacement, findRelay, keep, logIn, openReport, openInfo, openUrl, gatherAll, openRelaySettings, planRemoval, removeRelays)

    /** Every list the Checkup knows. */
    fun startAll() = start(RelayRole.CHECKUP_ORDER.toSet())

    companion object {
        val None =
            RelayCheckupActions(
                start = { _ -> },
                stop = {},
                recheck = {},
                republish = { SendListsResult(0, 0, 0) },
                sendLatestLists = { _, _ -> SendListsResult(0, 0, 0) },
                copyMissing = { _, _ -> },
                findReplacement = { _, _ -> },
                findRelay = {},
                keep = { _, _ -> },
                logIn = {},
                openReport = {},
                openInfo = {},
                openUrl = {},
                gatherAll = {},
                openRelaySettings = {},
                planRemoval = { RemovalPlan(emptyMap(), emptyMap()) },
                removeRelays = { RemovalResult(it, emptySet()) },
            )
    }
}

@Composable
fun rememberRelayCheckupActions(
    checkup: RelayCheckup,
    nav: INav,
): RelayCheckupActions {
    val uriHandler = LocalUriHandler.current
    return remember(checkup, nav, uriHandler) {
        RelayCheckupActions(
            start = { roles -> checkup.start(roles) },
            stop = { checkup.stop() },
            recheck = { checkup.recheck(it) },
            republish = { checkup.republishLatestLists() },
            sendLatestLists = { relay, role -> checkup.sendLatestLists(relay, role) },
            copyMissing = { relay, role -> nav.nav(Route.RelayMove(to = relay.url, from = null, roles = listOf(role))) },
            findReplacement = { role, relay -> nav.nav(Route.RelayFinder(role, replacing = relay.url)) },
            findRelay = { role -> nav.nav(Route.RelayFinder(role)) },
            keep = { relay, role -> checkup.snooze(relay, role) },
            // The relay asks for NIP-42: the Relay login settings decide whether the app answers it.
            logIn = { nav.nav(Route.RelayAuthSettings) },
            openReport = { nav.nav(Route.RelayCheckupReport(it.url)) },
            openInfo = { nav.nav(Route.RelayInfo(it.url)) },
            openUrl = { url ->
                try {
                    uriHandler.openUri(url)
                } catch (e: Exception) {
                    Log.w("RelayCheckup", "Could not open $url", e)
                }
            },
            gatherAll = { nav.nav(Route.EventSync) },
            openRelaySettings = { nav.nav(Route.EditRelays) },
            planRemoval = { checkup.removalPlanFor(it) },
            removeRelays = { checkup.removeRelays(it) },
        )
    }
}
