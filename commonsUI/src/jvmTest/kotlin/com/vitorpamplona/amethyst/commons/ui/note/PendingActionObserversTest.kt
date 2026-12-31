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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.model.PendingActions
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PendingActionObserversTest {
    private val like = PendingActions.Key.React("a".repeat(64))
    private val otherLike = PendingActions.Key.React("b".repeat(64))

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    /** A signer answers off the UI thread, so the button must follow writes from any thread. */
    @Test
    fun theButtonFollowsATapAndItsFailure() {
        var shown: Any? = "not composed"
        lateinit var avm: AccountViewModel
        val scene =
            ImageComposeScene(10, 10, Density(1f)) {
                avm = mockAccountViewModel()
                shown = observePendingAction(like, avm).value?.target
            }
        try {
            scene.render().close()
            assertEquals(null, shown)

            avm.pendingActions.begin(otherLike, "+")
            val entry = avm.pendingActions.begin(like, "+")!!
            repeat(3) { scene.render(it * 16_000_000L).close() }
            assertEquals("+", shown)

            thread { avm.pendingActions.failed(like, entry) }.join()
            repeat(3) { scene.render((3 + it) * 16_000_000L).close() }
            assertEquals(null, shown)
        } finally {
            avm.pendingActions.entryNow(otherLike)?.let { avm.pendingActions.failed(otherLike, it) }
            scene.close()
        }
    }
}
