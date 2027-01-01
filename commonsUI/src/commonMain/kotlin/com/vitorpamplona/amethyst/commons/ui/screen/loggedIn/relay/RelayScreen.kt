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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relay

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.relay.dal.SingleRelayFeedViewModel
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.feed
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.resources.relay_connects_directly
import com.vitorpamplona.amethyst.commons.resources.relay_connects_via_tor
import com.vitorpamplona.amethyst.commons.resources.relay_groups_button
import com.vitorpamplona.amethyst.commons.resources.relay_members
import com.vitorpamplona.amethyst.commons.resources.relay_page_diagnostics
import com.vitorpamplona.amethyst.commons.resources.relay_page_manage
import com.vitorpamplona.amethyst.commons.resources.relay_page_tab_about
import com.vitorpamplona.amethyst.commons.resources.relay_page_use_relay
import com.vitorpamplona.amethyst.commons.resources.relay_page_your_settings
import com.vitorpamplona.amethyst.commons.resources.relay_settings_copy_address
import com.vitorpamplona.amethyst.commons.resources.show_less
import com.vitorpamplona.amethyst.commons.resources.show_more
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardTabs
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.FabBottomBarPadded
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarExtensibleWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.LocalInlineFeedComposer
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.RefresheableFeedView
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.rememberInlineNoteComposer
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.HeaderFirstScrollConnection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relay.datasource.RelayFeedFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.RelayAboutTab
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.datasource.RelayInfoNip66FilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.loadRelayDiscoveryEvents
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings.nameRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings.rememberRelayLiveStatus
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings.rememberRelaySettingsState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.supportsNip29
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.supportsNip43
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonBorder
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip86RelayManagement.Nip86Client
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** The two tabs of a relay's page. Groups (NIP-29) and members (NIP-43) open their own screens. */
enum class RelayPageTab {
    FEED,
    ABOUT,
}

/**
 * A relay's page, the one place every relay link leads: who the relay is and what it means to the
 * user on top, then its feed and its About tab. Taps on content (a note's relays, a relay in a
 * post or in search) open it on [RelayPageTab.FEED]; settings, the Checkup and the finder open it on
 * [RelayPageTab.ABOUT]. What the user does with the relay lives in its menu, under its settings
 * ([Route.RelayDetails]); what the app is doing with it, in [Route.RelayDiagnostics].
 */
@Composable
fun RelayScreen(
    url: String,
    startTab: RelayPageTab,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relay = remember(url) { RelayUrlNormalizer.normalizeOrNull(url) } ?: return

    val feedViewModel: SingleRelayFeedViewModel =
        rememberViewModel(
            key = relay.url + "SingleRelayFeedViewModel",
            factory = SingleRelayFeedViewModel.Factory(relay, accountViewModel.account),
        )

    RelayScreen(relay, startTab, feedViewModel, accountViewModel, nav)
}

@Composable
private fun RelayScreen(
    relay: NormalizedRelayUrl,
    startTab: RelayPageTab,
    feedViewModel: SingleRelayFeedViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    RelayInfoNip66FilterAssemblerSubscription(relay, accountViewModel)

    val relayInfo by loadRelayInfo(relay)
    val discoveryEvents by loadRelayDiscoveryEvents(relay)

    val tabs = RelayPageTab.entries
    val pagerState = rememberPagerState(initialPage = tabs.indexOf(startTab)) { tabs.size }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // The feed connects to the relay and asks for its notes, so it starts only once the user looks
    // at it: About, opened from settings, the Checkup or the finder, reads NIP-11 and NIP-66 alone.
    var feedVisited by rememberSaveable(relay) { mutableStateOf(startTab == RelayPageTab.FEED) }
    LaunchedEffect(pagerState.currentPage) {
        if (tabs[pagerState.currentPage] == RelayPageTab.FEED) feedVisited = true
    }
    if (feedVisited) {
        WatchLifecycleAndUpdateModel(feedViewModel)
        RelayFeedFilterAssemblerSubscription(Route.RelayFeed(relay.url), accountViewModel, feeds = listOf(feedViewModel.feedState))
    }

    val inlineComposer = LocalInlineFeedComposer.current
    // Made here, outside the feed, so it outlives the feed item that draws it.
    val composer = if (inlineComposer) rememberInlineNoteComposer(accountViewModel, nav, key = "inlineRelayComposer:${relay.url}", relay = relay) else null

    Scaffold(
        topBar = {
            TopBarExtensibleWithBackButton(
                title = {
                    Text(relay.displayUrl(), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    RelayPageMenu(relay, relayInfo, accountViewModel, nav)
                },
                nav = nav,
            )
        },
        floatingActionButton = {
            // Beside the docked drawer the feed opens with its composer instead.
            if (!inlineComposer && tabs[pagerState.currentPage] == RelayPageTab.FEED) {
                FabBottomBarPadded(nav) { NewRelayNoteButton(relay, nav) }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).consumeWindowInsets(pad)) {
            HeaderAndPager(scrollState) { tabRowModifier, pagerModifier ->
                Column {
                    RelayPageHeader(relay, relayInfo, accountViewModel, nav)
                    SecondaryTabRow(
                        selectedTabIndex = pagerState.currentPage,
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                        modifier = tabRowModifier,
                        divider = { HorizontalDivider(thickness = DividerThickness) },
                    ) {
                        tabs.forEachIndexed { index, tab ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                text = { Text(stringRes(tab.labelRes())) },
                            )
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        modifier = pagerModifier.keyboardTabs(pagerState),
                        key = { tabs[it].name },
                    ) { page ->
                        when (tabs[page]) {
                            RelayPageTab.FEED -> {
                                RefresheableFeedView(
                                    feedViewModel,
                                    null,
                                    accountViewModel = accountViewModel,
                                    nav = nav,
                                    // A note, as the relay feed's button writes.
                                    header = composer,
                                )
                            }

                            RelayPageTab.ABOUT -> {
                                RelayAboutTab(relay, relayInfo, discoveryEvents, accountViewModel, nav)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun RelayPageTab.labelRes() =
    when (this) {
        RelayPageTab.FEED -> Res.string.feed
        RelayPageTab.ABOUT -> Res.string.relay_page_tab_about
    }

/** The header scrolls away first, as on a profile, then the tab under it scrolls. */
@Composable
private fun HeaderAndPager(
    scrollState: ScrollState,
    content: @Composable (tabRowModifier: Modifier, pagerModifier: Modifier) -> Unit,
) {
    var columnSize by remember { mutableStateOf(IntSize.Zero) }
    var tabsSize by remember { mutableStateOf(IntSize.Zero) }

    Column(Modifier.fillMaxSize().onSizeChanged { columnSize = it }) {
        val tabRowModifier = remember { Modifier.onSizeChanged { tabsSize = it } }
        val pagerModifier = with(LocalDensity.current) { Modifier.height((columnSize.height - tabsSize.height).toDp()) }

        Box(
            modifier =
                remember(scrollState) {
                    Modifier
                        .keyboardVerticalScroll(scrollState)
                        .nestedScroll(HeaderFirstScrollConnection(scrollState))
                        .fillMaxHeight()
                },
        ) {
            content(tabRowModifier, pagerModifier)
        }
    }
}

/** How often the header reads the relay's ping again. */
private const val PING_REFRESH_MS = 3_000L

/** Lines of the description the header shows before "Show more": relays put their rules there. */
private const val DESCRIPTION_LINES = 4

/** The relay's NIP-11 description: four lines, and the rest on tap when it runs longer. */
@Composable
internal fun RelayDescription(
    relay: NormalizedRelayUrl,
    description: String,
) {
    var expanded by rememberSaveable(relay) { mutableStateOf(false) }
    var overflows by remember(description) { mutableStateOf(false) }
    val canToggle = expanded || overflows

    Column(
        modifier = if (canToggle) Modifier.clickable(role = Role.Button) { expanded = !expanded } else Modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else DESCRIPTION_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (canToggle) {
            Text(
                text = stringRes(if (expanded) Res.string.show_less else Res.string.show_more),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Who the relay is, how it is doing for the user, and the one thing the user is most likely to do next. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelayPageHeader(
    relay: NormalizedRelayUrl,
    relayInfo: Nip11RelayInformation,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val state by rememberRelaySettingsState(accountViewModel)
    val (live, liveColor) = rememberRelayLiveStatus(relay, state, accountViewModel)
    // Favorite and Trusted have their own icons beside the name.
    val jobs = RelayJob.entries.filter { it !in TOGGLED_JOBS && relay in state.relays(it) }
    val tor by accountViewModel.host.torRelayEvaluation.collectAsStateWithLifecycle()
    val connection =
        when {
            tor.torSettings.torType == TorType.OFF -> null
            tor.useTor(relay) -> stringRes(Res.string.relay_connects_via_tor)
            else -> stringRes(Res.string.relay_connects_directly)
        }
    // The stats aren't observable: look again now and then, so a relay that connects after the
    // page opened gets its ping.
    val pingInMs by produceState(
        accountViewModel.host.relayStats
            .get(relay)
            .pingInMs,
        relay,
    ) {
        while (true) {
            value =
                accountViewModel.host.relayStats
                    .get(relay)
                    .pingInMs
            delay(PING_REFRESH_MS)
        }
    }
    val name = relayInfo.name?.takeIf { it.isNotBlank() && it != relay.displayUrl() }

    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RenderRelayIcon(
                displayUrl = relay.displayUrl(),
                iconUrl = relayInfo.icon,
                loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
                loadRobohash = LocalDisplaySettings.current.loadRobohash,
                pingInMs = pingInMs,
                iconModifier = Modifier.size(64.dp).clip(CircleShape),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = name ?: relay.displayUrl(),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (name != null) {
                    Text(relay.displayUrl(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    text = (listOf(live) + listOfNotNull(connection) + jobs.map { stringRes(it.nameRes()) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = liveColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RelayStatusToggles(relay, accountViewModel)
        }

        relayInfo.description?.takeIf { it.isNotBlank() }?.let {
            RelayDescription(relay, it)
        }

        val groups = supportsNip29(relayInfo.supported_nips)
        val members = supportsNip43(relayInfo.supported_nips)
        val manage = Nip86Client.supportsNip86(relayInfo.supported_nips) && isRelayOperator(relayInfo, accountViewModel)
        if (groups || members || manage) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (groups) {
                    HeaderLink(MaterialSymbols.Groups, Res.string.relay_groups_button) { nav.nav(Route.RelayGroupServer(relay.url)) }
                }
                if (members) {
                    HeaderLink(MaterialSymbols.People, Res.string.relay_members) { nav.nav(Route.RelayMembers(relay.url)) }
                }
                if (manage) {
                    HeaderLink(MaterialSymbols.Settings, Res.string.relay_page_manage) { nav.nav(Route.RelayManagement(relay.url)) }
                }
            }
        }
    }
}

/** The jobs [RelayStatusToggles] shows as icons, left out of the header's status line. */
private val TOGGLED_JOBS = setOf(RelayJob.BLOCKED, RelayJob.FAVORITE, RelayJob.TRUSTED)

/**
 * Whether the relay names this account as its operator (NIP-11 `pubkey`). Other admins it granted
 * NIP-86 rights still find Manage in the page's menu, which offers it to anyone the relay supports it for.
 */
private fun isRelayOperator(
    relayInfo: Nip11RelayInformation,
    accountViewModel: AccountViewModel,
): Boolean = relayInfo.pubkey != null && relayInfo.pubkey == accountViewModel.account.signer.pubKey

@Composable
private fun HeaderLink(
    symbol: MaterialSymbol,
    label: StringResource,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, shape = ButtonBorder) {
        Icon(symbol, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringRes(label), maxLines = 1)
    }
}

/** The page's menu: what is rarely needed, but always findable. */
@Composable
private fun RelayPageMenu(
    relay: NormalizedRelayUrl,
    relayInfo: Nip11RelayInformation,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Box {
        IconButton(onClick = { open = true }) {
            Icon(MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.more_options))
        }
        if (open) {
            val state by rememberRelaySettingsState(accountViewModel)
            val inUse = RelayJob.entries.any { it != RelayJob.BLOCKED && relay in state.relays(it) }
            RoundedDropdownMenu(expanded = true, onDismissRequest = { open = false }) {
                RoundedMenuSection {
                    DropdownMenuItem(
                        text = { Text(stringRes(if (inUse) Res.string.relay_page_your_settings else Res.string.relay_page_use_relay)) },
                        leadingIcon = { Icon(MaterialSymbols.Tune, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            open = false
                            nav.nav(Route.RelayDetails(relay.url, fromRelayPage = true))
                        },
                        modifier = RoundedMenuItemModifier,
                    )
                    DropdownMenuItem(
                        text = { Text(stringRes(Res.string.relay_settings_copy_address)) },
                        leadingIcon = { Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            open = false
                            scope.launch {
                                try {
                                    clipboard.setText(relay.url)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Log.w("RelayScreen", "Could not copy", e)
                                }
                            }
                        },
                        modifier = RoundedMenuItemModifier,
                    )
                    DropdownMenuItem(
                        text = { Text(stringRes(Res.string.relay_page_diagnostics)) },
                        leadingIcon = { Icon(MaterialSymbols.Terminal, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            open = false
                            nav.nav(Route.RelayDiagnostics(relay.url))
                        },
                        modifier = RoundedMenuItemModifier,
                    )
                    if (Nip86Client.supportsNip86(relayInfo.supported_nips)) {
                        DropdownMenuItem(
                            text = { Text(stringRes(Res.string.relay_page_manage)) },
                            leadingIcon = { Icon(MaterialSymbols.Settings, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                open = false
                                nav.nav(Route.RelayManagement(relay.url))
                            },
                            modifier = RoundedMenuItemModifier,
                        )
                    }
                }
            }
        }
    }
}
