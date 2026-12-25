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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.duration_hours
import com.vitorpamplona.amethyst.commons.resources.duration_minutes
import com.vitorpamplona.amethyst.commons.resources.duration_seconds
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.labelRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.symbol
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatDecimal
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_difficulty
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_duration
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_exercises
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_interval_meta
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_reps
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_rest_rounds_meta
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_rest_sets_meta
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_rounds_count
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_sets
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_template_title
import com.vitorpamplona.amethyst.features.activity.resources.kc_misc_workout_weight_kg
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutTemplateEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.DurationTag
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType
import com.vitorpamplona.amethyst.features.activity.resources.Res as ActivityRes

private fun Long.toIntCount(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/** A length of time in the biggest unit that divides it evenly: "6 hours", "90 seconds". */
@Composable
private fun durationLabel(seconds: Long): String =
    when {
        seconds > 0 && seconds % 3600 == 0L -> (seconds / 3600).toIntCount().let { pluralStringRes(Res.plurals.duration_hours, it, it) }
        seconds > 0 && seconds % 60 == 0L -> (seconds / 60).toIntCount().let { pluralStringRes(Res.plurals.duration_minutes, it, it) }
        else -> seconds.toIntCount().let { pluralStringRes(Res.plurals.duration_seconds, it, it) }
    }

// ---------------------------------------------------------------------------------------------
// NIP-101e workout template (kind 33402)
// ---------------------------------------------------------------------------------------------

@Immutable
private class MiscTemplateExercise(
    val name: String,
    val sets: Int,
    val reps: Int?,
    val weightKg: Double?,
)

/** Everything a workout template card reads from the tags, parsed once per event. */
@Immutable
private class MiscTemplateInfo(
    val title: String?,
    val typeCode: String?,
    val topics: List<String>,
    val exercises: List<MiscTemplateExercise>,
    val rounds: Int?,
    val intervalSeconds: Int?,
    val restBetweenSetsSeconds: Int?,
    val restBetweenRoundsSeconds: Int?,
    val durationSeconds: Long?,
    val difficulty: String?,
)

private fun WorkoutTemplateEvent.templateInfo() =
    MiscTemplateInfo(
        title = title(),
        typeCode = workoutTypeCode(),
        topics = topics().distinct().map { "#$it" },
        exercises =
            exerciseGroups().map { group ->
                MiscTemplateExercise(
                    name = group.displayName() ?: group.reference,
                    sets = group.sets.size,
                    reps =
                        group.sets
                            .mapNotNull { it.reps }
                            .distinct()
                            .singleOrNull(),
                    weightKg = group.topWeightKg(),
                )
            },
        rounds = rounds(),
        intervalSeconds = intervalSeconds(),
        restBetweenSetsSeconds = restBetweenSetsSeconds(),
        restBetweenRoundsSeconds = restBetweenRoundsSeconds(),
        durationSeconds = durationSeconds(),
        difficulty = difficulty()?.replaceFirstChar { it.uppercaseChar() },
    )

/** A workout plan: its type, structure (rounds, timing, rest), the exercises and the notes. */
@Composable
fun RenderWorkoutTemplate(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? WorkoutTemplateEvent ?: return
    val info = remember(event) { event.templateInfo() }
    val type = remember(info) { info.typeCode?.let { ExerciseType.parse(it) } }

    val typeLabel = type?.let { stringRes(it.labelRes()) } ?: info.typeCode?.replaceFirstChar { it.uppercaseChar() }
    val templateLabel = stringRes(ActivityRes.string.kc_misc_workout_template_title)
    val exerciseLabels =
        info.exercises.map {
            listOfNotNull(
                it.name,
                pluralStringRes(ActivityRes.plurals.kc_misc_workout_sets, it.sets, it.sets),
                it.reps?.let { reps -> stringRes(ActivityRes.string.kc_misc_workout_reps, reps) },
                it.weightKg?.let { kg -> stringRes(ActivityRes.string.kc_misc_workout_weight_kg, formatDecimal(kg, 1)) },
            ).joinToString(" · ")
        }

    KindCard(
        icon = type.symbol(),
        title = info.title ?: templateLabel,
        subtitle = listOfNotNull(typeLabel, templateLabel.takeIf { info.title != null }).joinToString(" · ").ifBlank { null },
    ) {
        // The plan's structure as one line: "3 rounds · 40 seconds intervals · 90 seconds rest between sets".
        KindCardMeta(
            listOf(
                info.rounds?.let { pluralStringRes(ActivityRes.plurals.kc_misc_workout_rounds_count, it, it) },
                info.intervalSeconds?.let { stringRes(ActivityRes.string.kc_misc_workout_interval_meta, durationLabel(it.toLong())) },
                info.restBetweenSetsSeconds?.let { stringRes(ActivityRes.string.kc_misc_workout_rest_sets_meta, durationLabel(it.toLong())) },
                info.restBetweenRoundsSeconds?.let { stringRes(ActivityRes.string.kc_misc_workout_rest_rounds_meta, durationLabel(it.toLong())) },
            ),
        )
        KindCardField(stringRes(ActivityRes.string.kc_misc_workout_duration), info.durationSeconds?.let { DurationTag.formatTime(it) })
        KindCardField(stringRes(ActivityRes.string.kc_misc_workout_difficulty), info.difficulty)
        if (exerciseLabels.isNotEmpty()) {
            KindCardSection(pluralStringRes(ActivityRes.plurals.kc_misc_workout_exercises, exerciseLabels.size, exerciseLabels.size))
            KindCardChips(exerciseLabels, max = 4)
        }
        KindCardText(baseNote, event.content, backgroundColor, accountViewModel, nav)
        KindCardChips(info.topics, max = 6)
    }
}
