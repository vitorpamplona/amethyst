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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.move

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.relaysIn
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_move_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayUrlEditField
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

/**
 * Relay Move (plan §6, mockups E1-E3): copy [roles]' events to [to], check it holds them, then
 * switch the lists from [from]. A null [from] only fills [to] ("Copy missing"); a null [to] asks
 * for the destination first. The move lives in [AccountViewModel.relayMove], so it keeps going
 * when this screen closes and is there again when it reopens.
 */
@Composable
fun RelayMoveScreen(
    to: String?,
    from: String?,
    roles: List<RelayRole>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relayMove = accountViewModel.relayMove
    val state by relayMove.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val routeTo = remember(to) { to?.let { RelayUrlNormalizer.normalizeOrNull(it) } }
    val routeFrom = remember(from) { from?.let { RelayUrlNormalizer.normalizeOrNull(it) } }

    var pendingFrom by remember { mutableStateOf(routeFrom) }
    var removeOld by rememberSaveable { mutableStateOf(true) }
    var switching by remember { mutableStateOf(false) }
    val indexerCount = remember { accountViewModel.account.relaysIn(RelayRole.INDEXER).size }

    // Applies the route once: reopening the screen on a move already under way shows it as it is.
    // A finished move, or one for other roles, is planned again.
    LaunchedEffect(routeTo, routeFrom, roles) {
        val current = relayMove.state.value
        if (routeTo != null) {
            val plan = current.plan
            val same =
                plan != null &&
                    plan.to == routeTo &&
                    plan.from == routeFrom &&
                    (roles.isEmpty() || plan.roles == roles.toSet()) &&
                    current.step != MoveStep.DONE
            if (!same) relayMove.plan(routeFrom, routeTo, roles.toSet())
        } else {
            // Moving away from another relay starts over, unless a copy is under way: that one is shown.
            val copying = current.step == MoveStep.COPYING || current.step == MoveStep.VERIFYING
            val isOther = routeFrom != null && current.plan != null && current.plan?.from != routeFrom
            if (current.step == MoveStep.DONE || (isOther && !copying)) relayMove.reset()
        }
    }

    val actions =
        remember(relayMove) {
            RelayMoveActions(
                onToggleRole = { role ->
                    relayMove.state.value.plan?.let { plan ->
                        val next = if (role in plan.roles) plan.roles - role else plan.roles + role
                        if (next.isNotEmpty()) relayMove.plan(plan.from, plan.to, next)
                    }
                },
                onStart = relayMove::startCopy,
                onPause = relayMove::stop,
                onRecheck = {
                    relayMove.state.value.plan
                        ?.let { relayMove.plan(it.from, it.to, it.roles) }
                },
                onChangeDestination = {
                    pendingFrom =
                        relayMove.state.value.plan
                            ?.from
                    relayMove.reset()
                },
                onRemoveOldChange = { removeOld = it },
                onSwitch = {
                    scope.launch {
                        switching = true
                        try {
                            relayMove.switch(removeOld)
                        } finally {
                            switching = false
                        }
                    }
                },
                onDone = {
                    relayMove.reset()
                    nav.popBack()
                },
            )
        }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.relay_move_title), nav) },
    ) { padding ->
        RelayMoveContent(
            state = state,
            removeOld = removeOld,
            switching = switching,
            indexerCount = indexerCount,
            actions = actions,
            relayIcon = { MoveRelayIcon(it) },
            modifier = Modifier.padding(padding),
            pendingFrom = pendingFrom,
            destinationPicker = {
                RelayUrlEditField(
                    onNewRelay = { relayMove.plan(pendingFrom, it, roles.toSet()) },
                    modifier = Modifier.fillMaxWidth(),
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            },
        )
    }
}

@Composable
private fun MoveRelayIcon(relay: NormalizedRelayUrl) {
    val info by loadRelayInfo(relay)
    RenderRelayIcon(
        displayUrl = relay.displayUrl(),
        iconUrl = info.icon,
        loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
        loadRobohash = LocalDisplaySettings.current.loadRobohash,
        pingInMs = 0,
        iconModifier = Modifier.size(32.dp).clip(CircleShape),
    )
}
