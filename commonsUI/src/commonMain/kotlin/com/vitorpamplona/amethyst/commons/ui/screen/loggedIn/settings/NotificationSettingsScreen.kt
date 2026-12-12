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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.everyone_notifications_trust_setting_description
import com.vitorpamplona.amethyst.commons.resources.everyone_notifications_trust_setting_title
import com.vitorpamplona.amethyst.commons.resources.notification_settings
import com.vitorpamplona.amethyst.commons.resources.notification_settings_section_display
import com.vitorpamplona.amethyst.commons.resources.notification_tab_everyone
import com.vitorpamplona.amethyst.commons.resources.notification_tab_following
import com.vitorpamplona.amethyst.commons.resources.route_notifications
import com.vitorpamplona.amethyst.commons.resources.show_messages_in_notifications_setting_title
import com.vitorpamplona.amethyst.commons.resources.split_notifications_setting_title
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.NotificationCategorySettings
import com.vitorpamplona.amethyst.commons.ui.platform.NotificationDeliverySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSwitchTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel

@Composable
fun NotificationSettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(id = Res.string.notification_settings), nav) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            NotificationDeliverySettings(accountViewModel)
            DisplaySection(accountViewModel)
            NotificationCategorySettings()
        }
    }
}

@Composable
private fun DisplaySection(accountViewModel: AccountViewModel) {
    val splitByFollows by accountViewModel.account.settings.splitNotificationsEnabled
        .collectAsStateWithLifecycle()
    val showMessages by accountViewModel.account.settings.showMessagesInNotifications
        .collectAsStateWithLifecycle()
    val everyoneUsesTrust by accountViewModel.account.settings.everyoneNotificationsUseTrust
        .collectAsStateWithLifecycle()

    SettingsSection(Res.string.notification_settings_section_display) {
        // The Notifications tab as these switches build it: one tab or two, the glow on Following,
        // the trust shield on Everyone, and messages in the list or not.
        NotificationTabsPreview(splitByFollows, everyoneUsesTrust, showMessages)
        SettingsDivider()
        SettingsSwitchTile(
            icon = MaterialSymbols.Forum,
            title = Res.string.split_notifications_setting_title,
            description = null,
            checked = splitByFollows,
            onCheckedChange = { accountViewModel.account.settings.toggleSplitNotificationsEnabled() },
        )
        // Only with split on: without the Everyone tab the switch has nothing to act on.
        if (splitByFollows) {
            SettingsDivider()
            SettingsSwitchTile(
                icon = MaterialSymbols.Shield,
                title = Res.string.everyone_notifications_trust_setting_title,
                description = Res.string.everyone_notifications_trust_setting_description,
                checked = everyoneUsesTrust,
                onCheckedChange = { accountViewModel.account.settings.changeEveryoneNotificationsUseTrust(it) },
            )
        }
        SettingsDivider()
        SettingsSwitchTile(
            icon = MaterialSymbols.Mail,
            title = Res.string.show_messages_in_notifications_setting_title,
            description = null,
            checked = showMessages,
            onCheckedChange = { accountViewModel.account.settings.toggleShowMessagesInNotifications() },
        )
    }
}

@Composable
private fun NotificationTabsPreview(
    split: Boolean,
    trust: Boolean,
    showMessages: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface),
        ) {
            if (split) {
                MockTab(stringRes(Res.string.notification_tab_following), selected = true, glow = true, shield = false, Modifier.weight(1f))
                MockTab(stringRes(Res.string.notification_tab_everyone), selected = false, glow = false, shield = trust, Modifier.weight(1f))
            } else {
                MockTab(stringRes(Res.string.route_notifications), selected = true, glow = true, shield = false, Modifier.weight(1f))
            }
        }
        val rows =
            buildList {
                add(MaterialSymbols.FavoriteBorder)
                add(MaterialSymbols.Bolt)
                if (showMessages) add(MaterialSymbols.Mail)
                add(MaterialSymbols.Reply)
            }
        rows.forEach { symbol ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    symbol = symbol,
                    contentDescription = null,
                    tint = if (symbol == MaterialSymbols.Mail) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.size(16.dp),
                )
                WireAvatar(16.dp)
                WireLine(modifier = Modifier.weight(1f), height = 5.dp)
            }
        }
    }
}

@Composable
private fun MockTab(
    label: String,
    selected: Boolean,
    glow: Boolean,
    shield: Boolean,
    modifier: Modifier = Modifier,
) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (shield) Icon(symbol = MaterialSymbols.Shield, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
            if (glow) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

@Preview
@Composable
fun NotificationSettingsScreenPreview() {
    ThemeComparisonColumn {
        NotificationSettingsScreen(mockAccountViewModel(), EmptyNav())
    }
}
