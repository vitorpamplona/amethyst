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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send

import androidx.compose.ui.ImageComposeScene
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * ChatroomView calls [ChatNewMessageViewModel.init] from its composable body, so on every
 * recomposition. A chat opened for the first time recomposes while its relays and profiles load,
 * which used to swap in a fresh upload state and drop the image the user had just picked: the media
 * studio never showed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatNewMessageViewModelInitTest {
    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun recompositionKeepsThePickedMedia() {
        var mock: AccountViewModel? = null
        val scene = ImageComposeScene(width = 10, height = 10) { mock = mockAccountViewModel() }
        scene.render().close()
        scene.close()
        val accountViewModel = assertNotNull(mock)

        val model = ChatNewMessageViewModel()
        model.init(accountViewModel)

        val uploadState = assertNotNull(model.uploadState)
        model.pickedMedia(persistentListOf(SelectedMedia(StringMediaUri("/tmp/first.jpg"), "image/jpeg")))
        val picked = assertNotNull(uploadState.multiOrchestrator)

        // The next recomposition of ChatroomView.
        model.init(accountViewModel)

        assertSame(uploadState, model.uploadState)
        assertSame(picked, model.uploadState?.multiOrchestrator)
    }
}
