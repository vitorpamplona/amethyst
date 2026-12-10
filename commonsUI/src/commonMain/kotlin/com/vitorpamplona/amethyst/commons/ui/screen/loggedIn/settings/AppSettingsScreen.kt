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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.appupdate.ui.AppUpdateSettingsSection
import com.vitorpamplona.amethyst.commons.appupdate.ui.LocalAppUpdates
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.BooleanType
import com.vitorpamplona.amethyst.commons.model.ChatLayoutType
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_COLORS_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LEVEL_COLORS
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.FeatureSetType
import com.vitorpamplona.amethyst.commons.model.FontFamilyType
import com.vitorpamplona.amethyst.commons.model.FontSizeType
import com.vitorpamplona.amethyst.commons.model.MAX_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.MIN_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.NavigationLayoutType
import com.vitorpamplona.amethyst.commons.model.NoteLayoutType
import com.vitorpamplona.amethyst.commons.model.ThemeType
import com.vitorpamplona.amethyst.commons.model.ThreadLevelColor
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.model.normalizeThreadLevelColors
import com.vitorpamplona.amethyst.commons.model.resourceId
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.application_preferences
import com.vitorpamplona.amethyst.commons.resources.automatically_hide_nav_bars
import com.vitorpamplona.amethyst.commons.resources.automatically_hide_nav_bars_description
import com.vitorpamplona.amethyst.commons.resources.automatically_load_images_gifs
import com.vitorpamplona.amethyst.commons.resources.automatically_load_images_gifs_description
import com.vitorpamplona.amethyst.commons.resources.automatically_play_videos
import com.vitorpamplona.amethyst.commons.resources.automatically_play_videos_description
import com.vitorpamplona.amethyst.commons.resources.automatically_show_profile_picture
import com.vitorpamplona.amethyst.commons.resources.automatically_show_profile_picture_description
import com.vitorpamplona.amethyst.commons.resources.automatically_show_url_preview
import com.vitorpamplona.amethyst.commons.resources.automatically_show_url_preview_description
import com.vitorpamplona.amethyst.commons.resources.autoplay_videos
import com.vitorpamplona.amethyst.commons.resources.autoplay_videos_description
import com.vitorpamplona.amethyst.commons.resources.chat_layout
import com.vitorpamplona.amethyst.commons.resources.chat_layout_description
import com.vitorpamplona.amethyst.commons.resources.font_family
import com.vitorpamplona.amethyst.commons.resources.font_family_description
import com.vitorpamplona.amethyst.commons.resources.font_family_monospace_short
import com.vitorpamplona.amethyst.commons.resources.font_family_sans_serif_short
import com.vitorpamplona.amethyst.commons.resources.font_family_serif_short
import com.vitorpamplona.amethyst.commons.resources.font_family_system_short
import com.vitorpamplona.amethyst.commons.resources.font_size
import com.vitorpamplona.amethyst.commons.resources.font_size_description
import com.vitorpamplona.amethyst.commons.resources.language
import com.vitorpamplona.amethyst.commons.resources.language_description
import com.vitorpamplona.amethyst.commons.resources.language_system_default
import com.vitorpamplona.amethyst.commons.resources.navigation_layout
import com.vitorpamplona.amethyst.commons.resources.navigation_layout_description
import com.vitorpamplona.amethyst.commons.resources.navigation_layout_stack
import com.vitorpamplona.amethyst.commons.resources.navigation_layout_tabs
import com.vitorpamplona.amethyst.commons.resources.navigation_layout_windows
import com.vitorpamplona.amethyst.commons.resources.note_layout
import com.vitorpamplona.amethyst.commons.resources.note_layout_description
import com.vitorpamplona.amethyst.commons.resources.reset_to_default
import com.vitorpamplona.amethyst.commons.resources.settings_section_appearance
import com.vitorpamplona.amethyst.commons.resources.settings_section_general
import com.vitorpamplona.amethyst.commons.resources.settings_section_media
import com.vitorpamplona.amethyst.commons.resources.theme
import com.vitorpamplona.amethyst.commons.resources.theme_description
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled_description
import com.vitorpamplona.amethyst.commons.resources.thread_level_color_picker_title
import com.vitorpamplona.amethyst.commons.resources.thread_level_colors
import com.vitorpamplona.amethyst.commons.resources.thread_level_colors_description
import com.vitorpamplona.amethyst.commons.resources.thread_level_swatch_description
import com.vitorpamplona.amethyst.commons.resources.thread_line_gap
import com.vitorpamplona.amethyst.commons.resources.thread_line_gap_description
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_complete_short
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_performance_short
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_simplified_short
import com.vitorpamplona.amethyst.commons.resources.ui_style
import com.vitorpamplona.amethyst.commons.resources.ui_style_description
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering_description
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering_restart
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.SpinnerSelectionDialog
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.platform.DisplayServerChoice
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SegmentedChoiceTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsBlockTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsControlRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsStepper
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.ui.theme.contentColorOnAccent
import com.vitorpamplona.amethyst.commons.ui.theme.isLight
import com.vitorpamplona.amethyst.commons.ui.theme.replyBarColor
import com.vitorpamplona.amethyst.commons.ui.theme.replyLevelStyle
import com.vitorpamplona.amethyst.commons.ui.theme.toFontFamily
import com.vitorpamplona.amethyst.commons.ui.thread.drawReplyLevel
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.StringResource

@Composable
fun SettingsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(id = Res.string.application_preferences), nav)
        },
    ) {
        SettingsScreen(accountViewModel.settings.uiSettingsFlow, Modifier.padding(it))
    }
}

// Full-screen preview: the real top bar + the redesigned content, shown side by side in dark and
// light so both grounds (and the card-hairline contrast) can be eyeballed at once.
@Preview(name = "UI Preferences", device = "spec:width=2160px,height=2340px,dpi=440")
@Composable
fun SettingsScreenPreview() {
    ThemeComparisonRow {
        Scaffold(
            topBar = {
                TopBarWithBackButton(stringRes(id = Res.string.application_preferences), EmptyNav())
            },
        ) { padding ->
            SettingsScreen(UiSettingsFlow(), Modifier.padding(padding))
        }
    }
}

@Composable
fun SettingsScreen(
    sharedPrefs: UiSettingsFlow,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsSection(Res.string.settings_section_appearance) {
            ThemeTile(sharedPrefs)
            SettingsDivider()
            AccentColorTile(sharedPrefs.accentColor, accountSettings = null)
            SettingsDivider()
            FontFamilyTile(sharedPrefs)
            SettingsDivider()
            FontSizeTile(sharedPrefs)
            SettingsDivider()
            ThreadColorsToggleTile(sharedPrefs)
            SettingsDivider()
            ThreadLineGapTile(sharedPrefs)
            SettingsDivider()
            ThreadLevelColorsTile(sharedPrefs)
        }

        SettingsSection(Res.string.settings_section_media) {
            ImagePreviewTile(sharedPrefs)
            SettingsDivider()
            VideoPlaybackTile(sharedPrefs)
            SettingsDivider()
            AutoplayVideosTile(sharedPrefs)
            SettingsDivider()
            UrlPreviewTile(sharedPrefs)
            SettingsDivider()
            ProfilePictureTile(sharedPrefs)
        }

        SettingsSection(Res.string.settings_section_general) {
            // Empty where the platform has no language list (desktop): no row rather than a blank one.
            val languageEntries = LocalAppPlatform.current.rememberAppLanguages()
            if (languageEntries.isNotEmpty()) {
                LanguageTile(sharedPrefs, languageEntries)
                SettingsDivider()
            }
            UiModeTile(sharedPrefs)
            SettingsDivider()
            NoteLayoutTile(sharedPrefs)
            SettingsDivider()
            ChatLayoutTile(sharedPrefs)
            SettingsDivider()
            ImmersiveScrollingTile(sharedPrefs)
            val layouts = LocalAppPlatform.current.navigationLayouts
            if (layouts.size > 1) {
                SettingsDivider()
                NavigationLayoutTile(sharedPrefs, layouts)
            }
            LocalAppPlatform.current.displayServerChoice?.let {
                SettingsDivider()
                XWaylandTile(it)
            }
        }

        LocalAppUpdates.current?.let { AppUpdateSettingsSection(it) }
    }
}

/** A [SettingsControlRow] with a [Switch] backed by a [BooleanType] flow (ALWAYS ⇔ on). */
@Composable
private fun BooleanSwitchTile(
    flow: MutableStateFlow<BooleanType>,
    icon: MaterialSymbol,
    title: StringResource,
    description: StringResource,
) {
    val value by flow.collectAsState()
    val checked = value == BooleanType.ALWAYS
    // Explicit Unit return: tryEmit returns Boolean, so the lambda would otherwise infer as
    // (Boolean) -> Boolean and not fit Switch.onCheckedChange / SettingsControlRow.onClick.
    val toggle: (Boolean) -> Unit = { isOn -> flow.tryEmit(if (isOn) BooleanType.ALWAYS else BooleanType.NEVER) }

    SettingsControlRow(
        icon = icon,
        title = stringRes(title),
        description = stringRes(description),
        onClick = { toggle(!checked) },
    ) {
        Switch(checked = checked, onCheckedChange = toggle)
    }
}

@Composable
private fun ResetDefaultButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val label = stringRes(Res.string.reset_to_default)
    HoverTooltip(label) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
        ) {
            Icon(
                symbol = MaterialSymbols.RestartAlt,
                contentDescription = label,
                modifier = Modifier.size(18.dp),
                tint =
                    if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
            )
        }
    }
}

@Composable
private fun ThreadColorsToggleTile(sharedPrefs: UiSettingsFlow) {
    val enabled by sharedPrefs.threadColorsEnabled.collectAsState()
    val toggle: (Boolean) -> Unit = { sharedPrefs.threadColorsEnabled.tryEmit(it) }

    SettingsControlRow(
        icon = MaterialSymbols.Forum,
        title = stringRes(Res.string.thread_colors_enabled),
        description = stringRes(Res.string.thread_colors_enabled_description),
        onClick = { toggle(!enabled) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ResetDefaultButton(enabled = enabled != DEFAULT_THREAD_COLORS_ENABLED) {
                sharedPrefs.threadColorsEnabled.tryEmit(DEFAULT_THREAD_COLORS_ENABLED)
            }
            Switch(checked = enabled, onCheckedChange = toggle)
        }
    }
}

@Composable
private fun ThreadLineGapTile(sharedPrefs: UiSettingsFlow) {
    val gapDp by sharedPrefs.threadLineGapDp.collectAsState()
    val colorsEnabled by sharedPrefs.threadColorsEnabled.collectAsState()
    val rawColors by sharedPrefs.threadLevelColors.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val previewStyle =
        remember(scheme.isLight, colorsEnabled, gapDp, rawColors) {
            scheme.replyLevelStyle(colorsEnabled, gapDp, normalizeThreadLevelColors(rawColors).toImmutableList())
        }

    SettingsBlockTile(
        icon = MaterialSymbols.Tune,
        title = stringRes(Res.string.thread_line_gap),
        description = stringRes(Res.string.thread_line_gap_description),
        headerTrailing = {
            ResetDefaultButton(enabled = gapDp != DEFAULT_THREAD_LINE_GAP_DP) {
                sharedPrefs.threadLineGapDp.tryEmit(DEFAULT_THREAD_LINE_GAP_DP)
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.background)
                        .border(0.5.dp, scheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .height(22.dp)
                            .drawReplyLevel(level = 7, style = previewStyle, isFocused = true),
                )
            }
            SettingsStepper(
                value = gapDp,
                min = MIN_THREAD_LINE_GAP_DP,
                max = MAX_THREAD_LINE_GAP_DP,
                onValueChange = { sharedPrefs.threadLineGapDp.tryEmit(it.coerceIn(MIN_THREAD_LINE_GAP_DP, MAX_THREAD_LINE_GAP_DP)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadLevelColorsTile(sharedPrefs: UiSettingsFlow) {
    val colorsEnabled by sharedPrefs.threadColorsEnabled.collectAsState()
    val rawColors by sharedPrefs.threadLevelColors.collectAsState()
    val levelColors = remember(rawColors) { normalizeThreadLevelColors(rawColors) }
    val isLight = MaterialTheme.colorScheme.isLight
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    SettingsBlockTile(
        icon = MaterialSymbols.Circle,
        title = stringRes(Res.string.thread_level_colors),
        description = stringRes(Res.string.thread_level_colors_description),
        headerTrailing = {
            ResetDefaultButton(enabled = levelColors != DEFAULT_THREAD_LEVEL_COLORS) {
                editingIndex = null
                sharedPrefs.threadLevelColors.tryEmit(DEFAULT_THREAD_LEVEL_COLORS)
            }
        },
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            levelColors.forEachIndexed { index, currentColor ->
                val depth = index + 1
                val swatchColor = currentColor.replyBarColor(isLight).copy(alpha = 1f)
                val isEditing = editingIndex == index
                val a11yLabel = stringRes(Res.string.thread_level_swatch_description, depth, stringRes(currentColor.resourceId))

                Box {
                    ThreadColorCircle(
                        size = 34.dp,
                        color = if (colorsEnabled) swatchColor else swatchColor.copy(alpha = 0.4f),
                        selected = isEditing,
                        enabled = colorsEnabled,
                        description = a11yLabel,
                        onClick = { editingIndex = index },
                    ) {
                        Text(
                            text = depth.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = contentColorOnAccent(swatchColor).copy(alpha = if (colorsEnabled) 1f else 0.5f),
                        )
                    }

                    RoundedDropdownMenu(
                        expanded = isEditing,
                        onDismissRequest = { editingIndex = null },
                    ) {
                        RoundedMenuSection {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringRes(Res.string.thread_level_color_picker_title, depth),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                ThreadLevelColor.entries.chunked(5).forEach { rowColors ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowColors.forEach { option ->
                                            val optionColor = option.replyBarColor(isLight).copy(alpha = 1f)
                                            val selected = option == currentColor
                                            ThreadColorCircle(
                                                size = 32.dp,
                                                color = optionColor,
                                                selected = selected,
                                                enabled = true,
                                                description = stringRes(option.resourceId),
                                                onClick = {
                                                    val updated = levelColors.toMutableList()
                                                    updated[index] = option
                                                    sharedPrefs.threadLevelColors.tryEmit(updated.toList())
                                                    editingIndex = null
                                                },
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        symbol = MaterialSymbols.Done,
                                                        contentDescription = null,
                                                        tint = contentColorOnAccent(optionColor),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadColorCircle(
    size: Dp,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
                .then(
                    if (selected) {
                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    } else {
                        Modifier
                    },
                ).then(
                    if (enabled) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                ).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun ThemeTile(sharedPrefs: UiSettingsFlow) {
    val theme by sharedPrefs.theme.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.BrightnessMedium,
        title = Res.string.theme,
        description = Res.string.theme_description,
        options = ThemeType.entries,
        labelRes = { it.resourceId },
        selected = theme,
        onSelect = { sharedPrefs.theme.tryEmit(it) },
    )
}

// Shorter labels for the 3–4-up segmented rows.
private fun FontFamilyType.shortLabelRes(): StringResource =
    when (this) {
        FontFamilyType.SYSTEM -> Res.string.font_family_system_short
        FontFamilyType.SANS_SERIF -> Res.string.font_family_sans_serif_short
        FontFamilyType.SERIF -> Res.string.font_family_serif_short
        FontFamilyType.MONOSPACE -> Res.string.font_family_monospace_short
    }

private fun FeatureSetType.shortLabelRes(): StringResource =
    when (this) {
        FeatureSetType.COMPLETE -> Res.string.ui_feature_set_type_complete_short
        FeatureSetType.SIMPLIFIED -> Res.string.ui_feature_set_type_simplified_short
        FeatureSetType.PERFORMANCE -> Res.string.ui_feature_set_type_performance_short
    }

@Composable
private fun FontFamilyTile(sharedPrefs: UiSettingsFlow) {
    val fontFamily by sharedPrefs.fontFamily.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Description,
        title = Res.string.font_family,
        description = Res.string.font_family_description,
        options = FontFamilyType.entries,
        labelRes = { it.shortLabelRes() },
        selected = fontFamily,
        onSelect = { sharedPrefs.fontFamily.tryEmit(it) },
        // Draw each option's name in the very typeface it selects.
        optionTextStyle = { LocalTextStyle.current.copy(fontFamily = it.toFontFamily() ?: FontFamily.Default) },
    )
}

@Composable
private fun FontSizeTile(sharedPrefs: UiSettingsFlow) {
    val fontSize by sharedPrefs.fontSize.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.ZoomOutMap,
        title = Res.string.font_size,
        description = Res.string.font_size_description,
        options = FontSizeType.entries,
        labelRes = { it.resourceId },
        selected = fontSize,
        onSelect = { sharedPrefs.fontSize.tryEmit(it) },
        // Scale each label to preview its size — Small looks small, Huge looks huge. A small 13sp
        // base keeps the spread gentle (~11–17sp) so the row stays tidy instead of lurching taller.
        optionTextStyle = { LocalTextStyle.current.copy(fontSize = 13.sp * it.scale) },
    )
}

@Composable
private fun UiModeTile(sharedPrefs: UiSettingsFlow) {
    val featureSet by sharedPrefs.featureSet.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Tune,
        title = Res.string.ui_style,
        description = Res.string.ui_style_description,
        options = FeatureSetType.entries,
        labelRes = { it.shortLabelRes() },
        selected = featureSet,
        onSelect = { sharedPrefs.featureSet.tryEmit(it) },
    )
}

@Composable
private fun NoteLayoutTile(sharedPrefs: UiSettingsFlow) {
    val noteLayout by sharedPrefs.noteLayout.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.AutoMirrored.Feed,
        title = Res.string.note_layout,
        description = Res.string.note_layout_description,
        options = NoteLayoutType.entries,
        labelRes = { it.resourceId },
        selected = noteLayout,
        onSelect = { sharedPrefs.noteLayout.tryEmit(it) },
    )
}

@Composable
private fun ChatLayoutTile(sharedPrefs: UiSettingsFlow) {
    val chatLayout by sharedPrefs.chatLayout.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.AutoMirrored.Chat,
        title = Res.string.chat_layout,
        description = Res.string.chat_layout_description,
        options = ChatLayoutType.entries,
        labelRes = { it.resourceId },
        selected = chatLayout,
        onSelect = { sharedPrefs.chatLayout.tryEmit(it) },
    )
}

@Composable
private fun ImagePreviewTile(sharedPrefs: UiSettingsFlow) {
    val value by sharedPrefs.automaticallyShowImages.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Image,
        title = Res.string.automatically_load_images_gifs,
        description = Res.string.automatically_load_images_gifs_description,
        options = connectivityOptions(value),
        labelRes = { it.shortLabelRes() },
        selected = value,
        onSelect = { sharedPrefs.automaticallyShowImages.tryEmit(it) },
    )
}

@Composable
private fun VideoPlaybackTile(sharedPrefs: UiSettingsFlow) {
    val value by sharedPrefs.automaticallyStartPlayback.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Videocam,
        title = Res.string.automatically_play_videos,
        description = Res.string.automatically_play_videos_description,
        options = connectivityOptions(value),
        labelRes = { it.shortLabelRes() },
        selected = value,
        onSelect = { sharedPrefs.automaticallyStartPlayback.tryEmit(it) },
    )
}

@Composable
private fun UrlPreviewTile(sharedPrefs: UiSettingsFlow) {
    val value by sharedPrefs.automaticallyShowUrlPreview.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Link,
        title = Res.string.automatically_show_url_preview,
        description = Res.string.automatically_show_url_preview_description,
        options = connectivityOptions(value),
        labelRes = { it.shortLabelRes() },
        selected = value,
        onSelect = { sharedPrefs.automaticallyShowUrlPreview.tryEmit(it) },
    )
}

@Composable
private fun ProfilePictureTile(sharedPrefs: UiSettingsFlow) {
    val value by sharedPrefs.automaticallyShowProfilePictures.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.AccountCircle,
        title = Res.string.automatically_show_profile_picture,
        description = Res.string.automatically_show_profile_picture_description,
        options = connectivityOptions(value),
        labelRes = { it.shortLabelRes() },
        selected = value,
        onSelect = { sharedPrefs.automaticallyShowProfilePictures.tryEmit(it) },
    )
}

@Composable
private fun AutoplayVideosTile(sharedPrefs: UiSettingsFlow) {
    BooleanSwitchTile(
        flow = sharedPrefs.automaticallyPlayVideos,
        icon = MaterialSymbols.PlayCircle,
        title = Res.string.autoplay_videos,
        description = Res.string.autoplay_videos_description,
    )
}

@Composable
private fun ImmersiveScrollingTile(sharedPrefs: UiSettingsFlow) {
    BooleanSwitchTile(
        flow = sharedPrefs.automaticallyHideNavigationBars,
        icon = MaterialSymbols.Fullscreen,
        title = Res.string.automatically_hide_nav_bars,
        description = Res.string.automatically_hide_nav_bars_description,
    )
}

@Composable
private fun NavigationLayoutTile(
    sharedPrefs: UiSettingsFlow,
    layouts: List<NavigationLayoutType>,
) {
    val layout by sharedPrefs.navigationLayout.collectAsState()
    SegmentedChoiceTile(
        icon = MaterialSymbols.Dashboard,
        title = Res.string.navigation_layout,
        description = Res.string.navigation_layout_description,
        options = layouts,
        labelRes = {
            when (it) {
                // The deck is never offered: older builds' deck runs as the stack, its columns in the dock.
                NavigationLayoutType.STACK, NavigationLayoutType.DECK -> Res.string.navigation_layout_stack

                NavigationLayoutType.TABS -> Res.string.navigation_layout_tabs

                NavigationLayoutType.WINDOWS -> Res.string.navigation_layout_windows
            }
        },
        selected = layout,
        onSelect = { sharedPrefs.navigationLayout.tryEmit(it) },
    )
}

@Composable
private fun XWaylandTile(choice: DisplayServerChoice) {
    val prefer by choice.preferXWayland.collectAsState()
    SettingsControlRow(
        icon = MaterialSymbols.DesktopWindows,
        title = stringRes(Res.string.xwayland_rendering),
        // Read once at startup: say so while the switch and the running app disagree.
        description = stringRes(if (prefer != choice.usingXWayland) Res.string.xwayland_rendering_restart else Res.string.xwayland_rendering_description),
        onClick = { choice.setPreferXWayland(!prefer) },
    ) {
        Switch(checked = prefer, onCheckedChange = choice::setPreferXWayland)
    }
}

// Language can't be a segmented row (50+ locales), so it reads as a disclosure row — icon + title +
// the current language on the right + a chevron — and tapping anywhere opens the picker dialog. That
// matches the app's other "opens a picker" rows instead of leaving a lone text-field dropdown here.
//
// The first option, "System default", stores null: the app then follows the phone's language.
@Composable
private fun LanguageTile(
    sharedPrefs: UiSettingsFlow,
    languageEntries: ImmutableMap<String, String>,
) {
    val systemDefault = stringRes(Res.string.language_system_default)
    // (label, tag) per dialog row; the tag is what a pick stores.
    val options: List<Pair<String, String?>> =
        remember(languageEntries, systemDefault) { listOf(systemDefault to null) + languageEntries.toList() }
    val languageList = remember(options) { options.map { TitleExplainer(it.first) }.toImmutableList() }

    val language by sharedPrefs.preferredLanguage.collectAsState()
    val currentLabel = languageLabel(languageEntries, language) ?: systemDefault

    var showPicker by remember { mutableStateOf(false) }

    SettingsControlRow(
        icon = MaterialSymbols.Language,
        title = stringRes(Res.string.language),
        description = stringRes(Res.string.language_description),
        onClick = { showPicker = true },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
            Icon(
                symbol = MaterialSymbols.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(20.dp),
            )
        }
    }

    if (showPicker) {
        SpinnerSelectionDialog(
            options = languageList,
            onDismiss = { showPicker = false },
        ) { index ->
            showPicker = false
            sharedPrefs.preferredLanguage.tryEmit(options[index].second)
        }
    }
}

/**
 * The display name for the stored [language] tag, or null when the app follows the system.
 * Exact tag first, then its language subtag ("de-AT" → "Deutsch"), else the tag itself. A
 * per-app list of several locales ("fr,de", only settable through adb) is named by its first.
 *
 * [entries] maps display name to tag, as [com.vitorpamplona.amethyst.commons.ui.platform.AppPlatform.rememberAppLanguages]
 * returns it. The system locale is deliberately not consulted: with no stored tag the row says
 * "System default", whatever language that currently resolves to.
 */
fun languageLabel(
    entries: Map<String, String>,
    language: String?,
): String? {
    if (language == null) return null
    val first = language.substringBefore(',')
    val subtag = first.substringBefore('-')
    val match = entries.entries.firstOrNull { it.value == first } ?: entries.entries.firstOrNull { it.value == subtag }
    return match?.key ?: language
}
