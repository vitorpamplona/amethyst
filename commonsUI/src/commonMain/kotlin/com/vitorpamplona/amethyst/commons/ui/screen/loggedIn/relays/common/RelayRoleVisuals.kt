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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.auth_required
import com.vitorpamplona.amethyst.commons.resources.blocked_section
import com.vitorpamplona.amethyst.commons.resources.broadcast_section
import com.vitorpamplona.amethyst.commons.resources.broadcast_section_explainer
import com.vitorpamplona.amethyst.commons.resources.bottom_bar_category_you
import com.vitorpamplona.amethyst.commons.resources.connected_section
import com.vitorpamplona.amethyst.commons.resources.connected_section_description
import com.vitorpamplona.amethyst.commons.resources.event_sync_dm_relays
import com.vitorpamplona.amethyst.commons.resources.event_sync_inbox_relays
import com.vitorpamplona.amethyst.commons.resources.event_sync_outbox_relays
import com.vitorpamplona.amethyst.commons.resources.favorite_section
import com.vitorpamplona.amethyst.commons.resources.grasp_section
import com.vitorpamplona.amethyst.commons.resources.grasp_section_explainer
import com.vitorpamplona.amethyst.commons.resources.indexer_section
import com.vitorpamplona.amethyst.commons.resources.keypackage_section
import com.vitorpamplona.amethyst.commons.resources.keypackage_section_explainer
import com.vitorpamplona.amethyst.commons.resources.kind_card_private_pill
import com.vitorpamplona.amethyst.commons.resources.local_section
import com.vitorpamplona.amethyst.commons.resources.minimum_pow
import com.vitorpamplona.amethyst.commons.resources.payment_required
import com.vitorpamplona.amethyst.commons.resources.private_inbox_section
import com.vitorpamplona.amethyst.commons.resources.private_outbox_section
import com.vitorpamplona.amethyst.commons.resources.proxy_section
import com.vitorpamplona.amethyst.commons.resources.proxy_section_explainer
import com.vitorpamplona.amethyst.commons.resources.public_home_section
import com.vitorpamplona.amethyst.commons.resources.public_notif_section
import com.vitorpamplona.amethyst.commons.resources.public_notif_section_explainer
import com.vitorpamplona.amethyst.commons.resources.relay_count_meter
import com.vitorpamplona.amethyst.commons.resources.relay_fit_anyone_reads
import com.vitorpamplona.amethyst.commons.resources.relay_fit_no_search
import com.vitorpamplona.amethyst.commons.resources.relay_fit_only_you_read
import com.vitorpamplona.amethyst.commons.resources.relay_fit_search_works
import com.vitorpamplona.amethyst.commons.resources.relay_flow_anyone
import com.vitorpamplona.amethyst.commons.resources.relay_flow_followers
import com.vitorpamplona.amethyst.commons.resources.relay_flow_only_you
import com.vitorpamplona.amethyst.commons.resources.relay_role_blocked_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_broadcast_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_dm_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_favorite_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_grasp_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_inbox_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_indexer_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_keypackage_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_local_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_not_published
import com.vitorpamplona.amethyst.commons.resources.relay_role_outbox_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_private_home_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_proxy_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_search_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_role_trusted_gloss
import com.vitorpamplona.amethyst.commons.resources.relay_suggestion_add
import com.vitorpamplona.amethyst.commons.resources.restricted_writes
import com.vitorpamplona.amethyst.commons.resources.search_section
import com.vitorpamplona.amethyst.commons.resources.trusted_section
import com.vitorpamplona.amethyst.commons.ui.components.visual.CountMeter
import com.vitorpamplona.amethyst.commons.ui.components.visual.ExplainButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isLocalHost
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import org.jetbrains.compose.resources.StringResource

/**
 * What a relay list is for. One glyph per role, the same everywhere a relay list is named (relay
 * settings, a user's relays, event sync, backups), plus the short gloss that replaces the section
 * paragraphs. [recommended] is the size range the protocol advises (shown as a count meter);
 * [explainer] is the longer text kept behind an (i) when it says something the visuals can't.
 */
enum class RelayRole(
    val symbol: MaterialSymbol,
    val title: StringResource,
    val gloss: StringResource,
    val recommended: IntRange? = null,
    val explainer: StringResource? = null,
) {
    OUTBOX(MaterialSymbols.Outbox, Res.string.public_home_section, Res.string.relay_role_outbox_gloss, 1..3),
    INBOX(MaterialSymbols.MoveToInbox, Res.string.public_notif_section, Res.string.relay_role_inbox_gloss, 1..3, Res.string.public_notif_section_explainer),
    DM_INBOX(MaterialSymbols.MailLock, Res.string.private_inbox_section, Res.string.relay_role_dm_gloss, 1..3),
    KEY_PACKAGES(MaterialSymbols.VpnKey, Res.string.keypackage_section, Res.string.relay_role_keypackage_gloss, 1..3, Res.string.keypackage_section_explainer),
    PRIVATE_HOME(MaterialSymbols.VisibilityLock, Res.string.private_outbox_section, Res.string.relay_role_private_home_gloss, 1..3),
    PROXY(MaterialSymbols.AltRoute, Res.string.proxy_section, Res.string.relay_role_proxy_gloss, explainer = Res.string.proxy_section_explainer),
    BROADCAST(MaterialSymbols.CellTower, Res.string.broadcast_section, Res.string.relay_role_broadcast_gloss, explainer = Res.string.broadcast_section_explainer),
    INDEXER(MaterialSymbols.TravelExplore, Res.string.indexer_section, Res.string.relay_role_indexer_gloss),
    SEARCH(MaterialSymbols.Search, Res.string.search_section, Res.string.relay_role_search_gloss, 1..3),
    GRASP(MaterialSymbols.Commit, Res.string.grasp_section, Res.string.relay_role_grasp_gloss, explainer = Res.string.grasp_section_explainer),
    LOCAL(MaterialSymbols.Lan, Res.string.local_section, Res.string.relay_role_local_gloss),
    TRUSTED(MaterialSymbols.Handshake, Res.string.trusted_section, Res.string.relay_role_trusted_gloss),
    FAVORITE(MaterialSymbols.Star, Res.string.favorite_section, Res.string.relay_role_favorite_gloss),
    BLOCKED(MaterialSymbols.Block, Res.string.blocked_section, Res.string.relay_role_blocked_gloss),
    CONNECTED(MaterialSymbols.SettingsEthernet, Res.string.connected_section, Res.string.connected_section_description),
    ;

    /** Relays a new user can add with one tap, best first. Empty when there is no default. */
    fun suggestions(): List<NormalizedRelayUrl> =
        when (this) {
            OUTBOX, INBOX -> DefaultNIP65RelaySet.toList()
            DM_INBOX -> listOf(Constants.auth, INBOX_NOSTR_WINE, Constants.oxchat)
            SEARCH -> DefaultSearchRelayList.toList()
            GRASP -> DEFAULT_GRASP_RELAYS.toList()
            else -> emptyList()
        }
}

private val INBOX_NOSTR_WINE = RelayUrlNormalizer.normalize("wss://inbox.nostr.wine")

/** The role's accent: outbox, inbox and DM inbox keep the colours event sync already gives them. */
@Composable
fun RelayRole.color(): Color =
    when (this) {
        RelayRole.OUTBOX -> MaterialTheme.colorScheme.primary
        RelayRole.INBOX -> MaterialTheme.colorScheme.secondary
        RelayRole.DM_INBOX -> MaterialTheme.colorScheme.tertiary
        RelayRole.BLOCKED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/** The role glyph on a soft tile of its colour: the start of every relay section header. */
@Composable
fun RelayRoleTile(
    role: RelayRole,
    modifier: Modifier = Modifier,
) {
    val color = role.color()
    Box(
        modifier =
            modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol = role.symbol, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
    }
}

/**
 * A relay section header: [role glyph] title, a ≤6-word gloss, the "2 / 1–3" meter when the role has a
 * recommended size, the (i) when the role keeps its longer text, and an [action] (a reset button).
 */
@Composable
fun RelaySectionHeader(
    role: RelayRole,
    count: Int?,
    modifier: Modifier = Modifier,
    gloss: StringResource = role.gloss,
    showExplainer: Boolean = true,
    action: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RelayRoleTile(role)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringRes(role.title),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringRes(gloss),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val range = role.recommended
                if (range != null && count != null) {
                    CountMeter(
                        count = count,
                        min = range.first,
                        max = range.last,
                        contentDescription = stringRes(Res.string.relay_count_meter, count, range.first, range.last),
                    )
                }
            }
            if (role == RelayRole.LOCAL) {
                TonedPill(
                    symbol = MaterialSymbols.Unpublished,
                    label = stringRes(Res.string.relay_role_not_published),
                    tone = VisualTone.NEUTRAL,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (showExplainer) role.explainer?.let { ExplainButton(title = stringRes(role.title), text = stringRes(it)) }
        action?.invoke()
    }
}

/**
 * Who uses which relays, drawn: you → outbox → followers; anyone → inbox → you; anyone → DM inbox →
 * only you; you → private home → only you. It replaces the paragraphs that each said one of these.
 */
@Composable
fun RelayRoutingDiagram(modifier: Modifier = Modifier) {
    val you = stringRes(Res.string.bottom_bar_category_you)
    val anyone = stringRes(Res.string.relay_flow_anyone)
    val onlyYou = stringRes(Res.string.relay_flow_only_you)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoutingLane(MaterialSymbols.Person, you, RelayRole.OUTBOX, stringRes(Res.string.event_sync_outbox_relays), MaterialSymbols.Groups, stringRes(Res.string.relay_flow_followers))
        RoutingLane(MaterialSymbols.Public, anyone, RelayRole.INBOX, stringRes(Res.string.event_sync_inbox_relays), MaterialSymbols.Person, you)
        RoutingLane(MaterialSymbols.Public, anyone, RelayRole.DM_INBOX, stringRes(Res.string.event_sync_dm_relays), MaterialSymbols.Lock, onlyYou)
        RoutingLane(MaterialSymbols.Person, you, RelayRole.PRIVATE_HOME, stringRes(Res.string.kind_card_private_pill), MaterialSymbols.VisibilityLock, onlyYou)
    }
}

/**
 * One lane of a routing picture: what flows from [fromSymbol], through the relays of [role]
 * (a chip in the role's colour), to [toSymbol]. Without a destination the lane ends at the chip.
 */
@Composable
fun RoutingLane(
    fromSymbol: MaterialSymbol,
    fromLabel: String,
    role: RelayRole,
    roleLabel: String,
    toSymbol: MaterialSymbol? = null,
    toLabel: String? = null,
) {
    val color = role.color()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoutingEnd(fromSymbol, fromLabel)
        RoutingArrow(color, Modifier.weight(1f))
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(color.copy(alpha = 0.14f))
                    .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(symbol = role.symbol, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Text(roleLabel, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
        }
        if (toSymbol != null && toLabel != null) {
            RoutingArrow(color, Modifier.weight(1f))
            RoutingEnd(toSymbol, toLabel)
        } else {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun RoutingEnd(
    symbol: MaterialSymbol,
    label: String,
) {
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RoutingArrow(
    color: Color,
    modifier: Modifier,
) {
    Row(modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(2.dp).background(color.copy(alpha = 0.5f)))
        Icon(symbol = MaterialSymbols.ChevronRight, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
    }
}

/** True once the relay answered its NIP-11 document (an unanswered one is all nulls). */
private fun Nip11RelayInformation.isLoaded(): Boolean = supported_nips != null || limitation != null || name != null

/**
 * Whether this relay fits the [role] it was put in, read from the NIP-11 document the row already
 * loads: a search relay that speaks NIP-50, a DM inbox or private home that only lets you download,
 * an inbox that lets strangers write. Replaces the "make sure…" advice under each section. Also shows
 * the relay's gates (login, payment, restricted writes, proof of work) as glyphs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelayFitnessChips(
    relay: NormalizedRelayUrl,
    info: Nip11RelayInformation,
    role: RelayRole?,
    showsPaid: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!info.isLoaded()) return
    val lim = info.limitation
    val auth = lim?.auth_required == true
    val paid = lim?.payment_required == true
    val restricted = lim?.restricted_writes == true
    val pow = (lim?.min_pow_difficulty ?: 0) > 0

    val chips = mutableListOf<@Composable () -> Unit>()
    var authCovered = false
    var paidCovered = false
    var restrictedCovered = false

    when (role) {
        RelayRole.SEARCH -> {
            if (info.supported_nips?.any { it == "50" } == true) {
                chips += { TonedPill(MaterialSymbols.Search, stringRes(Res.string.relay_fit_search_works), VisualTone.GOOD) }
            } else {
                chips += { TonedPill(MaterialSymbols.Search, stringRes(Res.string.relay_fit_no_search), VisualTone.WARN, struck = true) }
            }
        }

        RelayRole.DM_INBOX, RelayRole.PRIVATE_HOME -> {
            authCovered = true
            if (auth || relay.isLocalHost()) {
                chips += { TonedPill(MaterialSymbols.VisibilityLock, stringRes(Res.string.relay_fit_only_you_read), VisualTone.GOOD) }
            } else {
                chips += { TonedPill(MaterialSymbols.Public, stringRes(Res.string.relay_fit_anyone_reads), VisualTone.WARN) }
            }
            if (role == RelayRole.DM_INBOX) {
                // Strangers must be able to drop a message here.
                paidCovered = true
                restrictedCovered = true
                if (paid) chips += { TonedPill(MaterialSymbols.Paid, stringRes(Res.string.payment_required), VisualTone.WARN) }
                if (restricted) chips += { TonedPill(MaterialSymbols.EditOff, stringRes(Res.string.restricted_writes), VisualTone.WARN) }
            }
        }

        RelayRole.INBOX, RelayRole.OUTBOX -> {
            // An inbox that gates writers only hears from payers or known users; an outbox that
            // charges to post only takes your notes if you pay.
            paidCovered = true
            restrictedCovered = true
            if (paid) chips += { TonedPill(MaterialSymbols.Paid, stringRes(Res.string.payment_required), VisualTone.WARN) }
            if (restricted && role == RelayRole.INBOX) chips += { TonedPill(MaterialSymbols.EditOff, stringRes(Res.string.restricted_writes), VisualTone.WARN) }
        }

        RelayRole.KEY_PACKAGES -> {
            // Others must read your key packages without logging in as you.
            authCovered = true
            if (auth) chips += { TonedPill(MaterialSymbols.Key, stringRes(Res.string.auth_required), VisualTone.WARN) }
        }

        else -> {}
    }

    val authDesc = stringRes(Res.string.auth_required)
    val paidDesc = stringRes(Res.string.payment_required)
    val restrictedDesc = stringRes(Res.string.restricted_writes)
    val powDesc = stringRes(Res.string.minimum_pow)
    if (auth && !authCovered) chips += { TonedPill(MaterialSymbols.Key, null, VisualTone.NEUTRAL, contentDescription = authDesc) }
    if (paid && !paidCovered && !showsPaid) chips += { TonedPill(MaterialSymbols.Paid, null, VisualTone.NEUTRAL, contentDescription = paidDesc) }
    if (restricted && !restrictedCovered) chips += { TonedPill(MaterialSymbols.EditOff, null, VisualTone.NEUTRAL, contentDescription = restrictedDesc) }
    if (pow) chips += { TonedPill(MaterialSymbols.Manufacturing, null, VisualTone.NEUTRAL, contentDescription = powDesc) }

    if (chips.isEmpty()) return
    FlowRow(
        modifier = modifier.padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        chips.forEach { it() }
    }
}

/**
 * The relays a role suggests, as tappable chips (favicon, name, a Paid mark when the relay charges);
 * the ones already in the list are left out. Replaces the "Good options are:" lists.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelaySuggestionChips(
    suggestions: List<NormalizedRelayUrl>,
    alreadyIn: Set<NormalizedRelayUrl>,
    onAdd: (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = suggestions.filter { it !in alreadyIn }
    if (shown.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEach { relay -> RelaySuggestionChip(relay, onAdd) }
    }
}

@Composable
private fun RelaySuggestionChip(
    relay: NormalizedRelayUrl,
    onAdd: (NormalizedRelayUrl) -> Unit,
) {
    val info by loadRelayInfo(relay)
    val displaySettings = LocalDisplaySettings.current
    val addLabel = stringRes(Res.string.relay_suggestion_add, relay.displayUrl())
    Row(
        modifier =
            Modifier
                .widthIn(max = 260.dp)
                .clip(CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable(onClickLabel = addLabel) { onAdd(relay) }
                .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RenderRelayIcon(
            displayUrl = info.id ?: relay.displayUrl(),
            iconUrl = info.icon,
            loadProfilePicture = displaySettings.showProfilePictures,
            loadRobohash = displaySettings.loadRobohash,
            pingInMs = 0,
            iconModifier = Modifier.size(22.dp).clip(CircleShape),
        )
        Text(
            text = relay.displayUrl(),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (info.limitation?.payment_required == true) {
            Icon(symbol = MaterialSymbols.Paid, contentDescription = stringRes(Res.string.payment_required), tint = MaterialTheme.colorScheme.warningColor, modifier = Modifier.size(16.dp))
        }
        Icon(symbol = MaterialSymbols.Add, contentDescription = null, tint = MaterialTheme.colorScheme.placeholderText, modifier = Modifier.size(16.dp))
    }
}

/**
 * The top of an "edit this relay list" dialog: the role header with its meter, the role's suggestions
 * as one-tap chips (minus the ones already added) and an optional [action] (a reset button).
 */
@Composable
fun RelayRoleIntroCard(
    role: RelayRole,
    current: List<BasicRelaySetupInfo>,
    onAdd: (NormalizedRelayUrl) -> Unit,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Card(modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RelaySectionHeader(role, current.size)
            RelaySuggestionChips(
                suggestions = role.suggestions(),
                alreadyIn = current.mapTo(HashSet()) { it.relay },
                onAdd = onAdd,
            )
            action?.invoke()
        }
    }
}
