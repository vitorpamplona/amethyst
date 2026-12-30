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
package com.vitorpamplona.amethyst.desktop.ui.marmot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.marmot.invitations.MarmotInvitationFailure
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.MarmotInvitationButtons
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.MarmotInvitationCardContent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.MarmotInvitationComposerContent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.MarmotInvitationsHeader
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the pending-invitation pieces of the Marmot group list and chat headlessly: the list
 * section, the composer stand-in (with a failure note) and the decline confirmations, with and
 * without linked devices. Checks that each draws; set MARMOT_INVITATIONS_RENDER_DIR to also write
 * the PNGs for a human to look at.
 */
class MarmotInvitationsRenderTest {
    private fun render(
        name: String,
        dark: Boolean = false,
        widthDp: Int = 420,
        heightDp: Int = 520,
        content: @Composable () -> Unit,
    ): BufferedImage {
        val density = 2f
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        return try {
            scene.render(0)
            val image = scene.render(500_000_000L)
            System.getenv("MARMOT_INVITATIONS_RENDER_DIR")?.let { dir ->
                File(dir, "$name${if (dark) "-dark" else ""}.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            image.toComposeImageBitmap().toAwtImage()
        } finally {
            scene.close()
        }
    }

    private fun BufferedImage.distinctColours(): Int {
        val seen = mutableSetOf<Int>()
        for (x in 0 until width step 3) {
            for (y in 0 until height step 3) seen += getRGB(x, y)
        }
        return seen.size
    }

    private fun assertDraws(
        name: String,
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        val image = render(name, dark, content = content)
        assertTrue(image.distinctColours() > 20, "$name drew ${image.distinctColours()} colours")
    }

    @Composable
    private fun section() {
        Column {
            MarmotInvitationsHeader()
            MarmotInvitationCardContent("Book club", "Carol invited you to this group.", true, false, {}, {}, {})
            HorizontalDivider()
            MarmotInvitationCardContent("Weekend hike", "You were invited to this group.", false, false, {}, {}, {})
            HorizontalDivider()
        }
    }

    @Test
    fun theListSectionDraws() {
        assertDraws("invitations-section") { section() }
        assertDraws("invitations-section", dark = true) { section() }
    }

    @Test
    fun theComposerStandInDraws() =
        assertDraws("invitation-composer") {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))
                MarmotInvitationComposerContent("Carol invited you to this group.", true, false, MarmotInvitationFailure.ACCEPT, {}, {}, {})
            }
        }

    @Test
    fun theDeclineConfirmationsDraw() {
        assertDraws("invitation-decline") { MarmotInvitationButtons(true, false, {}, {}, startConfirming = true) }
        assertDraws("invitation-decline-all-devices") { MarmotInvitationButtons(true, true, {}, {}, startConfirming = true) }
    }
}
