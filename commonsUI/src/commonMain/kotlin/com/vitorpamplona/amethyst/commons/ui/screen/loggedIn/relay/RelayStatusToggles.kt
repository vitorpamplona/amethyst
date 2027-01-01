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

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserIsFollowingRelay
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserTrustsRelay
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_follow
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_unfollow
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_trusted
import com.vitorpamplona.amethyst.commons.resources.relay_favorite_add
import com.vitorpamplona.amethyst.commons.resources.relay_favorite_remove
import com.vitorpamplona.amethyst.commons.resources.relay_trust_add
import com.vitorpamplona.amethyst.commons.resources.relay_trust_remove
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import org.jetbrains.compose.resources.StringResource

/**
 * The relay's two personal states, as icons that fill when on: a favorite (kind 10012, which is
 * also what the home screen's top filter lists) and a trusted relay (kind 10089, whose Tor rule
 * decides whether the app reaches it through Tor). Together they give the four states a relay
 * can be in for the user.
 */
@Composable
fun RelayStatusToggles(
    relayUrl: NormalizedRelayUrl,
    accountViewModel: AccountViewModel,
) {
    val favorite by observeUserIsFollowingRelay(relayUrl, accountViewModel)
    val trusted by observeUserTrustsRelay(relayUrl, accountViewModel)

    RelayStatusIcons(
        favorite = favorite,
        trusted = trusted,
        onFavoriteChange = { on ->
            when {
                !accountViewModel.isWriteable() -> {
                    accountViewModel.toastManager.toast(
                        Res.string.read_only_user,
                        if (on) Res.string.login_with_a_private_key_to_be_able_to_follow else Res.string.login_with_a_private_key_to_be_able_to_unfollow,
                    )
                }

                on -> {
                    accountViewModel.followRelayFeed(relayUrl)
                }

                else -> {
                    accountViewModel.unfollowRelayFeed(relayUrl)
                }
            }
        },
        onTrustedChange = { on ->
            when {
                !accountViewModel.isWriteable() -> {
                    accountViewModel.toastManager.toast(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events)
                }

                on -> {
                    accountViewModel.trustRelay(relayUrl)
                }

                else -> {
                    accountViewModel.untrustRelay(relayUrl)
                }
            }
        },
    )
}

/** The star and the shield, outlined when off and filled when on: four looks for the four states. */
@Composable
internal fun RelayStatusIcons(
    favorite: Boolean,
    trusted: Boolean,
    onFavoriteChange: (Boolean) -> Unit,
    onTrustedChange: (Boolean) -> Unit,
) {
    Row {
        RelayStatusToggle(
            symbol = MaterialSymbols.Star,
            checked = favorite,
            name = Res.string.relay_checkup_role_short_favorite,
            action = if (favorite) Res.string.relay_favorite_remove else Res.string.relay_favorite_add,
            onCheckedChange = onFavoriteChange,
        )
        RelayStatusToggle(
            symbol = MaterialSymbols.Shield,
            checked = trusted,
            name = Res.string.relay_checkup_role_short_trusted,
            action = if (trusted) Res.string.relay_trust_remove else Res.string.relay_trust_add,
            onCheckedChange = onTrustedChange,
        )
    }
}

/**
 * One toggle. The tooltip says what a click does ([action]); a screen reader hears the list's
 * [name] with the toggle's own on/off, so it never reads "Remove from favorites, on".
 */
@Composable
private fun RelayStatusToggle(
    symbol: MaterialSymbol,
    checked: Boolean,
    name: StringResource,
    action: StringResource,
    onCheckedChange: (Boolean) -> Unit,
) {
    HoverTooltip(stringRes(action)) {
        IconToggleButton(checked = checked, onCheckedChange = onCheckedChange) {
            Icon(
                symbol,
                contentDescription = stringRes(name),
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                filled = checked,
            )
        }
    }
}
