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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.settings.RelayEdit
import com.vitorpamplona.amethyst.commons.relays.settings.RelayEditKind
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJobGroup
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJobStatus
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_catalog_section_explainer
import com.vitorpamplona.amethyst.commons.resources.blocked_section_explainer
import com.vitorpamplona.amethyst.commons.resources.broadcast_section_explainer
import com.vitorpamplona.amethyst.commons.resources.grasp_section
import com.vitorpamplona.amethyst.commons.resources.grasp_section_explainer
import com.vitorpamplona.amethyst.commons.resources.local_section_device_or_lan_explainer
import com.vitorpamplona.amethyst.commons.resources.proxy_section_explainer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_search
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_trusted
import com.vitorpamplona.amethyst.commons.resources.relay_defaults_applied
import com.vitorpamplona.amethyst.commons.resources.relay_job_app_catalog
import com.vitorpamplona.amethyst.commons.resources.relay_job_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_job_dm_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_job_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_job_grasp
import com.vitorpamplona.amethyst.commons.resources.relay_job_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_job_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_job_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_job_local
import com.vitorpamplona.amethyst.commons.resources.relay_job_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_job_private_home
import com.vitorpamplona.amethyst.commons.resources.relay_settings_attention
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_look
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_private
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_reach
import com.vitorpamplona.amethyst.commons.resources.relay_settings_group_special
import com.vitorpamplona.amethyst.commons.resources.relay_settings_more_than_needed
import com.vitorpamplona.amethyst.commons.resources.relay_settings_no_relays
import com.vitorpamplona.amethyst.commons.resources.relay_settings_off
import com.vitorpamplona.amethyst.commons.resources.relay_settings_optional
import com.vitorpamplona.amethyst.commons.resources.relay_settings_relay_count
import com.vitorpamplona.amethyst.commons.resources.relay_settings_room_for
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_added
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_moved
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_removed
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_replaced
import com.vitorpamplona.amethyst.commons.resources.relay_settings_snack_unblocked
import com.vitorpamplona.amethyst.commons.resources.relay_settings_status_working
import com.vitorpamplona.amethyst.commons.resources.relay_settings_using_defaults
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.shortRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.subtitleRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import org.jetbrains.compose.resources.StringResource

/*
 * The words of the relay settings. A job is named for what it does for the user; the name Nostr
 * apps give the list ([RelayJob.nostrNameRes]) comes second, for people who know it.
 */

internal fun RelayJob.nameRes(): StringResource =
    when (this) {
        RelayJob.OUTBOX -> Res.string.relay_job_outbox
        RelayJob.INBOX -> Res.string.relay_job_inbox
        RelayJob.DM_INBOX -> Res.string.relay_job_dm_inbox
        RelayJob.KEY_PACKAGE -> Res.string.relay_job_key_package
        RelayJob.INDEXER -> Res.string.relay_job_indexer
        RelayJob.SEARCH -> Res.string.relay_checkup_role_short_search
        RelayJob.PRIVATE_HOME -> Res.string.relay_job_private_home
        RelayJob.LOCAL -> Res.string.relay_job_local
        RelayJob.FAVORITE -> Res.string.relay_job_favorite
        RelayJob.BROADCAST -> Res.string.relay_checkup_role_short_broadcast
        RelayJob.PROXY -> Res.string.relay_checkup_role_short_proxy
        RelayJob.TRUSTED -> Res.string.relay_checkup_role_short_trusted
        RelayJob.GRASP -> Res.string.relay_job_grasp
        RelayJob.APP_CATALOG -> Res.string.relay_job_app_catalog
        RelayJob.BLOCKED -> Res.string.relay_job_blocked
    }

/** What other Nostr apps call the list, or null when [nameRes] already says it. */
internal fun RelayJob.nostrNameRes(): StringResource? =
    when (this) {
        RelayJob.GRASP -> Res.string.grasp_section
        RelayJob.SEARCH, RelayJob.BROADCAST, RelayJob.PROXY, RelayJob.TRUSTED, RelayJob.APP_CATALOG, RelayJob.BLOCKED -> null
        else -> role?.shortRes()
    }

internal fun RelayJob.explanationRes(): StringResource =
    when (this) {
        RelayJob.GRASP -> Res.string.grasp_section_explainer

        RelayJob.APP_CATALOG -> Res.string.app_catalog_section_explainer

        RelayJob.BLOCKED -> Res.string.blocked_section_explainer

        // What the short line leaves out: only these relays are used, every post goes there, never published.
        RelayJob.PROXY -> Res.string.proxy_section_explainer

        RelayJob.BROADCAST -> Res.string.broadcast_section_explainer

        RelayJob.LOCAL -> Res.string.local_section_device_or_lan_explainer

        else -> (role ?: RelayRole.OUTBOX).subtitleRes()
    }

internal fun RelayJobGroup.titleRes(): StringResource =
    when (this) {
        RelayJobGroup.REACH -> Res.string.relay_settings_group_reach
        RelayJobGroup.LOOK -> Res.string.relay_settings_group_look
        RelayJobGroup.PRIVATE -> Res.string.relay_settings_group_private
        RelayJobGroup.SPECIAL -> Res.string.relay_settings_group_special
    }

@Composable
internal fun RelayJobStatus.text(): String =
    when (this) {
        is RelayJobStatus.Problems -> verdict?.let { "$count · " + stringRes(it.labelRes()) } ?: pluralStringRes(Res.plurals.relay_settings_attention, count, count)
        RelayJobStatus.Missing -> stringRes(Res.string.relay_settings_no_relays)
        RelayJobStatus.Defaults -> stringRes(Res.string.relay_settings_using_defaults)
        is RelayJobStatus.RoomFor -> pluralStringRes(Res.plurals.relay_settings_room_for, more, more)
        is RelayJobStatus.MoreThanNeeded -> pluralStringRes(Res.plurals.relay_settings_more_than_needed, count, count, enough)
        RelayJobStatus.Working -> stringRes(Res.string.relay_settings_status_working)
        is RelayJobStatus.Count -> pluralStringRes(Res.plurals.relay_settings_relay_count, count, count)
        RelayJobStatus.Optional -> stringRes(Res.string.relay_settings_optional)
        RelayJobStatus.Off -> stringRes(Res.string.relay_settings_off)
    }

@Composable
internal fun RelayJobStatus.color(): Color =
    when (this) {
        is RelayJobStatus.Problems -> (verdict?.status ?: CheckStatus.BAD).color()
        RelayJobStatus.Missing -> CheckStatus.BAD.color()
        RelayJobStatus.Working -> CheckStatus.GOOD.color()
        else -> MaterialTheme.colorScheme.grayText
    }

/** The address, cut so a long one can't fill the screen with its message. */
private fun NormalizedRelayUrl.shortName() = displayUrl().let { if (it.length > MAX_NAME) it.take(MAX_NAME) + "\u2026" else it }

private const val MAX_NAME = 48

/** What the message after [RelayEdit] says. */
internal suspend fun RelayEdit.message(): String {
    val name = relay?.shortName().orEmpty()
    return when (kind) {
        RelayEditKind.ADDED -> loadStringRes(Res.string.relay_settings_snack_added, name)
        RelayEditKind.REMOVED -> loadStringRes(Res.string.relay_settings_snack_removed, name)
        RelayEditKind.REPLACED -> loadStringRes(Res.string.relay_settings_snack_replaced, name, replacement?.shortName().orEmpty())
        RelayEditKind.MOVED -> loadStringRes(Res.string.relay_settings_snack_moved)
        RelayEditKind.DEFAULTS -> loadStringRes(Res.string.relay_defaults_applied)
        RelayEditKind.BLOCKED -> loadStringRes(Res.string.relay_settings_snack_blocked, name)
        RelayEditKind.UNBLOCKED -> loadStringRes(Res.string.relay_settings_snack_unblocked, name)
    }
}
