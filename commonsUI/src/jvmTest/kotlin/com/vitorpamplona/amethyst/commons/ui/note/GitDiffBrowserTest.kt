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

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The changes screen's list, every line an item: a file's header stays on top while its rows
 * scroll by, and marking a file viewed folds it and moves to the next. Density 1, so dp == px.
 */
class GitDiffBrowserTest {
    private var scene: ImageComposeScene? = null

    @AfterTest
    fun close() {
        scene?.close()
    }

    private fun patchOf(files: Int): String =
        buildString {
            repeat(files) { f ->
                append("diff --git a/f$f.kt b/f$f.kt\n--- a/f$f.kt\n+++ b/f$f.kt\n@@ -1,40 +1,40 @@\n")
                repeat(40) { l -> append(if (l % 10 == 3) "-old $l\n+new $l\n" else " line $l\n") }
            }
        }

    // A header has an opaque background; an unchanged line is drawn on nothing, a changed one on a tint.
    private fun headerOnTop(image: Image): Boolean {
        val bitmap = Bitmap.makeFromImage(image)
        return (2 until 30).all { y -> (bitmap.getColor(2, y) ushr 24) == 0xFF }
    }

    @Test
    fun theFileHeaderSticksWhileItsRowsScrollBy() {
        val state = GitDiffBrowserState(UnifiedDiffParser.parse(patchOf(3)), "sticks", "c")
        val list = LazyListState(firstVisibleItemIndex = 10)
        val s = ImageComposeScene(width = 500, height = 400, density = Density(1f)) { LazyColumn(state = list) { gitDiffBrowserItems(state, wide = false) } }
        scene = s
        assertTrue(headerOnTop(s.render()), "the first file's header is drawn over its rows")
    }

    @Test
    fun markingAFileViewedMovesOnAndTheNextHeaderSticks() {
        val state = GitDiffBrowserState(UnifiedDiffParser.parse(patchOf(3)), "viewed", "c")
        val list = LazyListState()
        val s =
            ImageComposeScene(width = 500, height = 400, density = Density(1f)) {
                val scope = rememberCoroutineScope()
                LazyColumn(state = list) {
                    gitDiffBrowserItems(state, wide = false, onViewed = { v ->
                        state.nextUnviewed(v)?.let { next -> scope.launch { list.scrollToItem(state.indexOf(next, 0, false)) } }
                    })
                }
            }
        scene = s
        s.render()
        // "Viewed", at the end of the first file's header.
        s.sendPointerEvent(PointerEventType.Move, Offset(460f, 16f))
        s.sendPointerEvent(PointerEventType.Press, Offset(460f, 16f))
        s.sendPointerEvent(PointerEventType.Release, Offset(460f, 16f))
        repeat(3) { s.render() }
        assertTrue(state.isViewed(0))
        assertTrue(!state.isOpen(0), "a viewed file folds")
        assertEquals(1, list.firstVisibleItemIndex, "the next file's header is on top")

        // Into the next file's rows: its header, not the folded one the click focused, sticks.
        runBlocking { list.scrollBy(150f) }
        s.render()
        assertEquals(1, state.fileAt(list.firstVisibleItemIndex, false))
        assertTrue(headerOnTop(s.render()), "the second file's header is drawn over its rows")
    }
}
