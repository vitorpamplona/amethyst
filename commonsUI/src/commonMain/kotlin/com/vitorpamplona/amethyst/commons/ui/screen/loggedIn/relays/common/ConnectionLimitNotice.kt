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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.ConnectionLimit
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_note
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_step_fingerprinting
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_step_lion
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_step_options
import com.vitorpamplona.amethyst.commons.resources.connection_limit_brave_title
import com.vitorpamplona.amethyst.commons.resources.connection_limit_browser_title
import com.vitorpamplona.amethyst.commons.resources.connection_limit_effect
import com.vitorpamplona.amethyst.commons.resources.connection_limit_firefox_step_open
import com.vitorpamplona.amethyst.commons.resources.connection_limit_firefox_step_raise
import com.vitorpamplona.amethyst.commons.resources.connection_limit_firefox_step_reload
import com.vitorpamplona.amethyst.commons.resources.connection_limit_how_to_fix
import com.vitorpamplona.amethyst.commons.resources.connection_limit_other_fix
import com.vitorpamplona.amethyst.commons.resources.connection_limit_waiting
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.copy_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.relay_settings_connected_count
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.layouts.FeedContentMaxWidth
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import kotlinx.coroutines.launch

/** From this many connections on, a limit costs readers too little to interrupt them: only the relay screens say it. */
private const val BANNER_BELOW_LIMIT = 100

private const val FIREFOX_CONFIG_PAGE = "about:config"
private const val FIREFOX_SETTING = "network.websocket.max-connections"

/** The width, at the normal text size, from which the banner has a button beside its words. */
private val RoomForButton = 480.dp

/** Of the badge and of the steps' numbers below it, so the words of both start on one line. */
private val MarkWidth = 40.dp

/**
 * Says over the app's screens that the browser allows too few relay connections, until the user
 * closes it. The way to lift the limit opens in place and not in a dialog: it is followed in the
 * browser's own panels, with the steps still in view. Emits nothing where there never was such a
 * limit, which is everywhere but in a browser. The screens below it take [belowConnectionLimitBanner].
 */
@Composable
fun ConnectionLimitBanner(host: AccountViewModelHost) {
    val limit = bannerLimit(host)
    // What it said, for as long as it takes to leave.
    var said by remember { mutableStateOf(limit) }
    if (limit != null && limit != said) said = limit
    val saying = said ?: return
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = limit != null
    AnimatedVisibility(visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        ConnectionLimitBanner(saying, host::dismissConnectionLimitNotice)
    }
}

@Composable
internal fun ConnectionLimitBanner(
    limit: ConnectionLimit,
    onDismiss: () -> Unit,
    startsOpen: Boolean = false,
) {
    var isOpen by rememberSaveable { mutableStateOf(startsOpen) }
    val hasSteps = limit.cause != ConnectionLimit.Cause.BROWSER
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val offersSteps = hasSteps && !isOpen
        // On a phone, in a long language or with large text a button would leave the words no room.
        val hasRoomForButton = maxWidth >= RoomForButton * LocalDensity.current.fontScale
        Column(
            Modifier
                .widthIn(max = FeedContentMaxWidth)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(if (offersSteps) Modifier.clickable(role = Role.Button) { isOpen = true } else Modifier)
                .animateContentSize(),
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LimitBadge(limit.cause)
                LimitTitle(
                    limit.cause,
                    Modifier.weight(1f).padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    link = if (offersSteps && !hasRoomForButton) stringRes(Res.string.connection_limit_how_to_fix) else null,
                )
                if (offersSteps && hasRoomForButton) {
                    FilledTonalButton(onClick = { isOpen = true }) { Text(stringRes(Res.string.connection_limit_how_to_fix)) }
                }
                IconButton(onClick = onDismiss) {
                    Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.dismiss), modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.grayText)
                }
            }
            if (hasSteps && isOpen) {
                // A low window keeps room for the screen below.
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
                    FixSteps(limit.cause)
                }
            }
        }
    }
}

/**
 * Takes back the top inset [ConnectionLimitBanner] already leaves, so a screen's top bar doesn't
 * leave it again below the banner. Changes nothing where nothing limits the connections.
 */
@Composable
fun Modifier.belowConnectionLimitBanner(host: AccountViewModelHost): Modifier {
    val limit = host.connectionLimit.collectAsStateWithLifecycle()
    val isLimited by remember(limit) { derivedStateOf { limit.value != null } }
    if (!isLimited) return this
    // Stays on, with nothing to consume, once the banner is closed: a changed value reaches the
    // screens' insets, where a removed modifier may not (see AppShellLayout's own consumption).
    val covered = if (bannerLimit(host) != null) WindowInsets.safeDrawing.only(WindowInsetsSides.Top) else WindowInsets(0, 0, 0, 0)
    return consumeWindowInsets(covered)
}

/** The limit the banner is about, if it shows. Without the waiting count, which it doesn't say and changes often. */
@Composable
private fun bannerLimit(host: AccountViewModelHost): ConnectionLimit? {
    val limit = host.connectionLimit.collectAsStateWithLifecycle()
    val dismissed = host.connectionLimitNoticeDismissed.collectAsStateWithLifecycle()
    val shown by remember(limit, dismissed) {
        derivedStateOf { limit.value?.takeIf { it.limit < BANNER_BELOW_LIMIT && !dismissed.value }?.copy(waiting = 0) }
    }
    return shown
}

/** The same on the relay screens, for as long as the limit lasts, with how many relays it holds back now. */
@Composable
fun ConnectionLimitCard(
    limit: ConnectionLimit?,
    modifier: Modifier = Modifier,
) {
    if (limit == null) return
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(28.dp))
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LimitBadge(limit.cause)
            LimitTitle(limit.cause, Modifier.weight(1f))
        }
        if (limit.waiting > 0) {
            Spacer(Modifier.height(16.dp))
            LimitMeter(limit)
        }
        if (limit.cause != ConnectionLimit.Cause.BROWSER) {
            Spacer(Modifier.height(20.dp))
            FixSteps(limit.cause)
        }
    }
}

@Composable
private fun LimitBadge(cause: ConnectionLimit.Cause) {
    Box(Modifier.size(MarkWidth).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            if (cause == ConnectionLimit.Cause.BRAVE_SHIELDS) MaterialSymbols.Shield else MaterialSymbols.Language,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** What happens, and what it costs the reader. Where no setting lifts the limit, what does instead. */
@Composable
private fun LimitTitle(
    cause: ConnectionLimit.Cause,
    modifier: Modifier = Modifier,
    link: String? = null,
) {
    val title = if (cause == ConnectionLimit.Cause.BRAVE_SHIELDS) Res.string.connection_limit_brave_title else Res.string.connection_limit_browser_title
    val line = if (cause == ConnectionLimit.Cause.BROWSER) Res.string.connection_limit_other_fix else Res.string.connection_limit_effect
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringRes(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        val linkStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        val text = stringRes(line)
        Text(
            buildAnnotatedString {
                append(text)
                if (link != null) {
                    append(' ')
                    withStyle(linkStyle) { append(link) }
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
        )
    }
}

@Composable
private fun LimitMeter(limit: ConnectionLimit) {
    val wanted = limit.limit + limit.waiting
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(pluralStringRes(Res.plurals.relay_settings_connected_count, wanted, limit.limit, wanted), style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(
            progress = { limit.limit.toFloat() / wanted },
            modifier = Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {},
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            drawStopIndicator = {},
        )
        Text(
            pluralStringRes(Res.plurals.connection_limit_waiting, limit.waiting, limit.waiting),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
        )
    }
}

/** How to lift the limit. The labels are the ones the browser shows, in its own translation. */
@Composable
private fun FixSteps(cause: ConnectionLimit.Cause) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (cause) {
            // Brave reloads the page itself once the switch is off.
            ConnectionLimit.Cause.BRAVE_SHIELDS -> {
                FixStep(1, stringRes(Res.string.connection_limit_brave_step_lion))
                FixStep(2, stringRes(Res.string.connection_limit_brave_step_options))
                FixStep(3, stringRes(Res.string.connection_limit_brave_step_fingerprinting))
                Text(
                    stringRes(Res.string.connection_limit_brave_note),
                    modifier = Modifier.padding(start = MarkWidth + 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }

            // A page may not link to about:config, so it is there to copy.
            ConnectionLimit.Cause.FIREFOX_SETTING -> {
                FixStep(1, stringRes(Res.string.connection_limit_firefox_step_open), FIREFOX_CONFIG_PAGE)
                FixStep(2, stringRes(Res.string.connection_limit_firefox_step_raise), FIREFOX_SETTING)
                FixStep(3, stringRes(Res.string.connection_limit_firefox_step_reload))
            }

            ConnectionLimit.Cause.BROWSER -> {}
        }
    }
}

@Composable
private fun FixStep(
    number: Int,
    text: String,
    toCopy: String? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(MarkWidth), contentAlignment = Alignment.Center) {
            Box(
                Modifier.sizeIn(minWidth = 24.dp, minHeight = 24.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(number.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (toCopy != null) CopyValue(toCopy)
        }
    }
}

@Composable
private fun CopyValue(value: String) {
    val clipboard = LocalClipboard.current
    val notice = rememberShortNotice()
    val scope = rememberCoroutineScope()
    Row(
        Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        IconButton(
            onClick = {
                scope.launch {
                    clipboard.setText(value)
                    notice.show(loadStringRes(Res.string.copied_to_clipboard))
                }
            },
        ) {
            Icon(MaterialSymbols.ContentCopy, contentDescription = stringRes(Res.string.copy_to_clipboard), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.grayText)
        }
    }
}

@Preview
@Composable
fun ConnectionLimitBannerPreview() {
    ThemeComparisonColumn {
        Column {
            ConnectionLimitBanner(ConnectionLimit(30, 0, ConnectionLimit.Cause.BRAVE_SHIELDS), onDismiss = {})
            ConnectionLimitBanner(ConnectionLimit(30, 0, ConnectionLimit.Cause.BRAVE_SHIELDS), onDismiss = {}, startsOpen = true)
        }
    }
}

@Preview
@Composable
fun ConnectionLimitCardPreview() {
    ThemeComparisonColumn {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionLimit.Cause.entries.forEach { ConnectionLimitCard(ConnectionLimit(200, 12, it)) }
        }
    }
}
