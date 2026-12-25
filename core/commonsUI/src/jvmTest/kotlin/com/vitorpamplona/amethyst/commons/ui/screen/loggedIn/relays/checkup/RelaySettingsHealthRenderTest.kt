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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayNameAndRemoveButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relaySetupInfoBuilder
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.Font12SP
import com.vitorpamplona.amethyst.commons.ui.theme.ReactionRowHeightChatMaxWidth
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Renders the Checkup's marks in the relay settings (the dot on each relay row, the status row on
 * top) light and dark to `core/commonsUI/build/relay-checkup/`, and checks which (relay, role) pairs get
 * a mark.
 */
class RelaySettingsHealthRenderTest {
    private val out = File("build/relay-checkup").apply { mkdirs() }

    private fun url(host: String) = NormalizedRelayUrl("wss://$host/")

    private fun render(
        name: String,
        heightDp: Int,
        content: @Composable () -> Unit,
    ) {
        listOf(false, true).forEach { dark ->
            val density = 1.5f
            val scene =
                ImageComposeScene(width = (412 * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                    AmethystPreviewTheme(dark = dark) {
                        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                            content()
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
    }

    /** A relay settings row as `BasicRelaySetupInfoClickableRow` lays it out, minus the account-bound parts. */
    @Composable
    private fun row(
        host: String,
        mark: RelayHealthMark?,
    ) {
        Column {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(55.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)))
                Spacer(Modifier.width(5.dp))
                Column(Modifier.weight(1f)) {
                    RelayNameAndRemoveButton(relaySetupInfoBuilder(url(host)), {}, {}, ReactionRowHeightChatMaxWidth) {
                        mark?.let { RelayHealthMarkChip(it, onClick = {}) }
                    }
                    Text("Post 120 ms · Query 340 ms · First 210 ms", fontSize = Font12SP, color = MaterialTheme.colorScheme.placeholderText)
                }
            }
            HorizontalDivider()
        }
    }

    @Test
    fun relayRows() {
        render("settings-rows", 520) {
            Column {
                row("nos.lol", RelayHealthMark(RelayVerdict.GOOD, snoozed = false))
                row("relay.primal.net", RelayHealthMark(RelayVerdict.SLOW, snoozed = false))
                row("relay.bitcoiner.social", RelayHealthMark(RelayVerdict.MISSING_DATA, snoozed = false))
                row("relay.example.net", RelayHealthMark(RelayVerdict.OFFLINE, snoozed = false))
                row("auth.nostr1.com", RelayHealthMark(RelayVerdict.LEAKY, snoozed = false))
                row("nostr.wine", RelayHealthMark(RelayVerdict.PAID, snoozed = true))
                row("a.very.long.relay.hostname.that.does.not.fit.example.com", RelayHealthMark(RelayVerdict.NEEDS_LOGIN, snoozed = false))
                row("never.checked.example", null)
            }
        }
    }

    @Test
    fun statusRows() {
        render("settings-status-row", 300) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RelayCheckupStatusRow(RelayCheckupSamples.idle()) {}
                RelayCheckupStatusRow(RelayCheckupSamples.running()) {}
                RelayCheckupStatusRow(RelayCheckupSamples.doneWithProblems()) {}
                RelayCheckupStatusRow(RelayCheckupSamples.doneAllGood()) {}
            }
        }
    }

    @Test
    fun marksComeOnlyFromFinishedChecks() {
        val done = RelayCheckupSamples.doneWithProblems()
        // The snoozed sample problem keeps its verdict but greys out.
        val kept = done.healthMarkOf(url("nostr.wine"), RelayRole.INBOX)
        assertEquals(RelayHealthMark(RelayVerdict.PAID, snoozed = true), kept)
        assertTrue(kept!!.isProblem.not())
        // A role the relay was not checked in, and a relay never checked, show nothing.
        assertNull(done.healthMarkOf(url("nostr.wine"), RelayRole.SEARCH))
        assertNull(done.healthMarkOf(url("never.checked.example"), RelayRole.OUTBOX))
        assertNull(RelayCheckupState().healthMarkOf(url("nos.lol"), RelayRole.OUTBOX))
        // Every mark of a finished report matches the report's own verdict.
        done.relays.values.forEach { r ->
            r.perRole.values.forEach { rr ->
                val mark = done.healthMarkOf(r.relay, rr.role)
                if (rr.verdict == RelayVerdict.NOT_TESTED) assertNull(mark) else assertEquals(rr.verdict, mark?.verdict)
            }
        }
        // A relay being checked right now has no mark until its check finishes.
        val running = RelayCheckupSamples.running()
        running.relays.values.filter { it.phase != RelayCheckPhase.DONE }.forEach { r ->
            r.roles.forEach { assertNull(running.healthMarkOf(r.relay, it)) }
        }
    }
}
