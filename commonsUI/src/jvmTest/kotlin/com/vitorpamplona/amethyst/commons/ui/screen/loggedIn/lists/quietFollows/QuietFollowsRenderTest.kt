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

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietBucket
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietDestination
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietFollowsUiState
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietGroup
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietOutcome
import com.vitorpamplona.amethyst.commons.lists.quietFollows.QuietPerson
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.list.PeopleListsContent
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * Draws Quiet follows in each of its states, at phone and desktop widths, light and dark, to check
 * that it lays out without clipping or overlap. Set QUIET_FOLLOWS_RENDER_DIR to keep the images.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QuietFollowsRenderTest {
    @BeforeTest
    fun setMainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private val month = 2_629_746L
    private val now = TimeUtils.now()

    private val names =
        listOf(
            "Satoshi's Ghost",
            "Marta Kowalski",
            "jb55",
            "The Long Name Collective of Nostr Enthusiasts",
            "dergigi",
            "Nina",
            "orangepill",
            "Ana Lucía",
            "kristapsk",
            "moon",
            "Theo",
            "lightning lover",
            "Jules",
            "pseudonym",
            "Ravi",
            "Hana",
            "Kofi",
            "Léa",
        )

    private fun user(index: Int): User {
        val hex = "%064x".format(index + 1)
        val metadata: Event = EventFactory.create("%064x".format(1000 + index), hex, now - 400 * 86400, 0, emptyArray<Array<String>>(), "{\"name\":\"${names[index % names.size]}\"}", "0".repeat(128))
        LocalCache.justConsume(metadata, null, wasVerified = true)
        return LocalCache.getOrCreateUser(hex)
    }

    private fun person(
        index: Int,
        monthsAgo: Double?,
        selected: Boolean = true,
    ) = QuietPerson(user(index), monthsAgo?.let { now - (it * month).toLong() }, selected)

    private val dormant = QuietDestination.NewList("Dormant")

    /** What the shell publishes for a laptop or desktop window. */
    private val desktopLayout = ScreenLayoutSpec(NavigationStyle.PERMANENT_DRAWER, hasRoomForNotificationPanel = true)

    private fun results(
        checking: Boolean = false,
        movedFirst: Boolean = false,
        busy: Boolean = false,
        keepFollowing: Boolean = false,
        destination: QuietDestination = dormant,
    ): QuietFollowsUiState {
        val first = listOf(person(0, 11.5), person(1, 10.2), person(2, 9.0, selected = false), person(3, 7.1))
        val second = (4..12).map { person(it, 23.0 - it) }
        val third = listOf(person(13, 41.0), person(14, 30.0))
        // Weak evidence: nobody in it is selected until the user says so.
        val none = listOf(person(15, null, selected = false), person(16, null, selected = false))
        val moved = first.filter { it.selected }.map { it.user }
        val groups =
            listOf(
                // After a move only the one left unselected stays.
                QuietGroup(QuietBucket.SIX_TO_TWELVE_MONTHS, if (movedFirst) first.filter { !it.selected } else first),
                QuietGroup(QuietBucket.ONE_TO_TWO_YEARS, second),
                QuietGroup(QuietBucket.OVER_TWO_YEARS, third),
                QuietGroup(QuietBucket.NO_POSTS_FOUND, none),
            )
        return QuietFollowsUiState(
            isChecking = checking,
            checked = if (checking) 412 else 695,
            total = 695,
            groups = groups,
            selected = groups.flatMap { g -> g.people.filter { it.selected }.map { it.user } },
            destination = if (movedFirst) QuietDestination.Existing("dormant", "Dormant") else destination,
            outcomes = if (movedFirst) listOf(QuietOutcome.Moved(0, moved, "dormant", "Dormant", moved, emptyList(), unfollowed = true)) else emptyList(),
            busy = busy,
            unreachable = if (checking) 0 else 7,
            active = if (checking) 395 else 695 - 7 - groups.sumOf { it.people.size } - (if (movedFirst) moved.size else 0),
            keepFollowing = keepFollowing,
        )
    }

    private fun render(
        name: String,
        dark: Boolean = false,
        widthDp: Int = 412,
        heightDp: Int = 1600,
        locale: Locale = Locale.ENGLISH,
        layout: ScreenLayoutSpec = if (widthDp >= 840) desktopLayout else ScreenLayoutSpec.Phone,
        content: @Composable () -> Unit,
    ) {
        val previous = Locale.getDefault()
        Locale.setDefault(locale)
        val density = 2f
        val scene =
            ImageComposeScene((widthDp * density).toInt(), (heightDp * density).toInt(), Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    CompositionLocalProvider(LocalScreenLayout provides layout) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                    }
                }
            }
        try {
            var image = scene.render(0)
            repeat(6) { i ->
                Thread.sleep(150)
                image = scene.render((i + 1) * 200_000_000L)
            }
            val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("QUIET_FOLLOWS_RENDER_DIR")?.let { File(it, "$name${if (dark) "-dark" else ""}.png").writeBytes(png) }
        } finally {
            scene.close()
            Locale.setDefault(previous)
        }
    }

    @Composable
    private fun Screen(state: QuietFollowsUiState) = QuietFollowsContent(state, QuietFollowsActions(), mockAccountViewModel())

    @Test
    fun phone() {
        render("01-checking") { Screen(results(checking = true)) }
        render("14-small-account", heightDp = 900) {
            val quiet = listOf(QuietGroup(QuietBucket.SIX_TO_TWELVE_MONTHS, listOf(person(0, 8.0), person(1, 7.0))), QuietGroup(QuietBucket.OVER_TWO_YEARS, (2..7).map { person(it, 30.0 + it) }))
            Screen(QuietFollowsUiState(isChecking = false, checked = 10, total = 10, groups = quiet, selected = quiet.flatMap { g -> g.people.map { it.user } }, destination = dormant, active = 2))
        }
        render("14-small-account-checking", heightDp = 500) {
            val quiet = listOf(QuietGroup(QuietBucket.OVER_TWO_YEARS, (2..3).map { person(it, 30.0 + it) }))
            Screen(QuietFollowsUiState(isChecking = true, checked = 3, total = 10, groups = quiet, destination = dormant, active = 1))
        }
        render("02-results") { Screen(results()) }
        render("02-results", dark = true) { Screen(results()) }
        render("03-after-move") { Screen(results(movedFirst = true)) }
        render("04-busy") { Screen(results(busy = true)) }
        render("05-all-active", heightDp = 700) { Screen(QuietFollowsUiState(isChecking = false, checked = 695, total = 695)) }
        render("06-german", locale = Locale.GERMAN) { Screen(results(movedFirst = true)) }
        render("07-narrow", widthDp = 340) { Screen(results()) }
        render("11-viewport", heightDp = 860) { Screen(results()) }
        render("12-keep-following", heightDp = 860) { Screen(results(keepFollowing = true, destination = QuietDestination.Existing("old", "Old friends from the 2023 conference"))) }
    }

    private fun sampleLists() =
        listOf(
            PeopleList("dormant", "Dormant", null, null, privateMembers = (0..7).map { user(it) }.toSet()),
            PeopleList("devs", "Nostr developers", "People building clients, relays and libraries", null, publicMembers = (2..13).map { user(it) }.toSet(), privateMembers = setOf(user(14))),
            PeopleList("friends", "Close friends", null, null, privateMembers = setOf(user(15), user(16))),
            PeopleList("one", "Just Léa", "Testing a list with a single person in it and a long description that should end in an ellipsis", null, publicMembers = setOf(user(17))),
            PeopleList("empty", "Someday", null, null),
        )

    private fun samplePacks() = listOf(PeopleList("pack", "Bitcoin artists", "A starter pack of people making art on nostr", null, publicMembers = (4..9).map { user(it) }.toSet()))

    @Test
    fun lists() {
        render("15-lists", heightDp = 1000) { PeopleListsContent(sampleLists(), samplePacks(), mockAccountViewModel()) }
        render("15-lists", dark = true, heightDp = 1000) { PeopleListsContent(sampleLists(), samplePacks(), mockAccountViewModel()) }
        render("15-lists-empty", heightDp = 600) { PeopleListsContent(emptyList(), emptyList(), mockAccountViewModel()) }
        render("15-lists-desktop", widthDp = 1100, heightDp = 900) { PeopleListsContent(sampleLists(), emptyList(), mockAccountViewModel()) }
    }

    @Test
    fun desktop() {
        render("08-wide", widthDp = 1100, heightDp = 1200) { Screen(results()) }
        render("08-wide", dark = true, widthDp = 1100, heightDp = 1200) { Screen(results()) }
    }

    @Test
    fun unfollowConfirm() {
        val users = results().selected
        render("10-unfollow-confirm", heightDp = 760) {
            UnfollowConfirmDialog(users, mockAccountViewModel(), onConfirm = {}, onDismiss = {})
        }
        render("10-unfollow-confirm", dark = true, heightDp = 760) {
            UnfollowConfirmDialog(users, mockAccountViewModel(), onConfirm = {}, onDismiss = {})
        }
    }

    @Test
    fun picker() {
        val lists =
            listOf(
                PeopleList("old", "Old friends from the 2023 conference", null, null, publicMembers = setOf(user(13), user(14))),
                PeopleList("bitcoin", "Bitcoin devs", null, null, privateMembers = (0..11).map { user(it) }.toSet()),
                PeopleList("art", "Artists", null, null),
            )
        render("09-picker", heightDp = 760) {
            ListPickerContent(9, dormant, lists, keepFollowing = false, addPrivately = true, onChoose = {}, onKeepFollowing = {}, onAddPrivately = {})
        }
        render("09-picker", dark = true, heightDp = 760) {
            ListPickerContent(9, dormant, lists, keepFollowing = false, addPrivately = true, onChoose = {}, onKeepFollowing = {}, onAddPrivately = {})
        }
        // On a wide window the picker is a centered dialog over the screen, not a sheet.
        render("13-picker-desktop", widthDp = 1100, heightDp = 900) {
            Screen(results())
            AdaptiveModal(onDismissRequest = {}) {
                ListPickerContent(9, dormant, lists, keepFollowing = false, addPrivately = true, onChoose = {}, onKeepFollowing = {}, onAddPrivately = {})
            }
        }
    }
}
