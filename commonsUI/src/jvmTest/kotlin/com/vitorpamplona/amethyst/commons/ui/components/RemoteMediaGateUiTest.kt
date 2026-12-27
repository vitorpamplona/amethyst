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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.audio.WaveformData
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.preview.UrlInfoItem
import com.vitorpamplona.amethyst.commons.richtext.BaseMediaContent
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlContent
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlVideo
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.note.platform.NotePlatform
import com.vitorpamplona.amethyst.commons.ui.note.platform.RenderAudioWithWaveform
import com.vitorpamplona.amethyst.commons.ui.note.platform.ZoomableContentView
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.HoldMessageRequestMedia
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.LocalChatIsMessageRequest
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Where remote media is held (a message request), the platform's media views, which fetch as soon
 * as they are drawn, are not drawn until the item is tapped or the chat becomes known.
 */
class RemoteMediaGateUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val image = MediaUrlImage("https://stranger.example/a.jpg")
    private val sibling = MediaUrlImage("https://stranger.example/b.jpg")
    private val video = MediaUrlVideo("https://stranger.example/a.mp4")

    /** What the platform was asked to draw, the images its viewer would page through, and the gate it saw. */
    private val drawn = mutableSetOf<String>()
    private val pages = mutableSetOf<Int>()
    private val gates = mutableSetOf<RemoteMediaGate>()

    private val platform =
        object : NotePlatform {
            @Composable
            override fun ZoomableContentView(
                content: BaseMediaContent,
                images: ImmutableList<BaseMediaContent>,
                roundedCorner: Boolean,
                contentScale: ContentScale,
                accountViewModel: AccountViewModel,
            ) {
                drawn += (content as MediaUrlContent).url
                pages += images.size
                gates += LocalRemoteMediaGate.current
                Text("media")
            }

            @Composable
            override fun RenderAudioWithWaveform(
                mediaUrl: String,
                title: String?,
                mimeType: String?,
                waveform: WaveformData?,
                note: Note,
                accountViewModel: AccountViewModel,
                nav: INav,
            ) {
                drawn += mediaUrl
                Text("audio")
            }
        }

    private var gate by mutableStateOf(RemoteMediaGate.HELD)

    private fun show(content: @Composable (AccountViewModel) -> Unit) {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                CompositionLocalProvider(LocalNotePlatform provides platform, LocalRemoteMediaGate provides gate) {
                    content(mockAccountViewModel())
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tapToLoad() {
        compose.onNodeWithContentDescription("Download").performClick()
        compose.waitForIdle()
    }

    @Composable
    private fun Image(accountViewModel: AccountViewModel) =
        ZoomableContentView(
            content = image,
            images = persistentListOf(image, sibling),
            roundedCorner = true,
            contentScale = ContentScale.FillWidth,
            accountViewModel = accountViewModel,
        )

    @Test
    fun aHeldImageLoadsAloneOnATap() {
        show { Image(it) }
        assertEquals(emptySet<String>(), drawn)

        tapToLoad()
        assertEquals(setOf(image.url), drawn)
        assertEquals(setOf(1), pages, "swiping the viewer would load the images nobody tapped")
        assertEquals(setOf(RemoteMediaGate.TAPPED), gates, "one tap is enough, whatever the media settings say")
    }

    @Test
    fun aHeldVideoWaitsForATap() {
        show { ZoomableContentView(content = video, roundedCorner = true, contentScale = ContentScale.FillWidth, accountViewModel = it) }
        assertEquals(emptySet<String>(), drawn)

        tapToLoad()
        assertEquals(setOf(video.url), drawn)
    }

    @Test
    fun aHeldVoiceMessageWaitsForATap() {
        val url = "https://stranger.example/a.m4a"
        val note = Note("1".repeat(64))
        val nav = mockk<INav>(relaxed = true)
        show { RenderAudioWithWaveform(mediaUrl = url, title = null, mimeType = "audio/mp4", waveform = null, note = note, accountViewModel = it, nav = nav) }
        assertEquals(emptySet<String>(), drawn)

        tapToLoad()
        assertEquals(setOf(url), drawn)
    }

    @Test
    fun becomingKnownLoadsItWithoutATap() {
        show { Image(it) }
        assertEquals(emptySet<String>(), drawn)

        gate = RemoteMediaGate.OPEN
        compose.waitForIdle()
        assertEquals(setOf(image.url), drawn)
        assertEquals(setOf(2), pages)
        assertEquals(setOf(RemoteMediaGate.OPEN), gates)
    }

    /** The preview is cached, so an open gate would draw its image at once, with no network. */
    @Test
    fun aHeldLinkShowsItsPreviewOnlyOnATap() {
        val url = "https://stranger.example/extensionless-${hashCode()}"
        UrlCachedPreviewer.cache.put(url, UrlPreviewState.Loaded(UrlInfoItem(url = url, mimeType = "image/jpeg")))
        show { LoadUrlPreview(url = url, urlText = url, accountViewModel = it) }
        assertEquals(emptySet<String>(), drawn)

        tapToLoad()
        assertEquals(setOf(url), drawn)
    }

    @Test
    fun aRequestHoldsTheStrangersMessagesAndNotMine() {
        val seen = mutableMapOf<String, RemoteMediaGate>()
        show { accountViewModel ->
            val me = accountViewModel.account.signer.pubKey
            CompositionLocalProvider(LocalChatIsMessageRequest provides true) {
                HoldMessageRequestMedia(messageFrom("b".repeat(64)), accountViewModel) { seen["stranger"] = LocalRemoteMediaGate.current }
                HoldMessageRequestMedia(messageFrom(me), accountViewModel) { seen["me"] = LocalRemoteMediaGate.current }
            }
        }
        assertEquals(mapOf("stranger" to RemoteMediaGate.HELD, "me" to RemoteMediaGate.OPEN), seen.toMap())
    }

    private fun messageFrom(author: HexKey): Note {
        val event = ChatMessageEvent("2".repeat(64), author, 1_000, emptyArray(), "hi", "0".repeat(128))
        val user = mockk<User>(relaxed = true).also { every { it.pubkeyHex } returns author }
        return Note(event.id).also { it.loadEvent(event, user, emptyList()) }
    }
}
