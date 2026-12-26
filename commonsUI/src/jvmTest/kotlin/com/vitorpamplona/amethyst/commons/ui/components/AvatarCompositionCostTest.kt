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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.vitorpamplona.amethyst.commons.robohash.CachedRobohash
import java.lang.management.ManagementFactory
import kotlin.test.Test
import com.sun.management.ThreadMXBean as SunThreadMXBean

/**
 * Not an assertion: measures what a feed's avatars cost to compose and draw through
 * [RobohashFallbackAsyncImage] (AsyncImage) against the SubcomposeAsyncImage it replaced, for the
 * record. Each avatar's picture fails to load (a missing file), so both draw their robohash.
 */
class AvatarCompositionCostTest {
    @Composable
    private fun OldAvatar(
        robot: String,
        model: String,
    ) {
        val fallbackPainter = rememberVectorPainter(image = CachedRobohash.get(robot, true))
        SubcomposeAsyncImage(
            model = model,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            contentScale = ContentScale.Crop,
        ) {
            val state by painter.state.collectAsState()
            when (state) {
                is AsyncImagePainter.State.Success -> {
                    SubcomposeAsyncImageContent()
                }

                is AsyncImagePainter.State.Loading, is AsyncImagePainter.State.Error -> {
                    Image(painter = fallbackPainter, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }

                else -> {}
            }
        }
    }

    private fun robot(i: Int) = "%064x".format(i)

    private fun model(i: Int) = "file:///nonexistent/avatar-$i.png"

    /** Mount, then FRAMES more frames while the loads settle, then dispose: nanoseconds. */
    private fun run(old: Boolean): Long {
        val start = System.nanoTime()
        val scene =
            ImageComposeScene(400, 4000, Density(1f)) {
                Column {
                    for (i in 0 until AVATARS) {
                        if (old) {
                            OldAvatar(robot(i), model(i))
                        } else {
                            RobohashFallbackAsyncImage(
                                robot = robot(i),
                                model = model(i),
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                loadProfilePicture = true,
                                loadRobohash = true,
                            )
                        }
                    }
                }
            }
        try {
            repeat(FRAMES) { scene.render(it * 16_000_000L) }
        } finally {
            scene.close()
        }
        return System.nanoTime() - start
    }

    @Test
    fun avatarCost() {
        repeat(WARMUP) {
            run(old = true)
            run(old = false)
        }
        val old = LongArray(RUNS) { 0 }
        val new = LongArray(RUNS) { 0 }
        repeat(RUNS) {
            old[it] = run(old = true)
            new[it] = run(old = false)
        }
        old.sort()
        new.sort()
        val a0 = allocated()
        run(old = true)
        val a1 = allocated()
        run(old = false)
        val a2 = allocated()
        println("Avatars allocated on the UI thread: SubcomposeAsyncImage ${(a1 - a0) / 1024} KiB, AsyncImage ${(a2 - a1) / 1024} KiB")
        println("Avatars ($AVATARS, $FRAMES frames): SubcomposeAsyncImage median ${old[RUNS / 2] / 1000} us, AsyncImage median ${new[RUNS / 2] / 1000} us")
    }

    companion object {
        private val threads = ManagementFactory.getThreadMXBean() as SunThreadMXBean

        fun allocated() = threads.currentThreadAllocatedBytes

        const val AVATARS = 60
        const val FRAMES = 5
        const val WARMUP = 15
        const val RUNS = 21
    }
}
