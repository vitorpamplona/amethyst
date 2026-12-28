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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.my_fitness_unit_kcal
import com.vitorpamplona.amethyst.commons.resources.new_workout
import com.vitorpamplona.amethyst.commons.resources.workout_calories
import com.vitorpamplona.amethyst.commons.resources.workout_distance
import com.vitorpamplona.amethyst.commons.resources.workout_duration
import com.vitorpamplona.amethyst.commons.resources.workout_hours
import com.vitorpamplona.amethyst.commons.resources.workout_minutes
import com.vitorpamplona.amethyst.commons.resources.workout_notes
import com.vitorpamplona.amethyst.commons.resources.workout_seconds
import com.vitorpamplona.amethyst.commons.resources.workout_title
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.PostingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.platform.DetectedWorkoutCarousel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.symbol
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.DistanceTag
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType

@Composable
fun NewWorkoutScreen(
    prefill: Route.NewWorkout,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: NewWorkoutViewModel = rememberViewModel { NewWorkoutViewModel() }
    postViewModel.init(accountViewModel)
    postViewModel.prefill(prefill)

    PlatformBackHandler {
        postViewModel.cancel()
        nav.popBack()
    }

    Scaffold(
        topBar = {
            PostingTopBar(
                titleRes = Res.string.new_workout,
                isActive = postViewModel::canPost,
                onCancel = {
                    postViewModel.cancel()
                    nav.popBack()
                },
                onPost = {
                    accountViewModel.launchSigner {
                        postViewModel.sendPostSync()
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
            NewWorkoutBody(postViewModel, accountViewModel)
        }
    }
}

/**
 * The workout form: a recorded workout to start from, the activity (hero + choice tiles), then a
 * card each for its title, the numbers (duration, distance with its unit, calories) and free notes.
 */
@Composable
private fun NewWorkoutBody(
    postViewModel: NewWorkoutViewModel,
    accountViewModel: AccountViewModel,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(FormScreenPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Tap a recent Health Connect workout to pre-load the form.
            DetectedWorkoutCarousel(
                accountViewModel = accountViewModel,
                onPick = { postViewModel.applyPrefill(it) },
            )

            WorkoutHero(postViewModel.exercise)

            ExerciseTypeSelector(postViewModel.exercise) { postViewModel.exercise = it }
        }

        val titleLabel = stringRes(Res.string.workout_title)
        ComposerOptionCard(icon = MaterialSymbols.Edit, title = titleLabel) {
            ComposerTextTile(
                value = postViewModel.title,
                onValueChange = { postViewModel.title = it },
                placeholder = titleLabel,
            )
        }

        ComposerOptionCard(icon = MaterialSymbols.Timer, title = stringRes(Res.string.workout_duration)) {
            Row(horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
                DurationPart(postViewModel.hours, { postViewModel.hours = it }, stringRes(Res.string.workout_hours), Modifier.weight(1f))
                DurationPart(postViewModel.minutes, { postViewModel.minutes = it }, stringRes(Res.string.workout_minutes), Modifier.weight(1f))
                DurationPart(postViewModel.seconds, { postViewModel.seconds = it }, stringRes(Res.string.workout_seconds), Modifier.weight(1f))
            }
        }

        ComposerOptionCard(icon = MaterialSymbols.DirectionsRun, title = stringRes(Res.string.workout_distance)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ComposerTextTile(
                    value = postViewModel.distance,
                    onValueChange = { postViewModel.distance = it },
                    placeholder = "0.0",
                    prose = false,
                    leadingIcon = MaterialSymbols.DirectionsRun,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )

                ComposerChoiceRow(Modifier.width(128.dp)) {
                    listOf(DistanceTag.KILOMETERS, DistanceTag.MILES).forEach { unit ->
                        ComposerChoiceTile(
                            title = unit,
                            selected = postViewModel.distanceUnit == unit,
                            onClick = { postViewModel.distanceUnit = unit },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        val caloriesLabel = stringRes(Res.string.workout_calories)
        ComposerOptionCard(icon = MaterialSymbols.LocalFireDepartment, title = caloriesLabel) {
            ComposerTextTile(
                value = postViewModel.calories,
                onValueChange = { postViewModel.calories = it },
                placeholder = "0",
                prose = false,
                leadingIcon = MaterialSymbols.LocalFireDepartment,
                suffix = stringRes(Res.string.my_fitness_unit_kcal),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }

        val notesLabel = stringRes(Res.string.workout_notes)
        ComposerOptionCard(icon = MaterialSymbols.EditNote, title = notesLabel) {
            ComposerTextTile(
                value = postViewModel.notes,
                onValueChange = { postViewModel.notes = it },
                placeholder = notesLabel,
                minLines = 3,
                maxLines = 8,
            )
        }
    }
}

/** Big animated activity badge + name; the form's focal point, updating as the type changes. */
@Composable
private fun WorkoutHero(exercise: ExerciseType) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(88.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Crossfade(targetState = exercise, label = "workoutHeroIcon") { type ->
                    Icon(
                        symbol = type.symbol(),
                        contentDescription = null,
                        modifier = Modifier.size(46.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        Crossfade(targetState = exercise, label = "workoutHeroLabel") { type ->
            Text(
                text = stringRes(type.labelRes()),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseTypeSelector(
    selected: ExerciseType,
    onSelect: (ExerciseType) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
    ) {
        ExerciseType.entries.forEach { type ->
            ComposerChoiceTile(
                title = stringRes(type.labelRes()),
                selected = type == selected,
                onClick = { onSelect(type) },
                icon = type.symbol(),
                modifier = Modifier.widthIn(min = 88.dp),
            )
        }
    }
}

/** One number of the duration (hours, minutes or seconds), its unit at the tile's end. */
@Composable
private fun DurationPart(
    value: String,
    onValueChange: (String) -> Unit,
    unit: String,
    modifier: Modifier = Modifier,
) {
    ComposerTextTile(
        value = value,
        onValueChange = onValueChange,
        placeholder = "0",
        prose = false,
        suffix = unit,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
