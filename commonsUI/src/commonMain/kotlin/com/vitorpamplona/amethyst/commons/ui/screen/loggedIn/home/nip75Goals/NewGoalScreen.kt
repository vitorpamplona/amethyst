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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.composer_option_expiration
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_reach
import com.vitorpamplona.amethyst.commons.resources.composer_section_details
import com.vitorpamplona.amethyst.commons.resources.content_warning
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
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.PublishingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning.ContentWarningOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptions
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionsSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolsFormStartPadding
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.composerBody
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
        Column(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe()
                    .fillMaxSize(),
        ) {
            NewGoalBody(goalViewModel)

            ComposerToolbar(startPadding = ComposerToolsFormStartPadding) { _ ->
                GoalOptionsButton(goalViewModel)
            }
        }
    }
}

/**
 * A NIP-75 zap goal in two cards: what it is for, how many sats and a one-line summary for
 * previews; then the optional picture and website (their icons say what they are) and the
 * deadline switch. The options that are on (content warning, expiration) sit between them.
 */
@Composable
private fun ColumnScope.NewGoalBody(goalViewModel: NewGoalViewModel) {
    Column(
        modifier =
            Modifier
                .then(composerBody())
                .fillMaxWidth()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ComposerOptionCard(
            icon = MaterialSymbols.Flag,
            title = stringRes(Res.string.goal_description_label),
        ) {
            ComposerTextTile(
                value = goalViewModel.description.text,
                onValueChange = { goalViewModel.description = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_description_placeholder),
                minLines = 3,
                maxLines = 6,
            )

            ComposerTextTile(
                value = goalViewModel.amount.text,
                onValueChange = { goalViewModel.amount = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_amount_placeholder),
                prose = false,
                leadingIcon = MaterialSymbols.Bolt,
                suffix = stringRes(Res.string.sats),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )

            ComposerTextTile(
                value = goalViewModel.summary.text,
                onValueChange = { goalViewModel.summary = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_summary_label),
            )
            ComposerHelpText(stringRes(Res.string.goal_summary_placeholder))
        }

        // Every option that is on, as a card under the goal: set it up there, × turns it off.
        if (goalViewModel.wantsToMarkAsSensitive) {
            ContentWarningOptionCard(
                description = goalViewModel.contentWarningDescription,
                onDescriptionChange = { goalViewModel.contentWarningDescription = it },
                onRemove = { goalViewModel.toggleMarkAsSensitive() },
            )
        }

        if (goalViewModel.wantsExpirationDate) {
            ExpirationOptionCard(goalViewModel, onRemove = { goalViewModel.toggleExpirationDate() })
        }

        ComposerOptionCard(
            icon = MaterialSymbols.Link,
            title = stringRes(Res.string.composer_section_details),
        ) {
            ComposerTextTile(
                value = goalViewModel.imageUrl.text,
                onValueChange = { goalViewModel.imageUrl = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_image_placeholder),
                prose = false,
                leadingIcon = MaterialSymbols.Image,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )

            ComposerTextTile(
                value = goalViewModel.websiteUrl.text,
                onValueChange = { goalViewModel.websiteUrl = TextFieldValue(it) },
                placeholder = stringRes(Res.string.goal_website_placeholder),
                prose = false,
                leadingIcon = MaterialSymbols.Language,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )

            ComposerSwitchTile(
                title = stringRes(Res.string.goal_set_deadline),
                // The goal closes a week from now; say when, once it is on.
                subtitle = if (goalViewModel.wantsDeadline) formatLongDate(goalViewModel.deadlineTimestamp) else null,
                icon = MaterialSymbols.Schedule,
                checked = goalViewModel.wantsDeadline,
                onChange = { goalViewModel.wantsDeadline = it },
            )
        }
    }
}

/** The goal's options (content warning, expiration), one tap away in the options sheet. */
@Composable
private fun GoalOptionsButton(goalViewModel: NewGoalViewModel) {
    ComposerOptions(activeCount = goalViewModel.activeOptionCount()) {
        ComposerOptionsSection(stringRes(Res.string.composer_options_section_reach)) {
            ComposerOptionTile(
                label = stringRes(Res.string.content_warning),
                icon = MaterialSymbols.VisibilityOff,
                active = goalViewModel.wantsToMarkAsSensitive,
                onToggle = { goalViewModel.toggleMarkAsSensitive() },
            )
            ComposerOptionTile(
                label = stringRes(Res.string.composer_option_expiration),
                icon = MaterialSymbols.Timer,
                active = goalViewModel.wantsExpirationDate,
                onToggle = { goalViewModel.toggleExpirationDate() },
            )
        }
    }
}
