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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.action_dismiss
import com.vitorpamplona.amethyst.commons.resources.back_to_top
import com.vitorpamplona.amethyst.commons.resources.clear
import com.vitorpamplona.amethyst.commons.resources.screen_search_title
import com.vitorpamplona.amethyst.commons.resources.search_filters_title
import com.vitorpamplona.amethyst.commons.resources.thread_badge_op
import com.vitorpamplona.amethyst.commons.resources.thread_badge_op_tp
import com.vitorpamplona.amethyst.commons.resources.thread_badge_tp
import com.vitorpamplona.amethyst.commons.resources.thread_badge_you
import com.vitorpamplona.amethyst.commons.resources.thread_fab_branch
import com.vitorpamplona.amethyst.commons.resources.thread_fab_to_op
import com.vitorpamplona.amethyst.commons.resources.thread_fab_to_reply_top
import com.vitorpamplona.amethyst.commons.resources.thread_fab_to_thread_top
import com.vitorpamplona.amethyst.commons.resources.thread_fab_to_tp
import com.vitorpamplona.amethyst.commons.resources.thread_filter_following
import com.vitorpamplona.amethyst.commons.resources.thread_filter_recursive
import com.vitorpamplona.amethyst.commons.resources.thread_filter_reset
import com.vitorpamplona.amethyst.commons.resources.thread_filter_sort_label
import com.vitorpamplona.amethyst.commons.resources.thread_filter_title
import com.vitorpamplona.amethyst.commons.resources.thread_filter_top_level
import com.vitorpamplona.amethyst.commons.resources.thread_filter_unread
import com.vitorpamplona.amethyst.commons.resources.thread_filter_unread_count
import com.vitorpamplona.amethyst.commons.resources.thread_filter_unroll_op
import com.vitorpamplona.amethyst.commons.resources.thread_jump_label
import com.vitorpamplona.amethyst.commons.resources.thread_jump_next
import com.vitorpamplona.amethyst.commons.resources.thread_jump_prev
import com.vitorpamplona.amethyst.commons.resources.thread_missing_parent_fetch
import com.vitorpamplona.amethyst.commons.resources.thread_search_placeholder
import com.vitorpamplona.amethyst.commons.resources.thread_sort_asc
import com.vitorpamplona.amethyst.commons.resources.thread_sort_default
import com.vitorpamplona.amethyst.commons.resources.thread_sort_desc
import com.vitorpamplona.amethyst.commons.resources.thread_sort_reactions
import com.vitorpamplona.amethyst.commons.resources.thread_sort_replies
import com.vitorpamplona.amethyst.commons.resources.thread_sort_reposts
import com.vitorpamplona.amethyst.commons.resources.thread_sort_wot
import com.vitorpamplona.amethyst.commons.resources.thread_sort_zaps
import com.vitorpamplona.amethyst.commons.resources.thread_tab_quotes
import com.vitorpamplona.amethyst.commons.resources.thread_tab_quotes_count
import com.vitorpamplona.amethyst.commons.resources.thread_tab_replies
import com.vitorpamplona.amethyst.commons.resources.thread_title
import com.vitorpamplona.amethyst.commons.resources.thread_unread_new_description
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuRow
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TitleIconModifier
import com.vitorpamplona.amethyst.commons.ui.note.ArrowBackIcon
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.dal.ThreadFeedViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.isLight
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.replyBarColor
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Per-row thread metadata supplied only inside `ThreadFeedView`'s list items and cleared on
 * nested quoted/boosted notes so inner cards never inherit the outer reply's badges or unroll mode.
 */
val LocalThreadItemMeta = compositionLocalOf<ThreadItemMeta?> { null }

private const val PROGRESS_RING_MIN_ITEMS = 6
private const val FAB_OFFSET_THRESHOLD_DP = 16

const val THREAD_SEARCH_HIGHLIGHT_ALPHA = 0.22f

fun buildHighlightedText(
    text: String,
    query: String,
    highlightColor: Color,
    matchTokens: Boolean = false,
): AnnotatedString {
    val ranges = findHighlightRanges(text, query, matchTokens)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val style = SpanStyle(background = highlightColor)
        ranges.forEach { range ->
            addStyle(style, start = range.first, end = range.last + 1)
        }
    }
}

private fun checkLeadingIcon(selected: Boolean): (@Composable () -> Unit)? =
    if (selected) {
        { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
    } else {
        null
    }

@Composable
fun ThreadRoleBadges(
    role: ThreadRole,
    isOwn: Boolean,
    showOpBadge: Boolean = true,
    showTpBadge: Boolean = true,
    showYouBadge: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val showOp = showOpBadge && (role == ThreadRole.OP || role == ThreadRole.OP_AND_TP)
    val showTp = showTpBadge && (role == ThreadRole.TP || role == ThreadRole.OP_AND_TP)
    val showYou = showYouBadge && isOwn
    if (!showOp && !showTp && !showYou) return
    val display = LocalDisplaySettings.current
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.isLight
    val opColor = display.threadOpBadgeColor?.replyBarColor(isLight)?.copy(alpha = 1f) ?: scheme.primary
    val tpColor = display.threadTpBadgeColor?.replyBarColor(isLight)?.copy(alpha = 1f) ?: scheme.secondary
    val youColor = display.threadYouBadgeColor?.replyBarColor(isLight)?.copy(alpha = 1f) ?: scheme.tertiary
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        when {
            showOp && showTp -> {
                RolePill(
                    text = stringRes(Res.string.thread_badge_op_tp),
                    background = opColor.copy(alpha = 0.16f),
                    content = opColor,
                )
            }

            showOp -> {
                RolePill(
                    text = stringRes(Res.string.thread_badge_op),
                    background = opColor.copy(alpha = 0.14f),
                    content = opColor,
                )
            }

            showTp -> {
                RolePill(
                    text = stringRes(Res.string.thread_badge_tp),
                    background = tpColor.copy(alpha = 0.16f),
                    content = tpColor,
                )
            }
        }
        if (showYou) {
            RolePill(
                text = stringRes(Res.string.thread_badge_you),
                background = youColor.copy(alpha = 0.18f),
                content = youColor,
            )
        }
    }
}

@Composable
private fun RolePill(
    text: String,
    background: Color,
    content: Color,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = background,
        contentColor = content,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 12.sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
fun ThreadUnreadDot(modifier: Modifier = Modifier) {
    val label = stringRes(Res.string.thread_unread_new_description)
    Box(
        modifier =
            modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .semantics { contentDescription = label },
    )
}

@Composable
internal fun MissingParentInlineRow(
    modifier: Modifier = Modifier,
    fetching: Boolean = false,
    onFetch: () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(enabled = !fetching, role = Role.Button, onClick = onFetch)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (fetching) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                symbol = MaterialSymbols.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.placeholderText,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = stringRes(Res.string.thread_missing_parent_fetch),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.placeholderText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThreadTopBar(
    viewModel: ThreadFeedViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewState by viewModel.viewState.collectAsStateWithLifecycle()
    val transform by viewModel.transform.collectAsStateWithLifecycle()
    val verdicts by accountViewModel.account.trustVerdicts.collectAsStateWithLifecycle()
    val focusSearchSeq by viewModel.focusSearchSeq.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val elevation = if (MaterialTheme.colorScheme.isLight) 1.dp else 10.dp

    LaunchedEffect(focusSearchSeq, viewState.filterExpanded) {
        if (focusSearchSeq > 0L && viewState.filterExpanded) {
            focusRequester.requestFocus()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        ShorterTopAppBar(
            title = {
                Text(
                    text = stringRes(id = Res.string.thread_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                if (nav.canPop()) {
                    Row(TitleIconModifier, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = nav::popBack) { ArrowBackIcon() }
                    }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
            },
            actions = {
                IconButton(onClick = viewModel::openSearch) {
                    Icon(
                        symbol = MaterialSymbols.Search,
                        contentDescription = stringRes(Res.string.screen_search_title),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box {
                    IconButton(onClick = viewModel::toggleFilterPanel) {
                        Icon(
                            symbol = MaterialSymbols.FilterAlt,
                            contentDescription = stringRes(Res.string.thread_filter_title),
                            tint =
                                if (viewState.filterExpanded || viewState.hasActiveFilterOrSort) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (viewState.hasActiveFilterOrSort) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 8.dp, end = 8.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            },
        )

        AnimatedVisibility(
            visible = viewState.filterExpanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(240)) + fadeOut(tween(180)),
        ) {
            Surface(modifier = Modifier.fillMaxWidth(), tonalElevation = elevation) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = viewState.searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = {
                            Text(
                                text = stringRes(Res.string.thread_search_placeholder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                symbol = MaterialSymbols.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (viewState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(
                                        symbol = MaterialSymbols.Close,
                                        contentDescription = stringRes(Res.string.clear),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { viewModel.stepJump(0) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )

                    val quoteCount = transform?.quoteCount ?: 0
                    val unreadCount = transform?.unreadCount ?: 0
                    val tabOptions =
                        listOf(
                            ThreadViewTab.REPLIES to stringRes(Res.string.thread_tab_replies),
                            ThreadViewTab.QUOTES to
                                if (quoteCount > 0) {
                                    stringRes(Res.string.thread_tab_quotes_count, quoteCount)
                                } else {
                                    stringRes(Res.string.thread_tab_quotes)
                                },
                        )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        tabOptions.forEachIndexed { index, (tab, label) ->
                            SegmentedButton(
                                selected = viewState.tab == tab,
                                onClick = { viewModel.setTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = tabOptions.size),
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringRes(Res.string.search_filters_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.placeholderText,
                        )
                        if (viewState.hasActiveFilterOrSort) {
                            TextButton(onClick = viewModel::resetFilters) {
                                Text(stringRes(Res.string.thread_filter_reset))
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (viewState.tab == ThreadViewTab.REPLIES) {
                            FilterChip(
                                selected = viewState.topLevelOnly,
                                onClick = viewModel::toggleTopLevelOnly,
                                leadingIcon = checkLeadingIcon(viewState.topLevelOnly),
                                label = { Text(stringRes(Res.string.thread_filter_top_level)) },
                            )
                            FilterChip(
                                selected = viewState.unrollOp,
                                onClick = viewModel::toggleUnrollOp,
                                leadingIcon = checkLeadingIcon(viewState.unrollOp),
                                label = { Text(stringRes(Res.string.thread_filter_unroll_op)) },
                            )
                        }
                        FilterChip(
                            selected = viewState.followingOnly,
                            onClick = viewModel::toggleFollowingOnly,
                            leadingIcon = checkLeadingIcon(viewState.followingOnly),
                            label = { Text(stringRes(Res.string.thread_filter_following)) },
                        )
                        FilterChip(
                            selected = viewState.unreadOnly,
                            onClick = viewModel::toggleUnreadOnly,
                            leadingIcon = checkLeadingIcon(viewState.unreadOnly),
                            label = {
                                Text(
                                    if (unreadCount > 0) {
                                        stringRes(Res.string.thread_filter_unread_count, unreadCount)
                                    } else {
                                        stringRes(Res.string.thread_filter_unread)
                                    },
                                )
                            },
                        )
                    }

                    Text(
                        text = stringRes(Res.string.thread_filter_sort_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.placeholderText,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SortChip(
                            label = stringRes(Res.string.thread_sort_default),
                            selected = viewState.sortMode == ThreadSortMode.DEFAULT,
                            onClick = { viewModel.setSortMode(ThreadSortMode.DEFAULT) },
                        )
                        SortChip(
                            label = stringRes(Res.string.thread_sort_wot),
                            selected = viewState.sortMode == ThreadSortMode.WOT,
                            enabled = verdicts.isActive,
                            onClick = { viewModel.setSortMode(ThreadSortMode.WOT) },
                        )
                        SortChip(
                            label = stringRes(Res.string.thread_sort_zaps),
                            selected = viewState.sortMode == ThreadSortMode.ZAPS,
                            onClick = { viewModel.setSortMode(ThreadSortMode.ZAPS) },
                        )
                        SortChip(
                            label = stringRes(Res.string.thread_sort_replies),
                            selected = viewState.sortMode == ThreadSortMode.REPLIES,
                            onClick = { viewModel.setSortMode(ThreadSortMode.REPLIES) },
                        )
                        SortChip(
                            label = stringRes(Res.string.thread_sort_reposts),
                            selected = viewState.sortMode == ThreadSortMode.REPOSTS,
                            onClick = { viewModel.setSortMode(ThreadSortMode.REPOSTS) },
                        )
                        SortChip(
                            label = stringRes(Res.string.thread_sort_reactions),
                            selected = viewState.sortMode == ThreadSortMode.REACTIONS,
                            onClick = { viewModel.setSortMode(ThreadSortMode.REACTIONS) },
                        )
                        if (viewState.sortMode != ThreadSortMode.DEFAULT) {
                            FilterChip(
                                selected = viewState.ascending,
                                onClick = { viewModel.setAscending(!viewState.ascending) },
                                leadingIcon = checkLeadingIcon(viewState.ascending),
                                label = {
                                    Text(
                                        if (viewState.ascending) {
                                            stringRes(Res.string.thread_sort_asc)
                                        } else {
                                            stringRes(Res.string.thread_sort_desc)
                                        },
                                    )
                                },
                            )
                            if (viewState.tab == ThreadViewTab.REPLIES) {
                                FilterChip(
                                    selected = viewState.recursiveSort,
                                    onClick = viewModel::toggleRecursiveSort,
                                    leadingIcon = checkLeadingIcon(viewState.recursiveSort),
                                    label = { Text(stringRes(Res.string.thread_filter_recursive)) },
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringRes(Res.string.thread_jump_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.placeholderText,
                            modifier = Modifier.align(Alignment.CenterVertically).padding(end = 2.dp),
                        )
                        FilterChip(
                            selected = viewState.jumpMode == ThreadJumpTarget.OP,
                            onClick = {
                                if (viewState.jumpMode == ThreadJumpTarget.OP) {
                                    viewModel.dismissJumpBar()
                                } else {
                                    viewModel.setJumpMode(ThreadJumpTarget.OP)
                                }
                            },
                            leadingIcon = checkLeadingIcon(viewState.jumpMode == ThreadJumpTarget.OP),
                            label = { Text(stringRes(Res.string.thread_badge_op)) },
                        )
                        FilterChip(
                            selected = viewState.jumpMode == ThreadJumpTarget.TP,
                            onClick = {
                                if (viewState.jumpMode == ThreadJumpTarget.TP) {
                                    viewModel.dismissJumpBar()
                                } else {
                                    viewModel.setJumpMode(ThreadJumpTarget.TP)
                                }
                            },
                            leadingIcon = checkLeadingIcon(viewState.jumpMode == ThreadJumpTarget.TP),
                            label = { Text(stringRes(Res.string.thread_badge_tp)) },
                        )
                        FilterChip(
                            selected = viewState.jumpMode == ThreadJumpTarget.YOU,
                            onClick = {
                                if (viewState.jumpMode == ThreadJumpTarget.YOU) {
                                    viewModel.dismissJumpBar()
                                } else {
                                    viewModel.setJumpMode(ThreadJumpTarget.YOU)
                                }
                            },
                            leadingIcon = checkLeadingIcon(viewState.jumpMode == ThreadJumpTarget.YOU),
                            label = { Text(stringRes(Res.string.thread_badge_you)) },
                        )
                    }
                }
            }
        }

        if (viewState.jumpMode != ThreadJumpTarget.NONE) {
            HorizontalDivider(thickness = DividerThickness)
            ThreadJumpMiniBar(
                viewState = viewState,
                hitCount = transform?.jumpHits?.size ?: 0,
                onSelectMode = viewModel::setJumpMode,
                onPrev = { viewModel.stepJump(-1) },
                onNext = { viewModel.stepJump(1) },
                onDismiss = viewModel::dismissJumpBar,
            )
        }
    }
}

@Composable
private fun SortChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        leadingIcon = checkLeadingIcon(selected),
        label = { Text(label) },
    )
}

@Composable
private fun ThreadJumpMiniBar(
    viewState: ThreadViewState,
    hitCount: Int,
    onSelectMode: (ThreadJumpTarget) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    var modeMenuOpen by remember { mutableStateOf(false) }
    val modeLabel =
        when (viewState.jumpMode) {
            ThreadJumpTarget.OP -> stringRes(Res.string.thread_badge_op)
            ThreadJumpTarget.TP -> stringRes(Res.string.thread_badge_tp)
            ThreadJumpTarget.YOU -> stringRes(Res.string.thread_badge_you)
            ThreadJumpTarget.SEARCH -> "\"${viewState.searchQuery.trim()}\""
            ThreadJumpTarget.NONE -> ""
        }
    val displayIndex = if (hitCount > 0) viewState.currentJumpIndex.coerceIn(0, hitCount - 1) + 1 else 0

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = { modeMenuOpen = true })
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = modeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        symbol = MaterialSymbols.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }

                RoundedDropdownMenu(
                    expanded = modeMenuOpen,
                    onDismissRequest = { modeMenuOpen = false },
                ) {
                    RoundedMenuSection {
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_badge_op),
                            checked = viewState.jumpMode == ThreadJumpTarget.OP,
                            onClick = {
                                modeMenuOpen = false
                                onSelectMode(ThreadJumpTarget.OP)
                            },
                        )
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_badge_tp),
                            checked = viewState.jumpMode == ThreadJumpTarget.TP,
                            onClick = {
                                modeMenuOpen = false
                                onSelectMode(ThreadJumpTarget.TP)
                            },
                        )
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_badge_you),
                            checked = viewState.jumpMode == ThreadJumpTarget.YOU,
                            onClick = {
                                modeMenuOpen = false
                                onSelectMode(ThreadJumpTarget.YOU)
                            },
                        )
                    }
                }
            }

            IconButton(
                onClick = onPrev,
                enabled = hitCount > 1,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.KeyboardArrowLeft,
                    contentDescription = stringRes(Res.string.thread_jump_prev),
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "$displayIndex/$hitCount",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            IconButton(
                onClick = onNext,
                enabled = hitCount > 1,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.KeyboardArrowRight,
                    contentDescription = stringRes(Res.string.thread_jump_next),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    symbol = MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.action_dismiss),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThreadProgressiveFab(
    viewModel: ThreadFeedViewModel,
    noteId: String,
) {
    val transform by viewModel.transform.collectAsStateWithLifecycle()
    val visibleItems by viewModel.visibleItems.collectAsStateWithLifecycle()
    val viewState by viewModel.viewState.collectAsStateWithLifecycle()
    val listState = viewModel.llState
    val density = LocalDensity.current
    val offsetThresholdPx = remember(density) { with(density) { FAB_OFFSET_THRESHOLD_DP.dp.roundToPx() } }
    var menuOpen by remember { mutableStateOf(false) }

    val totalCount by remember { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    val firstIndex by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val firstOffset by remember { derivedStateOf { listState.firstVisibleItemScrollOffset } }
    val canScrollBackward by remember { derivedStateOf { listState.canScrollBackward } }
    val isVisible = canScrollBackward && totalCount > 0

    // Hold the progress high-water mark when live relays grow totalCount so the ring doesn't jump backward.
    var stableProgress by remember(
        viewState.tab,
        viewState.sortMode,
        viewState.ascending,
        viewState.recursiveSort,
        viewState.topLevelOnly,
        viewState.unrollOp,
        viewState.followingOnly,
        viewState.unreadOnly,
    ) { mutableFloatStateOf(0f) }
    var prevIndex by remember { mutableIntStateOf(0) }
    var prevOffset by remember { mutableIntStateOf(0) }
    var prevTotalCount by remember { mutableIntStateOf(0) }
    val rawProgress by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val firstSize = info.visibleItemsInfo.firstOrNull()?.size ?: 0
            computeThreadProgress(
                firstVisibleIndex = info.visibleItemsInfo.firstOrNull()?.index ?: 0,
                firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                firstVisibleItemSizePx = firstSize,
                visibleCount = info.visibleItemsInfo.size,
                totalCount = info.totalItemsCount,
                canScrollBackward = listState.canScrollBackward,
                canScrollForward = listState.canScrollForward,
            )
        }
    }
    LaunchedEffect(rawProgress, firstIndex, firstOffset, totalCount) {
        val scrolledUp = firstIndex < prevIndex || (firstIndex == prevIndex && firstOffset < prevOffset)
        val listShrank = totalCount < prevTotalCount
        stableProgress =
            when {
                rawProgress == 0f || rawProgress == 1f || listShrank -> rawProgress
                scrolledUp || rawProgress >= stableProgress -> rawProgress
                else -> stableProgress
            }
        prevIndex = firstIndex
        prevOffset = firstOffset
        prevTotalCount = totalCount
    }
    val animatedProgress by animateFloatAsState(
        targetValue = stableProgress,
        animationSpec = tween(durationMillis = 180),
        label = "thread_fab_progress",
    )

    val levels = transform?.levels.orEmpty()
    val focusedIndex = remember(visibleItems, noteId) { visibleItems.indexOfFirst { it.idHex == noteId }.takeIf { it >= 0 } }
    // Keep the circle stepping Branch -> TP -> OP only (Reply top stays in the long-press menu) so labels never strobe per reply.
    val nextStep by
        remember(visibleItems, levels, focusedIndex) {
            derivedStateOf {
                val idx = listState.firstVisibleItemIndex
                nextProgressiveTarget(
                    firstVisibleIndex = idx,
                    firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                    offsetThresholdPx = Int.MAX_VALUE,
                    threadTopIndex = findThreadTopIndex(visibleItems, levels, idx),
                    focusedIndex = focusedIndex,
                )
            }
        }
    val isScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    var displayedStep by remember { mutableStateOf(nextStep?.first) }
    LaunchedEffect(nextStep?.first, isScrolling) {
        if (!isScrolling) {
            displayedStep = nextStep?.first
        }
    }

    val stepLabel =
        when (displayedStep) {
            ThreadFabStep.TP -> stringRes(Res.string.thread_badge_tp)
            ThreadFabStep.THREAD_TOP -> stringRes(Res.string.thread_fab_branch)
            ThreadFabStep.OP, ThreadFabStep.CURRENT_REPLY_TOP, null -> stringRes(Res.string.thread_badge_op)
        }

    val showProgressRing = totalCount >= PROGRESS_RING_MIN_ITEMS
    val ringTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val ringColor = MaterialTheme.colorScheme.primary

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut(),
    ) {
        Box {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 4.dp,
                modifier =
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = stringRes(Res.string.back_to_top),
                            onClick = {
                                val target = nextStep ?: (ThreadFabStep.OP to 0)
                                val targetNoteId = if (target.first == ThreadFabStep.OP) null else visibleItems.getOrNull(target.second)?.idHex
                                viewModel.scrollToIndex(target.second, 0, targetNoteId = targetNoteId)
                            },
                            onLongClick = { menuOpen = true },
                        ),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    if (showProgressRing) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
                            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            drawArc(
                                color = ringTrackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke,
                            )
                            if (animatedProgress > 0f) {
                                drawArc(
                                    color = ringColor,
                                    startAngle = -90f,
                                    sweepAngle = animatedProgress * 360f,
                                    useCenter = false,
                                    style = stroke,
                                )
                            }
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            symbol = MaterialSymbols.ArrowUpward,
                            contentDescription = stringRes(Res.string.back_to_top),
                            modifier = Modifier.size(18.dp),
                        )
                        AnimatedContent(
                            targetState = stepLabel,
                            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) },
                            contentAlignment = Alignment.Center,
                            label = "thread_fab_label",
                        ) { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        }
                    }
                }
            }

            RoundedDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                RoundedMenuSection {
                    val menuFirstIndex = listState.firstVisibleItemIndex
                    val menuThreadTopIndex = remember(visibleItems, levels, menuFirstIndex) { findThreadTopIndex(visibleItems, levels, menuFirstIndex) }
                    if (listState.firstVisibleItemScrollOffset > offsetThresholdPx) {
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_fab_to_reply_top),
                            leading = MaterialSymbols.ArrowUpward,
                            onClick = {
                                menuOpen = false
                                viewModel.scrollToIndex(menuFirstIndex, 0, targetNoteId = visibleItems.getOrNull(menuFirstIndex)?.idHex)
                            },
                        )
                    }
                    if (menuThreadTopIndex != null && menuThreadTopIndex in 1 until menuFirstIndex) {
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_fab_to_thread_top),
                            leading = MaterialSymbols.ArrowUpward,
                            onClick = {
                                menuOpen = false
                                viewModel.scrollToIndex(menuThreadTopIndex, 0, targetNoteId = visibleItems.getOrNull(menuThreadTopIndex)?.idHex)
                            },
                        )
                    }
                    if (focusedIndex != null && focusedIndex > 0) {
                        RoundedMenuRow(
                            text = stringRes(Res.string.thread_fab_to_tp),
                            leading = MaterialSymbols.ArrowUpward,
                            onClick = {
                                menuOpen = false
                                viewModel.scrollToIndex(focusedIndex, 0, targetNoteId = visibleItems.getOrNull(focusedIndex)?.idHex)
                            },
                        )
                    }
                    RoundedMenuRow(
                        text = stringRes(Res.string.thread_fab_to_op),
                        leading = MaterialSymbols.ArrowUpward,
                        onClick = {
                            menuOpen = false
                            viewModel.scrollToIndex(0, 0)
                        },
                    )
                }
            }
        }
    }
}
