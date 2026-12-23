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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.workouts.actions.WorkoutTemplates
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.DistanceTag
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType

/**
 * `amy workout log --exercise TYPE --duration SECS [--distance N [--unit km|mi]] [--calories K]
 * [--title T] [NOTES]` — a workout record built by commons' [WorkoutTemplates] (the app's logger).
 */
object WorkoutCommand {
    val USAGE = "workout log --exercise ${ExerciseType.entries.joinToString("|") { it.code }} --duration SECS [--distance N] [--unit km|mi] [--calories K] [--title T] [NOTES] [--relay URL]"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int = route("workout", tail, "workout <log>", mapOf("log" to { rest -> log(dataDir, rest) }), help = USAGE)

    private suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val exercise = args.flag("exercise")?.let { ExerciseType.parse(it) } ?: return Output.error("bad_args", USAGE)
        val duration = args.flag("duration")?.toLongOrNull() ?: return Output.error("bad_args", "--duration SECS")
        val distanceRaw = args.flag("distance")
        val distance = distanceRaw?.toDoubleOrNull()
        if (distanceRaw != null && distance == null) return Output.error("bad_args", "--distance is a number")
        val unit =
            when (args.flag("unit")?.lowercase()) {
                null, "km" -> DistanceTag.KILOMETERS
                "mi" -> DistanceTag.MILES
                else -> return Output.error("bad_args", "--unit is km or mi")
            }
        val calories = args.flag("calories")?.toIntOrNull()
        val title = args.flag("title")
        val notes = args.positionalOrNull(0).orEmpty()
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        val template =
            WorkoutTemplates.record(
                WorkoutTemplates.Workout(exercise, duration, notes, title, distance = distance, distanceUnit = unit, calories = calories),
            ) ?: return Output.error("bad_args", "--duration must be positive")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("exercise" to exercise.code) })
        }
    }
}
