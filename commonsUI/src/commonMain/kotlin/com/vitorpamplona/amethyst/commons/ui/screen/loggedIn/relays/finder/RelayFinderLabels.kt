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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.finder

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.finder.FinderFilter
import com.vitorpamplona.amethyst.commons.relays.finder.FitCriterion
import com.vitorpamplona.amethyst.commons.relays.finder.RoleFit
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_auth_to_read
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_auth_to_read_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_free_or_payable
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_indexes
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_keeps_history
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_open_read
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_own_write
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_reachable
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_searchable
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fails_stranger_write
import com.vitorpamplona.amethyst.commons.resources.relay_finder_filter_follows
import com.vitorpamplona.amethyst.commons.resources.relay_finder_filter_free
import com.vitorpamplona.amethyst.commons.resources.relay_finder_filter_paid
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fit_good
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fit_great
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fit_poor
import com.vitorpamplona.amethyst.commons.resources.relay_finder_fit_unknown
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_private
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_finder_good_search
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_private
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_finder_pick_search
import com.vitorpamplona.amethyst.commons.resources.relay_finder_price_days
import com.vitorpamplona.amethyst.commons.resources.relay_finder_price_month
import com.vitorpamplona.amethyst.commons.resources.relay_finder_price_once
import com.vitorpamplona.amethyst.commons.resources.relay_finder_price_year
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_auth
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_blocked
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_connected
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_offline
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_refused
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_timeout
import com.vitorpamplona.amethyst.commons.resources.relay_finder_reach_tor
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_private
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_finder_role_search
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_broadcast
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_dm
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_favorite
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_inbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_indexer
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_key_package
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_outbox
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_private
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_proxy
import com.vitorpamplona.amethyst.commons.resources.relay_finder_title_search
import com.vitorpamplona.amethyst.commons.resources.relay_finder_value_ok
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_auth
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_no_answer
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_not_tested
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_payment
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_pow
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_rate_limited
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_rejected
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_restricted
import com.vitorpamplona.amethyst.commons.resources.relay_finder_write_unreachable
import com.vitorpamplona.amethyst.commons.resources.wallet_sats
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import org.jetbrains.compose.resources.StringResource

/** The roles the switcher offers, in the order the mockup shows them. */
val FinderRoleOrder = listOf(RelayRole.OUTBOX, RelayRole.INBOX, RelayRole.DM_INBOX, RelayRole.KEY_PACKAGE, RelayRole.SEARCH, RelayRole.INDEXER)

fun RelayRole.finderLabel(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_finder_role_outbox
        RelayRole.INBOX -> Res.string.relay_finder_role_inbox
        RelayRole.DM_INBOX -> Res.string.relay_finder_role_dm
        RelayRole.KEY_PACKAGE -> Res.string.relay_finder_role_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_finder_role_private
        RelayRole.SEARCH -> Res.string.relay_finder_role_search
        RelayRole.INDEXER -> Res.string.relay_finder_role_indexer
        RelayRole.BROADCAST -> Res.string.relay_finder_role_broadcast
        RelayRole.PROXY -> Res.string.relay_finder_role_proxy
        RelayRole.FAVORITE -> Res.string.relay_finder_role_favorite
        RelayRole.TRUSTED, RelayRole.LOCAL -> Res.string.relay_finder_title
    }

fun RelayRole.finderTitle(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_finder_title_outbox
        RelayRole.INBOX -> Res.string.relay_finder_title_inbox
        RelayRole.DM_INBOX -> Res.string.relay_finder_title_dm
        RelayRole.KEY_PACKAGE -> Res.string.relay_finder_title_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_finder_title_private
        RelayRole.SEARCH -> Res.string.relay_finder_title_search
        RelayRole.INDEXER -> Res.string.relay_finder_title_indexer
        RelayRole.BROADCAST -> Res.string.relay_finder_title_broadcast
        RelayRole.PROXY -> Res.string.relay_finder_title_proxy
        RelayRole.FAVORITE -> Res.string.relay_finder_title_favorite
        RelayRole.TRUSTED, RelayRole.LOCAL -> Res.string.relay_finder_title
    }

/** What a good relay for the role does, in plain words. */
fun RelayRole.finderGoodRelay(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_finder_good_outbox
        RelayRole.INBOX -> Res.string.relay_finder_good_inbox
        RelayRole.DM_INBOX -> Res.string.relay_finder_good_dm
        RelayRole.KEY_PACKAGE -> Res.string.relay_finder_good_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_finder_good_private
        RelayRole.SEARCH -> Res.string.relay_finder_good_search
        RelayRole.INDEXER -> Res.string.relay_finder_good_indexer
        RelayRole.BROADCAST -> Res.string.relay_finder_good_broadcast
        RelayRole.PROXY -> Res.string.relay_finder_good_proxy
        RelayRole.FAVORITE, RelayRole.TRUSTED, RelayRole.LOCAL -> Res.string.relay_finder_good_favorite
    }

/** "Pick 1 to 3 X relays", shown when adding. */
fun RelayRole.finderPick(): StringResource =
    when (this) {
        RelayRole.OUTBOX -> Res.string.relay_finder_pick_outbox
        RelayRole.INBOX -> Res.string.relay_finder_pick_inbox
        RelayRole.DM_INBOX -> Res.string.relay_finder_pick_dm
        RelayRole.KEY_PACKAGE -> Res.string.relay_finder_pick_key_package
        RelayRole.PRIVATE_HOME -> Res.string.relay_finder_pick_private
        RelayRole.SEARCH -> Res.string.relay_finder_pick_search
        RelayRole.INDEXER -> Res.string.relay_finder_pick_indexer
        RelayRole.BROADCAST -> Res.string.relay_finder_pick_broadcast
        RelayRole.PROXY -> Res.string.relay_finder_pick_proxy
        RelayRole.FAVORITE, RelayRole.TRUSTED, RelayRole.LOCAL -> Res.string.relay_finder_pick_favorite
    }

fun FinderFilter.label(): StringResource =
    when (this) {
        FinderFilter.USED_BY_FOLLOWS -> Res.string.relay_finder_filter_follows
        FinderFilter.FREE -> Res.string.relay_finder_filter_free
        FinderFilter.PAID -> Res.string.relay_finder_filter_paid
    }

fun RoleFit.label(): StringResource =
    when (this) {
        RoleFit.GREAT -> Res.string.relay_finder_fit_great
        RoleFit.GOOD -> Res.string.relay_finder_fit_good
        RoleFit.POOR -> Res.string.relay_finder_fit_poor
        RoleFit.UNKNOWN -> Res.string.relay_finder_fit_unknown
    }

/** Why a candidate fails [this] criterion of [role], as one warning line. */
fun FitCriterion.failureLabel(role: RelayRole): StringResource =
    when (this) {
        FitCriterion.REACHABLE -> Res.string.relay_finder_fails_reachable
        FitCriterion.ACCEPTS_OWN_WRITE -> Res.string.relay_finder_fails_own_write
        FitCriterion.ACCEPTS_STRANGER_WRITE -> Res.string.relay_finder_fails_stranger_write
        FitCriterion.FREE_OR_PAYABLE -> Res.string.relay_finder_fails_free_or_payable
        FitCriterion.OPEN_READ -> Res.string.relay_finder_fails_open_read
        FitCriterion.AUTH_TO_READ -> if (role == RelayRole.DM_INBOX) Res.string.relay_finder_fails_auth_to_read_dm else Res.string.relay_finder_fails_auth_to_read
        FitCriterion.KEEPS_HISTORY -> Res.string.relay_finder_fails_keeps_history
        FitCriterion.SEARCHABLE -> Res.string.relay_finder_fails_searchable
        FitCriterion.INDEXES_RELAY_LISTS -> Res.string.relay_finder_fails_indexes
    }

fun RelayReach.label(): StringResource =
    when (this) {
        RelayReach.CONNECTED -> Res.string.relay_finder_reach_connected
        RelayReach.AUTH_REQUIRED -> Res.string.relay_finder_reach_auth
        RelayReach.REFUSED -> Res.string.relay_finder_reach_refused
        RelayReach.OFFLINE -> Res.string.relay_finder_reach_offline
        RelayReach.TIMEOUT -> Res.string.relay_finder_reach_timeout
        RelayReach.BLOCKED -> Res.string.relay_finder_reach_blocked
        RelayReach.WAITING_FOR_TOR -> Res.string.relay_finder_reach_tor
    }

fun WriteOutcome.label(): StringResource =
    when (this) {
        WriteOutcome.ACCEPTED -> Res.string.relay_finder_value_ok
        WriteOutcome.AUTH_REQUIRED -> Res.string.relay_finder_write_auth
        WriteOutcome.RATE_LIMITED -> Res.string.relay_finder_write_rate_limited
        WriteOutcome.PAYMENT_REQUIRED -> Res.string.relay_finder_write_payment
        WriteOutcome.RESTRICTED -> Res.string.relay_finder_write_restricted
        WriteOutcome.POW -> Res.string.relay_finder_write_pow
        WriteOutcome.REJECTED -> Res.string.relay_finder_write_rejected
        WriteOutcome.NO_ANSWER -> Res.string.relay_finder_write_no_answer
        WriteOutcome.UNREACHABLE -> Res.string.relay_finder_write_unreachable
        WriteOutcome.NOT_TESTED -> Res.string.relay_finder_write_not_tested
    }

private const val DAY_SECONDS = 24 * 60 * 60

/**
 * The relay's first admission or subscription fee as "6,000 sats / year", or null when its NIP-11
 * lists none. Millisats show as sats; any other unit is the relay's own word.
 */
@Composable
fun Nip11RelayInformation.priceText(): String? {
    val fee =
        fees?.subscription?.firstOrNull { it.amount != null }
            ?: fees?.admission?.firstOrNull { it.amount != null }
            ?: fees?.publication?.firstOrNull { it.amount != null }
            ?: return null
    val rawAmount = fee.amount ?: return null
    val unit = fee.unit?.trim().orEmpty()
    val amount =
        if (unit.equals("msats", ignoreCase = true) || unit.equals("msat", ignoreCase = true)) {
            "${rawAmount / 1000} " + stringRes(Res.string.wallet_sats)
        } else {
            listOf(rawAmount.toString(), unit).filter { it.isNotEmpty() }.joinToString(" ")
        }
    val period = fee.period ?: 0
    return when {
        period <= 0 -> {
            stringRes(Res.string.relay_finder_price_once, amount)
        }

        period >= 360 * DAY_SECONDS -> {
            stringRes(Res.string.relay_finder_price_year, amount)
        }

        period >= 28 * DAY_SECONDS -> {
            stringRes(Res.string.relay_finder_price_month, amount)
        }

        else -> {
            val days = (period / DAY_SECONDS).coerceAtLeast(1)
            pluralStringRes(Res.plurals.relay_finder_price_days, days, amount, days)
        }
    }
}
