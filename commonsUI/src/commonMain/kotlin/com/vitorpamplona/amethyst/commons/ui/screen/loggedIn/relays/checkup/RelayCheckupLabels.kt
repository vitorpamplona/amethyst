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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckupFailure
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.ReplaceableState
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_about
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_events
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_invite_keys
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_notes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_notifications
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_has_private_items
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checked_days_ago
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checked_hours_ago
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checked_just_now
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_checked_minutes_ago
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_index
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_leaky_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_leaky_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_login_to_read
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_missing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_needs_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_no_delete
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_not_delivered
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_offline
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_paid
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_public
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_read_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_read_only_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_slow
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_stale
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_strangers_pay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_explain_trusted_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_no_relays
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_offline
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_failure_signer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_events
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_invite_keys
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_notes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_notifications
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_holds_private_items
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_keeps_since
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_dm_relays
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_follows
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_key_package_relays
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_other
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_profile
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_kind_relay_list
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_does_not_find_you
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_finds_you
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_follows_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_follows_posts
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_leaky
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_leaky_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_leaky_logged_in_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_leaky_logged_in_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_leaky_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_login_to_read
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_missing_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_needs_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_no_delete
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_no_follows_posts
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_no_search
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_not_delivered_dm
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_not_delivered_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_not_delivered_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_old_copy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_outdated
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_paid
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_public
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_refuses_posts
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_refuses_stranger_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_refuses_strangers
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_restricted_read
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_sample
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_slow
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_strangers_pay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_line_trusted_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_events
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_invite_keys
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_lists
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_notes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_notifications
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_missing_private_items
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_older_estimate
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_comparing_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_comparing_events
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_comparing_notes
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_connecting
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_done
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_logging_in
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_reading_anonymously
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_reading_dms_anonymously
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_reading_info
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_searching
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_waiting
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_writing
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_phase_writing_as_stranger
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_auth_required
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_connected
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_offline
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_refused
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_timeout
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_reach_waiting_for_tor
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_good
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_index
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_leaky
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_leaky_dms
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_login_to_read
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_missing_data
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_needs_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_no_delete
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_not_delivered
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_not_tested
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_offline
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_paid
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_public
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_read_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_slow
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_stale
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_strangers_pay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_report_trusted_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_broadcast_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_dm_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_dm_inbox_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_favorite_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_inbox_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_indexer_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_key_package_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_local
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_local_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_outbox_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_private_home
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_private_home_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_proxy_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_search
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_search_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_dm_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_local
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_private_home
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_search
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_short_trusted
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_trusted
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_role_trusted_sub
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_good
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_leaky
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_missing_data
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_needs_login
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_no_delete
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_not_delivered
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_not_tested
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_offline
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_paid
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_partial_index
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_poor_index
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_public
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_read_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_slow
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_stale
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_strangers_pay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_verdict_trusted_only
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_accepted
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_auth_required
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_no_answer
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_not_tested
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_payment_required
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_pow
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_rate_limited
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_rejected
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_restricted
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_write_unreachable
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.goodStatusText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.redColorOnSecondSurface
import com.vitorpamplona.amethyst.commons.ui.theme.warningStatusText
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.utils.TimeUtils
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

/*
 * Every enum of the Checkup's model mapped to the words the screens show. The model holds no
 * user-facing text (plan §4), so this file is the only place the Checkup's wording lives.
 */

internal fun RelayRole.titleRes(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_checkup_role_outbox
        RelayRole.INBOX -> Res.string.relay_checkup_role_inbox
        RelayRole.DM_INBOX -> Res.string.relay_checkup_role_dm_inbox
        RelayRole.KEY_PACKAGE -> Res.string.relay_checkup_role_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_checkup_role_private_home
        RelayRole.INDEXER -> Res.string.relay_checkup_role_indexer
        RelayRole.SEARCH -> Res.string.relay_checkup_role_search
        RelayRole.BROADCAST -> Res.string.relay_checkup_role_broadcast
        RelayRole.PROXY -> Res.string.relay_checkup_role_proxy
        RelayRole.FAVORITE -> Res.string.relay_checkup_role_favorite
        RelayRole.TRUSTED -> Res.string.relay_checkup_role_trusted
        RelayRole.LOCAL -> Res.string.relay_checkup_role_local
    }

internal fun RelayRole.subtitleRes(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_checkup_role_outbox_sub
        RelayRole.INBOX -> Res.string.relay_checkup_role_inbox_sub
        RelayRole.DM_INBOX -> Res.string.relay_checkup_role_dm_inbox_sub
        RelayRole.KEY_PACKAGE -> Res.string.relay_checkup_role_key_package_sub
        RelayRole.PRIVATE_HOME -> Res.string.relay_checkup_role_private_home_sub
        RelayRole.INDEXER -> Res.string.relay_checkup_role_indexer_sub
        RelayRole.SEARCH -> Res.string.relay_checkup_role_search_sub
        RelayRole.BROADCAST -> Res.string.relay_checkup_role_broadcast_sub
        RelayRole.PROXY -> Res.string.relay_checkup_role_proxy_sub
        RelayRole.FAVORITE -> Res.string.relay_checkup_role_favorite_sub
        RelayRole.TRUSTED -> Res.string.relay_checkup_role_trusted_sub
        RelayRole.LOCAL -> Res.string.relay_checkup_role_local_sub
    }

/** The list's icon: the same one on the map, its card, its tile and the Finder's tab. */
internal fun RelayRole.icon(): MaterialSymbol =
    when (this) {
        RelayRole.OUTBOX -> MaterialSymbols.Public
        RelayRole.INBOX -> MaterialSymbols.Notifications
        RelayRole.DM_INBOX -> MaterialSymbols.Mail
        RelayRole.KEY_PACKAGE -> MaterialSymbols.Key
        RelayRole.PRIVATE_HOME -> MaterialSymbols.Lock
        RelayRole.INDEXER -> MaterialSymbols.TravelExplore
        RelayRole.SEARCH -> MaterialSymbols.Search
        RelayRole.BROADCAST -> MaterialSymbols.CellTower
        RelayRole.PROXY -> MaterialSymbols.AltRoute
        RelayRole.FAVORITE -> MaterialSymbols.AutoMirrored.Feed
        RelayRole.TRUSTED -> MaterialSymbols.Shield
        RelayRole.LOCAL -> MaterialSymbols.Storage
    }

/** The role's name in a matrix column or a "Posts · Reach you" line. */
internal fun RelayRole.shortRes(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_checkup_role_short_outbox
        RelayRole.INBOX -> Res.string.relay_checkup_role_short_inbox
        RelayRole.DM_INBOX -> Res.string.relay_checkup_role_short_dm_inbox
        RelayRole.KEY_PACKAGE -> Res.string.relay_checkup_role_short_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_checkup_role_short_private_home
        RelayRole.INDEXER -> Res.string.relay_checkup_role_short_indexer
        RelayRole.SEARCH -> Res.string.relay_checkup_role_short_search
        RelayRole.BROADCAST -> Res.string.relay_checkup_role_short_broadcast
        RelayRole.PROXY -> Res.string.relay_checkup_role_short_proxy
        RelayRole.FAVORITE -> Res.string.relay_checkup_role_short_favorite
        RelayRole.TRUSTED -> Res.string.relay_checkup_role_short_trusted
        RelayRole.LOCAL -> Res.string.relay_checkup_role_short_local
    }

internal fun RelayVerdict.labelRes(): StringResource =
    when (this) {
        RelayVerdict.GOOD -> Res.string.relay_checkup_verdict_good
        RelayVerdict.SLOW -> Res.string.relay_checkup_verdict_slow
        RelayVerdict.MISSING_DATA -> Res.string.relay_checkup_verdict_missing_data
        RelayVerdict.STALE -> Res.string.relay_checkup_verdict_stale
        RelayVerdict.LEAKY -> Res.string.relay_checkup_verdict_leaky
        RelayVerdict.READ_ONLY -> Res.string.relay_checkup_verdict_read_only
        RelayVerdict.PAID -> Res.string.relay_checkup_verdict_paid
        RelayVerdict.NEEDS_LOGIN -> Res.string.relay_checkup_verdict_needs_login
        RelayVerdict.OFFLINE -> Res.string.relay_checkup_verdict_offline
        RelayVerdict.NOT_DELIVERED -> Res.string.relay_checkup_verdict_not_delivered
        RelayVerdict.TRUSTED_ONLY -> Res.string.relay_checkup_verdict_trusted_only
        RelayVerdict.STRANGERS_PAY -> Res.string.relay_checkup_verdict_strangers_pay
        RelayVerdict.NO_DELETE -> Res.string.relay_checkup_verdict_no_delete
        RelayVerdict.PUBLIC -> Res.string.relay_checkup_verdict_public
        RelayVerdict.PARTIAL_INDEX -> Res.string.relay_checkup_verdict_partial_index
        RelayVerdict.POOR_INDEX -> Res.string.relay_checkup_verdict_poor_index
        RelayVerdict.NOT_TESTED -> Res.string.relay_checkup_verdict_not_tested
    }

internal fun RelayReach.labelRes(): StringResource =
    when (this) {
        RelayReach.CONNECTED -> Res.string.relay_checkup_reach_connected
        RelayReach.AUTH_REQUIRED -> Res.string.relay_checkup_reach_auth_required
        RelayReach.REFUSED -> Res.string.relay_checkup_reach_refused
        RelayReach.OFFLINE -> Res.string.relay_checkup_reach_offline
        RelayReach.TIMEOUT -> Res.string.relay_checkup_reach_timeout
        RelayReach.BLOCKED -> Res.string.relay_checkup_reach_blocked
        RelayReach.WAITING_FOR_TOR -> Res.string.relay_checkup_reach_waiting_for_tor
    }

internal fun WriteOutcome.labelRes(): StringResource =
    when (this) {
        WriteOutcome.ACCEPTED -> Res.string.relay_checkup_write_accepted
        WriteOutcome.AUTH_REQUIRED -> Res.string.relay_checkup_write_auth_required
        WriteOutcome.RATE_LIMITED -> Res.string.relay_checkup_write_rate_limited
        WriteOutcome.PAYMENT_REQUIRED -> Res.string.relay_checkup_write_payment_required
        WriteOutcome.RESTRICTED -> Res.string.relay_checkup_write_restricted
        WriteOutcome.POW -> Res.string.relay_checkup_write_pow
        WriteOutcome.REJECTED -> Res.string.relay_checkup_write_rejected
        WriteOutcome.NO_ANSWER -> Res.string.relay_checkup_write_no_answer
        WriteOutcome.UNREACHABLE -> Res.string.relay_checkup_write_unreachable
        WriteOutcome.NOT_TESTED -> Res.string.relay_checkup_write_not_tested
    }

internal fun CheckupFailure.messageRes(): StringResource =
    when (this) {
        CheckupFailure.NO_RELAYS -> Res.string.relay_checkup_failure_no_relays
        CheckupFailure.OFFLINE -> Res.string.relay_checkup_failure_offline
        CheckupFailure.SIGNER_CANNOT_SIGN -> Res.string.relay_checkup_failure_signer
    }

/** What a role keeps of the user, as the counts name it ("1,208 of 1,210 notes"). */
internal enum class DataNoun(
    val holds: PluralStringResource,
    val missing: PluralStringResource,
    val has: StringResource,
) {
    NOTES(Res.plurals.relay_checkup_holds_notes, Res.plurals.relay_checkup_missing_notes, Res.string.relay_checkup_check_has_notes),
    NOTIFICATIONS(Res.plurals.relay_checkup_holds_notifications, Res.plurals.relay_checkup_missing_notifications, Res.string.relay_checkup_check_has_notifications),
    DMS(Res.plurals.relay_checkup_holds_dms, Res.plurals.relay_checkup_missing_dms, Res.string.relay_checkup_check_has_dms),
    INVITE_KEYS(Res.plurals.relay_checkup_holds_invite_keys, Res.plurals.relay_checkup_missing_invite_keys, Res.string.relay_checkup_check_has_invite_keys),
    PRIVATE_ITEMS(Res.plurals.relay_checkup_holds_private_items, Res.plurals.relay_checkup_missing_private_items, Res.string.relay_checkup_check_has_private_items),
    LISTS(Res.plurals.relay_checkup_holds_lists, Res.plurals.relay_checkup_missing_lists, Res.string.relay_checkup_check_has_lists),
    EVENTS(Res.plurals.relay_checkup_holds_events, Res.plurals.relay_checkup_missing_events, Res.string.relay_checkup_check_has_events),
}

internal fun RelayRole.dataNoun(): DataNoun =
    when (this) {
        RelayRole.OUTBOX -> DataNoun.NOTES
        RelayRole.INBOX -> DataNoun.NOTIFICATIONS
        RelayRole.DM_INBOX -> DataNoun.DMS
        RelayRole.KEY_PACKAGE -> DataNoun.INVITE_KEYS
        RelayRole.PRIVATE_HOME -> DataNoun.PRIVATE_ITEMS
        RelayRole.INDEXER, RelayRole.SEARCH -> DataNoun.LISTS
        else -> DataNoun.EVENTS
    }

/** The one status color of the relay tools (Checkup, Finder, Move): text-safe in both themes. */
@Composable
internal fun CheckStatus.color(): Color =
    when (this) {
        CheckStatus.GOOD -> MaterialTheme.colorScheme.goodStatusText
        CheckStatus.WARN -> MaterialTheme.colorScheme.warningStatusText
        CheckStatus.BAD -> MaterialTheme.colorScheme.redColorOnSecondSurface
        CheckStatus.RUNNING -> MaterialTheme.colorScheme.primary
        CheckStatus.NOT_TESTED -> MaterialTheme.colorScheme.placeholderText
    }

internal fun grouped(value: Int): String = formatGrouped(value.toLong())

@Composable
internal fun kindLabel(kind: Int): String =
    when (kind) {
        0 -> stringRes(Res.string.relay_checkup_kind_profile)
        3 -> stringRes(Res.string.relay_checkup_kind_follows)
        10002 -> stringRes(Res.string.relay_checkup_kind_relay_list)
        10050 -> stringRes(Res.string.relay_checkup_kind_dm_relays)
        10051 -> stringRes(Res.string.relay_checkup_kind_key_package_relays)
        else -> stringRes(Res.string.relay_checkup_kind_other, kind)
    }

/** A day, as the locale writes it ("Jun 2, 2026"). */
internal fun formatDay(epochSeconds: Long): String = formatDateTime(epochSeconds * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)

/** "checked 3 minutes ago", for a time in seconds; null when the Checkup never finished. */
@Composable
internal fun checkedAgo(
    epochSeconds: Long?,
    now: Long = TimeUtils.now(),
): String? {
    if (epochSeconds == null) return null
    val elapsed = (now - epochSeconds).coerceAtLeast(0)
    return when {
        elapsed < TimeUtils.ONE_MINUTE -> stringRes(Res.string.relay_checkup_checked_just_now)
        elapsed < TimeUtils.ONE_HOUR -> (elapsed / TimeUtils.ONE_MINUTE).toInt().let { pluralStringRes(Res.plurals.relay_checkup_checked_minutes_ago, it, it) }
        elapsed < TimeUtils.ONE_DAY -> (elapsed / TimeUtils.ONE_HOUR).toInt().let { pluralStringRes(Res.plurals.relay_checkup_checked_hours_ago, it, it) }
        else -> (elapsed / TimeUtils.ONE_DAY).toInt().let { pluralStringRes(Res.plurals.relay_checkup_checked_days_ago, it, it) }
    }
}

/**
 * "1,208 of 1,210 notes" for [holds] in [role], "about 1,208 of 1,210 notes" when it is not exact
 * (the relay's history ran past the paging cap, or was only counted with NIP-45).
 */
@Composable
internal fun holdsLine(
    role: RelayRole,
    holds: RelayCheck.Holds,
): String {
    val line = pluralStringRes(role.dataNoun().holds, holds.expected, grouped(holds.found), grouped(holds.expected))
    return if (holds.exact) line else stringRes(Res.string.relay_checkup_about, line)
}

/** The older-history estimate (NIP-45 COUNT past the exact window) of a role, when the Checkup made one. */
internal fun RelayRoleResult.olderEstimate(): RelayCheck.Holds? = checks.firstNotNullOfOrNull { (it as? RelayCheck.Holds)?.takeIf { h -> h.olderHistory } }

/** "about 1,200 older", for the older-history estimate. */
@Composable
internal fun olderLine(older: RelayCheck.Holds): String = pluralStringRes(Res.plurals.relay_checkup_older_estimate, older.found, grouped(older.found))

/** "Has 18 of 20 of your follows' relay lists · 2 outdated". */
@Composable
internal fun followsListsLine(check: RelayCheck.FollowsLists): String {
    val has = pluralStringRes(Res.plurals.relay_checkup_line_follows_lists, check.sampled, check.current, check.sampled)
    return if (check.stale > 0) has + " · " + pluralStringRes(Res.plurals.relay_checkup_line_outdated, check.stale, check.stale) else has
}

/** What a sample read served: "Posts from 5 people you follow", or "12 recent events" for relay feeds. */
@Composable
internal fun sampleLine(sample: RelayCheck.Sample): String =
    when {
        !sample.fromFollows -> pluralStringRes(Res.plurals.relay_checkup_line_sample, sample.events, sample.events)
        sample.events == 0 -> stringRes(Res.string.relay_checkup_line_no_follows_posts)
        else -> (sample.authors ?: 0).let { pluralStringRes(Res.plurals.relay_checkup_line_follows_posts, it, it) }
    }

/**
 * The one line under a relay in a role card: what it holds compared with its siblings, or what
 * is wrong with it, in the user's words ("1,208 of 1,210 notes · 240 ms", "Anyone can list who
 * messages you").
 */
@Composable
internal fun evidenceLine(
    result: RelayResult,
    roleResult: RelayRoleResult,
): String {
    val role = roleResult.role
    val checks = roleResult.checks
    val holds = roleResult.holds
    val replaceables = checks.firstNotNullOfOrNull { it as? RelayCheck.Replaceables }
    val search = checks.firstNotNullOfOrNull { it as? RelayCheck.Search }
    val sample = checks.firstNotNullOfOrNull { it as? RelayCheck.Sample }
    val anonymous = checks.firstNotNullOfOrNull { it as? RelayCheck.Anonymous }
    val follows = checks.firstNotNullOfOrNull { it as? RelayCheck.FollowsLists }
    val older = roleResult.olderEstimate()
    val ping = result.connectMs?.let { stringRes(Res.string.relay_monitor_ms, it) }

    val parts =
        when (roleResult.verdict) {
            RelayVerdict.GOOD, RelayVerdict.SLOW -> {
                buildList {
                    if (roleResult.verdict == RelayVerdict.SLOW) add(stringRes(Res.string.relay_checkup_line_slow))
                    if (anonymous != null && anonymous.shouldRefuse && anonymous.status == CheckStatus.GOOD) add(stringRes(Res.string.relay_checkup_line_private))
                    when {
                        holds != null -> {
                            add(holdsLine(role, holds))
                            older?.let { add(olderLine(it)) }
                        }

                        search != null && search.foundUser -> {
                            add(stringRes(Res.string.relay_checkup_line_finds_you))
                        }

                        sample != null -> {
                            add(sampleLine(sample))
                        }

                        follows != null -> {
                            add(followsListsLine(follows))
                        }

                        replaceables != null -> {
                            add(stringRes(Res.string.relay_checkup_check_has_lists))
                        }
                    }
                    ping?.let { add(it) }
                }
            }

            RelayVerdict.MISSING_DATA -> {
                buildList {
                    if (holds != null && holds.missing > 0) {
                        add(pluralStringRes(role.dataNoun().missing, holds.missing, grouped(holds.missing)))
                        holds.oldestFound?.let { add(stringRes(Res.string.relay_checkup_keeps_since, formatDay(it))) }
                    } else if (sample != null && sample.events == 0) {
                        add(sampleLine(sample))
                    } else {
                        replaceables
                            ?.kinds
                            ?.filterValues { it == ReplaceableState.MISSING }
                            ?.keys
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { kinds -> add(stringRes(Res.string.relay_checkup_line_missing_lists, kinds.map { kindLabel(it) }.joinToString(", "))) }
                    }
                }
            }

            RelayVerdict.STALE -> {
                val stale = replaceables?.kinds?.filterValues { it == ReplaceableState.STALE }?.keys
                if (!stale.isNullOrEmpty()) {
                    listOf(stringRes(Res.string.relay_checkup_line_old_copy, stale.map { kindLabel(it) }.joinToString(", ")))
                } else {
                    emptyList()
                }
            }

            RelayVerdict.LEAKY -> {
                val anonymousLeak = anonymous != null && anonymous.shouldRefuse && anonymous.served > 0
                val loginLeak = !anonymousLeak && checks.any { it is RelayCheck.LoggedInStranger && it.served > 0 }
                listOf(
                    when {
                        loginLeak && role == RelayRole.DM_INBOX -> stringRes(Res.string.relay_checkup_line_leaky_logged_in_dms)
                        loginLeak -> stringRes(Res.string.relay_checkup_line_leaky_logged_in_private)
                        else -> leakyLine(role)
                    },
                )
            }

            RelayVerdict.READ_ONLY -> {
                listOf(
                    when (role) {
                        RelayRole.INBOX -> stringRes(Res.string.relay_checkup_line_refuses_strangers)
                        RelayRole.DM_INBOX -> stringRes(Res.string.relay_checkup_line_refuses_stranger_dms)
                        else -> stringRes(Res.string.relay_checkup_line_refuses_posts)
                    },
                )
            }

            RelayVerdict.PAID -> {
                listOf(stringRes(Res.string.relay_checkup_line_paid))
            }

            RelayVerdict.NEEDS_LOGIN -> {
                if (role.servesStrangers()) {
                    listOf(stringRes(Res.string.relay_checkup_line_login_to_read))
                } else {
                    listOf(stringRes(Res.string.relay_checkup_line_needs_login))
                }
            }

            RelayVerdict.OFFLINE -> {
                val reach = result.common.firstNotNullOfOrNull { it as? RelayCheck.Connects }?.reach ?: RelayReach.OFFLINE
                listOf(stringRes(reach.labelRes()))
            }

            RelayVerdict.NOT_DELIVERED -> {
                listOf(
                    when (role) {
                        RelayRole.INBOX -> stringRes(Res.string.relay_checkup_line_not_delivered_inbox)
                        RelayRole.DM_INBOX -> stringRes(Res.string.relay_checkup_line_not_delivered_dm)
                        else -> stringRes(Res.string.relay_checkup_line_not_delivered_private)
                    },
                )
            }

            RelayVerdict.TRUSTED_ONLY -> {
                val readRefused = result.common.firstNotNullOfOrNull { it as? RelayCheck.Connects }?.reach == RelayReach.REFUSED
                listOf(stringRes(if (readRefused) Res.string.relay_checkup_line_restricted_read else Res.string.relay_checkup_line_trusted_only))
            }

            RelayVerdict.STRANGERS_PAY -> {
                listOf(stringRes(Res.string.relay_checkup_line_strangers_pay))
            }

            RelayVerdict.NO_DELETE -> {
                listOf(stringRes(Res.string.relay_checkup_line_no_delete))
            }

            RelayVerdict.PUBLIC -> {
                listOf(stringRes(Res.string.relay_checkup_line_public))
            }

            RelayVerdict.PARTIAL_INDEX, RelayVerdict.POOR_INDEX -> {
                listOfNotNull(follows?.let { followsListsLine(it) })
            }

            RelayVerdict.NOT_TESTED -> {
                emptyList()
            }
        }

    val searchProblem =
        if (search != null && roleResult.verdict.status != CheckStatus.GOOD) {
            when {
                !search.supportsNip50 -> stringRes(Res.string.relay_checkup_line_no_search)
                !search.foundUser -> stringRes(Res.string.relay_checkup_line_does_not_find_you)
                else -> null
            }
        } else {
            null
        }

    val all = if (searchProblem != null && parts.isEmpty()) listOf(searchProblem) else parts
    return all.ifEmpty { listOf(stringRes(roleResult.verdict.labelRes())) }.joinToString(" · ")
}

/** A leak to readers who never log in, in the role's words. */
@Composable
private fun leakyLine(role: RelayRole): String =
    when (role) {
        RelayRole.DM_INBOX -> stringRes(Res.string.relay_checkup_line_leaky_dms)
        RelayRole.PRIVATE_HOME -> stringRes(Res.string.relay_checkup_line_leaky_private)
        else -> stringRes(Res.string.relay_checkup_line_leaky)
    }

/** What a relay is doing right now, in plain words, for the running screen (B). */
@Composable
internal fun phaseLine(result: RelayResult): String {
    val roles = result.roles
    val base =
        when (result.phase) {
            RelayCheckPhase.WAITING -> {
                stringRes(Res.string.relay_checkup_phase_waiting)
            }

            RelayCheckPhase.CONNECTING -> {
                stringRes(Res.string.relay_checkup_phase_connecting)
            }

            RelayCheckPhase.LOGGING_IN -> {
                stringRes(Res.string.relay_checkup_phase_logging_in)
            }

            RelayCheckPhase.READING_INFO -> {
                stringRes(Res.string.relay_checkup_phase_reading_info)
            }

            RelayCheckPhase.COMPARING_EVENTS -> {
                when {
                    RelayRole.OUTBOX in roles -> stringRes(Res.string.relay_checkup_phase_comparing_notes)
                    RelayRole.DM_INBOX in roles -> stringRes(Res.string.relay_checkup_phase_comparing_dms)
                    else -> stringRes(Res.string.relay_checkup_phase_comparing_events)
                }
            }

            RelayCheckPhase.WRITING -> {
                stringRes(Res.string.relay_checkup_phase_writing)
            }

            RelayCheckPhase.WRITING_AS_STRANGER -> {
                stringRes(Res.string.relay_checkup_phase_writing_as_stranger)
            }

            RelayCheckPhase.READING_ANONYMOUSLY -> {
                if (RelayRole.DM_INBOX in roles) {
                    stringRes(Res.string.relay_checkup_phase_reading_dms_anonymously)
                } else {
                    stringRes(Res.string.relay_checkup_phase_reading_anonymously)
                }
            }

            RelayCheckPhase.SEARCHING -> {
                stringRes(Res.string.relay_checkup_phase_searching)
            }

            RelayCheckPhase.DONE -> {
                stringRes(Res.string.relay_checkup_phase_done)
            }
        }
    // During COMPARING_EVENTS the engine's progress counts roles compared, not events: the bar shows it, the words don't.
    return base
}

/** The report's headline (C) for the relay's worst verdict. */
internal fun reportHeadlineRes(
    verdict: RelayVerdict,
    worstRole: RelayRole?,
): StringResource =
    when (verdict) {
        RelayVerdict.GOOD -> Res.string.relay_checkup_report_good
        RelayVerdict.SLOW -> Res.string.relay_checkup_report_slow
        RelayVerdict.MISSING_DATA -> Res.string.relay_checkup_report_missing_data
        RelayVerdict.STALE -> Res.string.relay_checkup_report_stale
        RelayVerdict.LEAKY -> if (worstRole == RelayRole.DM_INBOX) Res.string.relay_checkup_report_leaky_dms else Res.string.relay_checkup_report_leaky
        RelayVerdict.READ_ONLY -> Res.string.relay_checkup_report_read_only
        RelayVerdict.PAID -> Res.string.relay_checkup_report_paid
        RelayVerdict.NEEDS_LOGIN -> if (worstRole?.servesStrangers() == true) Res.string.relay_checkup_report_login_to_read else Res.string.relay_checkup_report_needs_login
        RelayVerdict.OFFLINE -> Res.string.relay_checkup_report_offline
        RelayVerdict.NOT_DELIVERED -> Res.string.relay_checkup_report_not_delivered
        RelayVerdict.TRUSTED_ONLY -> Res.string.relay_checkup_report_trusted_only
        RelayVerdict.STRANGERS_PAY -> Res.string.relay_checkup_report_strangers_pay
        RelayVerdict.NO_DELETE -> Res.string.relay_checkup_report_no_delete
        RelayVerdict.PUBLIC -> Res.string.relay_checkup_report_public
        RelayVerdict.PARTIAL_INDEX, RelayVerdict.POOR_INDEX -> Res.string.relay_checkup_report_index
        RelayVerdict.NOT_TESTED -> Res.string.relay_checkup_report_not_tested
    }

/** Why a bad verdict matters, in one or two sentences; null for a good one. */
internal fun explanationRes(
    role: RelayRole,
    verdict: RelayVerdict,
): StringResource? =
    when (verdict) {
        RelayVerdict.LEAKY -> if (role == RelayRole.DM_INBOX) Res.string.relay_checkup_explain_leaky_dms else Res.string.relay_checkup_explain_leaky_private
        RelayVerdict.MISSING_DATA -> Res.string.relay_checkup_explain_missing
        RelayVerdict.STALE -> Res.string.relay_checkup_explain_stale
        RelayVerdict.READ_ONLY -> if (role == RelayRole.INBOX || role == RelayRole.DM_INBOX) Res.string.relay_checkup_explain_read_only_inbox else Res.string.relay_checkup_explain_read_only
        RelayVerdict.PAID -> Res.string.relay_checkup_explain_paid
        RelayVerdict.NEEDS_LOGIN -> if (role.servesStrangers()) Res.string.relay_checkup_explain_login_to_read else Res.string.relay_checkup_explain_needs_login
        RelayVerdict.OFFLINE -> Res.string.relay_checkup_explain_offline
        RelayVerdict.SLOW -> Res.string.relay_checkup_explain_slow
        RelayVerdict.NOT_DELIVERED -> Res.string.relay_checkup_explain_not_delivered
        RelayVerdict.TRUSTED_ONLY -> Res.string.relay_checkup_explain_trusted_only
        RelayVerdict.STRANGERS_PAY -> Res.string.relay_checkup_explain_strangers_pay
        RelayVerdict.NO_DELETE -> Res.string.relay_checkup_explain_no_delete
        RelayVerdict.PUBLIC -> Res.string.relay_checkup_explain_public
        RelayVerdict.PARTIAL_INDEX, RelayVerdict.POOR_INDEX -> Res.string.relay_checkup_explain_index
        RelayVerdict.GOOD, RelayVerdict.NOT_TESTED -> null
    }

/**
 * Roles whose relays must serve the user's events to anyone: on these, NEEDS_LOGIN means other
 * people's apps cannot read them, and logging in ourselves fixes nothing.
 */
internal fun RelayRole.servesStrangers(): Boolean = this == RelayRole.OUTBOX || this == RelayRole.KEY_PACKAGE

/** The worst (relay, role) verdict of [result], and the role it is in. */
internal fun RelayResult.worstRoleResult(): RelayRoleResult? = perRole.values.maxByOrNull { it.verdict.status.severity }
