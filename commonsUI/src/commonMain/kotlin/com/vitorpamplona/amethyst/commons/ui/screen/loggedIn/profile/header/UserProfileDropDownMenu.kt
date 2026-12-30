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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip85TrustedAssertions.ui.EditNicknameDialog
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserIsFollowing
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.block_hide_user
import com.vitorpamplona.amethyst.commons.resources.copy_nprofile_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.copy_user_id
import com.vitorpamplona.amethyst.commons.resources.edit_nickname
import com.vitorpamplona.amethyst.commons.resources.hide_my_posts_in_home
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_follow
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_unfollow
import com.vitorpamplona.amethyst.commons.resources.profile_actions_dialog_title
import com.vitorpamplona.amethyst.commons.resources.quick_action_report
import com.vitorpamplona.amethyst.commons.resources.quick_action_share
import com.vitorpamplona.amethyst.commons.resources.quick_action_share_browser_link
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.resources.report_hateful_speech
import com.vitorpamplona.amethyst.commons.resources.report_illegal_behaviour
import com.vitorpamplona.amethyst.commons.resources.report_impersonation
import com.vitorpamplona.amethyst.commons.resources.report_malware
import com.vitorpamplona.amethyst.commons.resources.report_nudity_porn
import com.vitorpamplona.amethyst.commons.resources.report_spam_scam
import com.vitorpamplona.amethyst.commons.resources.show_my_posts_in_home
import com.vitorpamplona.amethyst.commons.resources.show_nprofile_as_a_qr_code
import com.vitorpamplona.amethyst.commons.resources.unblock_user
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.rememberTextSharer
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.shareUserLink
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip56Reports.ReportType
import kotlinx.coroutines.launch

@Composable
fun UserProfileDropDownMenu(
    user: User,
    popupExpanded: Boolean,
    onDismiss: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav? = null,
) {
    val quickActionShareBrowserLinkStr = stringRes(Res.string.quick_action_share_browser_link)
    val quickActionShareStr = stringRes(Res.string.quick_action_share)
    val isNicknameDialogOpen = remember { mutableStateOf(false) }

    if (isNicknameDialogOpen.value) {
        EditNicknameDialog(
            user = user,
            accountViewModel = accountViewModel,
            onDismiss = { isNicknameDialogOpen.value = false },
        )
    }

    if (!popupExpanded) return

    M3ActionDialog(
        title = stringRes(Res.string.profile_actions_dialog_title),
        onDismiss = onDismiss,
    ) {
        val clipboardManager = LocalClipboard.current
        val textSharer = rememberTextSharer()

        // Share section
        M3ActionSection {
            M3ActionRow(
                icon = MaterialSymbols.ContentCopy,
                text = stringRes(Res.string.copy_user_id),
            ) {
                onDismiss()
                // The menu closes on tap; the copy outlives it on the account's scope.
                accountViewModel.viewModelScope.launch {
                    clipboardManager.setText(user.pubkeyNpub())
                }
            }
            M3ActionRow(
                icon = MaterialSymbols.ContentCopy,
                text = stringRes(Res.string.copy_nprofile_to_clipboard),
            ) {
                onDismiss()
                accountViewModel.viewModelScope.launch {
                    clipboardManager.setText(user.toNProfile())
                }
            }
            if (nav != null) {
                M3ActionRow(
                    icon = MaterialSymbols.QrCode2,
                    text = stringRes(Res.string.show_nprofile_as_a_qr_code),
                ) {
                    onDismiss()
                    nav.nav(Route.QRDisplay(user.pubkeyHex))
                }
            }
            M3ActionRow(
                icon = MaterialSymbols.Share,
                text = stringRes(Res.string.quick_action_share),
            ) {
                textSharer.shareUserLink(user, accountViewModel, quickActionShareBrowserLinkStr, quickActionShareStr)
                onDismiss()
            }
        }

        // Moderation section (if not self)
        if (accountViewModel.userProfile() != user) {
            M3ActionSection {
                M3ActionRow(
                    icon = MaterialSymbols.Edit,
                    text = stringRes(Res.string.edit_nickname),
                ) {
                    isNicknameDialogOpen.value = true
                    onDismiss()
                }
            }

            M3ActionSection {
                if (accountViewModel.account.isHiddenByAccount(user.pubkeyHex)) {
                    M3ActionRow(
                        icon = MaterialSymbols.CheckCircle,
                        text = stringRes(Res.string.unblock_user),
                    ) {
                        accountViewModel.show(user)
                        onDismiss()
                    }
                } else {
                    M3ActionRow(
                        icon = MaterialSymbols.Block,
                        text = stringRes(Res.string.block_hide_user),
                        isDestructive = true,
                    ) {
                        accountViewModel.hide(user)
                        onDismiss()
                    }
                }
            }

            // Report section: one row until asked, then the reasons in its place. Six red rows
            // up front made reporting the loudest thing in the menu.
            var showReportReasons by remember { mutableStateOf(false) }
            M3ActionSection {
                if (!showReportReasons) {
                    M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.quick_action_report), isDestructive = true) {
                        showReportReasons = true
                    }
                    return@M3ActionSection
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_spam_scam), isDestructive = true) {
                    accountViewModel.report(user, ReportType.SPAM)
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_hateful_speech), isDestructive = true) {
                    accountViewModel.report(user, ReportType.PROFANITY)
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_impersonation), isDestructive = true) {
                    accountViewModel.report(user, ReportType.IMPERSONATION)
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_nudity_porn), isDestructive = true) {
                    accountViewModel.report(user, ReportType.NUDITY)
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_illegal_behaviour), isDestructive = true) {
                    accountViewModel.report(user, ReportType.ILLEGAL)
                    onDismiss()
                }
                M3ActionRow(icon = MaterialSymbols.Report, text = stringRes(Res.string.report_malware), isDestructive = true) {
                    accountViewModel.report(user, ReportType.MALWARE)
                    onDismiss()
                }
            }
        } else {
            SelfFollowSection(user, accountViewModel, onDismiss)
        }
    }
}

/**
 * Your own pubkey in your kind 3 is how clients decide whether to show your posts in
 * Home, so this row adds or removes it. Your avatar keeps its Following badge either way
 * (see WatchUserFollows), so people can still tell the logged-in npub from an impersonator.
 */
@Composable
private fun SelfFollowSection(
    me: User,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    val followsSelf by observeUserIsFollowing(me, me, accountViewModel)

    M3ActionSection {
        if (followsSelf) {
            M3ActionRow(
                icon = MaterialSymbols.VisibilityOff,
                text = stringRes(Res.string.hide_my_posts_in_home),
            ) {
                if (!accountViewModel.isWriteable()) {
                    accountViewModel.toastManager.toast(
                        Res.string.read_only_user,
                        Res.string.login_with_a_private_key_to_be_able_to_unfollow,
                    )
                } else {
                    accountViewModel.unfollow(me)
                }
                onDismiss()
            }
        } else {
            M3ActionRow(
                icon = MaterialSymbols.Visibility,
                text = stringRes(Res.string.show_my_posts_in_home),
            ) {
                if (!accountViewModel.isWriteable()) {
                    accountViewModel.toastManager.toast(
                        Res.string.read_only_user,
                        Res.string.login_with_a_private_key_to_be_able_to_follow,
                    )
                } else {
                    accountViewModel.follow(me)
                }
                onDismiss()
            }
        }
    }
}
