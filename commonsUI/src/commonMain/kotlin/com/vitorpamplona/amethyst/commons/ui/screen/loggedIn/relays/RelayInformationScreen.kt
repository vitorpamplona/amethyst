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
@file:Suppress("DEPRECATION")

package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.declaringRelay
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accepts_up_to
import com.vitorpamplona.amethyst.commons.resources.access_control
import com.vitorpamplona.amethyst.commons.resources.admission
import com.vitorpamplona.amethyst.commons.resources.all_countries
import com.vitorpamplona.amethyst.commons.resources.all_languages
import com.vitorpamplona.amethyst.commons.resources.amount_in_bits
import com.vitorpamplona.amethyst.commons.resources.and_more
import com.vitorpamplona.amethyst.commons.resources.auth_required
import com.vitorpamplona.amethyst.commons.resources.connectivity
import com.vitorpamplona.amethyst.commons.resources.contact
import com.vitorpamplona.amethyst.commons.resources.content_size
import com.vitorpamplona.amethyst.commons.resources.countries
import com.vitorpamplona.amethyst.commons.resources.discards_older_than
import com.vitorpamplona.amethyst.commons.resources.event_retention
import com.vitorpamplona.amethyst.commons.resources.fees_and_payments
import com.vitorpamplona.amethyst.commons.resources.languages
import com.vitorpamplona.amethyst.commons.resources.limitations
import com.vitorpamplona.amethyst.commons.resources.max_content_length
import com.vitorpamplona.amethyst.commons.resources.max_filters_per_sub
import com.vitorpamplona.amethyst.commons.resources.max_limit_events_returning
import com.vitorpamplona.amethyst.commons.resources.max_message_length
import com.vitorpamplona.amethyst.commons.resources.max_subid_length
import com.vitorpamplona.amethyst.commons.resources.max_subs
import com.vitorpamplona.amethyst.commons.resources.maximum_event_tags
import com.vitorpamplona.amethyst.commons.resources.minimum_pow
import com.vitorpamplona.amethyst.commons.resources.minimum_prefix
import com.vitorpamplona.amethyst.commons.resources.no
import com.vitorpamplona.amethyst.commons.resources.not_available_acronym
import com.vitorpamplona.amethyst.commons.resources.owner
import com.vitorpamplona.amethyst.commons.resources.payment_required
import com.vitorpamplona.amethyst.commons.resources.payments_url
import com.vitorpamplona.amethyst.commons.resources.policies_and_links
import com.vitorpamplona.amethyst.commons.resources.posting_policy
import com.vitorpamplona.amethyst.commons.resources.privacy_policy
import com.vitorpamplona.amethyst.commons.resources.publication
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_network
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_relay_type
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_reports
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_requirements
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_rtt_open
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_rtt_read
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_rtt_write
import com.vitorpamplona.amethyst.commons.resources.restricted_writes
import com.vitorpamplona.amethyst.commons.resources.self
import com.vitorpamplona.amethyst.commons.resources.software
import com.vitorpamplona.amethyst.commons.resources.subscription
import com.vitorpamplona.amethyst.commons.resources.supported_grasps
import com.vitorpamplona.amethyst.commons.resources.supports
import com.vitorpamplona.amethyst.commons.resources.target_audience
import com.vitorpamplona.amethyst.commons.resources.terms_and_conditions
import com.vitorpamplona.amethyst.commons.resources.time_in_the_future
import com.vitorpamplona.amethyst.commons.resources.time_in_the_past
import com.vitorpamplona.amethyst.commons.resources.topics
import com.vitorpamplona.amethyst.commons.resources.used_by
import com.vitorpamplona.amethyst.commons.resources.version
import com.vitorpamplona.amethyst.commons.resources.yes
import com.vitorpamplona.amethyst.commons.ui.components.CrossfadeIfEnabled
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UserCompose
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.graspLink
import com.vitorpamplona.amethyst.commons.ui.note.nipLink
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.KindChip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Height25Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size25dp
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor
import com.vitorpamplona.amethyst.commons.util.timeDiffAgoShortish
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.RelayDiscoveryEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

private const val HTTPS_PREFIX = "https://"

/**
 * The About tab of a relay's page: what the relay says about itself (NIP-11), what monitors report
 * on it (NIP-66) and which of the user's follows use it. What the app is doing with the relay right
 * now lives in its Diagnostics screen, not here.
 */
@Composable
fun RelayAboutTab(
    relay: NormalizedRelayUrl,
    relayInfo: Nip11RelayInformation,
    discoveryEvents: ImmutableList<RelayDiscoveryEvent>,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val usedBy by produceState(emptyList<User>(), relay, accountViewModel) {
        value =
            withContext(Dispatchers.Default) {
                accountViewModel.account.kind3FollowList.userList.value
                    .declaringRelay(relay)
            }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (usedBy.isNotEmpty()) {
            item {
                SectionHeader(stringRes(Res.string.used_by))
            }
            item {
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    FlowRow(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.Center) {
                        usedBy.take(30).forEach {
                            UserPicture(
                                user = it,
                                size = Size25dp,
                                accountViewModel = accountViewModel,
                                nav = nav,
                            )
                        }
                        if (usedBy.size > 30) {
                            Box(contentAlignment = Alignment.Center, modifier = Height25Modifier) {
                                Text(
                                    text = stringRes(Res.string.and_more, usedBy.size - 30),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        val targetAudience =
            relayInfo.tags != null ||
                relayInfo.language_tags != null ||
                relayInfo.relay_countries != null

        if (targetAudience) {
            item { SectionHeader(stringRes(Res.string.target_audience)) }
            item { TargetAudienceCard(relayInfo, nav) }
        }

        relayInfo.pubkey?.let {
            item {
                SectionHeader(stringRes(Res.string.owner))
                DisplayOwnerInformation(it, accountViewModel, nav)
            }
        }

        relayInfo.self?.let {
            item {
                SectionHeader(stringRes(Res.string.self))
                DisplayOwnerInformation(it, accountViewModel, nav)
            }
        }

        item { SectionHeader(stringRes(Res.string.policies_and_links)) }
        item { PoliciesCard(relayInfo) }

        relayInfo.fees?.let { fees ->
            item { SectionHeader(stringRes(Res.string.fees_and_payments)) }
            item { FeesCard(fees, relayInfo.payments_url) }
        }

        relayInfo.limitation?.let {
            item { SectionHeader(stringRes(Res.string.limitations)) }
            item { LimitationsCard(it) }
        }

        val atLeastOneSoftware =
            relayInfo.software != null ||
                relayInfo.version != null ||
                relayInfo.supported_grasps != null ||
                relayInfo.supported_nips != null

        if (atLeastOneSoftware) {
            item { SectionHeader(stringRes(Res.string.software)) }
            item { SoftwareCard(relayInfo) }
        }

        if (discoveryEvents.isNotEmpty()) {
            item { SectionHeader(stringRes(Res.string.relay_monitor_reports)) }
            items(discoveryEvents, key = { it.addressTag() }) { event ->
                RelayMonitorReportCard(event, accountViewModel, nav)
            }
        }
    }
}

@Composable
private fun DisplayOwnerInformation(
    userHex: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadUser(baseUserHex = userHex) { loadedUser ->
        CrossfadeIfEnabled(loadedUser) {
            if (it != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    UserCompose(
                        baseUser = it,
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        }
    }
}

fun supportsNip29(supportedNips: List<String>?): Boolean = supportedNips?.any { it == "29" } == true

fun supportsNip43(supportedNips: List<String>?): Boolean = supportedNips?.any { it == "43" } == true

@Composable
fun FeesCard(
    fees: Nip11RelayInformation.RelayInformationFees,
    payUrl: String?,
) {
    OutlinedCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(16.dp)) {
            fees.admission?.forEach {
                FeeRow(stringRes(Res.string.admission), it)
            }
            fees.subscription?.forEach {
                FeeRow(stringRes(Res.string.subscription), it)
            }
            fees.publication?.forEach {
                FeeRow(stringRes(Res.string.publication), it)
            }
            payUrl?.let {
                val uri = LocalUriHandler.current
                ClickableInfoRow(MaterialSymbols.Payment, stringRes(Res.string.payments_url), it.removePrefix(HTTPS_PREFIX)) {
                    val _ =
                        runCatching {
                            uri.openUri(it)
                        }
                }
            }
        }
    }
}

@Composable
fun LimitationsCard(lim: Nip11RelayInformation.RelayInformationLimitation) {
    OutlinedCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val atLeastOneAccessControl =
                lim.auth_required != null ||
                    lim.payment_required != null ||
                    lim.restricted_writes != null ||
                    lim.min_pow_difficulty != null ||
                    lim.min_prefix != null

            if (atLeastOneAccessControl) {
                Column {
                    Text(stringRes(Res.string.access_control), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    val yes = stringRes(Res.string.yes)
                    val no = stringRes(Res.string.no)

                    lim.auth_required?.let {
                        InfoRow(MaterialSymbols.History, stringRes(Res.string.auth_required), if (it) yes else no)
                    }
                    lim.payment_required?.let {
                        InfoRow(MaterialSymbols.Lock, stringRes(Res.string.payment_required), if (it) yes else no)
                    }
                    lim.restricted_writes?.let {
                        InfoRow(MaterialSymbols.EditOff, stringRes(Res.string.restricted_writes), if (it) yes else no)
                    }

                    val minPoW = lim.min_pow_difficulty

                    if (minPoW != null && minPoW > 0) {
                        InfoRow(MaterialSymbols.Manufacturing, stringRes(Res.string.minimum_pow), stringRes(Res.string.amount_in_bits, minPoW))
                    } else {
                        lim.min_prefix?.let {
                            if (it > 0) {
                                InfoRow(MaterialSymbols.Key, stringRes(Res.string.minimum_prefix), stringRes(Res.string.amount_in_bits, it * 8))
                            }
                        }
                    }
                }
            }

            val atLeastOneConnectivity =
                lim.max_message_length.isNotNullAndNotZero() ||
                    lim.max_subscriptions.isNotNullAndNotZero() ||
                    lim.max_filters.isNotNullAndNotZero() ||
                    lim.max_limit.isNotNullAndNotZero() ||
                    lim.default_limit.isNotNullAndNotZero() ||
                    lim.max_subid_length.isNotNullAndNotZero()

            if (atLeastOneConnectivity) {
                Column {
                    Text(stringRes(Res.string.connectivity), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    lim.max_message_length?.let {
                        InfoRow(MaterialSymbols.AutoMirrored.Message, stringRes(Res.string.max_message_length), "${it / 1024} kb")
                    }
                    lim.max_subscriptions?.let {
                        InfoRow(MaterialSymbols.Dns, stringRes(Res.string.max_subs), it.toString())
                    }
                    lim.max_filters?.let {
                        InfoRow(MaterialSymbols.FilterAlt, stringRes(Res.string.max_filters_per_sub), it.toString())
                    }
                    lim.max_limit?.let {
                        InfoRow(MaterialSymbols.AutoMirrored.List, stringRes(Res.string.max_limit_events_returning), it.toString())
                    }
                    lim.default_limit?.let {
                        InfoRow(MaterialSymbols.AutoMirrored.List, stringRes(Res.string.max_limit_events_returning), it.toString())
                    }
                    lim.max_subid_length?.let {
                        InfoRow(MaterialSymbols.AutoMirrored.Label, stringRes(Res.string.max_subid_length), it.toString())
                    }
                }
            }

            val atLeastOneContentSize =
                lim.max_event_tags != null ||
                    lim.max_content_length != null

            if (atLeastOneContentSize) {
                Column {
                    Text(stringRes(Res.string.content_size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    lim.max_event_tags?.let {
                        InfoRow(MaterialSymbols.Tag, stringRes(Res.string.maximum_event_tags), it.toString())
                    }

                    lim.max_content_length?.let {
                        InfoRow(MaterialSymbols.AutoMirrored.Article, stringRes(Res.string.max_content_length), "${it / 1024} kb")
                    }
                }
            }

            val atLeastOneRestriction =
                lim.created_at_lower_limit.isNotNullAndNotZero() ||
                    lim.created_at_upper_limit.isNotNullAndNotZero()

            if (atLeastOneRestriction) {
                Column {
                    Text(stringRes(Res.string.event_retention), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    lim.created_at_lower_limit?.let {
                        if (it > 0) {
                            InfoRow(MaterialSymbols.History, stringRes(Res.string.discards_older_than), stringRes(Res.string.time_in_the_past, timeDiffAgoShortish(it)))
                        }
                    }
                    lim.created_at_upper_limit?.let {
                        if (it > 0) {
                            InfoRow(MaterialSymbols.History, stringRes(Res.string.accepts_up_to), stringRes(Res.string.time_in_the_future, timeDiffAgoShortish(it)))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalContracts::class)
fun Int?.isNotNullAndNotZero(): Boolean {
    contract {
        returns(true) implies (this@isNotNullAndNotZero != null)
    }

    return this != null && this != 0
}

@Composable
fun SoftwareCard(relayInfo: Nip11RelayInformation) {
    OutlinedCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(16.dp)) {
            val uri = LocalUriHandler.current
            relayInfo.software?.let {
                if (it.contains(HTTPS_PREFIX)) {
                    ClickableInfoRow(MaterialSymbols.Code, stringRes(Res.string.software), it.removePrefix("git+https://").removePrefix(HTTPS_PREFIX)) {
                        val _ =
                            runCatching {
                                uri.openUri(it.removePrefix("git+"))
                            }
                    }
                } else {
                    InfoRow(MaterialSymbols.Code, stringRes(Res.string.software), it)
                }
            }

            relayInfo.version?.let {
                InfoRow(MaterialSymbols.Storage, stringRes(Res.string.version), it)
            }

            relayInfo.supported_nips?.let { nips ->
                Text(
                    stringRes(Res.string.supports),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                val uri = LocalUriHandler.current
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    nips.forEach { nip ->
                        val nipStr = nip.padStart(2, '0')
                        SuggestionChip(
                            onClick = {
                                val _ =
                                    runCatching {
                                        uri.openUri(nipLink(nipStr))
                                    }
                            },
                            label = {
                                Text(nipStr)
                            },
                        )
                    }
                }
            }

            relayInfo.supported_grasps?.let { grasps ->
                Text(
                    stringRes(Res.string.supported_grasps),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                val uri = LocalUriHandler.current
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grasps.forEach { grasp ->
                        val graspStr = grasp.padStart(2, '0')
                        SuggestionChip(
                            onClick = {
                                val _ =
                                    runCatching {
                                        uri.openUri(graspLink(graspStr))
                                    }
                            },
                            label = {
                                Text(graspStr)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TargetAudienceCard(
    relay: Nip11RelayInformation,
    nav: INav,
) {
    OutlinedCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(16.dp)) {
            relay.tags?.let { tags ->
                if (tags.size > 2) {
                    Column {
                        Text(stringRes(Res.string.topics), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            tags.forEach { tag ->
                                SuggestionChip(
                                    onClick = { nav.nav(Route.Hashtag(tag)) },
                                    label = {
                                        Text(tag)
                                    },
                                )
                            }
                        }
                    }
                } else if (tags.isNotEmpty()) {
                    InfoRow(MaterialSymbols.Topic, stringRes(Res.string.topics), tags.joinToString())
                }
            }
            relay.relay_countries?.let { countries ->
                val allCountries = stringRes(Res.string.all_countries)
                if (countries.size > 2) {
                    Column {
                        Text(stringRes(Res.string.countries), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            countries.forEach { country ->
                                if (country == "*") {
                                    SuggestionChip(
                                        onClick = { },
                                        label = {
                                            Text(allCountries)
                                        },
                                    )
                                } else {
                                    SuggestionChip(
                                        onClick = { },
                                        label = {
                                            Text(country)
                                        },
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                } else if (countries.isNotEmpty()) {
                    InfoRow(
                        MaterialSymbols.Language,
                        stringRes(Res.string.countries),
                        countries.joinToString {
                            if (it == "*") allCountries else it
                        },
                    )
                }
            }
            relay.language_tags?.let { languages ->
                val allLang = stringRes(Res.string.all_languages)
                if (languages.size > 2) {
                    Column {
                        Text(stringRes(Res.string.languages), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            languages.forEach { lang ->
                                if (lang == "*") {
                                    SuggestionChip(
                                        onClick = { },
                                        label = {
                                            Text(allLang)
                                        },
                                    )
                                } else {
                                    SuggestionChip(
                                        onClick = { },
                                        label = {
                                            Text(lang)
                                        },
                                    )
                                }
                            }
                        }
                    }
                } else if (languages.isNotEmpty()) {
                    InfoRow(
                        MaterialSymbols.Translate,
                        stringRes(Res.string.languages),
                        languages.joinToString {
                            if (it == "*") allLang else it
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun PoliciesCard(relay: Nip11RelayInformation) {
    OutlinedCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(16.dp)) {
            val uri = LocalUriHandler.current
            relay.contact?.let {
                if (it.contains("@")) {
                    ClickableInfoRow(MaterialSymbols.AutoMirrored.ContactSupport, stringRes(Res.string.contact), it) {
                        val _ =
                            runCatching {
                                uri.openUri("mailto:$it")
                            }
                    }
                } else {
                    InfoRow(MaterialSymbols.AutoMirrored.ContactSupport, stringRes(Res.string.contact), it)
                }
            }

            relay.posting_policy?.let {
                ClickableInfoRow(MaterialSymbols.EditNote, stringRes(Res.string.posting_policy), it) {
                    val _ =
                        runCatching {
                            uri.openUri(it)
                        }
                }
            }

            val pp = relay.privacy_policy

            if (pp != null) {
                ClickableInfoRow(MaterialSymbols.PrivacyTip, stringRes(Res.string.privacy_policy), pp.removePrefix(HTTPS_PREFIX)) {
                    val _ =
                        runCatching {
                            uri.openUri(pp)
                        }
                }
            } else {
                InfoRow(MaterialSymbols.PrivacyTip, stringRes(Res.string.privacy_policy), stringRes(Res.string.not_available_acronym))
            }

            val ts = relay.terms_of_service
            if (ts != null) {
                ClickableInfoRow(MaterialSymbols.Gavel, stringRes(Res.string.terms_and_conditions), ts.removePrefix(HTTPS_PREFIX)) {
                    val _ =
                        runCatching {
                            uri.openUri(ts)
                        }
                }
            } else {
                InfoRow(MaterialSymbols.Gavel, stringRes(Res.string.terms_and_conditions), stringRes(Res.string.not_available_acronym))
            }
        }
    }
}

@Composable
fun loadRelayDiscoveryEvents(relay: NormalizedRelayUrl): State<ImmutableList<RelayDiscoveryEvent>> =
    remember(relay) {
        LocalCache
            .observeEvents<RelayDiscoveryEvent>(
                Filter(
                    kinds = listOf(RelayDiscoveryEvent.KIND),
                    tags = mapOf("d" to listOf(relay.url)),
                    since = TimeUtils.oneWeekAgo(),
                    limit = 3,
                ),
            ).map {
                it.toImmutableList()
            }
    }.collectAsStateWithLifecycle(persistentListOf())

@Composable
private fun RelayMonitorReportCard(
    event: RelayDiscoveryEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Monitor author + timestamp
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                LoadUser(baseUserHex = event.pubKey) { user ->
                    if (user != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            UserPicture(
                                user = user,
                                size = Size25dp,
                                accountViewModel = accountViewModel,
                                nav = nav,
                            )
                            UsernameDisplay(user, weight = Modifier.weight(1f), accountViewModel = accountViewModel)
                        }
                    }
                }

                Text(
                    text = timeAgoNoDot(event.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }

            HorizontalDivider()

            // RTT metrics
            val rttOpen = event.rttOpen()
            val rttRead = event.rttRead()
            val rttWrite = event.rttWrite()

            if (rttOpen != null || rttRead != null || rttWrite != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    rttOpen?.let {
                        RttChip(stringRes(Res.string.relay_monitor_rtt_open), it)
                    }
                    rttRead?.let {
                        RttChip(stringRes(Res.string.relay_monitor_rtt_read), it)
                    }
                    rttWrite?.let {
                        RttChip(stringRes(Res.string.relay_monitor_rtt_write), it)
                    }
                }
            }

            // Network type
            val networkTypes = event.networkTypes()
            if (networkTypes.isNotEmpty()) {
                InfoRow(
                    MaterialSymbols.Language,
                    stringRes(Res.string.relay_monitor_network),
                    networkTypes.joinToString { it.code },
                )
            }

            // Relay type
            val relayTypes = event.relayTypes()
            if (relayTypes.isNotEmpty()) {
                InfoRow(
                    MaterialSymbols.Dns,
                    stringRes(Res.string.relay_monitor_relay_type),
                    relayTypes.joinToString(),
                )
            }

            // Requirements
            val requirements = event.requirements()
            if (requirements.isNotEmpty()) {
                InfoRow(
                    MaterialSymbols.Lock,
                    stringRes(Res.string.relay_monitor_requirements),
                    requirements.joinToString { req ->
                        if (req.negated) "!${req.value}" else req.value
                    },
                )
            }
        }
    }
}

@Composable
private fun RttChip(
    label: String,
    ms: Long,
) {
    val color =
        when {
            ms < 200 -> MaterialTheme.colorScheme.allGoodColor
            ms < 500 -> MaterialTheme.colorScheme.warningColor
            else -> MaterialTheme.colorScheme.error
        }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = color.copy(alpha = 0.15f),
        ) {
            Text(
                text = stringRes(Res.string.relay_monitor_ms, ms.toInt()),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color,
            )
        }
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 5.dp),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun InfoRow(
    icon: MaterialSymbol,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Text(text = value, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}

@Composable
private fun ClickableInfoRow(
    icon: MaterialSymbol,
    label: String,
    value: String,
    onClickValue: () -> Unit,
) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Text(text = value, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClickValue).weight(1f), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}

@Composable
fun FeeRow(
    label: String,
    fee: Nip11RelayInformation.RelayInformationFee,
) {
    fee.amount?.let {
        val period = fee.period
        val combinedLabel =
            if (period != null) {
                label + " (${timeDiffAgoShortish(period)})"
            } else {
                label
            }

        if (fee.unit == "msats") {
            InfoRow(MaterialSymbols.AttachMoney, combinedLabel, "${it / 1000} sats")
        } else {
            InfoRow(MaterialSymbols.AttachMoney, combinedLabel, "$it ${fee.unit}")
        }
    }
}

@Composable
@Preview(showBackground = true, name = "Nost.wine Relay Info", device = "spec:width=2160px,height=5640px,dpi=440")
fun RelayAboutTabPreview() {
    ThemeComparisonRow {
        RelayAboutTab(
            relay = NormalizedRelayUrl("wss://nostr.wine/"),
            relayInfo =
                Nip11RelayInformation(
                    name = "Nostr.wine",
                    icon = "https://image.nostr.build/30acdce4a81926f386622a07343228ae99fa68d012d54c538c0b2129dffe400c.png",
                    description = "A paid nostr relay for wine enthusiasts and everyone else",
                    software = "https://nostr.wine",
                    contact = "wino@nostr.wine",
                    version = "0.3.3",
                    self = "4918eb332a41b71ba9a74b1dc64276cfff592e55107b93baae38af3520e55975",
                    pubkey = "4918eb332a41b71ba9a74b1dc64276cfff592e55107b93baae38af3520e55975",
                    payments_url = "https://nostr.wine/invoices",
                    privacy_policy = "https://nostr.wine/terms",
                    terms_of_service = "https://nostr.wine/terms",
                    tags = listOf("Bitcoin", "Amethyst"),
                    supported_nips = listOf("1", "2", "4", "9", "11", "40", "42", "50", "70", "77"),
                    relay_countries = listOf("*"),
                    language_tags = listOf("*"),
                    limitation =
                        Nip11RelayInformation.RelayInformationLimitation(
                            auth_required = false,
                            created_at_lower_limit = 94608000,
                            created_at_upper_limit = 300,
                            max_event_tags = 4000,
                            max_limit = 1000,
                            default_limit = 20,
                            max_message_length = 524288,
                            max_subid_length = 71,
                            max_subscriptions = 50,
                            min_pow_difficulty = 0,
                            payment_required = true,
                            restricted_writes = true,
                        ),
                    fees =
                        Nip11RelayInformation.RelayInformationFees(
                            admission =
                                listOf(
                                    Nip11RelayInformation.RelayInformationFee(
                                        amount = 3000,
                                        unit = "msats",
                                        period = 2628003,
                                    ),
                                    Nip11RelayInformation.RelayInformationFee(
                                        amount = 8000,
                                        unit = "sats",
                                        period = 7884009,
                                    ),
                                ),
                        ),
                    supported_grasps = listOf("GRASP-01"),
                ),
            discoveryEvents = persistentListOf(),
            accountViewModel = mockAccountViewModel(),
            nav = EmptyNav(),
        )
    }
}
