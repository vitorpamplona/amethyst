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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.health

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_calories
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_distance
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_elevation
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_exercise
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_headline
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_heart_rate
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_limit_optional
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_limit_publish
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_limit_window
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_limit_write
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_limits_title
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_privacy_policy
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_steps
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_title
import com.vitorpamplona.amethyst.commons.resources.health_connect_rationale_what_title
import com.vitorpamplona.amethyst.commons.resources.my_fitness_active_days
import com.vitorpamplona.amethyst.commons.resources.my_fitness_best_biggest_climb
import com.vitorpamplona.amethyst.commons.resources.my_fitness_best_highest_heart_rate
import com.vitorpamplona.amethyst.commons.resources.my_fitness_best_longest_distance
import com.vitorpamplona.amethyst.commons.resources.my_fitness_best_longest_duration
import com.vitorpamplona.amethyst.commons.resources.my_fitness_best_most_steps
import com.vitorpamplona.amethyst.commons.resources.my_fitness_this_week
import com.vitorpamplona.amethyst.commons.resources.my_fitness_title
import com.vitorpamplona.amethyst.commons.resources.my_fitness_workouts
import com.vitorpamplona.amethyst.commons.resources.workout_calories
import com.vitorpamplona.amethyst.commons.resources.workout_distance
import com.vitorpamplona.amethyst.commons.resources.workout_elevation
import com.vitorpamplona.amethyst.commons.resources.workout_heart_rate
import com.vitorpamplona.amethyst.commons.resources.workout_steps
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.ExplainButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.GoalRings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.RingSpec
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.StackedBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.WeeklyBarChart
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.fitness.rememberFitnessChartColors
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import org.jetbrains.compose.resources.StringResource

/**
 * Static, account-free explanation of what Amethyst reads from Health Connect and why. Shown both
 * from Health Connect itself (see [HealthConnectRationaleActivity]) and from the Connect card in
 * the workout composer, so the user can read the rationale before granting anything.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthConnectRationaleScreen(
    onOpenPrivacyPolicy: () -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            ShorterTopAppBar(
                title = { Text(stringRes(Res.string.health_connect_rationale_title)) },
                navigationIcon = {
                    IconButton(onClose) {
                        Icon(
                            symbol = MaterialSymbols.Close,
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringRes(Res.string.health_connect_rationale_headline),
                style = MaterialTheme.typography.titleMedium,
            )
            // What My Fitness looks like, drawn with its own charts on sample weeks, in place of a
            // paragraph describing it.
            SampleFitnessCard()

            SectionTitle(stringRes(Res.string.health_connect_rationale_what_title))
            DataTypeRow(
                MaterialSymbols.FitnessCenter,
                Res.string.my_fitness_workouts,
                listOf(Res.string.my_fitness_active_days, Res.string.my_fitness_best_longest_duration),
                Res.string.health_connect_rationale_exercise,
            )
            DataTypeRow(
                MaterialSymbols.Route,
                Res.string.workout_distance,
                listOf(Res.string.my_fitness_this_week, Res.string.my_fitness_best_longest_distance),
                Res.string.health_connect_rationale_distance,
            )
            DataTypeRow(
                MaterialSymbols.LocalFireDepartment,
                Res.string.workout_calories,
                listOf(Res.string.my_fitness_this_week),
                Res.string.health_connect_rationale_calories,
            )
            DataTypeRow(
                MaterialSymbols.MonitorHeart,
                Res.string.workout_heart_rate,
                listOf(Res.string.my_fitness_best_highest_heart_rate),
                Res.string.health_connect_rationale_heart_rate,
            )
            DataTypeRow(
                MaterialSymbols.DirectionsWalk,
                Res.string.workout_steps,
                listOf(Res.string.my_fitness_best_most_steps),
                Res.string.health_connect_rationale_steps,
            )
            DataTypeRow(
                MaterialSymbols.Hiking,
                Res.string.workout_elevation,
                listOf(Res.string.my_fitness_best_biggest_climb),
                Res.string.health_connect_rationale_elevation,
            )

            // The limits keep their full sentences: they are the promise the permission rests on.
            SectionTitle(stringRes(Res.string.health_connect_rationale_limits_title))
            LimitRow(MaterialSymbols.History, stringRes(Res.string.health_connect_rationale_limit_window))
            LimitRow(MaterialSymbols.EditOff, stringRes(Res.string.health_connect_rationale_limit_write))
            LimitRow(MaterialSymbols.CloudOff, stringRes(Res.string.health_connect_rationale_limit_publish))
            LimitRow(MaterialSymbols.PowerSettingsNew, stringRes(Res.string.health_connect_rationale_limit_optional))

            OutlinedButton(
                onClick = onOpenPrivacyPolicy,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            ) {
                Text(stringRes(Res.string.health_connect_rationale_privacy_policy))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )
}

/** Four sample weeks of training in the real My Fitness charts: the summary this permission builds. */
@Composable
private fun SampleFitnessCard() {
    val colors = rememberFitnessChartColors()
    val weeks =
        remember(colors) {
            listOf(
                listOf(3f, 1.5f, 0.5f),
                listOf(4f, 1f, 1f),
                listOf(2.5f, 2f, 0f),
                listOf(4.5f, 1.5f, 1.2f),
            ).map { values -> StackedBar(values.mapIndexed { i, v -> v to colors.activities[i] }, "") }
        }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(symbol = MaterialSymbols.MonitorHeart, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(stringRes(Res.string.my_fitness_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(stringRes(Res.string.my_fitness_this_week), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GoalRings(
                    rings = listOf(RingSpec(0.8f, colors.rings[0]), RingSpec(0.55f, colors.rings[1]), RingSpec(1f, colors.rings[2])),
                    size = 76.dp,
                    strokeWidth = 7.dp,
                )
                WeeklyBarChart(
                    bars = weeks,
                    goal = 6f,
                    selected = weeks.lastIndex,
                    onSelect = {},
                    colors = colors,
                    height = 76.dp,
                    labelEvery = 99,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** One data type: its glyph and name, the parts of My Fitness it feeds, and its full reason behind the (i). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataTypeRow(
    symbol: MaterialSymbol,
    name: StringResource,
    feeds: List<StringResource>,
    reason: StringResource,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringRes(name), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                feeds.forEach { TonedPill(symbol = MaterialSymbols.AutoMirrored.ShowChart, label = stringRes(it), tone = VisualTone.NEUTRAL) }
            }
        }
        ExplainButton(title = stringRes(name), text = stringRes(reason))
    }
}

/** A limit with its glyph; the sentence stays, it is what reviewers and users hold the app to. */
@Composable
private fun LimitRow(
    symbol: MaterialSymbol,
    text: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.allGoodColor, modifier = Modifier.size(22.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}
