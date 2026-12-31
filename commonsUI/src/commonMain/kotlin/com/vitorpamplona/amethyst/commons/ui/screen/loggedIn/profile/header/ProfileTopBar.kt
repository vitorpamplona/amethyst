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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.resources.search_button
import com.vitorpamplona.amethyst.commons.search.SearchSeed
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.searchRouteFor
import com.vitorpamplona.amethyst.commons.ui.note.ArrowBackIcon
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** Behind the bar's buttons while they float over the banner, which can be any image. */
private val OverBannerContainer = Color.Black.copy(alpha = 0.45f)

/**
 * The profile's bar. Over the banner it is transparent, its buttons dark discs that read on any
 * image. Once the header scrolls under it ([solid]) it fills with the page's color and names
 * whose profile this is, so the tab row pinned below it never shows the header through it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileTopBar(
    baseUser: User,
    solid: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val containerColor by animateColorAsState(
        if (solid) MaterialTheme.colorScheme.background else Color.Transparent,
        label = "ProfileTopBarContainer",
    )

    ShorterTopAppBar(
        title = {
            AnimatedVisibility(visible = solid, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClickableUserPicture(baseUser, 30.dp, accountViewModel)
                    Spacer(Modifier.width(10.dp))
                    UsernameDisplay(baseUser, Modifier.weight(1f, fill = false), accountViewModel = accountViewModel)
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = containerColor,
                scrolledContainerColor = containerColor,
            ),
        navigationIcon = {
            if (nav.canPop()) {
                ProfileBarButton(solid, nav::popBack, Modifier.padding(start = 4.dp)) { tint ->
                    ArrowBackIcon(tint = tint)
                }
            }
        },
        actions = {
            var popupExpanded by remember { mutableStateOf(false) }

            ProfileBarButton(solid, { nav.nav(searchRouteFor(SearchSeed.byAuthor(baseUser.pubkeyHex))) }) { tint ->
                Icon(
                    tint = tint,
                    symbol = MaterialSymbols.Search,
                    contentDescription = stringRes(Res.string.search_button),
                )
            }

            ProfileBarButton(solid, { popupExpanded = true }, Modifier.padding(end = 4.dp)) { tint ->
                Icon(
                    tint = tint,
                    symbol = MaterialSymbols.MoreVert,
                    contentDescription = stringRes(Res.string.more_options),
                )

                UserProfileDropDownMenu(
                    baseUser,
                    popupExpanded,
                    { popupExpanded = false },
                    accountViewModel,
                    nav,
                )
            }
        },
    )
}

@Composable
private fun ProfileBarButton(
    solid: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (tint: Color) -> Unit,
) {
    val container by animateColorAsState(if (solid) Color.Transparent else OverBannerContainer, label = "ProfileBarButton")
    val tint = if (solid) MaterialTheme.colorScheme.onSurface else Color.White

    IconButton(
        onClick = onClick,
        modifier = modifier,
        colors = IconButtonDefaults.iconButtonColors(containerColor = container),
    ) {
        icon(tint)
    }
}
