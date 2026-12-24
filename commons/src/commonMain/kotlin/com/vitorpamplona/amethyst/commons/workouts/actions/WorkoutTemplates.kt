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
package com.vitorpamplona.amethyst.commons.workouts.actions

import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutRecordEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.avgHeartRate
import com.vitorpamplona.quartz.experimental.fitness.workout.calories
import com.vitorpamplona.quartz.experimental.fitness.workout.distance
import com.vitorpamplona.quartz.experimental.fitness.workout.elevationGain
import com.vitorpamplona.quartz.experimental.fitness.workout.maxHeartRate
import com.vitorpamplona.quartz.experimental.fitness.workout.source
import com.vitorpamplona.quartz.experimental.fitness.workout.steps
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.DistanceTag
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.SourceTag
import com.vitorpamplona.quartz.experimental.fitness.workout.workoutStartTime
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate

/**
 * Workout records as the app's workout logger and `amy workout` build them: the exercise and its
 * duration, and only the measurements that were taken (a zero heart rate or step count is "not
 * measured", not a value). Pure: the callers sign and send.
 */
object WorkoutTemplates {
    data class Workout(
        val exercise: ExerciseType,
        val durationSeconds: Long,
        val notes: String = "",
        val title: String? = null,
        val source: String = SourceTag.MANUAL,
        val distance: Double? = null,
        val distanceUnit: String = DistanceTag.KILOMETERS,
        val calories: Int? = null,
        val avgHeartRate: Int = 0,
        val maxHeartRate: Int = 0,
        val steps: Int = 0,
        val elevationGainMeters: Double = 0.0,
        val startTime: Long = 0,
    )

    /** Null when the duration is not positive. */
    fun record(workout: Workout): EventTemplate<WorkoutRecordEvent>? {
        if (workout.durationSeconds <= 0) return null
        return WorkoutRecordEvent.build(
            exercise = workout.exercise,
            durationSeconds = workout.durationSeconds,
            notes = workout.notes,
            title = workout.title?.ifBlank { null },
        ) {
            source(workout.source)
            workout.distance?.let { distance(it, workout.distanceUnit) }
            workout.calories?.let { calories(it) }
            if (workout.avgHeartRate > 0) avgHeartRate(workout.avgHeartRate)
            if (workout.maxHeartRate > 0) maxHeartRate(workout.maxHeartRate)
            if (workout.steps > 0) steps(workout.steps)
            if (workout.elevationGainMeters > 0) elevationGain(workout.elevationGainMeters)
            if (workout.startTime > 0) workoutStartTime(workout.startTime)
        }
    }
}
