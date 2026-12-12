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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AccountPoWPreferences
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.model.SpellCheckType
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_client_tag_title
import com.vitorpamplona.amethyst.commons.resources.ai_writing_setting_description
import com.vitorpamplona.amethyst.commons.resources.ai_writing_setting_title
import com.vitorpamplona.amethyst.commons.resources.app_definition_via
import com.vitorpamplona.amethyst.commons.resources.auto_create_drafts_setting_description
import com.vitorpamplona.amethyst.commons.resources.auto_create_drafts_setting_title
import com.vitorpamplona.amethyst.commons.resources.compose_settings
import com.vitorpamplona.amethyst.commons.resources.compose_signature_setting_hint
import com.vitorpamplona.amethyst.commons.resources.compose_signature_setting_title
import com.vitorpamplona.amethyst.commons.resources.pow_categories_explainer
import com.vitorpamplona.amethyst.commons.resources.pow_categories_title
import com.vitorpamplona.amethyst.commons.resources.pow_category_comments
import com.vitorpamplona.amethyst.commons.resources.pow_category_gift_wraps
import com.vitorpamplona.amethyst.commons.resources.pow_category_long_form
import com.vitorpamplona.amethyst.commons.resources.pow_category_other_public
import com.vitorpamplona.amethyst.commons.resources.pow_category_public_chat
import com.vitorpamplona.amethyst.commons.resources.pow_category_reactions
import com.vitorpamplona.amethyst.commons.resources.pow_category_reports
import com.vitorpamplona.amethyst.commons.resources.pow_category_reposts
import com.vitorpamplona.amethyst.commons.resources.pow_category_short_notes
import com.vitorpamplona.amethyst.commons.resources.pow_category_voice
import com.vitorpamplona.amethyst.commons.resources.pow_custom_difficulty_explainer
import com.vitorpamplona.amethyst.commons.resources.pow_custom_difficulty_title
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_estimate
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_explainer
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_off
import com.vitorpamplona.amethyst.commons.resources.pow_difficulty_title
import com.vitorpamplona.amethyst.commons.resources.pow_settings_title
import com.vitorpamplona.amethyst.commons.resources.spell_check_automatic
import com.vitorpamplona.amethyst.commons.resources.spell_check_built_in
import com.vitorpamplona.amethyst.commons.resources.spell_check_off
import com.vitorpamplona.amethyst.commons.resources.spell_check_setting_description
import com.vitorpamplona.amethyst.commons.resources.spell_check_setting_title
import com.vitorpamplona.amethyst.commons.resources.suggest_workouts_setting_description
import com.vitorpamplona.amethyst.commons.resources.suggest_workouts_setting_title
import com.vitorpamplona.amethyst.commons.resources.tracked_broadcasts_setting_description
import com.vitorpamplona.amethyst.commons.resources.tracked_broadcasts_setting_title
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWEstimator
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedOutlinedTextField
import com.vitorpamplona.amethyst.commons.ui.components.visual.ExplainButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.color
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.ProofOfWorkPill
import com.vitorpamplona.amethyst.commons.ui.note.creators.pow.POW_PRESETS
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.pow.deviceHashesPerSecond
import com.vitorpamplona.amethyst.commons.ui.pow.formatApproxDuration
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsBlockTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsControlRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsStepper
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSubControlRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlin.math.ln
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.StringResource

@Composable
fun ComposeSettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(id = Res.string.compose_settings), nav)
        },
    ) { padding ->
        ComposeSettingsContent(
            sharedPrefs = accountViewModel.settings.uiSettingsFlow,
            accountViewModel = accountViewModel,
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
fun ComposeSettingsContent(
    sharedPrefs: UiSettingsFlow,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsSection(Res.string.compose_settings) {
            BooleanSwitchTile(
                flow = sharedPrefs.automaticallyCreateDrafts,
                icon = MaterialSymbols.Drafts,
                title = Res.string.auto_create_drafts_setting_title,
                description = Res.string.auto_create_drafts_setting_description,
            )
            SettingsDivider()
            // The F-Droid build ships no on-device model, so the toggle would do nothing there.
            if (accountViewModel.host.supportsWritingAssistant) {
                BooleanSwitchTile(
                    flow = sharedPrefs.automaticallyProposeAiImprovements,
                    icon = MaterialSymbols.AutoAwesome,
                    title = Res.string.ai_writing_setting_title,
                    description = Res.string.ai_writing_setting_description,
                )
                SettingsDivider()
            }
            // Only where the platform checks spelling itself; on phones the keyboard does it.
            if (LocalAppPlatform.current.spellCheck != null) {
                SpellCheckTile(sharedPrefs)
                SettingsDivider()
            }
            BooleanSwitchTile(
                flow = sharedPrefs.useTrackedBroadcasts,
                icon = MaterialSymbols.CellTower,
                title = Res.string.tracked_broadcasts_setting_title,
                description = Res.string.tracked_broadcasts_setting_description,
            )
            SettingsDivider()
            BooleanSwitchTile(
                flow = sharedPrefs.suggestWorkoutsFromHealthConnect,
                icon = MaterialSymbols.DirectionsRun,
                title = Res.string.suggest_workouts_setting_title,
                description = Res.string.suggest_workouts_setting_description,
            )
            SettingsDivider()
            SignatureTile(accountViewModel, sharedPrefs.composeSignature)
        }

        SettingsSection(Res.string.pow_settings_title) {
            PowDifficultyTile(accountViewModel)
            SettingsDivider()
            PowCategoryChecklist(accountViewModel)
        }
    }
}

@Composable
private fun SpellCheckTile(sharedPrefs: UiSettingsFlow) {
    val spellCheck by sharedPrefs.spellCheck.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.MenuBook,
        title = Res.string.spell_check_setting_title,
        description = Res.string.spell_check_setting_description,
        options = SpellCheckType.entries,
        labelRes = {
            when (it) {
                SpellCheckType.AUTOMATIC -> Res.string.spell_check_automatic
                SpellCheckType.BUILT_IN -> Res.string.spell_check_built_in
                SpellCheckType.OFF -> Res.string.spell_check_off
            }
        },
        selected = spellCheck,
        onSelect = { sharedPrefs.spellCheck.tryEmit(it) },
    )
}

@Composable
private fun PowDifficultyTile(accountViewModel: AccountViewModel) {
    val difficulty by accountViewModel.account.settings.syncedSettings.proofOfWork
        .difficulty
        .collectAsStateWithLifecycle()

    SettingsBlockTile(
        icon = MaterialSymbols.Manufacturing,
        title = stringRes(Res.string.pow_difficulty_title),
        description = null,
    ) {
        PowStampPreview(difficulty)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = difficulty <= 0,
                onClick = { accountViewModel.updatePowDifficulty(0) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = POW_PRESETS.size + 1),
            ) {
                Text(stringRes(Res.string.pow_difficulty_off))
            }
            POW_PRESETS.forEachIndexed { index, preset ->
                SegmentedButton(
                    selected = difficulty == preset,
                    onClick = { accountViewModel.updatePowDifficulty(preset) },
                    shape = SegmentedButtonDefaults.itemShape(index = index + 1, count = POW_PRESETS.size + 1),
                ) {
                    Text(preset.toString())
                }
            }
        }

        PowTimeEstimate(difficulty)
    }

    SettingsSubControlRow(
        title = stringRes(Res.string.pow_custom_difficulty_title),
        description = stringRes(Res.string.pow_custom_difficulty_explainer),
    ) {
        SettingsStepper(
            value = difficulty,
            min = 0,
            max = AccountPoWPreferences.MAX_POW_DIFFICULTY,
            unsetLabel = stringRes(Res.string.pow_difficulty_off),
            onValueChange = accountViewModel::updatePowDifficulty,
        )
    }
}

/**
 * "≈ 45 s per post on this device" — turns the abstract bit count into a cost
 * the user can feel. The hash rate is benchmarked once (~250 ms on a worker
 * thread) and cached; the figure is a statistical mean, so any single post can
 * be luckier or unluckier.
 */
@Composable
private fun PowTimeEstimate(difficulty: Int) {
    if (difficulty <= 0) return

    val seconds by
        produceState<Double?>(initialValue = null, difficulty) {
            value = PoWEstimator.estimateSeconds(difficulty, deviceHashesPerSecond())
        }

    seconds?.let { PowCostBar(it) }
}

/**
 * The cost of the chosen difficulty as a bar on a log scale (a second to a day), green while a post
 * still goes out in seconds, amber at minutes, red beyond, with the estimate beside it.
 */
@Composable
private fun PowCostBar(seconds: Double) {
    val tone =
        when {
            seconds < 15.0 -> VisualTone.GOOD
            seconds < 180.0 -> VisualTone.WARN
            else -> VisualTone.BAD
        }
    val fraction = (ln(seconds.coerceAtLeast(1.0)) / ln(86400.0)).toFloat().coerceIn(0.04f, 1f)
    val color = tone.color()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(symbol = MaterialSymbols.Speed, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
        Text(
            text = stringRes(Res.string.pow_difficulty_estimate, formatApproxDuration(seconds)),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

/**
 * What a reader sees on a mined post: the author row with the real [ProofOfWorkPill] at the chosen
 * difficulty, and a background-mining chip, so the number means something before it is picked.
 */
@Composable
private fun PowStampPreview(difficulty: Int) {
    val on = difficulty > 0
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .alpha(if (on) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WireAvatar(28.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WireLine(width = 56.dp, height = 8.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
                if (on) ProofOfWorkPill(pow = difficulty, onClick = {})
            }
            WireLine(height = 5.dp)
        }
        ExplainButton(
            title = stringRes(Res.string.pow_settings_title),
            text = stringRes(Res.string.pow_difficulty_explainer),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PowCategoryChecklist(accountViewModel: AccountViewModel) {
    val difficulty by accountViewModel.account.settings.syncedSettings.proofOfWork
        .difficulty
        .collectAsStateWithLifecycle()
    val enabledCategories by accountViewModel.account.settings.syncedSettings.proofOfWork
        .enabledCategories
        .collectAsStateWithLifecycle()

    val miningOn = difficulty > 0

    SettingsBlockTile(
        icon = MaterialSymbols.Checklist,
        title = stringRes(Res.string.pow_categories_title),
        description = null,
    ) {
        // One chip per kind, glyph first: what gets mined reads at a glance, and greys out with mining off.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            PoWCategory.entries.forEach { category ->
                val checked = category in enabledCategories
                FilterChip(
                    selected = checked,
                    enabled = miningOn,
                    onClick = { accountViewModel.updatePowCategory(category, !checked) },
                    label = { Text(stringRes(category.titleRes())) },
                    leadingIcon = {
                        Icon(
                            symbol = category.symbol(),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            filled = checked,
                        )
                    },
                )
            }
            // What is never mined, whatever is picked here.
            ExplainButton(
                title = stringRes(Res.string.pow_categories_title),
                text = stringRes(Res.string.pow_categories_explainer),
            )
        }
    }
}

private fun PoWCategory.symbol(): MaterialSymbol =
    when (this) {
        PoWCategory.SHORT_NOTES -> MaterialSymbols.Edit
        PoWCategory.COMMENTS -> MaterialSymbols.ChatBubble
        PoWCategory.REPORTS -> MaterialSymbols.Report
        PoWCategory.LONG_FORM -> MaterialSymbols.AutoMirrored.Article
        PoWCategory.VOICE -> MaterialSymbols.Mic
        PoWCategory.REPOSTS -> MaterialSymbols.Repeat
        PoWCategory.REACTIONS -> MaterialSymbols.FavoriteBorder
        PoWCategory.PUBLIC_CHAT -> MaterialSymbols.Forum
        PoWCategory.GIFT_WRAPS -> MaterialSymbols.MailLock
        PoWCategory.OTHER_PUBLIC -> MaterialSymbols.Public
    }

private fun PoWCategory.titleRes(): StringResource =
    when (this) {
        PoWCategory.SHORT_NOTES -> Res.string.pow_category_short_notes
        PoWCategory.COMMENTS -> Res.string.pow_category_comments
        PoWCategory.REPORTS -> Res.string.pow_category_reports
        PoWCategory.LONG_FORM -> Res.string.pow_category_long_form
        PoWCategory.VOICE -> Res.string.pow_category_voice
        PoWCategory.REPOSTS -> Res.string.pow_category_reposts
        PoWCategory.REACTIONS -> Res.string.pow_category_reactions
        PoWCategory.PUBLIC_CHAT -> Res.string.pow_category_public_chat
        PoWCategory.GIFT_WRAPS -> Res.string.pow_category_gift_wraps
        PoWCategory.OTHER_PUBLIC -> Res.string.pow_category_other_public
    }

@Composable
private fun SignatureTile(
    accountViewModel: AccountViewModel,
    appWideSignature: MutableStateFlow<String>,
) {
    // The account's own signature; until it sets one, the app-wide signature it used before applies.
    val accountSignature by accountViewModel.account.settings.composeSignature
        .collectAsStateWithLifecycle()
    val appWide by appWideSignature.collectAsState()
    val value = accountSignature ?: appWide
    val addClientTag by accountViewModel.account.settings.syncedSettings.security
        .addClientTag
        .collectAsStateWithLifecycle()

    // One preview for both settings that change what a new post carries: the signature at its end
    // and the client tag readers see as "via Amethyst".
    SettingsBlockTile(
        icon = MaterialSymbols.EditNote,
        title = stringRes(Res.string.compose_signature_setting_title),
        description = null,
    ) {
        SignedPostPreview(signature = value, clientTag = addClientTag)
        SpellCheckedOutlinedTextField(
            value = value,
            onValueChange = accountViewModel::updateComposeSignature,
            placeholder = { Text(stringRes(Res.string.compose_signature_setting_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    SettingsDivider()
    SwitchTile(
        icon = MaterialSymbols.Code,
        title = Res.string.add_client_tag_title,
        description = null,
        checked = addClientTag,
        onCheckedChange = accountViewModel::updateAddClientTag,
    )
}

/**
 * A new post as it will go out: wireframe text, the signature in real text at its end (struck-out
 * space when empty), and the "via Amethyst" footer while the client tag is on.
 */
@Composable
private fun SignedPostPreview(
    signature: String,
    clientTag: Boolean,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(12.dp)
                .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WireAvatar(24.dp)
            WireLine(width = 64.dp, height = 8.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
        WireLine()
        WireLine(width = 140.dp)
        if (signature.isNotBlank()) {
            Text(
                text = signature,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(visible = clientTag) {
            Text(
                text = stringRes(Res.string.app_definition_via, "Amethyst"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

@Composable
private fun BooleanSwitchTile(
    flow: MutableStateFlow<BooleanType>,
    icon: MaterialSymbol,
    title: StringResource,
    description: StringResource,
) {
    val value by flow.collectAsState()

    SwitchTile(
        icon = icon,
        title = title,
        description = description,
        checked = value == BooleanType.ALWAYS,
        onCheckedChange = { isOn ->
            flow.tryEmit(if (isOn) BooleanType.ALWAYS else BooleanType.NEVER)
        },
    )
}

@Composable
private fun SwitchTile(
    icon: MaterialSymbol,
    title: StringResource,
    description: StringResource?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsControlRow(
        icon = icon,
        title = stringRes(title),
        description = description?.let { stringRes(it) },
        onClick = { onCheckedChange(!checked) },
    ) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Preview(device = "spec:width=2160px,height=2340px,dpi=440")
@Composable
fun ComposeSettingsScreenPreview() {
    ThemeComparisonColumn {
        ComposeSettingsContent(UiSettingsFlow(), mockAccountViewModel())
    }
}
