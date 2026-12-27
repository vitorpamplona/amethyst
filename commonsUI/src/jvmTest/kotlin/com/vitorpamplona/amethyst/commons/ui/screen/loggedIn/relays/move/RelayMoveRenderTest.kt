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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.move

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.move.MoveFailure
import com.vitorpamplona.amethyst.commons.relays.move.MovePlan
import com.vitorpamplona.amethyst.commons.relays.move.MoveSourceProgress
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the Move wizard's steps (E1 plan + preflight, E2 copying, E3 verify + switch) from
 * made-up states. The plan step draws on a phone and a wide window, light and dark; each other
 * step draws once, the variants spread across them. Checks that each draws; set
 * RELAY_MOVE_RENDER_DIR to also write the PNGs for a human to look at.
 */
class RelayMoveRenderTest {
    private fun url(s: String): NormalizedRelayUrl = RelayUrlNormalizer.normalize(s)

    private val from = url("wss://relay.bitcoiner.social/")
    private val to = url("wss://nostr.wine/")
    private val plan = MovePlan(from, to, persistentSetOf(RelayRole.OUTBOX))

    private val goodPreflight =
        RelayResult(
            relay = to,
            roles = persistentSetOf(RelayRole.OUTBOX),
            phase = RelayCheckPhase.DONE,
            common =
                persistentListOf(
                    RelayCheck.Connects(RelayReach.CONNECTED, 120, 300, CheckStatus.GOOD),
                    RelayCheck.Info(Nip11RelayInformation(name = "nostr.wine"), null, paid = true, authRequired = false, paymentsUrl = "https://nostr.wine/join", status = CheckStatus.GOOD),
                    RelayCheck.Write(false, WriteOutcome.ACCEPTED, null, 80, false, CheckStatus.GOOD),
                ),
            // What the destination holds of the user's posts before the copy: the estimate and the chip count.
            perRole =
                persistentMapOf(
                    RelayRole.OUTBOX to
                        RelayRoleResult(
                            RelayRole.OUTBOX,
                            RelayVerdict.MISSING_DATA,
                            persistentListOf(RelayCheck.Holds(31, 1210, false, 1_600_000_000, CheckStatus.WARN)),
                        ),
                ),
        )

    private val refusedPreflight =
        goodPreflight.copy(
            common =
                persistentListOf(
                    RelayCheck.Connects(RelayReach.CONNECTED, 120, 300, CheckStatus.GOOD),
                    RelayCheck.Info(Nip11RelayInformation(name = "nostr.wine"), null, paid = true, authRequired = false, paymentsUrl = "https://nostr.wine/join", status = CheckStatus.WARN),
                    RelayCheck.Write(false, WriteOutcome.PAYMENT_REQUIRED, "restricted: not an active subscriber", 80, false, CheckStatus.BAD),
                ),
        )

    private val sources =
        listOf(
            MoveSourceProgress(url("wss://nostr.mom/"), CheckStatus.RUNNING, 12, 1_741_000_000, pages = 6, found = 70),
            MoveSourceProgress(url("wss://nos.lol/"), CheckStatus.GOOD, 604, null, found = 640, negentropy = true),
            MoveSourceProgress(from, CheckStatus.GOOD, 188, null, pages = 4, found = 300),
            MoveSourceProgress(url("wss://relay.damus.io/"), CheckStatus.BAD, 0, null),
        ) + List(20) { MoveSourceProgress(url("wss://relay$it.example.com/"), CheckStatus.NOT_TESTED, 0, null) }

    private val preflight = RelayMoveState(step = MoveStep.PREFLIGHT, plan = plan, preflight = goodPreflight, sources = sources.toImmutableList())

    private val copying =
        RelayMoveState(
            step = MoveStep.COPYING,
            plan = plan,
            preflight = goodPreflight,
            copied = 831,
            alreadyThere = 31,
            total = 1210,
            negentropy = true,
            negentropyWith = url("wss://nos.lol/"),
            sources = sources.toImmutableList(),
        )

    private fun verifyResult(found: Int) =
        RelayResult(
            relay = to,
            roles = persistentSetOf(RelayRole.OUTBOX),
            phase = RelayCheckPhase.DONE,
            perRole =
                persistentMapOf(
                    RelayRole.OUTBOX to
                        RelayRoleResult(
                            RelayRole.OUTBOX,
                            if (found == 1210) RelayVerdict.GOOD else RelayVerdict.MISSING_DATA,
                            persistentListOf(RelayCheck.Holds(found, 1210, true, 1_600_000_000, CheckStatus.GOOD)),
                        ),
                ),
        )

    private val switch = copying.copy(step = MoveStep.SWITCH, copied = 1179, verify = verifyResult(1210), negentropy = false, negentropyWith = null)

    private val switchMissing = switch.copy(verify = verifyResult(1190), refused = 3)

    private fun render(
        name: String,
        state: RelayMoveState,
        dark: Boolean,
        wide: Boolean,
        pendingFrom: NormalizedRelayUrl? = null,
        removeOld: Boolean = true,
    ): BufferedImage {
        val widthDp = if (wide) 1100 else 400
        val heightDp = if (wide) 800 else 860
        val density = 2f
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        RelayMoveContent(
                            state = state,
                            removeOld = removeOld,
                            switching = false,
                            indexerCount = 4,
                            actions = RelayMoveActions(),
                            relayIcon = { FakeIcon(it) },
                            pendingFrom = pendingFrom,
                            destinationPicker = { Text("[relay url field]") },
                        )
                    }
                }
            }
        return try {
            var image = scene.render(0)
            repeat(2) { i ->
                Thread.sleep(150)
                image = scene.render((i + 1) * 100_000_000L)
            }
            val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("RELAY_MOVE_RENDER_DIR")?.let { dir ->
                File(dir).mkdirs()
                File(dir, "$name-${if (wide) "wide" else "phone"}${if (dark) "-dark" else ""}.png").writeBytes(png)
            }
            ImageIO.read(ByteArrayInputStream(png))
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun FakeIcon(relay: NormalizedRelayUrl) {
        val palette = listOf(Color(0xFF7C4DFF), Color(0xFFF57C00), Color(0xFF00897B), Color(0xFF2E7D32))
        Box(Modifier.fillMaxSize().background(palette[(relay.url.hashCode() and 0x7fffffff) % palette.size]), contentAlignment = Alignment.Center) {
            Text(relay.displayName(), color = Color.White)
        }
    }

    private fun NormalizedRelayUrl.displayName() =
        url
            .removePrefix("wss://")
            .take(1)
            .uppercase()

    private fun BufferedImage.distinctColours(): Int {
        val seen = mutableSetOf<Int>()
        for (x in 0 until width step 3) {
            for (y in 0 until height step 3) seen += getRGB(x, y)
        }
        return seen.size
    }

    private fun assertDraws(
        name: String,
        state: RelayMoveState,
        pendingFrom: NormalizedRelayUrl? = null,
        removeOld: Boolean = true,
        dark: Boolean = false,
        wide: Boolean = false,
    ) {
        val image = render(name, state, dark, wide, pendingFrom, removeOld)
        assertTrue(image.distinctColours() > 20, "$name drew ${image.distinctColours()} colours")
    }

    private fun assertDrawsEverywhere(
        name: String,
        state: RelayMoveState,
        pendingFrom: NormalizedRelayUrl? = null,
    ) {
        for (dark in listOf(false, true)) {
            for (wide in listOf(false, true)) assertDraws(name, state, pendingFrom, dark = dark, wide = wide)
        }
    }

    @Test
    fun planWithoutDestinationRenders() = assertDrawsEverywhere("e0-plan", RelayMoveState(), pendingFrom = from)

    @Test
    fun preflightRenders() = assertDraws("e1-preflight", preflight, wide = true)

    @Test
    fun preflightRunningRenders() = assertDraws("e1-preflight-running", preflight.copy(preflight = null, checking = true), dark = true)

    @Test
    fun preflightMidwayRenders() =
        assertDraws(
            "e1-preflight-midway",
            preflight.copy(
                preflight = goodPreflight.copy(phase = RelayCheckPhase.READING_ANONYMOUSLY, perRole = persistentMapOf()),
                checking = true,
            ),
        )

    @Test
    fun refusedPreflightRenders() = assertDraws("e1-preflight-refused", preflight.copy(preflight = refusedPreflight, failure = MoveFailure.DESTINATION_REFUSES_WRITES), dark = true, wide = true)

    @Test
    fun copyingRenders() = assertDraws("e2-copying", copying, wide = true)

    @Test
    fun pausedRenders() = assertDraws("e2-paused", copying.copy(paused = true, negentropyWith = null), dark = true)

    @Test
    fun verifyingRenders() = assertDraws("e3-verifying", switch.copy(step = MoveStep.VERIFYING, verify = null))

    @Test
    fun switchRenders() = assertDraws("e3-switch", switch, dark = true, wide = true)

    @Test
    fun switchKeepingOldRenders() = assertDraws("e3-switch-keep", switch, removeOld = false)

    @Test
    fun switchWithMissingRenders() = assertDraws("e3-switch-missing", switchMissing, wide = true)

    @Test
    fun switchAfterAnUnfinishedCopyRenders() = assertDraws("e3-switch-unfinished", switch.copy(isDestinationBehind = true, unfinishedSources = 2, verify = null), wide = true)

    @Test
    fun fillOnlyDoneRenders() = assertDraws("e3-fill-done", switch.copy(step = MoveStep.DONE, plan = plan.copy(from = null)))
}
