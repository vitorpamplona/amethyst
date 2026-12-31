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
package com.vitorpamplona.amethyst.desktop.service.bench

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.unit.Density
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import com.sun.management.ThreadMXBean
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.feeds.LoadedFeedState
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedCacheWindow
import com.vitorpamplona.amethyst.commons.ui.feeds.LocalLazyListCacheWindow
import com.vitorpamplona.amethyst.commons.ui.feeds.PrefetchLoadedFeedMedia
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverLazyListState
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.note.elements.NowProvider
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.richtext.LocalRichTextPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.FeedLoaded
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.amethyst.desktop.app.DesktopNotePlatform
import com.vitorpamplona.amethyst.desktop.app.DesktopRichTextPlatform
import com.vitorpamplona.amethyst.desktop.platform.FramePrefetchScheduler
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test

private val MS = 1_000_000L

private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

/** Collections so far and the milliseconds they took. */
private fun gcTotals(): Pair<Long, Long> = ManagementFactory.getGarbageCollectorMXBeans().let { b -> b.sumOf { it.collectionCount } to b.sumOf { it.collectionTime } }

/** The UI thread's event queue: what a coroutine resumes on it runs between frames, as on AWT's. */
private class UiQueue : CoroutineDispatcher() {
    val tasks = LinkedBlockingDeque<Runnable>()
    var busy = 0L

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        tasks.add(block)
    }

    fun runReady() {
        while (true) run(tasks.poll() ?: return)
    }

    fun run(task: Runnable) {
        val t = System.nanoTime()
        task.run()
        busy += System.nanoTime() - t
    }

    fun runUntil(deadline: Long) {
        while (true) {
            val left = deadline - System.nanoTime()
            if (left <= 0) return
            run(tasks.poll(left, TimeUnit.NANOSECONDS) ?: return)
        }
    }
}

/**
 * The home feed over a fixed set of notes, scrolled a fixed distance a frame in an off-screen scene:
 * what a card costs the UI thread in time and in garbage, without the live feed's differences between boots
 * ([ScrollBenchmark] is the app itself). No window, so nothing of AWT's or of the present.
 *
 * Skipped unless `AMETHYST_CARD_BENCH` names a JSONL file of events; `tools/desktop-run/README.md`
 * says how to fetch one and run it.
 */
class CardScrollBenchmark {
    @Test
    fun scroll() {
        val corpus = System.getenv("AMETHYST_CARD_BENCH")?.takeIf { it.isNotBlank() }
        assumeTrue("AMETHYST_CARD_BENCH names no events", corpus != null)
        val out = File(System.getenv("AMETHYST_CARD_BENCH_OUT") ?: "build/card-bench")
        val hz = System.getenv("AMETHYST_CARD_BENCH_HZ")?.toInt() ?: 60
        scrollCards(File(corpus!!), out, hz, pxPerSecond = 5300f, passes = listOf(0 to 60, 60 to 250))
    }
}

/** Scrolls each of [passes] (first note, how many) once; the first one runs the code of a card for the first time. */
@OptIn(ExperimentalCoroutinesApi::class, InternalComposeUiApi::class)
private fun scrollCards(
    corpus: File,
    out: File,
    hz: Int,
    pxPerSecond: Float,
    passes: List<Pair<Int, Int>>,
) {
    check(out.isDirectory || out.mkdirs()) { "Could not create $out" }
    val pxPerFrame = pxPerSecond / hz
    val interval = 1_000_000_000L / hz
    val ui = UiQueue()
    Dispatchers.setMain(ui)

    val photo =
        Bitmap().apply {
            allocN32Pixels(512, 384, true)
            erase(0xFF6080A0.toInt())
            setImmutable()
        }
    SingletonImageLoader.setSafe { context ->
        ImageLoader
            .Builder(context)
            .components {
                add(
                    Interceptor { chain ->
                        delay(20)
                        SuccessResult(photo.asImage(), chain.request, DataSource.DISK)
                    },
                )
            }.build()
    }

    val videoLink = Regex("\\.(mp4|mov|webm|m3u8|mp3|avi|mkv)", RegexOption.IGNORE_CASE)
    val events = corpus.readLines().filter { it.isNotBlank() }.map { Event.fromJson(it) }
    val held = ArrayList<Note>()
    val feed = ArrayList<Note>()
    events.sortedBy { it.createdAt }.forEach {
        LocalCache.justConsume(it, null, wasVerified = true)
        val note = LocalCache.getOrCreateNote(it.id)
        held += note
        if (it.kind in setOf(1, 6, 16, 20) && !videoLink.containsMatchIn(it.toJson())) feed += note
    }
    feed.removeAll { it.event == null || (it.event!!.kind in setOf(6, 16) && it.replyTo?.lastOrNull()?.event == null) }
    feed.sortByDescending { it.event!!.createdAt }
    println("corpus ${events.size} events, ${feed.size} feed notes")

    val frames = StringBuilder("pass\tframe\twork_ms\trender_ms\tprefetch_ms\tlate\tfirst\tlist_ms\talloc_kb\n")
    passes.forEachIndexed { p, (from, count) ->
        val notes = feed.drop(from).take(count)
        val state = FeedState.Loaded(MutableStateFlow(LoadedFeedState(notes.toImmutableList(), false)))
        lateinit var list: LazyListState
        lateinit var scrollScope: CoroutineScope
        val scene =
            ImageComposeScene(620, 860, Density(1f), coroutineContext = ui) {
                AmethystPreviewTheme(dark = false) {
                    val scope = rememberCoroutineScope()
                    scrollScope = scope
                    val scheduler = remember { FramePrefetchScheduler(scope, { interval }, { yield() }) }
                    CompositionLocalProvider(
                        LocalPlatformPrefetchScheduler provides scheduler,
                        LocalLazyListCacheWindow provides FeedCacheWindow,
                        LocalNotePlatform provides DesktopNotePlatform,
                        LocalRichTextPlatform provides DesktopRichTextPlatform,
                    ) {
                        NowProvider {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                Box {
                                    val avm = mockAccountViewModel()
                                    list = rememberForeverLazyListState("bench$p", cacheAhead = true)
                                    PrefetchLoadedFeedMedia(state, list, avm, mediaAtNoteWidth = true)
                                    FeedLoaded(state, list, "bench", null, avm, EmptyNav())
                                }
                            }
                        }
                    }
                }
            }
        var step = 0f
        var listed = 0L
        var uiAllocated = 0L
        val origin = System.nanoTime()
        var due = origin

        fun frame(
            px: Float,
            record: Boolean,
            i: Int,
        ) {
            // The next vsync at or after now.
            val now = System.nanoTime()
            val late = now > due + MS / 2
            if (late) due += (now - due + interval - 1) / interval * interval
            ui.runUntil(due)
            ui.busy = 0
            val prefetched = FramePrefetchScheduler.spentNanos
            step = px
            listed = 0
            val allocated = threads.currentThreadAllocatedBytes
            val t0 = System.nanoTime()
            scene.render(System.nanoTime()).close()
            val render = System.nanoTime() - t0
            // what the frame resumed, and prefetches
            ui.runReady()
            val first = list.firstVisibleItemIndex
            due += interval
            // coroutines resuming until the next frame count to this one
            ui.runUntil(due)
            val prefetch = FramePrefetchScheduler.spentNanos - prefetched
            val work = render + ui.busy - prefetch
            val alloc = threads.currentThreadAllocatedBytes - allocated
            if (record) {
                uiAllocated += alloc
                frames.append("$p\t$i\t${work / 1e6}\t${render / 1e6}\t${prefetch / 1e6}\t${if (late) 1 else 0}\t$first\t${listed / 1e6}\t${alloc / 1024}\n")
            }
        }
        // The reader looks at the top for 2 s.
        val settle = System.nanoTime() + 2_000 * MS
        while (System.nanoTime() < settle) frame(0f, false, 0)

        fun shot(name: String) {
            scene.render(System.nanoTime()).use { File(out, "p$p-$name.png").writeBytes(it.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        }
        shot("start")
        val t = System.nanoTime()
        val gcBefore = gcTotals()
        val allBefore = threads.totalThreadAllocatedBytes
        var i = 0
        val scroller =
            scrollScope.launch {
                list.scroll {
                    while (true) {
                        withFrameNanos {
                            val s = System.nanoTime()
                            scrollBy(step)
                            listed = System.nanoTime() - s
                        }
                    }
                }
            }
        while (list.canScrollForward && i < 6000) {
            frame(pxPerFrame, true, i++)
            if (i == 120) shot("moving")
        }
        println("pass $p: $i frames in ${(System.nanoTime() - t) / 1e9} s")
        val gc = gcTotals()
        println(
            "pass $p: allocated ${uiAllocated / 1024 / count} KB a note on the UI thread, " +
                "${(threads.totalThreadAllocatedBytes - allBefore) / 1024 / count} KB on every thread; " +
                "${gc.first - gcBefore.first} collections, ${gc.second - gcBefore.second} ms",
        )
        scroller.cancel()
        val end = System.nanoTime() + 500 * MS
        while (System.nanoTime() < end) frame(0f, false, 0)
        shot("end")
        scene.close()
    }
    File(out, "frames.tsv").writeText(frames.toString())
    // LocalCache holds notes weakly: kept until the last pass is done.
    check(held.isNotEmpty())
    Dispatchers.resetMain()
    println("Frames and screenshots in ${out.absolutePath}")
}
