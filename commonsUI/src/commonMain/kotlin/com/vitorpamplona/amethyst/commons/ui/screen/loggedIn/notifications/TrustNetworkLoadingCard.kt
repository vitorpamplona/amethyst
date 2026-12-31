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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.wot_ask_download_body
import com.vitorpamplona.amethyst.commons.resources.wot_download_now
import com.vitorpamplona.amethyst.commons.resources.wot_downloading_progress
import com.vitorpamplona.amethyst.commons.resources.wot_retry
import com.vitorpamplona.amethyst.commons.resources.wot_setting_up_account_body
import com.vitorpamplona.amethyst.commons.resources.wot_setting_up_account_title
import com.vitorpamplona.amethyst.commons.resources.wot_waiting_wifi_body
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BigPadding
import com.vitorpamplona.amethyst.commons.ui.theme.StdPadding
import com.vitorpamplona.amethyst.commons.ui.theme.StdVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.imageModifier
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Warns that a feed meant to filter by the Web of Trust (Curated, or the Everyone tab with its
 * filter on) is not filtering yet: the account has a rank provider, but its cards are still
 * downloading (or waiting for Wi-Fi), and until the whole set is in nothing is hidden. A new
 * account starts in that state, and spam bots write to every new profile within minutes.
 */
@Composable
fun ObserveTrustNetworkAndDisplayIfLoading(
    feedContent: CardFeedContentState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val account = accountViewModel.account
    val provider by account.trustProviderList.liveUserRankProvider.collectAsStateWithLifecycle()
    val network by account.trustNetwork.network.collectAsStateWithLifecycle()
    val status by account.trustNetwork.status.collectAsStateWithLifecycle()
    // appliesTrust() reads these settings' current values; collected so a change recomposes.
    val mode by account.settings.defaultNotificationFollowList.collectAsStateWithLifecycle()
    val everyoneUsesTrust by account.settings.everyoneNotificationsUseTrust.collectAsStateWithLifecycle()
    val filter = feedContent.localFilter as? NotificationFeedFilter ?: return
    val appliesTrust = remember(filter, mode, everyoneUsesTrust) { filter.appliesTrust() }

    val current = provider ?: return
    // The index may still hold the previous provider's network right after a switch.
    if (network?.isFrom(current) == true) return
    if (!appliesTrust) return

    Column(modifier = StdPadding) {
        Card(modifier = MaterialTheme.colorScheme.imageModifier.clickable { nav.nav(Route.WebOfTrust) }) {
            Column(modifier = BigPadding) {
                Text(
                    text = stringRes(Res.string.wot_setting_up_account_title),
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(modifier = StdVertSpacer)
                Text(text = stringRes(Res.string.wot_setting_up_account_body))
                Spacer(modifier = StdVertSpacer)

                val expected = status.expected
                when {
                    status.waitingForUnmetered -> {
                        Text(
                            text = stringRes(if (status.waitingForAnswer) Res.string.wot_ask_download_body else Res.string.wot_waiting_wifi_body),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = StdVertSpacer)
                        Button(onClick = { account.trustNetwork.syncIfStale(force = true) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringRes(Res.string.wot_download_now))
                        }
                    }

                    // The last run failed and none is running: a bar would spin until the next periodic look.
                    status.running == null && status.problem != null -> {
                        Button(onClick = { account.trustNetwork.syncIfStale(force = true) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringRes(Res.string.wot_retry))
                        }
                    }

                    expected != null && expected > 0 -> {
                        LinearProgressIndicator(
                            progress = { (status.verified.toFloat() / expected).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                        Spacer(modifier = StdVertSpacer)
                        Text(
                            text = stringRes(Res.string.wot_downloading_progress, formatGrouped(status.verified.toLong()), formatGrouped(expected.toLong())),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
                    }
                }
            }
        }
    }
}
