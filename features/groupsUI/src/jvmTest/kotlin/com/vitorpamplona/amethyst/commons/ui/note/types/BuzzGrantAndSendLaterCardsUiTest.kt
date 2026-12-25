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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import com.vitorpamplona.amethyst.commons.buzz.ui.BuzzUiFeature
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeatures
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.EventFactory
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.rules.ExternalResource
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Buzz's grants and send-later kinds as feed rows, drawn with [BuzzUiFeature] installed; also drawn
 * into `features/groupsUI/build/buzz-cards/<case>.png`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BuzzGrantAndSendLaterCardsUiTest {
    /** Around the Compose rule: the rows still use Main while it takes them down. */
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val owner = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val member = "7fa56f5d6962ab1e3cd424e758c3002b8665f7b0d8dcee9fe9e288d7751ac194"
    private val sendId = "0123456789abcdef0123456789abcdef"

    private fun note(
        seed: Int,
        kind: Int,
        content: String,
        vararg tags: Array<String>,
    ): Note {
        val id = seed.toString().padStart(64, 'e')
        val event = EventFactory.create<Event>(id, owner, 1_790_900_000, kind, arrayOf(*tags), content, "0".repeat(128))
        val note = LocalCache.getOrCreateNote(id)
        LocalCache.justConsume(event, null, wasVerified = true)
        assertNotNull(note.event, "the cache refused kind $kind")
        return note
    }

    private fun show(
        name: String,
        vararg notes: Note,
    ) {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Surface {
                    Column {
                        notes.forEach { NoteCompose(baseNote = it, quotesLeft = 1, accountViewModel = mockAccountViewModel(), nav = nav) }
                    }
                }
            }
        }
        compose.waitForIdle()
        val out = File("build/buzz-cards").apply { if (!isDirectory && !mkdirs()) error("could not create $this") }
        ImageIO.write(
            compose
                .onRoot()
                .captureToImage()
                .toAwtImage(),
            "png",
            File(out, "$name.png"),
        )
    }

    private fun assertShown(
        text: String,
        times: Int = 1,
    ) = assertEquals(times, compose.onAllNodesWithText(text).fetchSemanticsNodes().size, text)

    @Test
    fun grantsSayWhatWasGivenAndWhatWasRevoked() {
        val group = arrayOf("a", "39000:$owner:design-team")
        show(
            "grants",
            note(1, 9034, "", arrayOf("p", member), arrayOf("grant", "maintainer", "true")),
            note(2, 9034, "", arrayOf("p", member), arrayOf("grant", "maintainer", "false")),
            note(3, 30181, "", arrayOf("d", "$member:admin:design-team"), arrayOf("p", member), arrayOf("role", "admin"), group, arrayOf("state", "active")),
            note(4, 30181, "", arrayOf("d", "$member:use:design-team"), arrayOf("p", member), arrayOf("role", "use"), group, arrayOf("state", "retired")),
        )

        assertShown("Change member role", 2)
        assertShown("Maintainer", 2)
        assertShown("Agent Role Grant", 2)
        assertShown("Admin")
        assertShown("Use")
        assertShown("Revoked", 2)
    }

    @Test
    fun aScheduledMessageShowsItsTextAndHowItEnded() {
        val message = EventFactory.create<Event>("f".repeat(64), owner, 1_790_990_000, 9, arrayOf(arrayOf("h", "design")), "See you at nine", "0".repeat(128))
        show(
            "send-later",
            note(5, 30360, message.toJson(), arrayOf("d", sendId), arrayOf("not_before", "1790990000"), arrayOf("generation", "1")),
            note(6, 30360, "", arrayOf("d", "a$sendId".take(32)), arrayOf("generation", "2")),
            note(7, 30361, "", arrayOf("d", "$owner:$sendId"), arrayOf("p", owner), arrayOf("status", "sent"), arrayOf("generation", "1")),
            note(8, 30361, "", arrayOf("d", "$owner:b$sendId"), arrayOf("p", owner), arrayOf("status", "failed"), arrayOf("reason", "not_a_member"), arrayOf("generation", "1")),
        )

        assertShown("Scheduled message", 4)
        assertShown("See you at nine")
        assertShown("Cancelled")
        assertShown("Sent")
        assertShown("Failed")
    }

    companion object {
        /** The cards are this feature's: NoteCompose finds them through the registry it fills. */
        @JvmStatic
        @BeforeClass
        fun installFeature() = AmethystUiFeatures.install(BuzzUiFeature)
    }
}
