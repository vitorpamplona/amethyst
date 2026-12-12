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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.resources.cordn_link_coordinator
import com.vitorpamplona.amethyst.commons.resources.drawer_settings_hidden
import com.vitorpamplona.amethyst.commons.resources.messages_chip_calls
import com.vitorpamplona.amethyst.commons.resources.messages_chip_legacy
import com.vitorpamplona.amethyst.commons.resources.messages_off_not_downloaded
import com.vitorpamplona.amethyst.commons.resources.new_conversation_ephemeral_con_1
import com.vitorpamplona.amethyst.commons.resources.new_conversation_location_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_marmot_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_public_chat_chip
import com.vitorpamplona.amethyst.commons.resources.new_conversation_relay_group_chip
import com.vitorpamplona.amethyst.commons.resources.relay_group_section_channels
import com.vitorpamplona.amethyst.commons.resources.security_off
import com.vitorpamplona.amethyst.commons.ui.components.visual.ConversationKind
import com.vitorpamplona.amethyst.commons.ui.components.visual.ConversationKindTile
import com.vitorpamplona.amethyst.commons.ui.components.visual.ReadAccess
import com.vitorpamplona.amethyst.commons.ui.components.visual.ReadAccessChip
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.legibleAccent
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.concord.ConcordViewMode
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupViewMode
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.chat_type_concord_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_cordn_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_ephemeral_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_geohash_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_marmot_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_nip04_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_nip17_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_nip28_title
import com.vitorpamplona.amethyst.commons.resources.chat_type_nip29_title
import com.vitorpamplona.amethyst.commons.resources.concord_view_grouped
import com.vitorpamplona.amethyst.commons.resources.concord_view_inline
import com.vitorpamplona.amethyst.commons.resources.concord_view_mode_title
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_entry_desc
import com.vitorpamplona.amethyst.commons.resources.marmot_devices_title
import com.vitorpamplona.amethyst.commons.resources.messages_load_types_title
import com.vitorpamplona.amethyst.commons.resources.messages_settings
import com.vitorpamplona.amethyst.commons.resources.relay_group_view_grouped
import com.vitorpamplona.amethyst.commons.resources.relay_group_view_inline
import com.vitorpamplona.amethyst.commons.resources.relay_group_view_mode_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import org.jetbrains.compose.resources.StringResource

@Composable
@Preview(device = "spec:width=2100px,height=2340px,dpi=440")
fun MessagesSettingsScreenPreview() {
    ThemeComparisonRow {
        MessagesSettingsScreen(mockAccountViewModel(), EmptyNav())
    }
}

/**
 * A single toggleable Messages conversation type. Its tile and accent come from the shared
 * [ConversationKind], so the row wears the same mark as the conversation in the inbox, and its chips
 * say who can read it and what is special about it instead of a sentence per row.
 */
private data class ChatFeedTypeUi(
    val type: ChatFeedType,
    val titleRes: StringResource,
    val kind: ConversationKind,
    val access: ReadAccess?,
    val protocol: String?,
    val extra: ChatTypeExtra?,
)

/** The one fact that sets a type apart from its neighbours, as a glyph and a word. */
private data class ChatTypeExtra(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone,
    /** Struck through while the type is off: NIP-17's calls go off with it. */
    val goesOffWithType: Boolean = false,
)

// Ordered by how central each type is to the inbox (private first, exotic last).
private val CHAT_FEED_TYPES =
    listOf(
        ChatFeedTypeUi(
            ChatFeedType.NIP17,
            Res.string.chat_type_nip17_title,
            ConversationKind.DIRECT,
            ReadAccess.END_TO_END,
            "NIP-17",
            ChatTypeExtra(MaterialSymbols.Call, Res.string.messages_chip_calls, VisualTone.ACCENT, goesOffWithType = true),
        ),
        ChatFeedTypeUi(
            ChatFeedType.NIP04,
            Res.string.chat_type_nip04_title,
            ConversationKind.DIRECT,
            ReadAccess.SERVER_SEES_WHO,
            "NIP-04",
            ChatTypeExtra(MaterialSymbols.History, Res.string.messages_chip_legacy, VisualTone.WARN),
        ),
        ChatFeedTypeUi(
            ChatFeedType.NIP28,
            Res.string.chat_type_nip28_title,
            ConversationKind.PUBLIC_CHANNEL,
            ReadAccess.PUBLIC,
            "NIP-28",
            ChatTypeExtra(MaterialSymbols.GroupAdd, Res.string.new_conversation_public_chat_chip, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.NIP29,
            Res.string.chat_type_nip29_title,
            ConversationKind.RELAY_GROUP,
            ReadAccess.HOST_READS,
            "NIP-29",
            ChatTypeExtra(MaterialSymbols.Shield, Res.string.new_conversation_relay_group_chip, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.MARMOT,
            Res.string.chat_type_marmot_title,
            ConversationKind.MARMOT,
            ReadAccess.END_TO_END,
            "MLS",
            ChatTypeExtra(MaterialSymbols.PhonelinkLock, Res.string.new_conversation_marmot_chip, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.CONCORD,
            Res.string.chat_type_concord_title,
            ConversationKind.CONCORD,
            ReadAccess.END_TO_END,
            null,
            ChatTypeExtra(MaterialSymbols.Tag, Res.string.relay_group_section_channels, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.CORDN,
            Res.string.chat_type_cordn_title,
            ConversationKind.CORDN,
            ReadAccess.SERVER_SEES_WHO,
            null,
            ChatTypeExtra(MaterialSymbols.Hub, Res.string.cordn_link_coordinator, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.GEOHASH,
            Res.string.chat_type_geohash_title,
            ConversationKind.GEOHASH,
            ReadAccess.PUBLIC,
            null,
            ChatTypeExtra(MaterialSymbols.PinDrop, Res.string.new_conversation_location_chip, VisualTone.NEUTRAL),
        ),
        ChatFeedTypeUi(
            ChatFeedType.EPHEMERAL,
            Res.string.chat_type_ephemeral_title,
            ConversationKind.EPHEMERAL,
            ReadAccess.PUBLIC,
            null,
            ChatTypeExtra(MaterialSymbols.TimerOff, Res.string.new_conversation_ephemeral_con_1, VisualTone.NEUTRAL),
        ),
    )

/**
 * User preferences for the Messages tab. The main control is a set of per-conversation-type load
 * toggles: each turns a chat kind (NIP-04/17/28/29, Marmot, Concord, geohash, ephemeral) both off the
 * inbox AND off the always-on downloading routes. Below that, the NIP-29 and Concord display modes
 * only surface while their type is enabled, so the screen stays focused.
 */
@Composable
fun MessagesSettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val enabled by accountViewModel.account.settings.enabledChatFeeds
        .collectAsStateWithLifecycle()
    val mode by accountViewModel.account.settings.relayGroupViewMode
        .collectAsStateWithLifecycle()
    val concordMode by accountViewModel.account.settings.concordViewMode
        .collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(Res.string.messages_settings), nav)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
        ) {
            item {
                SectionHeader(title = stringRes(Res.string.messages_load_types_title))
                OffMeansLegend()
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                ) {
                    Column {
                        CHAT_FEED_TYPES.forEachIndexed { index, ui ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 68.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                )
                            }
                            ChatTypeToggleRow(
                                ui = ui,
                                checked = ui.type in enabled,
                                onCheckedChange = { accountViewModel.account.settings.setChatFeedEnabled(ui.type, it) },
                            )
                        }
                    }
                }
            }

            if (ChatFeedType.MARMOT in enabled) {
                item {
                    // Linked devices are a Marmot feature: the way in sits with the Marmot toggle.
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                    ) {
                        SettingsControlRow(
                            icon = MaterialSymbols.PhonelinkLock,
                            title = stringRes(Res.string.marmot_devices_title),
                            description = stringRes(Res.string.marmot_devices_entry_desc),
                            onClick = { nav.nav(Route.MarmotDevicesSettings) },
                        ) {
                            Icon(
                                symbol = MaterialSymbols.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (ChatFeedType.NIP29 in enabled) {
                item {
                    SectionHeader(title = stringRes(Res.string.relay_group_view_mode_title))
                }
                item {
                    ViewModeCards {
                        InboxModeCard(
                            modifier = Modifier.weight(1f),
                            selected = mode == RelayGroupViewMode.INLINE,
                            label = stringRes(Res.string.relay_group_view_inline),
                            kind = ConversationKind.RELAY_GROUP,
                            grouped = false,
                            onClick = { accountViewModel.account.settings.updateRelayGroupViewMode(RelayGroupViewMode.INLINE) },
                        )
                        InboxModeCard(
                            modifier = Modifier.weight(1f),
                            selected = mode == RelayGroupViewMode.GROUPED,
                            label = stringRes(Res.string.relay_group_view_grouped),
                            kind = ConversationKind.RELAY_GROUP,
                            grouped = true,
                            onClick = { accountViewModel.account.settings.updateRelayGroupViewMode(RelayGroupViewMode.GROUPED) },
                        )
                    }
                }
            }

            if (ChatFeedType.CONCORD in enabled) {
                item {
                    SectionHeader(title = stringRes(Res.string.concord_view_mode_title))
                }
                item {
                    ViewModeCards {
                        InboxModeCard(
                            modifier = Modifier.weight(1f),
                            selected = concordMode == ConcordViewMode.INLINE,
                            label = stringRes(Res.string.concord_view_inline),
                            kind = ConversationKind.CONCORD,
                            grouped = false,
                            onClick = { accountViewModel.account.settings.updateConcordViewMode(ConcordViewMode.INLINE) },
                        )
                        InboxModeCard(
                            modifier = Modifier.weight(1f),
                            selected = concordMode == ConcordViewMode.GROUPED,
                            label = stringRes(Res.string.concord_view_grouped),
                            kind = ConversationKind.CONCORD,
                            grouped = true,
                            onClick = { accountViewModel.account.settings.updateConcordViewMode(ConcordViewMode.GROUPED) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    description: String? = null,
) {
    Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** "Off" → hidden here, not downloaded: what a switch below does, as two chips instead of a sentence. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OffMeansLegend() {
    FlowRow(
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringRes(Res.string.security_off),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.grayText,
        )
        Icon(
            symbol = MaterialSymbols.AutoMirrored.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.grayText,
            modifier = Modifier.size(14.dp),
        )
        TonedPill(symbol = MaterialSymbols.VisibilityOff, label = stringRes(Res.string.drawer_settings_hidden), tone = VisualTone.NEUTRAL)
        TonedPill(symbol = MaterialSymbols.CloudOff, label = stringRes(Res.string.messages_off_not_downloaded), tone = VisualTone.NEUTRAL)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatTypeToggleRow(
    ui: ChatFeedTypeUi,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val accent = ui.kind.legibleAccent()
    // Fade the tile to grey when off, so the palette itself signals what's active.
    val tileAlpha by animateFloatAsState(targetValue = if (checked) 1f else 0.35f, label = "tileAlpha")

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConversationKindTile(
            kind = ui.kind,
            size = 36.dp,
            modifier = Modifier.alpha(tileAlpha),
        )

        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringRes(ui.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (ui.protocol != null) {
                    Text(
                        text = ui.protocol,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.placeholderText,
                        modifier = Modifier.padding(start = 6.dp),
                        maxLines = 1,
                    )
                }
            }
            FlowRow(
                modifier = Modifier.padding(top = 4.dp).alpha(if (checked) 1f else 0.6f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (ui.access != null) ReadAccessChip(ui.access)
                if (ui.extra != null) {
                    TonedPill(
                        symbol = ui.extra.symbol,
                        label = stringRes(ui.extra.label),
                        tone = ui.extra.tone,
                        struck = ui.extra.goesOffWithType && !checked,
                    )
                }
            }
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = accent,
                    checkedBorderColor = accent,
                ),
        )
    }
}

/** The two inbox layouts side by side, as wireframes of the inbox they produce. */
@Composable
private fun ViewModeCards(content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/**
 * One inbox layout as a small wireframe: inline puts each group or channel in the list as its own
 * row among your chats; grouped folds them into one row with a count.
 */
@Composable
private fun InboxModeCard(
    selected: Boolean,
    label: String,
    kind: ConversationKind,
    grouped: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface
    Surface(
        modifier =
            modifier
                .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (grouped) {
                WireframeRow(lead = { ConversationKindTile(kind = kind, size = 18.dp) }, count = 3)
                WireframeRow(lead = { WireframeAvatar() })
                WireframeRow(lead = { WireframeAvatar() })
                Spacer(Modifier.height(24.dp))
            } else {
                WireframeRow(lead = { ConversationKindTile(kind = kind, size = 18.dp) })
                WireframeRow(lead = { WireframeAvatar() })
                WireframeRow(lead = { ConversationKindTile(kind = kind, size = 18.dp) })
                WireframeRow(lead = { ConversationKindTile(kind = kind, size = 18.dp) })
                WireframeRow(lead = { WireframeAvatar() })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        symbol = MaterialSymbols.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WireframeAvatar() {
    Box(
        Modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
    )
}

@Composable
private fun WireframeRow(
    lead: @Composable () -> Unit,
    count: Int? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        lead()
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        )
        if (count != null) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
