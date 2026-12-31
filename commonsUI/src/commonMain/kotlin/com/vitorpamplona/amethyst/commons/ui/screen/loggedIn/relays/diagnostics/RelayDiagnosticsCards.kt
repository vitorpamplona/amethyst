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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.duplicated_post
import com.vitorpamplona.amethyst.commons.resources.errors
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
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.KindChip
import com.vitorpamplona.amethyst.commons.ui.stringRes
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
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color,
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
) {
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
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            textColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
        }
    }
}

@Composable
internal fun SubscriptionCard(
    subId: String,
    filters: List<Filter>,
) {
    val displayId =
        if (subId.length > 28) {
            subId.take(22) + "…" + subId.takeLast(4)
        } else {
            subId
        }

    // Collapsed by default: one subscription can hold a dozen filters, and the list is for finding one.
    var expanded by rememberSaveable(subId) { mutableStateOf(false) }

    OutlinedCard(
        onClick = { expanded = !expanded },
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
            }

            if (expanded) {
                filters.forEachIndexed { index, filter ->
                    FilterVisual(filter = filter, index = index)
                }
            }
        }
    }
}

@Composable
internal fun OutboxEventsCard(eventIds: Set<HexKey>) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        FlowRow(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            eventIds.forEach { eventId ->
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
                            remember {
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
