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
package com.vitorpamplona.amethyst.commons.ui.note.creators.polls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.closing_time
import com.vitorpamplona.amethyst.commons.resources.confirm
import com.vitorpamplona.amethyst.commons.resources.group_poll_add_option
import com.vitorpamplona.amethyst.commons.resources.group_poll_closes_at
import com.vitorpamplona.amethyst.commons.resources.group_poll_duplicate_option
import com.vitorpamplona.amethyst.commons.resources.group_poll_option
import com.vitorpamplona.amethyst.commons.resources.group_poll_remove_option
import com.vitorpamplona.amethyst.commons.resources.group_poll_stays_open
import com.vitorpamplona.amethyst.commons.resources.kind_poll
import com.vitorpamplona.amethyst.commons.resources.kind_zap_poll
import com.vitorpamplona.amethyst.commons.resources.next
import com.vitorpamplona.amethyst.commons.resources.poll_composer_info
import com.vitorpamplona.amethyst.commons.resources.poll_composer_option_count
import com.vitorpamplona.amethyst.commons.resources.poll_deadline_passed
import com.vitorpamplona.amethyst.commons.resources.poll_multiple_choice
import com.vitorpamplona.amethyst.commons.resources.poll_pick_many
import com.vitorpamplona.amethyst.commons.resources.poll_pick_one
import com.vitorpamplona.amethyst.commons.resources.poll_single_choice
import com.vitorpamplona.amethyst.commons.resources.poll_zap_value_max
import com.vitorpamplona.amethyst.commons.resources.poll_zap_value_min
import com.vitorpamplona.amethyst.commons.resources.poll_zap_value_range_explainer
import com.vitorpamplona.amethyst.commons.resources.poll_zap_value_range_invalid
import com.vitorpamplona.amethyst.commons.resources.poll_zap_votes_off
import com.vitorpamplona.amethyst.commons.resources.poll_zap_votes_on
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.richtext.RichTextParser
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.ui.actions.rememberUrlUserTagOutputTransformation
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.note.rememberIs24HourClock
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.PollDeadline
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.ShortNotePostViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.MentionPreservingInputTransformation
import com.vitorpamplona.amethyst.commons.ui.text.TransformedTextInputGuard
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** The lengths offered as choices, in seconds; null is "Never". The closing-time tile opens the calendar. */
private val DEADLINES = listOf(null, TimeUtils.ONE_HOUR.toLong(), TimeUtils.ONE_DAY.toLong(), TimeUtils.ONE_WEEK.toLong(), TimeUtils.ONE_MONTH.toLong())

/**
 * The poll part of New Post, as an option card. The post's text is the question; the card holds
 * the options, drawn the way the poll card draws them (round glyph for one answer, square for
 * several, a bolt when votes are zaps), then the settings: free or zap votes, how many answers,
 * the zap range and when voting closes. [onRemove] (the card's ×) turns the poll off.
 */
@Composable
fun PollComposer(
    postViewModel: ShortNotePostViewModel,
    showImages: Boolean,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = { postViewModel.disablePoll() },
) {
    val zaps = postViewModel.wantsZapPoll
    val deadline = postViewModel.pollDeadline
    val scheduledFor = postViewModel.scheduledForSec
    // A length counts from when the poll goes out, so a scheduled post moves its closing time.
    val now by rememberPollClock()
    LaunchedEffect(now) { postViewModel.pollClockSec = now }
    val closesAt = remember(deadline, scheduledFor, now) { deadline.closesAt(scheduledFor ?: now) }
    val passed = remember(deadline, scheduledFor, now) { postViewModel.isPollDeadlinePassed() }
    val filled by remember(postViewModel.pollOptions) { derivedStateOf { postViewModel.pollOptions.count { !it.isEmpty } } }
    val deadlineText = pollDeadlineText(closesAt, passed)

    ComposerOptionCard(
        icon = if (zaps) MaterialSymbols.Bolt else MaterialSymbols.Poll,
        title = stringRes(if (zaps) Res.string.kind_zap_poll else Res.string.kind_poll),
        summary = pluralStringRes(Res.plurals.poll_composer_option_count, filled, filled) + " · " + deadlineText,
        info = stringRes(Res.string.poll_composer_info),
        onRemove = onRemove,
        modifier = modifier,
    ) {
        PollOptionsSection(postViewModel, showImages)
        PollSettings(postViewModel, closesAt, passed, deadlineText)
    }
}

/** When voting closes, as the summary and the closing-time tile say it. */
@Composable
internal fun pollDeadlineText(
    closesAt: Long?,
    passed: Boolean,
): String =
    when {
        passed -> stringRes(Res.string.poll_deadline_passed)
        closesAt != null -> stringRes(Res.string.group_poll_closes_at, formatDateTime(closesAt * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT))
        else -> stringRes(Res.string.group_poll_stays_open)
    }

@Composable
private fun PollOptionsSection(
    postViewModel: ShortNotePostViewModel,
    showImages: Boolean,
) {
    val focusManager = LocalFocusManager.current
    val options = postViewModel.pollOptions
    val multiple = postViewModel.pollType == PollType.MULTI_CHOICE
    val zaps = postViewModel.wantsZapPoll

    Column(verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        // One pass over the options per edit, rather than one per row.
        val duplicates by remember(options) { derivedStateOf { postViewModel.duplicatePollOptions() } }

        val initialCount = remember { options.size }
        options.forEachIndexed { index, option ->
            key(option.code) {
                // Rows typed into existence grow in; the ones the composer opens with are simply there.
                val appear = remember { MutableTransitionState(index < initialCount) }.apply { targetState = true }
                AnimatedVisibility(visibleState = appear, enter = fadeIn() + expandVertically()) {
                    val trailing = postViewModel.isTrailingPollOption(option)
                    PollOptionTile(
                        state = option.state,
                        placeholder =
                            if (trailing) {
                                stringRes(Res.string.group_poll_add_option)
                            } else {
                                stringRes(Res.string.group_poll_option, index + 1)
                            },
                        trailing = trailing,
                        error = option in duplicates,
                        showImages = showImages,
                        onRemove = if (postViewModel.canRemovePollOption(option)) ({ postViewModel.removePollOption(option) }) else null,
                        onEdited = { textChanged -> postViewModel.onPollOptionChanged(option, textChanged) },
                        onNext = { focusManager.moveFocus(FocusDirection.Down) },
                        leading = {
                            if (zaps) {
                                Icon(
                                    MaterialSymbols.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = if (option.isEmpty) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                PollChoiceGlyph(multiple = multiple, active = !option.isEmpty)
                            }
                        },
                    )
                }
            }
        }

        AnimatedVisibility(visible = duplicates.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            PollErrorText(stringRes(Res.string.group_poll_duplicate_option))
        }
    }
}

/** A validation line, in the card's help-text place and the theme's error colour. */
@Composable
internal fun PollErrorText(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/**
 * One option as a filled tile: the glyph, a borderless field with the `@` mentions and `:emoji:`
 * of the message field (a mention stays whole and shows as a name), and × to remove it. An option
 * is one line of text, so Enter and Tab move on to the next one and a pasted line break becomes a
 * space. An image link shows the picture under it, the way the poll card will. The [trailing]
 * tile is the empty one at the end that the next option is typed into: it shows a +.
 * [fieldModifier] goes on the text field (a focus requester).
 *
 * Not a ComposerTextTile: the option is a TextFieldState with the mention-preserving input and
 * output transformations, which the kit's String tile can't carry.
 */
@Composable
internal fun PollOptionTile(
    state: TextFieldState,
    placeholder: String,
    trailing: Boolean,
    error: Boolean,
    showImages: Boolean,
    onRemove: (() -> Unit)?,
    onEdited: (textChanged: Boolean) -> Unit,
    onNext: () -> Unit,
    fieldModifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
) {
    val style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val imageUrl by remember(state, showImages) {
        // The data-saver setting that keeps feed images from loading keeps this one too.
        derivedStateOf { if (showImages) findURLs(state.text.toString()).firstOrNull { RichTextParser.isImageUrl(it) } else null }
    }

    LaunchedEffect(state) {
        var lastText = state.text.toString()
        snapshotFlow { state.text.toString() to state.selection }
            .drop(1)
            .collect { (text, _) ->
                onEdited(text != lastText)
                lastText = text
            }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ComposerTileShape)
            .background(if (error) MaterialTheme.colorScheme.errorContainer else composerTileColor())
            .padding(start = 14.dp, end = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (trailing) {
                Icon(MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                leading()
            }
            Spacer(Modifier.width(12.dp))
            TransformedTextInputGuard {
                BasicTextField(
                    state = state,
                    textStyle = style,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    onKeyboardAction = { onNext() },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                    inputTransformation = OptionInputTransformation,
                    outputTransformation = rememberUrlUserTagOutputTransformation(),
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(vertical = 13.dp)
                            .then(fieldModifier)
                            // The field focus moves to (Enter, Tab, a tap) is the one the suggestions complete into.
                            .onFocusChanged {
                                if (it.isFocused) onEdited(false)
                            }.onPreviewKeyEvent { event ->
                                if ((event.key == Key.Enter || event.key == Key.Tab) && event.type == KeyEventType.KeyDown && !event.isShiftPressed) {
                                    onNext()
                                    true
                                } else {
                                    false
                                }
                            },
                    decorator = { inner ->
                        Box {
                            if (state.text.isEmpty()) Text(placeholder, style = style, color = MaterialTheme.colorScheme.placeholderText)
                            inner()
                        }
                    },
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
                    Icon(
                        MaterialSymbols.Close,
                        contentDescription = stringRes(Res.string.group_poll_remove_option),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.width(10.dp))
            }
        }
        val url = imageUrl
        if (url != null) {
            // Past the glyph (20) and its gap (12), and clear of the remove button on the right.
            Box(Modifier.padding(start = 32.dp, end = 12.dp, bottom = 12.dp)) { OptionImagePreview(url) }
        }
    }
}

/** The first image link in the option, drawn as the poll card will draw it. */
@Composable
private fun OptionImagePreview(url: String) {
    // Its own shape, at most this tall: a crop could hide the part of the picture the option is about.
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier =
            Modifier
                .heightIn(max = 160.dp)
                .clip(ComposerTileShape),
    )
}

private val OptionInputTransformation = MentionPreservingInputTransformation.then(NoLineBreaks)

/** A pasted line break becomes a space: a question or option is one line of text. */
internal object NoLineBreaks : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val text = asCharSequence()
        for (i in text.length - 1 downTo 0) {
            if (text[i] == '\n' || text[i] == '\r') replace(i, i + 1, " ")
        }
    }
}

@Composable
private fun PollSettings(
    postViewModel: ShortNotePostViewModel,
    closesAt: Long?,
    passed: Boolean,
    deadlineText: String,
) {
    val zaps = postViewModel.wantsZapPoll

    if (postViewModel.canUseZapPoll) {
        ComposerChoiceRow {
            ComposerChoiceTile(
                title = stringRes(Res.string.kind_poll),
                detail = stringRes(Res.string.poll_zap_votes_off),
                icon = MaterialSymbols.Poll,
                selected = !zaps,
                onClick = {
                    postViewModel.wantsZapPoll = false
                    postViewModel.wantsPoll = true
                },
                modifier = Modifier.weight(1f),
            )
            ComposerChoiceTile(
                title = stringRes(Res.string.kind_zap_poll),
                detail = stringRes(Res.string.poll_zap_votes_on),
                icon = MaterialSymbols.Bolt,
                selected = zaps,
                onClick = {
                    postViewModel.wantsZapPoll = true
                    postViewModel.wantsPoll = false
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    AnimatedVisibility(visible = !zaps, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val multiple = postViewModel.pollType == PollType.MULTI_CHOICE
        ComposerChoiceRow {
            ComposerChoiceTile(
                title = stringRes(Res.string.poll_single_choice),
                detail = stringRes(Res.string.poll_pick_one),
                icon = MaterialSymbols.RadioButtonChecked,
                selected = !multiple,
                onClick = { postViewModel.pollType = PollType.SINGLE_CHOICE },
                modifier = Modifier.weight(1f),
            )
            ComposerChoiceTile(
                title = stringRes(Res.string.poll_multiple_choice),
                detail = stringRes(Res.string.poll_pick_many),
                icon = MaterialSymbols.DoneAll,
                selected = multiple,
                onClick = { postViewModel.pollType = PollType.MULTI_CHOICE },
                modifier = Modifier.weight(1f),
            )
        }
    }

    AnimatedVisibility(visible = zaps, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        ZapRangeSetting(postViewModel)
    }

    DeadlineSetting(postViewModel, closesAt, passed, deadlineText)
}

@Composable
private fun ZapRangeSetting(postViewModel: ShortNotePostViewModel) {
    val valid = postViewModel.isValidValueMinimum.value && postViewModel.isValidValueMaximum.value
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
    Column(verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        Row(horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
            ComposerTextTile(
                value = postViewModel.zapPollValueMinimum?.toString() ?: "",
                onValueChange = { postViewModel.updateMinZapAmountForPoll(it) },
                placeholder = stringRes(Res.string.poll_zap_value_min),
                prose = false,
                suffix = stringRes(Res.string.sats),
                isError = !valid,
                keyboardOptions = numbers,
                modifier = Modifier.weight(1f),
            )
            ComposerTextTile(
                value = postViewModel.zapPollValueMaximum?.toString() ?: "",
                onValueChange = { postViewModel.updateMaxZapAmountForPoll(it) },
                placeholder = stringRes(Res.string.poll_zap_value_max),
                prose = false,
                suffix = stringRes(Res.string.sats),
                isError = !valid,
                keyboardOptions = numbers,
                modifier = Modifier.weight(1f),
            )
        }
        if (valid) {
            ComposerHelpText(stringRes(Res.string.poll_zap_value_range_explainer))
        } else {
            PollErrorText(stringRes(Res.string.poll_zap_value_range_invalid))
        }
    }
}

@Composable
private fun DeadlineSetting(
    postViewModel: ShortNotePostViewModel,
    closesAt: Long?,
    passed: Boolean,
    deadlineText: String,
) {
    PollDeadlineSetting(
        deadline = postViewModel.pollDeadline,
        presets = DEADLINES,
        deadlineText = deadlineText,
        pickerStart = closesAt?.takeIf { !passed } ?: TimeUtils.oneDayAhead(),
        onDeadline = { postViewModel.pollDeadline = it },
    )
}

/**
 * When voting closes: a choice tile per length in [presets] (seconds; null is "Never"), then the
 * closing-time tile, showing [deadlineText], that opens the calendar at [pickerStart] for a date
 * and time the choices don't offer. [latest] (epoch seconds) is the last day the calendar offers.
 */
@Composable
internal fun PollDeadlineSetting(
    deadline: PollDeadline,
    presets: List<Long?>,
    deadlineText: String,
    pickerStart: Long,
    onDeadline: (PollDeadline) -> Unit,
    latest: Long? = null,
) {
    var picking by remember { mutableStateOf(false) }

    ComposerChoiceRow {
        presets.forEach { seconds ->
            val option = seconds?.let { PollDeadline.After(it) } ?: PollDeadline.Never
            ComposerChoiceTile(
                title = pollDeadlineLabel(seconds),
                selected = deadline == option,
                onClick = { onDeadline(option) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    // A date and time the choices don't offer: the calendar, then the clock.
    ComposerActionTile(
        label = stringRes(Res.string.closing_time),
        value = deadlineText,
        icon = if (deadline == PollDeadline.Never) MaterialSymbols.TimerOff else MaterialSymbols.Timer,
        onClick = { picking = true },
    )

    if (picking) {
        PollDeadlineDialogs(
            initial = pickerStart,
            latest = latest,
            onPicked = {
                onDeadline(PollDeadline.At(it))
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

/** A date, then a time, for a deadline the choices don't offer. [initial] and the result are epoch seconds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PollDeadlineDialogs(
    initial: Long,
    latest: Long?,
    onPicked: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var pickingTime by remember { mutableStateOf(false) }

    // The deadline as a local wall-clock time: seconds since the epoch shifted by this zone's offset.
    val localSeconds = initial + LocalClock.utcOffsetSeconds(initial)
    val localSecondOfDay = localSeconds.mod(TimeUtils.ONE_DAY)
    val currentYear = SearchDate.civilFromDays(localSeconds.floorDiv(TimeUtils.ONE_DAY)).year

    val datePickerState =
        rememberDatePickerState(
            // The picker works in UTC days: hand it the local date, or late in the evening west of
            // UTC (early morning east of it) it would preselect the wrong day.
            initialSelectedDateMillis = localSeconds * 1000,
            yearRange = currentYear..2050,
            selectableDates =
                object : SelectableDates {
                    // Only today and later, with a day's slack for the time zones ahead of UTC,
                    // and up to the latest day a deadline may be (with the same slack).
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        utcTimeMillis >= currentTimeMillis() - 86400000 &&
                            (latest == null || utcTimeMillis <= latest * 1000 + 86400000)
                },
        )
    val timePickerState =
        rememberTimePickerState(
            initialHour = localSecondOfDay / TimeUtils.ONE_HOUR,
            initialMinute = (localSecondOfDay % TimeUtils.ONE_HOUR) / TimeUtils.ONE_MINUTE,
            is24Hour = rememberIs24HourClock(),
        )

    if (!pickingTime) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { pickingTime = true }) { Text(stringRes(Res.string.next)) }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    } else {
        TimePickerDialog(
            title = { Text(stringRes(Res.string.closing_time)) },
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = {
                        val datetimeLocalTimeZone =
                            datePickerState.selectedDateMillis?.let { localDayAtZeroHourMillis ->
                                (localDayAtZeroHourMillis / 1000) +
                                    (timePickerState.hour * TimeUtils.ONE_HOUR) +
                                    (timePickerState.minute * TimeUtils.ONE_MINUTE)
                            } ?: TimeUtils.oneDayAhead()

                        // Back to UTC with the offset in force on that date, not today's: they
                        // differ across a daylight-saving change.
                        val approximate = datetimeLocalTimeZone - LocalClock.utcOffsetSeconds(TimeUtils.now())
                        onPicked(datetimeLocalTimeZone - LocalClock.utcOffsetSeconds(approximate))
                    },
                ) { Text(stringRes(Res.string.confirm)) }
            },
        ) {
            // Material picks the landscape clock on any wide window, which on desktop fills the screen.
            TimePicker(state = timePickerState, layoutType = TimePickerLayoutType.Vertical)
        }
    }
}

@Suppress("ViewModelConstructorInComposable")
@Preview
@Composable
fun PollComposerPreview() {
    PollComposer(ShortNotePostViewModel(), showImages = true)
}

/**
 * Now, in unix seconds, ticking every [POLL_CLOCK_TICK_MS], so a closing time the user picked
 * turns into "already passed" while the composer stays open instead of only when it is edited.
 */
@Composable
internal fun rememberPollClock(): State<Long> =
    produceState(TimeUtils.now()) {
        while (true) {
            delay(POLL_CLOCK_TICK_MS)
            value = TimeUtils.now()
        }
    }

private const val POLL_CLOCK_TICK_MS = 15_000L
