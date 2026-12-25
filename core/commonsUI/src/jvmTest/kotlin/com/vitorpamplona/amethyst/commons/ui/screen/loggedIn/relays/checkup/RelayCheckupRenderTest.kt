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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.RoleCountAdvice
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableMap
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Renders the Relay Checkup screens (A1, A2, B, C) with [RelayCheckupSamples] at phone and wide
 * widths, light and dark, to `core/commonsUI/build/relay-checkup/`, and checks the sample summaries
 * follow the "aim for 3" rule.
 */
class RelayCheckupRenderTest {
    private val out = File("build/relay-checkup").apply { mkdirs() }
    private val wide = ScreenLayoutSpec(NavigationStyle.PERMANENT_DRAWER, hasRoomForNotificationPanel = true)

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        layout: ScreenLayoutSpec,
        dark: Boolean,
        content: @Composable () -> Unit,
    ) {
        val density = 1.5f
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                CompositionLocalProvider(LocalScreenLayout provides layout) {
                    AmethystPreviewTheme(dark = dark) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            content()
                        }
                    }
                }
            }
        try {
            var image = scene.render(0)
            repeat(5) { image = scene.render(it * 16_000_000L) }
            val file = File(out, name + (if (dark) "-dark" else "-light") + ".png")
            file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            assertTrue(file.length() > 5_000, "nothing rendered to $file")
        } finally {
            scene.close()
        }
    }

    private fun checkup(
        name: String,
        state: RelayCheckupState,
        widthDp: Int,
        heightDp: Int,
        layout: ScreenLayoutSpec,
    ) {
        listOf(false, true).forEach { dark ->
            render(name, widthDp, heightDp, layout, dark) {
                RelayCheckupScaffold(state, isMetered = false, actions = RelayCheckupActions.None, nav = EmptyNav(), iconOf = { null })
            }
        }
    }

    @Test
    fun phoneScreens() {
        checkup("a1-phone-problems", RelayCheckupSamples.doneWithProblems(), 412, 3000, ScreenLayoutSpec.Phone)
        checkup("a1-phone-all-good", RelayCheckupSamples.doneAllGood(), 412, 1400, ScreenLayoutSpec.Phone)
        checkup("a1-phone-idle", RelayCheckupSamples.idle(), 412, 900, ScreenLayoutSpec.Phone)
        checkup("a1-phone-failure", RelayCheckupSamples.failure(), 412, 900, ScreenLayoutSpec.Phone)
        checkup("b-phone-running", RelayCheckupSamples.running(), 412, 1500, ScreenLayoutSpec.Phone)
        checkup("a1-phone-delivery", RelayCheckupSamples.doneWithDeliveryProblems(), 412, 3400, ScreenLayoutSpec.Phone)
    }

    @Test
    fun oneListScreens() {
        // The DM list checked on its own an hour after the rest: each card says when.
        val done = RelayCheckupSamples.doneWithProblems()
        val at = done.finishedAt ?: TimeUtils.now()
        val mixed =
            done.copy(
                scope = persistentSetOf(RelayRole.DM_INBOX),
                roleCheckedAt = RelayRole.CHECKUP_ORDER.associateWith { if (it == RelayRole.DM_INBOX) at else at - 3_600 }.toImmutableMap(),
            )
        checkup("a1-phone-one-list", mixed, 412, 3000, ScreenLayoutSpec.Phone)
        checkup("b-phone-running-one-list", RelayCheckupSamples.running().copy(scope = persistentSetOf(RelayRole.DM_INBOX)), 412, 1200, ScreenLayoutSpec.Phone)
        checkup("a2-wide-one-list", mixed, 1280, 1400, wide)
    }

    @Test
    fun wideScreens() {
        checkup("a2-wide-problems", RelayCheckupSamples.doneWithProblems(), 1280, 1400, wide)
        checkup("a2-wide-all-good", RelayCheckupSamples.doneAllGood(), 1280, 900, wide)
        checkup("b-wide-running", RelayCheckupSamples.running(), 1280, 1100, wide)
        checkup("a2-medium-problems", RelayCheckupSamples.doneWithProblems(), 760, 2200, ScreenLayoutSpec(NavigationStyle.NAV_RAIL, false))
    }

    @Test
    fun reportScreens() {
        val state = RelayCheckupSamples.doneWithProblems()
        listOf("relay.example.net", "relay.bitcoiner.social", "nostr.wine", "auth.nostr1.com", "relay.nostr.band", "not.checked.example").forEach { host ->
            val relay = NormalizedRelayUrl("wss://$host/")
            listOf(false, true).forEach { dark ->
                render("c-report-$host", 412, 1500, ScreenLayoutSpec.Phone, dark) {
                    RelayCheckupReportScaffold(relay, state.relays[relay], RelayCheckupActions.None, EmptyNav(), iconOf = { null })
                }
            }
        }
    }

    @Test
    fun deliveryReportScreens() {
        val state = RelayCheckupSamples.doneWithDeliveryProblems()
        listOf("nos.lol", "wot.example.com", "blackhole.example.com", "dm.nodelete.example.com", "dm.anylogin.example.com", "public.example.com", "index-partial.example.com", "proxy.example.com").forEach { host ->
            val relay = NormalizedRelayUrl("wss://$host/")
            listOf(false, true).forEach { dark ->
                render("c-report-$host", 412, 1500, ScreenLayoutSpec.Phone, dark) {
                    RelayCheckupReportScaffold(relay, state.relays[relay], RelayCheckupActions.None, EmptyNav(), iconOf = { null })
                }
            }
        }
    }

    @Test
    fun samplesFollowTheAimForThreeRule() {
        val roles = RelayCheckupSamples.doneWithProblems().roles.associateBy { it.role }
        // 4 relays, 3 healthy: a soft note only.
        assertEquals(RoleCountAdvice.MORE_THAN_IDEAL, roles.getValue(RelayRole.OUTBOX).advice)
        // 3 relays, one leaky: replace it, the list is already at 3.
        assertEquals(RoleCountAdvice.OK, roles.getValue(RelayRole.DM_INBOX).advice)
        assertEquals(0, roles.getValue(RelayRole.DM_INBOX).toAdd)
        // No count advice for broadcast, and no relays there.
        assertEquals(RoleCountAdvice.OK, roles.getValue(RelayRole.BROADCAST).advice)

        val good = RelayCheckupSamples.doneAllGood()
        assertEquals(0, good.problemCount)
        assertTrue(good.relays.values.all { it.worst == RelayVerdict.GOOD })
        assertEquals(CheckStatus.GOOD, good.overallStatus())
        assertEquals(CheckStatus.BAD, RelayCheckupSamples.doneWithProblems().overallStatus())
    }
}
