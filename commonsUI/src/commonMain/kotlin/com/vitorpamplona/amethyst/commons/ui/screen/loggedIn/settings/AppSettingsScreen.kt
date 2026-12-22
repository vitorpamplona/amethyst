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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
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
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_FAB_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_FOCUSED_HIGHLIGHT_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LEVEL_COLORS
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_OP_BADGE_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_OWN_HIGHLIGHT_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_PIN_SELF_CHAIN_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_TP_BADGE_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_UNREAD_DOTS_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_YOU_BADGE_ENABLED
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
import com.vitorpamplona.amethyst.commons.resources.bottom_bar_settings_restore_default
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
import com.vitorpamplona.amethyst.commons.resources.settings_section_appearance
import com.vitorpamplona.amethyst.commons.resources.settings_section_general
import com.vitorpamplona.amethyst.commons.resources.settings_section_media
import com.vitorpamplona.amethyst.commons.resources.settings_section_threads
import com.vitorpamplona.amethyst.commons.resources.theme
import com.vitorpamplona.amethyst.commons.resources.theme_description
import com.vitorpamplona.amethyst.commons.resources.thread_badge_op
import com.vitorpamplona.amethyst.commons.resources.thread_badge_tp
import com.vitorpamplona.amethyst.commons.resources.thread_badge_you
import com.vitorpamplona.amethyst.commons.resources.thread_color_default
import com.vitorpamplona.amethyst.commons.resources.thread_color_off
import com.vitorpamplona.amethyst.commons.resources.thread_color_opened_post
import com.vitorpamplona.amethyst.commons.resources.thread_color_swatch_description
import com.vitorpamplona.amethyst.commons.resources.thread_color_your_post
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled_description
import com.vitorpamplona.amethyst.commons.resources.thread_fab_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_fab_enabled_description
import com.vitorpamplona.amethyst.commons.resources.thread_highlight_colors_description
import com.vitorpamplona.amethyst.commons.resources.thread_highlight_colors_title
import com.vitorpamplona.amethyst.commons.resources.thread_level_color_picker_title
import com.vitorpamplona.amethyst.commons.resources.thread_level_colors
import com.vitorpamplona.amethyst.commons.resources.thread_level_colors_description
import com.vitorpamplona.amethyst.commons.resources.thread_level_swatch_description
import com.vitorpamplona.amethyst.commons.resources.thread_line_gap
import com.vitorpamplona.amethyst.commons.resources.thread_line_gap_description
import com.vitorpamplona.amethyst.commons.resources.thread_pin_self_chain_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_pin_self_chain_enabled_description
import com.vitorpamplona.amethyst.commons.resources.thread_role_badges_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_role_badges_enabled_description
import com.vitorpamplona.amethyst.commons.resources.thread_unread_dots_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_unread_dots_enabled_description
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_complete_short
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_performance_short
import com.vitorpamplona.amethyst.commons.resources.ui_feature_set_type_simplified_short
import com.vitorpamplona.amethyst.commons.resources.ui_style
import com.vitorpamplona.amethyst.commons.resources.ui_style_description
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering_description
import com.vitorpamplona.amethyst.commons.resources.xwayland_rendering_restart
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuRow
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
        }

        ThreadSettingsSection(sharedPrefs)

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadSettingsSection(sharedPrefs: UiSettingsFlow) {
    val colorsEnabled by sharedPrefs.threadColorsEnabled.collectAsState()
    val gapDp by sharedPrefs.threadLineGapDp.collectAsState()
    val levelColors by sharedPrefs.threadLevelColors.collectAsState()
    val opBadgeEnabled by sharedPrefs.threadOpBadgeEnabled.collectAsState()
    val tpBadgeEnabled by sharedPrefs.threadTpBadgeEnabled.collectAsState()
    val youBadgeEnabled by sharedPrefs.threadYouBadgeEnabled.collectAsState()
    val ownHighlightEnabled by sharedPrefs.threadOwnHighlightEnabled.collectAsState()
    val focusedHighlightEnabled by sharedPrefs.threadFocusedHighlightEnabled.collectAsState()
    val unreadDotsEnabled by sharedPrefs.threadUnreadDotsEnabled.collectAsState()
    val fabEnabled by sharedPrefs.threadFabEnabled.collectAsState()
    val pinSelfChainEnabled by sharedPrefs.threadPinSelfChainEnabled.collectAsState()
    val opBadgeColor by sharedPrefs.threadOpBadgeColor.collectAsState()
    val tpBadgeColor by sharedPrefs.threadTpBadgeColor.collectAsState()
    val youBadgeColor by sharedPrefs.threadYouBadgeColor.collectAsState()
    val ownHighlightColor by sharedPrefs.threadOwnHighlightColor.collectAsState()
    val focusedPostColor by sharedPrefs.threadFocusedPostColor.collectAsState()
    val isDirty =
        colorsEnabled != DEFAULT_THREAD_COLORS_ENABLED ||
            gapDp != DEFAULT_THREAD_LINE_GAP_DP ||
            levelColors != DEFAULT_THREAD_LEVEL_COLORS ||
            opBadgeEnabled != DEFAULT_THREAD_OP_BADGE_ENABLED ||
            tpBadgeEnabled != DEFAULT_THREAD_TP_BADGE_ENABLED ||
            youBadgeEnabled != DEFAULT_THREAD_YOU_BADGE_ENABLED ||
            ownHighlightEnabled != DEFAULT_THREAD_OWN_HIGHLIGHT_ENABLED ||
            focusedHighlightEnabled != DEFAULT_THREAD_FOCUSED_HIGHLIGHT_ENABLED ||
            unreadDotsEnabled != DEFAULT_THREAD_UNREAD_DOTS_ENABLED ||
            fabEnabled != DEFAULT_THREAD_FAB_ENABLED ||
            pinSelfChainEnabled != DEFAULT_THREAD_PIN_SELF_CHAIN_ENABLED ||
            opBadgeColor != null ||
            tpBadgeColor != null ||
            youBadgeColor != null ||
            ownHighlightColor != null ||
            focusedPostColor != null

    Column {
        SettingsSection(Res.string.settings_section_threads) {
            SettingsSwitchTile(
                icon = MaterialSymbols.Forum,
                title = Res.string.thread_colors_enabled,
                description = Res.string.thread_colors_enabled_description,
                checked = colorsEnabled,
                onCheckedChange = { sharedPrefs.threadColorsEnabled.tryEmit(it) },
            )
            SettingsDivider()
            ThreadLineGapTile(
                gapDp = gapDp,
                colorsEnabled = colorsEnabled,
                levelColors = levelColors,
                onGapChange = { sharedPrefs.threadLineGapDp.tryEmit(it) },
            )
            SettingsDivider()
            ThreadLevelColorsTile(
                colorsEnabled = colorsEnabled,
                levelColors = levelColors,
                onPaletteChange = { sharedPrefs.threadLevelColors.tryEmit(it) },
            )
            SettingsDivider()
            SettingsBlockTile(
                icon = MaterialSymbols.Forum,
                title = stringRes(Res.string.thread_role_badges_enabled),
                description = stringRes(Res.string.thread_role_badges_enabled_description),
            ) {
                val scheme = MaterialTheme.colorScheme
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ThreadBadgeToggleChip(
                            label = Res.string.thread_badge_op,
                            selected = opBadgeEnabled,
                            onToggle = { sharedPrefs.threadOpBadgeEnabled.tryEmit(!opBadgeEnabled) },
                        )
                        ThreadBadgeToggleChip(
                            label = Res.string.thread_badge_tp,
                            selected = tpBadgeEnabled,
                            onToggle = { sharedPrefs.threadTpBadgeEnabled.tryEmit(!tpBadgeEnabled) },
                        )
                        ThreadBadgeToggleChip(
                            label = Res.string.thread_badge_you,
                            selected = youBadgeEnabled,
                            onToggle = { sharedPrefs.threadYouBadgeEnabled.tryEmit(!youBadgeEnabled) },
                        )
                    }
                    ThreadColorSwatchesRow(
                        entries =
                            listOf(
                                ThreadHighlightColorEntry(
                                    key = "op",
                                    label = stringRes(Res.string.thread_badge_op),
                                    selectedColor = opBadgeColor,
                                    defaultColor = scheme.primary,
                                    enabled = opBadgeEnabled,
                                    isHighlightOn = true,
                                    onSelect = { sharedPrefs.threadOpBadgeColor.tryEmit(it) },
                                ),
                                ThreadHighlightColorEntry(
                                    key = "tp",
                                    label = stringRes(Res.string.thread_badge_tp),
                                    selectedColor = tpBadgeColor,
                                    defaultColor = scheme.secondary,
                                    enabled = tpBadgeEnabled,
                                    isHighlightOn = true,
                                    onSelect = { sharedPrefs.threadTpBadgeColor.tryEmit(it) },
                                ),
                                ThreadHighlightColorEntry(
                                    key = "you",
                                    label = stringRes(Res.string.thread_badge_you),
                                    selectedColor = youBadgeColor,
                                    defaultColor = scheme.tertiary,
                                    enabled = youBadgeEnabled,
                                    isHighlightOn = true,
                                    onSelect = { sharedPrefs.threadYouBadgeColor.tryEmit(it) },
                                ),
                            ),
                    )
                }
            }
            SettingsDivider()
            ThreadHighlightPostsTile(
                ownHighlightEnabled = ownHighlightEnabled,
                focusedHighlightEnabled = focusedHighlightEnabled,
                ownHighlightColor = ownHighlightColor,
                focusedPostColor = focusedPostColor,
                onOwnHighlightEnabled = { sharedPrefs.threadOwnHighlightEnabled.tryEmit(it) },
                onFocusedHighlightEnabled = { sharedPrefs.threadFocusedHighlightEnabled.tryEmit(it) },
                onOwnHighlightColor = { sharedPrefs.threadOwnHighlightColor.tryEmit(it) },
                onFocusedPostColor = { sharedPrefs.threadFocusedPostColor.tryEmit(it) },
            )
            SettingsDivider()
            SettingsSwitchTile(
                icon = MaterialSymbols.Circle,
                title = Res.string.thread_unread_dots_enabled,
                description = Res.string.thread_unread_dots_enabled_description,
                checked = unreadDotsEnabled,
                onCheckedChange = { sharedPrefs.threadUnreadDotsEnabled.tryEmit(it) },
            )
            SettingsDivider()
            SettingsSwitchTile(
                icon = MaterialSymbols.ArrowUpward,
                title = Res.string.thread_fab_enabled,
                description = Res.string.thread_fab_enabled_description,
                checked = fabEnabled,
                onCheckedChange = { sharedPrefs.threadFabEnabled.tryEmit(it) },
            )
            SettingsDivider()
            SettingsSwitchTile(
                icon = MaterialSymbols.FilterAlt,
                title = Res.string.thread_pin_self_chain_enabled,
                description = Res.string.thread_pin_self_chain_enabled_description,
                checked = pinSelfChainEnabled,
                onCheckedChange = { sharedPrefs.threadPinSelfChainEnabled.tryEmit(it) },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                enabled = isDirty,
                onClick = {
                    sharedPrefs.threadColorsEnabled.tryEmit(DEFAULT_THREAD_COLORS_ENABLED)
                    sharedPrefs.threadLineGapDp.tryEmit(DEFAULT_THREAD_LINE_GAP_DP)
                    sharedPrefs.threadLevelColors.tryEmit(DEFAULT_THREAD_LEVEL_COLORS)
                    sharedPrefs.threadOpBadgeEnabled.tryEmit(DEFAULT_THREAD_OP_BADGE_ENABLED)
                    sharedPrefs.threadTpBadgeEnabled.tryEmit(DEFAULT_THREAD_TP_BADGE_ENABLED)
                    sharedPrefs.threadYouBadgeEnabled.tryEmit(DEFAULT_THREAD_YOU_BADGE_ENABLED)
                    sharedPrefs.threadOwnHighlightEnabled.tryEmit(DEFAULT_THREAD_OWN_HIGHLIGHT_ENABLED)
                    sharedPrefs.threadFocusedHighlightEnabled.tryEmit(DEFAULT_THREAD_FOCUSED_HIGHLIGHT_ENABLED)
                    sharedPrefs.threadUnreadDotsEnabled.tryEmit(DEFAULT_THREAD_UNREAD_DOTS_ENABLED)
                    sharedPrefs.threadFabEnabled.tryEmit(DEFAULT_THREAD_FAB_ENABLED)
                    sharedPrefs.threadPinSelfChainEnabled.tryEmit(DEFAULT_THREAD_PIN_SELF_CHAIN_ENABLED)
                    sharedPrefs.threadOpBadgeColor.tryEmit(null)
                    sharedPrefs.threadTpBadgeColor.tryEmit(null)
                    sharedPrefs.threadYouBadgeColor.tryEmit(null)
                    sharedPrefs.threadOwnHighlightColor.tryEmit(null)
                    sharedPrefs.threadFocusedPostColor.tryEmit(null)
                },
            ) {
                Text(stringRes(Res.string.bottom_bar_settings_restore_default))
            }
        }
    }
}

@Composable
private fun ThreadBadgeToggleChip(
    label: StringResource,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onToggle,
        leadingIcon =
            if (selected) {
                { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
            } else {
                null
            },
        label = { Text(stringRes(label)) },
    )
}

@Composable
private fun ThreadLineGapTile(
    gapDp: Int,
    colorsEnabled: Boolean,
    levelColors: List<ThreadLevelColor>,
    onGapChange: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val previewStyle =
        remember(scheme.isLight, scheme.primary, colorsEnabled, gapDp, levelColors) {
            scheme.replyLevelStyle(colorsEnabled, gapDp, levelColors.toImmutableList())
        }

    SettingsBlockTile(
        icon = MaterialSymbols.Tune,
        title = stringRes(Res.string.thread_line_gap),
        description = stringRes(Res.string.thread_line_gap_description),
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
                onValueChange = onGapChange,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadLevelColorsTile(
    colorsEnabled: Boolean,
    levelColors: List<ThreadLevelColor>,
    onPaletteChange: (List<ThreadLevelColor>) -> Unit,
) {
    val isLight = MaterialTheme.colorScheme.isLight
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    SettingsBlockTile(
        icon = MaterialSymbols.Circle,
        title = stringRes(Res.string.thread_level_colors),
        description = stringRes(Res.string.thread_level_colors_description),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            levelColors.forEachIndexed { index, currentColor ->
                val depth = index + 1
                val swatchColor = currentColor.replyBarColor(isLight).copy(alpha = 1f)
                val isEditing = editingIndex == index
                val a11yLabel = stringRes(Res.string.thread_level_swatch_description, depth, stringRes(currentColor.resourceId))

                Box {
                    ColorSwatchCircle(
                        visualSize = 34.dp,
                        color = if (colorsEnabled) swatchColor else swatchColor.copy(alpha = 0.4f),
                        selected = isEditing,
                        enabled = colorsEnabled,
                        description = a11yLabel,
                        role = Role.Button,
                        onClick = { editingIndex = index },
                    ) {
                        Text(
                            text = depth.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = contentColorOnAccent(swatchColor).copy(alpha = if (colorsEnabled) 1f else 0.5f),
                        )
                    }

                    ThreadColorPickerMenu(
                        expanded = isEditing,
                        title = stringRes(Res.string.thread_level_color_picker_title, depth),
                        currentColor = currentColor,
                        isLight = isLight,
                        onDismiss = { editingIndex = null },
                        onSelect = { option ->
                            onPaletteChange(
                                levelColors.toMutableList().apply { set(index, option) }.toList(),
                            )
                            editingIndex = null
                        },
                    )
                }
            }
        }
    }
}

private data class ThreadHighlightColorEntry(
    val key: String,
    val label: String,
    val selectedColor: ThreadLevelColor?,
    val defaultColor: Color,
    val enabled: Boolean,
    val isHighlightOn: Boolean,
    val onTurnOff: (() -> Unit)? = null,
    val onSelect: (ThreadLevelColor?) -> Unit,
)

@Composable
private fun ThreadHighlightPostsTile(
    ownHighlightEnabled: Boolean,
    focusedHighlightEnabled: Boolean,
    ownHighlightColor: ThreadLevelColor?,
    focusedPostColor: ThreadLevelColor?,
    onOwnHighlightEnabled: (Boolean) -> Unit,
    onFocusedHighlightEnabled: (Boolean) -> Unit,
    onOwnHighlightColor: (ThreadLevelColor?) -> Unit,
    onFocusedPostColor: (ThreadLevelColor?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsBlockTile(
        icon = MaterialSymbols.Tune,
        title = stringRes(Res.string.thread_highlight_colors_title),
        description = stringRes(Res.string.thread_highlight_colors_description),
    ) {
        ThreadColorSwatchesRow(
            entries =
                listOf(
                    ThreadHighlightColorEntry(
                        key = "own",
                        label = stringRes(Res.string.thread_color_your_post),
                        selectedColor = ownHighlightColor,
                        defaultColor = scheme.tertiary,
                        enabled = true,
                        isHighlightOn = ownHighlightEnabled,
                        onTurnOff = { onOwnHighlightEnabled(false) },
                        onSelect = { color ->
                            onOwnHighlightEnabled(true)
                            onOwnHighlightColor(color)
                        },
                    ),
                    ThreadHighlightColorEntry(
                        key = "focused",
                        label = stringRes(Res.string.thread_color_opened_post),
                        selectedColor = focusedPostColor,
                        defaultColor = scheme.primary,
                        enabled = true,
                        isHighlightOn = focusedHighlightEnabled,
                        onTurnOff = { onFocusedHighlightEnabled(false) },
                        onSelect = { color ->
                            onFocusedHighlightEnabled(true)
                            onFocusedPostColor(color)
                        },
                    ),
                ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreadColorSwatchesRow(entries: List<ThreadHighlightColorEntry>) {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.isLight
    var editingKey by remember { mutableStateOf<String?>(null) }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entries.forEach { entry ->
            val swatchColor =
                when {
                    !entry.isHighlightOn -> scheme.surfaceVariant
                    entry.selectedColor != null -> entry.selectedColor.replyBarColor(isLight).copy(alpha = 1f)
                    else -> entry.defaultColor
                }
            val colorName =
                when {
                    !entry.isHighlightOn -> stringRes(Res.string.thread_color_off)
                    entry.selectedColor != null -> stringRes(entry.selectedColor.resourceId)
                    else -> stringRes(Res.string.thread_color_default)
                }
            val isEditing = editingKey == entry.key && entry.enabled

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.widthIn(min = 52.dp),
            ) {
                Box {
                    ColorSwatchCircle(
                        visualSize = 34.dp,
                        color = if (entry.enabled) swatchColor else swatchColor.copy(alpha = 0.4f),
                        selected = isEditing,
                        enabled = entry.enabled,
                        description = stringRes(Res.string.thread_color_swatch_description, entry.label, colorName),
                        role = Role.Button,
                        onClick = { editingKey = entry.key },
                    ) {
                        when {
                            !entry.isHighlightOn -> {
                                Icon(
                                    symbol = MaterialSymbols.Close,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }

                            entry.selectedColor != null -> {
                                Icon(
                                    symbol = MaterialSymbols.Done,
                                    contentDescription = null,
                                    tint = contentColorOnAccent(swatchColor).copy(alpha = if (entry.enabled) 1f else 0.5f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    ThreadColorPickerMenu(
                        expanded = isEditing,
                        title = entry.label,
                        currentColor = entry.selectedColor,
                        isHighlightOn = entry.isHighlightOn,
                        isLight = isLight,
                        onDismiss = { editingKey = null },
                        onTurnOff =
                            entry.onTurnOff?.let { turnOff ->
                                {
                                    turnOff()
                                    editingKey = null
                                }
                            },
                        onResetToDefault = {
                            entry.onSelect(null)
                            editingKey = null
                        },
                        onSelect = { option ->
                            entry.onSelect(option)
                            editingKey = null
                        },
                    )
                }
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ThreadColorPickerMenu(
    expanded: Boolean,
    title: String,
    currentColor: ThreadLevelColor?,
    isHighlightOn: Boolean = true,
    isLight: Boolean,
    onDismiss: () -> Unit,
    onTurnOff: (() -> Unit)? = null,
    onResetToDefault: (() -> Unit)? = null,
    onSelect: (ThreadLevelColor) -> Unit,
) {
    RoundedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        RoundedMenuSection {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                if (onTurnOff != null) {
                    RoundedMenuRow(
                        text = stringRes(Res.string.thread_color_off),
                        checked = !isHighlightOn,
                        onClick = onTurnOff,
                    )
                }
                if (onResetToDefault != null) {
                    RoundedMenuRow(
                        text = stringRes(Res.string.thread_color_default),
                        checked = isHighlightOn && currentColor == null,
                        onClick = onResetToDefault,
                    )
                }
                ThreadLevelColor.entries.chunked(5).forEach { rowColors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                        rowColors.forEach { option ->
                            val optionColor = option.replyBarColor(isLight).copy(alpha = 1f)
                            val selected = isHighlightOn && option == currentColor
                            ColorSwatchCircle(
                                visualSize = 32.dp,
                                color = optionColor,
                                selected = selected,
                                description = stringRes(option.resourceId),
                                role = Role.RadioButton,
                                onClick = { onSelect(option) },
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
