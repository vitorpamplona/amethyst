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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.nip75Goals

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.goal_amount_placeholder
import com.vitorpamplona.amethyst.commons.resources.goal_description_label
import com.vitorpamplona.amethyst.commons.resources.goal_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.goal_image_placeholder
import com.vitorpamplona.amethyst.commons.resources.goal_set_deadline
import com.vitorpamplona.amethyst.commons.resources.goal_summary_label
import com.vitorpamplona.amethyst.commons.resources.goal_summary_placeholder
import com.vitorpamplona.amethyst.commons.resources.goal_website_placeholder
import com.vitorpamplona.amethyst.commons.resources.new_goal
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.resources.send_payment_amount
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.PublishingTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.formatLongDate
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGoalScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val goalViewModel: NewGoalViewModel = rememberViewModel { NewGoalViewModel() }
    goalViewModel.init(accountViewModel)

    LaunchedEffect(goalViewModel, accountViewModel) {
        // no-op for now, could load drafts
    }

    NewGoalScreen(
        goalViewModel,
        accountViewModel,
        nav,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGoalScreen(
    goalViewModel: NewGoalViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    PlatformBackHandler {
        goalViewModel.cancel()
        nav.popBack()
    }

    Scaffold(
        topBar = {
            PublishingTopBar(
                titleRes = Res.string.new_goal,
                isActive = goalViewModel::canPost,
                onCancel = {
                    goalViewModel.cancel()
                    nav.popBack()
                },
                onPost = {
                    accountViewModel.launchSigner {
                        goalViewModel.sendPostSync()
                        nav.popBack()
                    }
                },
            )
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            NewGoalBody(goalViewModel)
        }
    }
}

/**
 * A NIP-75 zap goal: what it is for and how many sats, a one-line summary for previews, then the
 * optional picture and website (their icons say what they are) and the deadline switch.
 */
@Composable
private fun NewGoalBody(goalViewModel: NewGoalViewModel) {
    FormScreenColumn {
        FormSection {
            LabeledField(Res.string.goal_description_label) {
                FormProseField(
                    value = goalViewModel.description,
                    onValueChange = { goalViewModel.description = it },
                    placeholder = stringRes(Res.string.goal_description_placeholder),
                    minLines = 3,
                    maxLines = 6,
                )
            }

            LabeledField(Res.string.send_payment_amount) {
                FormTextField(
                    value = goalViewModel.amount.text,
                    onValueChange = { goalViewModel.amount = TextFieldValue(it) },
                    placeholder = stringRes(Res.string.goal_amount_placeholder),
                    leadingIcon = MaterialSymbols.Bolt,
                    suffix = stringRes(Res.string.sats),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            LabeledField(
                label = Res.string.goal_summary_label,
                helper = stringRes(Res.string.goal_summary_placeholder),
            ) {
                FormProseField(
                    value = goalViewModel.summary,
                    onValueChange = { goalViewModel.summary = it },
                    minLines = 1,
                    maxLines = 1,
                )
            }
        }

        FormSection {
            FormTextField(
                value = goalViewModel.imageUrl.text,
                onValueChange = { goalViewModel.imageUrl = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_image_placeholder),
                leadingIcon = MaterialSymbols.Image,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )

            FormTextField(
                value = goalViewModel.websiteUrl.text,
                onValueChange = { goalViewModel.websiteUrl = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_website_placeholder),
                leadingIcon = MaterialSymbols.Language,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )

            FormCard {
                FormSwitchRow(
                    title = stringRes(Res.string.goal_set_deadline),
                    // The goal closes a week from now; say when, once it is on.
                    subtitle = if (goalViewModel.wantsDeadline) formatLongDate(goalViewModel.deadlineTimestamp) else null,
                    icon = MaterialSymbols.Schedule,
                    checked = goalViewModel.wantsDeadline,
                    onCheckedChange = { goalViewModel.wantsDeadline = it },
                )
            }
        }
    }
}
