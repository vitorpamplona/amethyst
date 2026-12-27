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
package com.vitorpamplona.amethyst.ios.notifications

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_denied
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_preview
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_preview_description
import com.vitorpamplona.amethyst.commons.resources.ios_notifications_description
import com.vitorpamplona.amethyst.commons.resources.notification_settings
import com.vitorpamplona.amethyst.commons.resources.notification_settings_section_delivery
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSwitchTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch

/** The notification settings' delivery section on iOS: the switch, which asks for permission as it goes on, and the preview. */
@Composable
internal fun IosNotificationDeliverySettings(notifications: IosSocialNotifications) {
    val enabled by notifications.settings.enabled.collectAsState()
    val preview by notifications.settings.previewInToast.collectAsState()
    val permission by notifications.dispatcher.permission.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { notifications.dispatcher.refreshPermission() }

    SettingsSection(Res.string.notification_settings_section_delivery) {
        SettingsSwitchTile(
            icon = MaterialSymbols.Notifications,
            title = Res.string.notification_settings,
            description = Res.string.ios_notifications_description,
            checked = enabled,
            onCheckedChange = { on ->
                notifications.settings.setEnabled(on)
                if (on) scope.launch { notifications.dispatcher.requestPermission() }
            },
        )
        if (enabled) {
            if (permission == PermissionState.Denied) {
                Text(
                    stringRes(Res.string.desktop_notifications_denied),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            SettingsDivider()
            SettingsSwitchTile(
                icon = MaterialSymbols.Forum,
                title = Res.string.desktop_notifications_preview,
                description = Res.string.desktop_notifications_preview_description,
                checked = preview,
                onCheckedChange = notifications.settings::setPreviewInToast,
            )
        }
    }
}
