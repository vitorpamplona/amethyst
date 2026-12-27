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
import com.vitorpamplona.amethyst.commons.fitness.DetectedWorkout
import com.vitorpamplona.amethyst.commons.fitness.WorkoutStats
import com.vitorpamplona.amethyst.commons.fitness.toDetectedWorkout
import com.vitorpamplona.amethyst.commons.workouts.actions.WorkoutTemplates
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutRecordEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.DistanceTag
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.ExerciseType
import com.vitorpamplona.quartz.experimental.fitness.workout.tags.SourceTag
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.utils.TimeUtils

/** `amy workout …` — workout records (kind 1301) built by commons' [WorkoutTemplates] and added up as the app's My Fitness does. */
object WorkoutCommand {
    val USAGE: String =
        """
        |Workouts (kind:1301):
        |  workout log --exercise TYPE --duration SECS publish a workout record
        |        [NOTES] [--title T] [--start UNIX]      --start: when it began, for one done earlier
        |        [--distance N] [--unit km|mi]           TYPE: ${ExerciseType.entries.take(7).joinToString("|") { it.code }}|
        |        [--calories K] [--avg-hr BPM]                 ${ExerciseType.entries.drop(7).joinToString("|") { it.code }}
        |        [--max-hr BPM] [--steps N]
        |        [--elevation METERS] [--source NAME]
        |        [--relay URL]
        |  workout list [USER] [--since UNIX]          a user's workouts (default: yours)
        |        [--until UNIX] [--limit N]
        |  workout stats [USER]                        totals, streak and bests of the last ${WorkoutStats.WINDOW_DAYS} days
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "workout",
            tail,
            "workout <log|list|stats> …",
            help = USAGE,
            routes =
                mapOf(
                    "log" to { rest -> log(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "stats" to { rest -> stats(dataDir, rest) },
                ),
        )

    private suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val exercise = args.requireFlag("exercise").let { raw -> requireNotNull(ExerciseType.parse(raw)) { "--exercise expects ${ExerciseType.entries.joinToString("|") { it.code }}, got '$raw'" } }
        val duration = requireNotNull(args.wholeNumber("duration", 1)) { "missing required flag: --duration" }
        val distance = args.decimal("distance")
        val unit =
            when (args.flag("unit")?.lowercase()) {
                null, "km" -> DistanceTag.KILOMETERS
                "mi" -> DistanceTag.MILES
                else -> return Output.error("bad_args", "--unit is km or mi")
            }
        val start = args.wholeNumber("start", 1) ?: 0
        require(start <= TimeUtils.now()) { "--start is in the future" }
        val workout =
            WorkoutTemplates.Workout(
                exercise,
                duration,
                args.positionalOrNull(0).orEmpty(),
                args.flag("title"),
                source = args.flag("source")?.trim()?.ifEmpty { null } ?: SourceTag.MANUAL,
                distance = distance,
                distanceUnit = unit,
                calories = args.wholeInt("calories"),
                avgHeartRate = args.wholeInt("avg-hr") ?: 0,
                maxHeartRate = args.wholeInt("max-hr") ?: 0,
                steps = args.wholeInt("steps") ?: 0,
                elevationGainMeters = args.decimal("elevation") ?: 0.0,
                startTime = start,
            )
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val template = WorkoutTemplates.record(workout) ?: return Output.error("bad_args", "--duration must be positive")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("exercise" to exercise.code) })
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // A record is published after its workout: `since` can be asked of the relays, `until` can't.
        val since = args.wholeNumber("since")
        val until = args.wholeNumber("until")
        return AuthoredEvents.list(
            dataDir,
            args,
            WorkoutRecordEvent::class.java,
            listOf(WorkoutRecordEvent.KIND),
            "workouts",
            since = since,
            keep = { event ->
                val start = event.toDetectedWorkout()?.startTimeEpochSeconds ?: event.createdAt
                (since == null || start >= since) && (until == null || start <= until)
            },
        ) { _, event ->
            val workout = event.toDetectedWorkout()
            mapOf("event_id" to event.id, "created_at" to event.createdAt, "notes" to event.content) +
                (workout?.let(::describe) ?: mapOf("exercise" to null))
        }
    }

    private suspend fun stats(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return AuthoredEvents.reader(dataDir, user).use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            // A record is published after its workout, so one of this window was published in it too.
            val since = TimeUtils.now() - WorkoutStats.WINDOW_DAYS * TimeUtils.ONE_DAY
            val filter = Filter(kinds = listOf(WorkoutRecordEvent.KIND), authors = listOf(pubkey), since = since)
            val workouts = ActionSupport.collectFrom<WorkoutRecordEvent>(ctx, args, pubkey, filter).mapNotNull { it.toDetectedWorkout() }
            val report = WorkoutStats.report(workouts)
            Output.emit(
                mapOf(
                    "pubkey" to pubkey,
                    "window_days" to WorkoutStats.WINDOW_DAYS,
                    "totals" to describe(report.windowTotals),
                    "this_week" to describe(report.thisWeek),
                    "previous_week" to describe(report.previousWeek),
                    "weekly_average" to describe(report.weeklyAverage),
                    "by_exercise" to report.byActivity.map { mapOf("exercise" to it.exercise.code) + describe(it.totals) },
                    "bests" to report.bests.map { mapOf("best" to it.kind.name.lowercase(), "event_id" to it.workout.id) + describe(it.workout) },
                    "active_days" to report.activeDays,
                    "streak_days" to report.currentStreakDays,
                ),
            )
            0
        }
    }

    private fun describe(workout: DetectedWorkout): Map<String, Any?> =
        mapOf(
            "exercise" to workout.exercise.code,
            "title" to workout.title,
            "started_at" to workout.startTimeEpochSeconds,
            "duration" to workout.durationSeconds,
            "distance_meters" to workout.distanceMeters,
            "calories" to workout.calories,
            "avg_heart_rate" to workout.avgHeartRate,
            "max_heart_rate" to workout.maxHeartRate,
            "steps" to workout.steps,
            "elevation_gain_meters" to workout.elevationGainMeters,
            "source" to workout.source,
        )

    private fun describe(totals: WorkoutStats.Totals): Map<String, Any?> =
        mapOf(
            "workouts" to totals.workoutCount,
            "duration" to totals.durationSeconds,
            "distance_meters" to totals.distanceMeters,
            "calories" to totals.calories,
            "steps" to totals.steps,
            "elevation_gain_meters" to totals.elevationGainMeters,
            "avg_heart_rate" to totals.avgHeartRate,
            "max_heart_rate" to totals.maxHeartRate,
        )
}
