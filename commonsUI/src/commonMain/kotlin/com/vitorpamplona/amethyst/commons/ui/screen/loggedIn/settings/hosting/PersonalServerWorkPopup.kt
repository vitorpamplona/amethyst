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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Work
import com.vitorpamplona.amethyst.commons.hosting.personalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.resumeUnfinishedServer
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.front_page_job_hide
import com.vitorpamplona.amethyst.commons.resources.hosting_moving_events
import com.vitorpamplona.amethyst.commons.resources.hosting_work_machine
import com.vitorpamplona.amethyst.commons.resources.hosting_work_move_stopped
import com.vitorpamplona.amethyst.commons.resources.hosting_work_moving
import com.vitorpamplona.amethyst.commons.resources.hosting_work_ready
import com.vitorpamplona.amethyst.commons.resources.hosting_work_setting_up
import com.vitorpamplona.amethyst.commons.resources.hosting_work_stopped
import com.vitorpamplona.amethyst.commons.resources.hosting_work_tap
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.delay

/** How long a finished setup says so in the popup before it goes by itself. */
private const val READY_SHOWN_MS = 15_000L

/**
 * The account's server setup or move as background work, for the popup at the bottom of every
 * screen: while it runs, then how it ended. Null while the server's screen shows it, when hidden by
 * its ×, or when there is none. Also picks up a setup the app was closed in.
 */
@Composable
fun rememberServerWork(accountViewModel: AccountViewModel): Pair<PersonalServerHosting, Work>? {
    val services = LocalAppServices.current
    val account = accountViewModel.account
    LaunchedEffect(account) { account.resumeUnfinishedServer(services) }
    val hosting = remember(account) { account.personalServerHosting(services) }
    val work by hosting.work.collectAsStateWithLifecycle()
    val watched by hosting.watched.collectAsStateWithLifecycle()
    val ready = work?.takeIf { it.kind == Work.Kind.READY }
    LaunchedEffect(ready?.kind, watched) {
        if (ready == null || watched > 0) return@LaunchedEffect
        delay(READY_SHOWN_MS)
        hosting.hideWork()
    }
    return work?.takeIf { watched == 0 && !it.hidden }?.let { hosting to it }
}

/**
 * One row in the background-work popup: the server being set up or moved (its stage, or the events
 * copied so far), or how that ended. Tapping it opens the server's screen. × puts it away: a setup
 * goes on out of sight, and comes back when it ends.
 */
@Composable
fun PersonalServerWorkContent(
    work: Work,
    nav: INav,
    onHide: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().clickable { nav.nav(Route.PersonalServer()) },
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when (work.kind) {
                Work.Kind.SETTING_UP, Work.Kind.MOVING -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = scheme.primary)
                Work.Kind.READY -> Icon(MaterialSymbols.CheckCircle, contentDescription = null, tint = scheme.allGoodColor, modifier = Modifier.size(18.dp), filled = true)
                Work.Kind.STOPPED -> Icon(MaterialSymbols.Error, contentDescription = null, tint = scheme.error, modifier = Modifier.size(18.dp), filled = true)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringRes(headline(work)),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // How it ended is read out when it lands; the stages aren't.
                modifier = if (work.ended) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
            )
            Text(
                detail(work),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onHide, modifier = Modifier.size(22.dp)) {
            Icon(
                MaterialSymbols.Close,
                contentDescription = stringRes(if (work.ended) Res.string.dismiss else Res.string.front_page_job_hide),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

private fun headline(work: Work) =
    when (work.kind) {
        Work.Kind.SETTING_UP -> Res.string.hosting_work_setting_up
        Work.Kind.MOVING -> Res.string.hosting_work_moving
        Work.Kind.READY -> Res.string.hosting_work_ready
        Work.Kind.STOPPED -> if (work.step is Step.Moving) Res.string.hosting_work_move_stopped else Res.string.hosting_work_stopped
    }

/** The line under the headline: where the setup is, how much the move copied, or what a tap does. */
@Composable
private fun detail(work: Work): String {
    val step = work.step
    return when {
        work.kind == Work.Kind.SETTING_UP && step is Step.Creating -> {
            val stage = step.setup?.stage
            if (step.phase == PersonalServerHosting.Phase.MACHINE || stage == null) stringRes(Res.string.hosting_work_machine) else stringRes(stage.label())
        }

        work.kind == Work.Kind.MOVING && step is Step.Moving && step.transfer != null -> {
            stringRes(Res.string.hosting_moving_events, formatGrouped(step.transfer!!.events))
        }

        work.kind == Work.Kind.READY && step is Step.Running -> {
            step.deployment.addresses?.host ?: stringRes(Res.string.hosting_work_tap)
        }

        else -> {
            stringRes(Res.string.hosting_work_tap)
        }
    }
}
