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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.diagnostics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.and_more
import com.vitorpamplona.amethyst.commons.resources.collapse
import com.vitorpamplona.amethyst.commons.resources.duplicated_post
import com.vitorpamplona.amethyst.commons.resources.errors
import com.vitorpamplona.amethyst.commons.resources.expand
import com.vitorpamplona.amethyst.commons.resources.relay_filter_authors
import com.vitorpamplona.amethyst.commons.resources.relay_filter_ids
import com.vitorpamplona.amethyst.commons.resources.relay_filter_limit
import com.vitorpamplona.amethyst.commons.resources.relay_filter_since
import com.vitorpamplona.amethyst.commons.resources.relay_filter_until
import com.vitorpamplona.amethyst.commons.resources.relay_info_filter_count
import com.vitorpamplona.amethyst.commons.resources.relay_info_filter_number
import com.vitorpamplona.amethyst.commons.resources.relay_info_filter_search
import com.vitorpamplona.amethyst.commons.resources.relay_notice
import com.vitorpamplona.amethyst.commons.resources.spam
import com.vitorpamplona.amethyst.commons.ui.components.appendLink
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.KindChip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.ErrorDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.IRelayDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.IRelayDebugMessageText
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.NoticeDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.SpamDebugMessage
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter

// ---------------------------------------------------------------------------
// Active subscriptions + outbox display
// ---------------------------------------------------------------------------

@Composable
private fun FilterAttributeChip(
    text: String,
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    /** Set when the chip opens and closes something: screen readers then say which it will do. */
    expanded: Boolean? = null,
) {
    val modifier =
        when {
            onClick == null -> {
                Modifier
            }

            expanded == null -> {
                Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick)
            }

            else -> {
                Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).semantics {
                    if (expanded) {
                        collapse {
                            onClick()
                            true
                        }
                    } else {
                        expand {
                            onClick()
                            true
                        }
                    }
                }
            }
        }
    Surface(
        shape = RoundedCornerShape(50),
        color = color,
        modifier = modifier,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = textColor,
        )
    }
}

@Composable
private fun FilterVisual(
    filter: Filter,
    index: Int,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // Which authors the filter asks for, opened from its authors chip.
    var showAuthors by rememberSaveable { mutableStateOf(false) }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringRes(Res.string.relay_info_filter_number, index + 1),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Kinds
                filter.kinds?.forEach { kind ->
                    KindChip(kind)
                }

                // Authors
                filter.authors?.let { authors ->
                    if (authors.isNotEmpty()) {
                        FilterAttributeChip(
                            text = "👤 ${pluralStringRes(Res.plurals.relay_filter_authors, authors.size, authors.size)}",
                            color = if (showAuthors) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.secondaryContainer,
                            textColor = if (showAuthors) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = { showAuthors = !showAuthors },
                            expanded = showAuthors,
                        )
                    }
                }

                // IDs
                filter.ids?.let { ids ->
                    if (ids.isNotEmpty()) {
                        FilterAttributeChip(
                            text = "🆔 ${pluralStringRes(Res.plurals.relay_filter_ids, ids.size, ids.size)}",
                        )
                    }
                }

                // Tags
                filter.tags?.forEach { (tagName, values) ->
                    if (values.isNotEmpty()) {
                        FilterAttributeChip(
                            text =
                                when {
                                    values.size == 1 -> {
                                        if (values[0].length > 8) {
                                            "#$tagName:${values[0].take(8)}..."
                                        } else {
                                            "#$tagName:${values[0]}"
                                        }
                                    }

                                    else -> {
                                        "#$tagName ×${values.size}"
                                    }
                                },
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            textColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }

                // tagsAll
                filter.tagsAll?.forEach { (tagName, values) ->
                    if (values.isNotEmpty()) {
                        FilterAttributeChip(
                            text =
                                when {
                                    values.size == 1 -> {
                                        if (values[0].length > 8) {
                                            "&$tagName:${values[0].take(8)}..."
                                        } else {
                                            "&$tagName:${values[0]}"
                                        }
                                    }

                                    else -> {
                                        "&$tagName ×${values.size}"
                                    }
                                },
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            textColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }

                // Since
                filter.since?.let { since ->
                    FilterAttributeChip(
                        text = stringRes(Res.string.relay_filter_since, timeAgoNoDot(since)),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Until
                filter.until?.let { until ->
                    FilterAttributeChip(
                        text = stringRes(Res.string.relay_filter_until, timeAgoNoDot(until)),
                    )
                }

                // Limit
                filter.limit?.let { limit ->
                    FilterAttributeChip(
                        text = stringRes(Res.string.relay_filter_limit, limit),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    )
                }

                // Search
                filter.search?.let { search ->
                    if (search.isNotEmpty()) {
                        FilterAttributeChip(
                            text = stringRes(Res.string.relay_info_filter_search, search.take(20) + if (search.length > 20) "…" else ""),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            val authors = filter.authors
            if (showAuthors && !authors.isNullOrEmpty()) {
                FilterAuthors(authors, accountViewModel, nav)
            }
        }
    }
}

/**
 * How many authors show at first, and how many more each tap on "+N" adds: a follows filter can
 * ask for thousands, and each chip loads its person's profile.
 */
private const val AUTHORS_SHOWN = 60

/** The people a filter's `authors` names, each a chip that opens their profile. */
@Composable
private fun FilterAuthors(
    authors: List<HexKey>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var count by rememberSaveable(authors) { mutableIntStateOf(AUTHORS_SHOWN) }
    val shown = authors.take(count)

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        shown.forEach { hex -> AuthorChip(hex, accountViewModel, nav) }
        if (authors.size > count) {
            FilterAttributeChip(
                text = stringRes(Res.string.and_more, authors.size - count),
                onClick = { count += AUTHORS_SHOWN },
            )
        }
    }
}

@Composable
private fun AuthorChip(
    hex: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadUser(baseUserHex = hex) { user ->
        if (user == null) return@LoadUser
        val info by observeUserInfo(user, accountViewModel)
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { nav.nav(Route.Profile(hex)) },
        ) {
            Row(
                modifier = Modifier.padding(start = 2.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                UserPicture(user = user, size = 20.dp, accountViewModel = accountViewModel, nav = nav)
                Text(
                    text = info?.info?.bestName() ?: user.toBestDisplayName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
            }
        }
    }
}

@Composable
internal fun SubscriptionCard(
    subId: String,
    filters: List<Filter>,
    expanded: Boolean,
    onToggle: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val displayId =
        if (subId.length > 28) {
            subId.take(22) + "…" + subId.takeLast(4)
        } else {
            subId
        }

    // Collapsed by default (the screen holds which are open): one subscription can hold a dozen
    // filters, and the list is for finding one.
    OutlinedCard(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    symbol = MaterialSymbols.FilterAlt,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayId,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringRes(Res.string.relay_info_filter_count, filters.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                // Tells the reader the card opens: the whole card is the button.
                Icon(
                    symbol = if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                    contentDescription = stringRes(if (expanded) Res.string.collapse else Res.string.expand),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (expanded) {
                filters.forEachIndexed { index, filter ->
                    FilterVisual(filter = filter, index = index, accountViewModel = accountViewModel, nav = nav)
                }
            }
        }
    }
}

/** How many unsent events the outbox card shows at first, and how many more each "+N" adds. */
private const val OUTBOX_SHOWN = 60

@Composable
internal fun OutboxEventsCard(eventIds: Set<HexKey>) {
    // An unreachable relay can hold many: draw a page of them, not all on every refresh.
    var count by rememberSaveable { mutableIntStateOf(OUTBOX_SHOWN) }
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        FlowRow(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            eventIds.take(count).forEach { eventId ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            symbol = MaterialSymbols.AutoMirrored.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = eventId.take(8) + "…" + eventId.takeLast(4),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
            if (eventIds.size > count) {
                FilterAttributeChip(
                    text = stringRes(Res.string.and_more, eventIds.size - count),
                    onClick = { count += OUTBOX_SHOWN },
                )
            }
        }
    }
}

@Composable
internal fun RenderDebugMessage(msg: IRelayDebugMessage) {
    Column(Modifier.padding(horizontal = 12.dp)) {
        Row(
            modifier = Modifier.padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Timestamp with Monospace font for alignment
            Text(
                text = timeAgoNoDot(msg.time),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )

            // Type Tag
            Text(
                text =
                    when (msg) {
                        is ErrorDebugMessage -> stringRes(Res.string.errors)
                        is NoticeDebugMessage -> stringRes(Res.string.relay_notice)
                        is SpamDebugMessage -> stringRes(Res.string.spam)
                    },
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                color =
                    when (msg) {
                        is ErrorDebugMessage -> MaterialTheme.colorScheme.error
                        is NoticeDebugMessage -> MaterialTheme.colorScheme.primary
                        is SpamDebugMessage -> MaterialTheme.colorScheme.outline
                    },
            )
        }

        when (msg) {
            is IRelayDebugMessageText -> {
                // ErrorDebugMessage and NoticeDebugMessage both carry plain-text bodies and
                // render identically here; the label/colour above already distinguishes them.
                SelectionContainer {
                    Text(
                        text = msg.message,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            is SpamDebugMessage -> {
                SelectionContainer {
                    val uri = LocalUriHandler.current
                    val start = stringRes(Res.string.duplicated_post)
                    Text(
                        text =
                            remember(msg, start) {
                                buildAnnotatedString {
                                    append(start)
                                    append(" ")
                                    appendLink(msg.link1) {
                                        val _ =
                                            runCatching {
                                                uri.openUri(msg.link1)
                                            }
                                    }
                                    appendLink(msg.link2) {
                                        val _ =
                                            runCatching {
                                                uri.openUri(msg.link2)
                                            }
                                    }
                                }
                            },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
