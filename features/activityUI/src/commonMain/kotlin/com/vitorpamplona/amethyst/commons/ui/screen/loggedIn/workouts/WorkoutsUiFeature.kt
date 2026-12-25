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

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderWorkoutTemplate
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.datasource.WorkoutsFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.workouts.WorkoutsFeature
import com.vitorpamplona.amethyst.commons.workouts.WorkoutsFeeds
import com.vitorpamplona.quartz.experimental.fitness.workout.ExerciseTemplateEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutRecordEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutTemplateEvent

/**
 * Workouts in the shared shell: the Workouts feed and new-workout screens, the workout, exercise
 * and workout-plan feed cards, and the Workouts tab's bottom-bar preload. My Fitness stays an
 * Android screen (`amethyst`), drawn with this module's dashboard.
 */
object WorkoutsUiFeature : AmethystUiFeature {
    override val headless = WorkoutsFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEnd<Route.Workouts> { WorkoutsScreen(accountViewModel, nav) }
        composerArgs<Route.NewWorkout>(ComposerSize.FORM) {
            NewWorkoutScreen(
                prefill = it,
                accountViewModel = accountViewModel,
                nav = nav,
            )
        }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<WorkoutRecordEvent> { WorkoutDisplay(it.baseNote, it.backgroundColor, it.canPreview, it.quotesLeft, it.accountViewModel, it.nav) }
        noteCard<ExerciseTemplateEvent> { ExerciseTemplateDisplay(it.baseNote, it.backgroundColor, it.canPreview, it.quotesLeft, it.accountViewModel, it.nav) }
        noteCard<WorkoutTemplateEvent> { RenderWorkoutTemplate(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.WORKOUTS

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        WorkoutsFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = listOf(states.feature<WorkoutsFeeds>().workouts)
}
