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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.quietFollows

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietBucket
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietDestination
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietFollowsUiState
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietFollowsViewModel
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietGroup
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietOutcome
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietPerson
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_all_active
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_bucket_no_posts_found
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_bucket_one_to_two_years
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_bucket_over_two_years
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_bucket_six_to_twelve_months
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_checking
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_choose_list
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_default_list_name
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_effect_keeps
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_effect_unfollows
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_hero_label
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_hero_total
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_legend_active
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_move_count
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_move_short
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_move_unfollow_count
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_moved
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_moved_unfollowed
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_no_posts
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_no_posts_note
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_not_selected
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_private
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_public
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_select_group
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_selected
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_show_all
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_summary
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_threshold_six_months
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_title
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_undo
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_unfollow_confirm_body
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_unfollow_confirm_title
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_unfollow_count
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_unfollowed
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_unreachable
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_wait_for_check
import com.vitorpamplona.amethyst.commons.resources.quiet_follows_will_be_created
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.resources.show_less
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.DateSkeletonFormatter
import com.vitorpamplona.amethyst.commons.ui.note.ObserveAndDrawInnerUserPicture
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** The widest the blocks get on a laptop or desktop window, so rows stay readable. */
private val MaxContentWidth = 640.dp
internal val CardShape = 20.dp
private const val PREVIEW_SIZE = 5

/** The smallest share of the header's bar a non-empty part takes. */
private const val MIN_PART_SHARE = 0.05f

/** "Mar 2025", in the order and words of the reader's locale. */
private val lastPostFormatter = DateSkeletonFormatter("yMMM")

/** What the screen can ask for; [QuietFollowsScreen] wires each one to the view model and the signer. */
@Immutable
class QuietFollowsActions(
    val onToggle: (User) -> Unit = {},
    val onToggleGroup: (QuietGroup) -> Unit = {},
    val onUnfollow: () -> Unit = {},
    val onMove: () -> Unit = {},
    val onPickList: () -> Unit = {},
    val onUndo: (QuietOutcome) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenProfile: (User) -> Unit = {},
)

@Composable
fun QuietFollowsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: QuietFollowsViewModel = rememberViewModel { QuietFollowsViewModel() }
    val defaultListName = stringRes(Res.string.quiet_follows_default_list_name)
    // The name loads a frame late; a blank one would offer a list with no title.
    if (defaultListName.isNotBlank()) viewModel.init(accountViewModel.account, defaultListName)

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var confirmingUnfollow by remember { mutableStateOf(false) }

    val actions =
        remember(viewModel, accountViewModel, nav) {
            QuietFollowsActions(
                onToggle = viewModel::toggle,
                onToggleGroup = viewModel::toggleGroup,
                // A move keeps everyone on a list; an unfollow keeps no record once the screen is
                // left, so it asks first.
                onUnfollow = { confirmingUnfollow = true },
                onMove = { accountViewModel.launchSigner { viewModel.move(viewModel.uiState.value.selected) } },
                onPickList = { picking = true },
                onUndo = { accountViewModel.launchSigner { viewModel.undo(it) } },
                onRetry = viewModel::retryUnreachable,
                onOpenProfile = { nav.nav(Route.Profile(it.pubkeyHex)) },
            )
        }

    Scaffold(
        topBar = { TopBarWithBackButton(stringRes(Res.string.quiet_follows_title), nav) },
    ) { padding ->
        QuietFollowsContent(state, actions, accountViewModel, Modifier.padding(padding))
    }

    if (confirmingUnfollow && state.selected.isNotEmpty()) {
        val users = state.selected
        UnfollowConfirmDialog(
            users = users,
            accountViewModel = accountViewModel,
            onConfirm = {
                confirmingUnfollow = false
                accountViewModel.launchSigner { viewModel.unfollow(users) }
            },
            onDismiss = { confirmingUnfollow = false },
        )
    }

    if (picking) {
        QuietFollowsListPicker(state = state, viewModel = viewModel, onDismiss = { picking = false })
    }
}

/** The blocks and the action bar under them, drawn from [state] alone. */
@Composable
fun QuietFollowsContent(
    state: QuietFollowsUiState,
    actions: QuietFollowsActions,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(emptySet<QuietBucket>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val colors = rememberQuietColors()

    // The lazy index of a block's label: the header, the done cards, then each earlier block.
    fun labelIndex(bucket: QuietBucket): Int {
        var index = 1 + state.outcomes.size
        for (group in state.groups) {
            if (group.bucket == bucket) return index
            val collapsible = group.people.size > PREVIEW_SIZE + 1
            val shown = if (group.bucket in expanded || !collapsible) group.people.size else PREVIEW_SIZE
            index += 1 + shown + if (collapsible) 1 else 0
        }
        return 0
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = MaxContentWidth).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "header") {
                    Header(state, { bucket -> scope.launch { listState.animateScrollToItem(labelIndex(bucket)) } }, accountViewModel)
                }

                items(state.outcomes, key = { "done-${it.id}" }) { outcome ->
                    DoneCard(outcome, state.busy, { actions.onUndo(outcome) }, accountViewModel, Modifier.animateItem().padding(top = 8.dp))
                }

                state.groups.forEach { group ->
                    groupItems(
                        group = group,
                        dot = colors.of(group.bucket),
                        expanded = group.bucket in expanded,
                        onExpand = { expanded = if (group.bucket in expanded) expanded - group.bucket else expanded + group.bucket },
                        actions = actions,
                        accountViewModel = accountViewModel,
                    )
                }

                if (!state.isChecking && state.unreachable > 0) {
                    item(key = "unreachable") {
                        UnreachableRow(state.unreachable, actions.onRetry, Modifier.animateItem())
                    }
                }

                if (!state.isChecking && state.groups.isEmpty() && state.outcomes.isEmpty()) {
                    item(key = "empty") { AllActive(Modifier.animateItem()) }
                }
            }

            // One bar for the whole screen: selection crosses the blocks, so one tap can clear them all.
            AnimatedVisibility(
                visible = state.groups.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                ActionBar(state, actions)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header: how many, and the progress while relays answer.
// ---------------------------------------------------------------------------------------------

@Composable
private fun Header(
    state: QuietFollowsUiState,
    onJump: (QuietBucket) -> Unit,
    accountViewModel: AccountViewModel,
) {
    val colors = rememberQuietColors()
    // "6 months" never breaks between the number and its unit.
    val sixMonths = stringRes(Res.string.quiet_follows_threshold_six_months).replace(' ', '\u00A0')
    val summary = pluralStringRes(Res.plurals.quiet_follows_summary, state.quietCount, state.quietCount, sixMonths)
    val card = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(CardShape))
            .background(card)
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Counts up as relays answer: the one number this screen is about.
            val shown by animateIntAsState(state.quietCount, tween(durationMillis = 450))
            Text(
                shown.toString(),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { contentDescription = summary },
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringRes(Res.plurals.quiet_follows_hero_label, state.quietCount, sixMonths),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.total > 0) {
                    Text(
                        pluralStringRes(Res.plurals.quiet_follows_hero_total, state.total, state.total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            // The longest silent first: the faces most likely to be gone for good.
            val faces = remember(state.groups) { state.groups.sortedByDescending { it.bucket.ordinal }.flatMap { g -> g.people.map { it.user } } }
            if (faces.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                // The big number already says how many: no "+N" beside the faces.
                AvatarStack(faces.take(3), 34.dp, accountViewModel, ring = card, max = 3)
            }
        }

        Spacer(Modifier.height(16.dp))
        val parts = barParts(state)
        SegmentedBar(parts, state.total, colors)
        Spacer(Modifier.height(12.dp))
        Legend(parts, colors, onJump)

        if (state.isChecking) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringRes(Res.string.quiet_follows_checking, state.checked, state.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One part of the follow list in the bar: who posted recently, or a block. */
@Immutable
private data class BarPart(
    val bucket: QuietBucket?,
    val count: Int,
)

/** The bar's parts in reading order: recent first, then the longer silences, then no posts. */
private fun barParts(state: QuietFollowsUiState): List<BarPart> {
    val sizes = state.groups.associate { it.bucket to it.people.size }
    return listOf(BarPart(null, state.active)) + QuietBucket.entries.map { BarPart(it, sizes[it] ?: 0) }
}

/**
 * The bar's colors. The blocks are one ramp of the accent, darker (light theme) or brighter (dark
 * theme) the longer the silence; posting recently is a quiet neutral and no posts found is gray.
 * Steps checked for color-vision separation against the card surface in both themes.
 */
@Immutable
private class QuietColors(
    val active: Color,
    val ramp: List<Color>,
    val noPosts: Color,
    val track: Color,
) {
    fun of(bucket: QuietBucket?): Color =
        when (bucket) {
            null -> active
            QuietBucket.SIX_TO_TWELVE_MONTHS -> ramp[0]
            QuietBucket.ONE_TO_TWO_YEARS -> ramp[1]
            QuietBucket.OVER_TWO_YEARS -> ramp[2]
            QuietBucket.NO_POSTS_FOUND -> noPosts
        }
}

@Composable
private fun rememberQuietColors(): QuietColors {
    val scheme = MaterialTheme.colorScheme
    val card = scheme.surfaceContainerLow
    return remember(scheme) {
        val dark = card.luminance() < 0.5f
        val ramp =
            if (dark) {
                listOf(lerp(card, scheme.primary, 0.45f), lerp(card, scheme.primary, 0.78f), lerp(scheme.primary, Color.White, 0.3f))
            } else {
                listOf(lerp(card, scheme.primary, 0.32f), lerp(card, scheme.primary, 0.6f), scheme.primary)
            }
        QuietColors(
            active = lerp(card, scheme.onSurface, if (dark) 0.12f else 0.08f),
            ramp = ramp,
            noPosts = scheme.outline,
            track = scheme.outlineVariant,
        )
    }
}

/**
 * The follow list as one bar, a part per block in proportion to its size. The part not answered
 * yet is a thin line, so the bar fills in as the check runs.
 */
@Composable
private fun SegmentedBar(
    parts: List<BarPart>,
    total: Int,
    colors: QuietColors,
) {
    val known = parts.sumOf { it.count }
    // A few quiet people among hundreds would be a sliver nobody sees: every part that has someone
    // gets at least a small share of the bar. The legend carries the exact counts.
    val floor = total.coerceAtLeast(1) * MIN_PART_SHARE
    val weights = parts.map { animateFloatAsState(if (it.count == 0) 0f else maxOf(it.count.toFloat(), floor), tween(durationMillis = 450)).value }
    val rest by animateFloatAsState((total - known).coerceAtLeast(0).toFloat(), tween(durationMillis = 450))

    Row(
        Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var first = true
        parts.forEachIndexed { index, part ->
            val weight = weights[index]
            if (weight < 0.01f) return@forEachIndexed
            if (!first) Spacer(Modifier.width(2.dp))
            first = false
            Box(Modifier.weight(weight).fillMaxHeight().background(colors.of(part.bucket)))
        }
        if (rest >= 0.01f || first) {
            if (!first) Spacer(Modifier.width(2.dp))
            Box(
                Modifier
                    .weight(rest.coerceAtLeast(0.01f))
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(colors.track),
            )
        }
    }
}

/** The bar's parts by name and count; a block's entry scrolls to it. */
@Composable
private fun Legend(
    parts: List<BarPart>,
    colors: QuietColors,
    onJump: (QuietBucket) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.forEach { part ->
            if (part.count == 0) return@forEach
            val bucket = part.bucket
            Row(
                Modifier
                    .clip(CircleShape)
                    .then(if (bucket != null) Modifier.clickable { onJump(bucket) } else Modifier)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(colors.of(bucket)))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringRes(bucket?.label() ?: Res.string.quiet_follows_legend_active),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    part.count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

internal fun QuietBucket.label(): StringResource =
    when (this) {
        QuietBucket.SIX_TO_TWELVE_MONTHS -> Res.string.quiet_follows_bucket_six_to_twelve_months
        QuietBucket.ONE_TO_TWO_YEARS -> Res.string.quiet_follows_bucket_one_to_two_years
        QuietBucket.OVER_TWO_YEARS -> Res.string.quiet_follows_bucket_over_two_years
        QuietBucket.NO_POSTS_FOUND -> Res.string.quiet_follows_bucket_no_posts_found
    }

// ---------------------------------------------------------------------------------------------
// One block: a label with its select-all, and its people in a rounded card. The card is drawn
// across lazy items, so a block of hundreds still scrolls smoothly.
// ---------------------------------------------------------------------------------------------

private fun LazyListScope.groupItems(
    group: QuietGroup,
    dot: Color,
    expanded: Boolean,
    onExpand: () -> Unit,
    actions: QuietFollowsActions,
    accountViewModel: AccountViewModel,
) {
    item(key = "label-${group.bucket}") {
        GroupLabel(group, dot, { actions.onToggleGroup(group) }, Modifier.animateItem())
    }

    // A long block shows its oldest few, so the rest of the screen stays within reach.
    val collapsible = group.people.size > PREVIEW_SIZE + 1
    val shown = if (expanded || !collapsible) group.people else group.people.take(PREVIEW_SIZE)

    itemsIndexed(shown, key = { _, person -> "p-${person.user.pubkeyHex}" }) { index, person ->
        val first = index == 0
        val last = index == shown.lastIndex && !collapsible
        Column(
            Modifier
                .animateItem()
                .padding(horizontal = 16.dp)
                .clip(cardSlice(first, last))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            PersonRow(person, actions.onToggle, actions.onOpenProfile, accountViewModel)
            if (!last) RowDivider()
        }
    }

    if (collapsible) {
        item(key = "more-${group.bucket}") {
            Box(
                Modifier
                    .animateItem()
                    .padding(horizontal = 16.dp)
                    .clip(cardSlice(first = false, last = true))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                ShowAllRow(expanded, group.people.size, onExpand)
            }
        }
    }
}

/** The part of a card one lazy item draws: rounded on top for the first, below for the last. */
internal fun cardSlice(
    first: Boolean,
    last: Boolean,
): Shape =
    when {
        first && last -> RoundedCornerShape(CardShape)
        first -> RoundedCornerShape(topStart = CardShape, topEnd = CardShape)
        last -> RoundedCornerShape(bottomStart = CardShape, bottomEnd = CardShape)
        else -> RectangleShape
    }

@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

@Composable
private fun GroupLabel(
    group: QuietGroup,
    dot: Color,
    onToggleGroup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringRes(group.bucket.label())
    val selectAllDescription = stringRes(Res.string.quiet_follows_select_group, label)
    Column(modifier.fillMaxWidth().padding(start = 32.dp, end = 22.dp, top = 22.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The block's color in the header's bar.
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(10.dp))
            Text(
                "${label.uppercase()}  ·  ${group.people.size}",
                style = MaterialTheme.typography.labelMedium,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            val all = group.selectedCount == group.people.size
            val none = group.selectedCount == 0
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .toggleable(value = all, role = Role.Checkbox, onValueChange = { onToggleGroup() })
                    .semantics { contentDescription = selectAllDescription },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    all -> SelectionBadge(selected = true, size = 22.dp)
                    none -> SelectionBadge(selected = false, size = 22.dp)
                    else -> PartialBadge(22.dp)
                }
            }
        }
        // The one block whose evidence is weak says so, beside the choice it makes for the user.
        if (group.bucket == QuietBucket.NO_POSTS_FOUND) {
            Row(Modifier.padding(end = 18.dp, top = 2.dp)) {
                Icon(MaterialSymbols.Info, null, Modifier.padding(top = 1.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringRes(Res.string.quiet_follows_no_posts_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PersonRow(
    person: QuietPerson,
    onToggle: (User) -> Unit,
    onOpenProfile: (User) -> Unit,
    accountViewModel: AccountViewModel,
) {
    val name by observeUserName(person.user, accountViewModel)
    val stateDescription = stringRes(if (person.selected) Res.string.quiet_follows_selected else Res.string.quiet_follows_not_selected)

    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = person.selected, role = Role.Checkbox, onValueChange = { onToggle(person.user) })
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { contentDescription = "$name, $stateDescription" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left out of the action: faded, so the exceptions stand out in a long list.
        val fade by animateFloatAsState(if (person.selected) 1f else 0.45f)

        // The face opens the profile, to look before deciding; the rest of the row selects.
        Box {
            Box(Modifier.clip(CircleShape).clickable(onClickLabel = name) { onOpenProfile(person.user) }.graphicsLayer { alpha = fade }) {
                ObserveAndDrawInnerUserPicture(person.user, 40.dp, accountViewModel)
            }
            Box(Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp)) {
                SelectionBadge(person.selected, 20.dp)
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).graphicsLayer { alpha = fade },
        )
        Spacer(Modifier.width(12.dp))
        // The month of their last post: the block already says roughly how long, this says when.
        Text(
            person.lastEventAt?.let { remember(it) { lastPostFormatter.format(it * 1000) } } ?: stringRes(Res.string.quiet_follows_no_posts),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.graphicsLayer { alpha = fade },
        )
    }
}

@Composable
private fun ShowAllRow(
    expanded: Boolean,
    count: Int,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            if (expanded) stringRes(Res.string.show_less) else stringRes(Res.string.quiet_follows_show_all, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// The action bar: where people go and what that does to them, spelled out above the buttons.
// ---------------------------------------------------------------------------------------------

/** "New list · Private · Unfollows them": every consequence of Move, before it is pressed. */
@Composable
private fun moveEffects(state: QuietFollowsUiState): String =
    buildList {
        if (state.destination is QuietDestination.NewList) add(stringRes(Res.string.quiet_follows_will_be_created))
        add(stringRes(if (state.addPrivately) Res.string.quiet_follows_private else Res.string.quiet_follows_public))
        add(stringRes(if (state.keepFollowing) Res.string.quiet_follows_effect_keeps else Res.string.quiet_follows_effect_unfollows))
    }.joinToString(EFFECT_SEPARATOR)

private const val EFFECT_SEPARATOR = "  \u00B7  "

/** [moveEffects], with the unfollow, the one consequence that loses something, in the error color. */
@Composable
private fun moveEffectsText(state: QuietFollowsUiState): AnnotatedString {
    val effects = moveEffects(state)
    val unfollows = stringRes(Res.string.quiet_follows_effect_unfollows)
    val danger = SpanStyle(color = MaterialTheme.colorScheme.error)
    return buildAnnotatedString {
        append(effects)
        if (!state.keepFollowing) {
            val at = effects.lastIndexOf(unfollows)
            if (at >= 0) addStyle(danger, at, at + unfollows.length)
        }
    }
}

@Composable
private fun ActionBar(
    state: QuietFollowsUiState,
    actions: QuietFollowsActions,
) {
    val count = state.selected.size
    val canAct = !state.isChecking && !state.busy && count > 0

    // A phone gets a bar along the bottom edge, under the thumb; a wide window a floating toolbar,
    // since a panel glued to the bottom edge of a desktop window reads as a sheet.
    val floating = LocalScreenLayout.current.isLargeScreen
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = if (floating) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        shadowElevation = 6.dp,
        modifier = if (floating) Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp) else Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
            val chooseDescription = stringRes(Res.string.quiet_follows_choose_list)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = !state.busy, onClick = actions.onPickList)
                    .semantics { contentDescription = "$chooseDescription: ${state.destination.title}" }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MaterialSymbols.Groups, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.destination.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        moveEffectsText(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                Icon(MaterialSymbols.ExpandMore, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(6.dp))

            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.isChecking) {
                    // Not grey buttons that look broken: what is still happening, where they will be.
                    CircularProgressIndicator(Modifier.padding(start = 12.dp).size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringRes(Res.string.quiet_follows_wait_for_check),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    return@Row
                }

                TextButton(
                    onClick = actions.onUnfollow,
                    enabled = canAct,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringRes(Res.string.quiet_follows_unfollow_count, count), maxLines = 1)
                }
                Spacer(Modifier.width(8.dp).weight(1f))

                val label =
                    if (state.keepFollowing) {
                        stringRes(Res.string.quiet_follows_move_short, count)
                    } else {
                        stringRes(Res.string.quiet_follows_move_unfollow_count, count)
                    }
                val moveDescription = stringRes(Res.string.quiet_follows_move_count, count, state.destination.title) + ". " + moveEffects(state)
                Button(
                    onClick = actions.onMove,
                    enabled = canAct,
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = moveDescription },
                ) {
                    // The label stays while it works, so the button does not jump in size.
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = if (state.busy) 0f else 1f })
                        if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}

/** Asks before people are unfollowed without being kept on any list. */
@Composable
internal fun UnfollowConfirmDialog(
    users: List<User>,
    accountViewModel: AccountViewModel,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.quiet_follows_unfollow_confirm_title)) },
        text = {
            Column {
                AvatarStack(users, 36.dp, accountViewModel, AlertDialogDefaults.containerColor)
                Spacer(Modifier.height(16.dp))
                Text(stringRes(Res.string.quiet_follows_unfollow_confirm_body))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringRes(Res.string.quiet_follows_unfollow_count, users.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}

/** Up to [max] overlapping faces, each ringed in [ring] so they read apart, and how many more. */
@Composable
private fun AvatarStack(
    users: List<User>,
    size: Dp,
    accountViewModel: AccountViewModel,
    ring: Color,
    max: Int = 6,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(-size / 3), verticalAlignment = Alignment.CenterVertically) {
        users.take(max).forEach {
            Box(Modifier.border(2.dp, ring, CircleShape).padding(2.dp)) {
                ObserveAndDrawInnerUserPicture(it, size - 4.dp, accountViewModel)
            }
        }
        val more = users.size - max
        if (more > 0) {
            Box(
                Modifier
                    .border(2.dp, ring, CircleShape)
                    .padding(2.dp)
                    .size(size - 4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+$more",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DoneCard(
    outcome: QuietOutcome,
    busy: Boolean,
    onUndo: () -> Unit,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val count = outcome.users.size
    val text =
        when (outcome) {
            is QuietOutcome.Unfollowed -> {
                pluralStringRes(Res.plurals.quiet_follows_unfollowed, count, count)
            }

            is QuietOutcome.Moved -> {
                if (outcome.unfollowed) {
                    pluralStringRes(Res.plurals.quiet_follows_moved_unfollowed, count, count, outcome.listTitle)
                } else {
                    pluralStringRes(Res.plurals.quiet_follows_moved, count, count, outcome.listTitle)
                }
            }
        }

    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(CardShape))
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarStack(outcome.users, 32.dp, accountViewModel, MaterialTheme.colorScheme.surfaceContainerLow, max = 3)
        Spacer(Modifier.width(12.dp))
        Icon(MaterialSymbols.CheckCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary, filled = true)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo, enabled = !busy) { Text(stringRes(Res.string.quiet_follows_undo)) }
    }
}

@Composable
private fun UnreachableRow(
    count: Int,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 32.dp, end = 16.dp, top = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(MaterialSymbols.CloudOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(
            pluralStringRes(Res.plurals.quiet_follows_unreachable, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text(stringRes(Res.string.retry)) }
    }
}

@Composable
private fun AllActive(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MaterialSymbols.DoneAll, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringRes(Res.string.quiet_follows_all_active),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Selection marks: a filled check, an empty ring, and a dash for a block partly selected.
// ---------------------------------------------------------------------------------------------

@Composable
internal fun SelectionBadge(
    selected: Boolean,
    size: Dp,
) {
    val ring = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        Modifier.size(size).clip(CircleShape).background(ring).padding(2.dp).clip(CircleShape).then(
            if (selected) {
                Modifier.background(MaterialTheme.colorScheme.primary)
            } else {
                Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(MaterialSymbols.Check, null, Modifier.size(size * 0.6f), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun PartialBadge(size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Box(Modifier.width(size * 0.42f).height(2.dp).background(MaterialTheme.colorScheme.onPrimary))
    }
}
