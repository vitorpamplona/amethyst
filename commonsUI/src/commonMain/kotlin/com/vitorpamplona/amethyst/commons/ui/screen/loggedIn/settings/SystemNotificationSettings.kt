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

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_preview
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_preview_description
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * The switch for the system's notifications and the one for what they show, on an app that posts
 * them itself while it runs. [blocked] tells how to undo a refusal.
 */
@Composable
fun SystemNotificationSettings(
    settings: NotificationSettings,
    dispatcher: NotificationDispatcher,
    title: StringResource,
    description: StringResource,
    blocked: StringResource,
) {
    val enabled by settings.enabled.collectAsState()
    val preview by settings.previewInToast.collectAsState()
    val permission by dispatcher.permission.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { dispatcher.refreshPermission() }

    SettingsRow(title, description) {
        Switch(
            checked = enabled,
            onCheckedChange = { on ->
                settings.setEnabled(on)
                if (on) scope.launch { dispatcher.requestPermission() }
            },
        )
    }

    if (enabled && permission == PermissionState.Denied) {
        Text(
            stringRes(blocked),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    SettingsRow(Res.string.desktop_notifications_preview, Res.string.desktop_notifications_preview_description) {
        Switch(checked = preview, enabled = enabled, onCheckedChange = settings::setPreviewInToast)
    }
}
