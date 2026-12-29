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
package com.vitorpamplona.amethyst.commons.ui.translations

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.reflect.getDeclaredComposableMethod
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviewCatalog
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviewPlace
import com.vitorpamplona.amethyst.commons.ui.LocalStringKeys
import com.vitorpamplona.amethyst.commons.ui.StringKeyRecorder
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test

/**
 * Builds the string preview catalog: every `@Preview` in commonsUI drawn in English, with the
 * string keys it drew and where each sits on the picture, so a translator who asks about a key
 * can see where it shows. Off unless asked for, since it renders hundreds of screens:
 *
 *     ./gradlew :commonsUI:jvmTest --tests "*StringPreviewCatalogGenerator*" -PstringPreviewsOut=/tmp/string-previews
 *
 * The folder gets `manifest.json` ([StringPreviewCatalog]) and one PNG per preview, named by its
 * SHA-256, the way a Blossom server names it. A preview that fails or hangs is left out.
 */
@OptIn(ExperimentalTestApi::class)
class StringPreviewCatalogGenerator {
    /** A preview function: the class Kotlin put it in and its name. */
    data class PreviewFunction(
        val jvmClass: String,
        val name: String,
    ) {
        val id get() = jvmClass.substringAfterLast('.') + "." + name
    }

    @Test
    fun generate() {
        val out = System.getProperty("amethyst.stringPreviews.out")?.ifBlank { null }?.let(::File) ?: return
        check(out.isDirectory || out.mkdirs()) { "could not create $out" }
        val previews = findPreviews(File("src/commonMain/kotlin"))
        val only = System.getProperty("amethyst.stringPreviews.only")?.ifBlank { null }
        val chosen = if (only == null) previews else previews.filter { only in it.id }
        println("String previews: rendering ${chosen.size} of ${previews.size} previews into $out")

        val shown = LinkedHashMap<String, StringPreviewCatalog.Preview>()
        val places = LinkedHashMap<String, MutableList<StringPreviewPlace>>()
        val worker = Executors.newCachedThreadPool { r -> Thread(r, "string-preview").apply { isDaemon = true } }
        var failed = 0
        chosen.forEach { preview ->
            val task = worker.submit<Rendered?> { render(preview) }
            val rendered =
                try {
                    task.get(PREVIEW_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    task.cancel(true)
                    println("String previews: ${preview.id} hung")
                    null
                } catch (e: ExecutionException) {
                    // Most need an account or a cache a preview doesn't build.
                    println("String previews: ${preview.id} failed: ${e.cause ?: e}".lineSequence().first())
                    null
                }
            if (rendered == null || rendered.keys.isEmpty()) {
                if (rendered == null) failed++
                return@forEach
            }
            val name = sha256(rendered.png) + ".png"
            File(out, name).writeBytes(rendered.png)
            shown[preview.id] = StringPreviewCatalog.Preview(name, rendered.width, rendered.height)
            rendered.keys.forEach { (key, box) -> places.getOrPut(key) { mutableListOf() } += StringPreviewPlace(preview.id, box) }
        }
        worker.shutdownNow()
        File(out, StringPreviewCatalog.MANIFEST).writeText(StringPreviewCatalog(shown, places).toJson())
        println("String previews: ${shown.size} pictures, ${places.size} keys, $failed previews failed or hung")
    }

    private class Rendered(
        val png: ByteArray,
        val width: Int,
        val height: Int,
        /** Each key drawn, with its box on the picture when a node showed its text. */
        val keys: Map<String, List<Int>?>,
    )

    private fun render(preview: PreviewFunction): Rendered? {
        val method = Class.forName(preview.jvmClass).getDeclaredComposableMethod(preview.name)
        method.asMethod().isAccessible = true
        val recorder = StringKeyRecorder(showKeys = false)
        var result: Rendered? = null
        runSkikoComposeUiTest(Size(WIDTH.toFloat(), HEIGHT.toFloat()), Density(DENSITY)) {
            // An endless animation never lets the clock go idle: advance it by hand instead.
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalStringKeys provides recorder) {
                    method.invoke(currentComposer, null)
                }
            }
            mainClock.advanceTimeBy(SETTLE_MS)
            val image = captureToImage()
            val nodes = onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
            val texts = nodes.mapNotNull { node -> textOf(node)?.let { it to node.boundsInRoot } }
            val keys =
                recorder.drawn.mapValues { (_, label) ->
                    boxOf(label.shown, texts)?.let { r -> listOf(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()) }
                }
            // The picture down to what the preview drew, not the empty window below it.
            val bottom =
                nodes
                    .maxOfOrNull { it.boundsInRoot.bottom }
                    ?.toInt()
                    ?.plus(MARGIN)
                    ?.coerceIn(1, image.height) ?: image.height
            val picture = if (bottom < image.height) trimmed(image, bottom) else image
            result = Rendered(picture.toPng(), picture.width, picture.height, keys)
        }
        return result
    }

    private fun trimmed(
        image: ImageBitmap,
        height: Int,
    ): ImageBitmap {
        val out = ImageBitmap(image.width, height)
        Canvas(out).drawImageRect(image, IntOffset.Zero, IntSize(image.width, height), IntOffset.Zero, IntSize(image.width, height), Paint())
        return out
    }

    private fun textOf(node: SemanticsNode): String? {
        val config = node.config
        val parts =
            config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text) +
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        return parts.joinToString("\n").ifBlank { null }
    }

    /** Where [shown] is drawn: the node showing exactly it, else the smallest whose text holds it. */
    private fun boxOf(
        shown: String,
        texts: List<Pair<String, Rect>>,
    ): Rect? {
        val wanted = shown.trim()
        if (wanted.length < 2) return null
        val visible = texts.filter { (_, r) -> r.width > 0 && r.height > 0 }
        return visible.firstOrNull { (text, _) -> text.trim() == wanted }?.second
            ?: visible.filter { (text, _) -> wanted in text }.minByOrNull { (_, r) -> r.width * r.height }?.second
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        const val WIDTH = 840
        const val HEIGHT = 1600
        const val DENSITY = 2f
        const val SETTLE_MS = 1_000L
        const val PREVIEW_TIMEOUT_SECONDS = 30L
        const val MARGIN = 24

        private val PREVIEW = Regex("""@Preview\b(?:\([^)]*\))?\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:(?:private|internal|public)\s+)?fun\s+(\w+)\s*\(\s*\)""")
        private val PACKAGE = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
        private val JVM_NAME = Regex("""^@file:JvmName\("(\w+)"\)""", RegexOption.MULTILINE)

        /** Each `@Preview` function with no parameters under [root], by a scan of the sources. */
        fun findPreviews(root: File): List<PreviewFunction> =
            root
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .sortedBy { it.path }
                .flatMap { file ->
                    val text = file.readText()
                    if ("@Preview" !in text) return@flatMap emptySequence()
                    val pkg = PACKAGE.find(text)?.groupValues?.get(1) ?: return@flatMap emptySequence()
                    val className = JVM_NAME.find(text)?.groupValues?.get(1) ?: (file.nameWithoutExtension + "Kt")
                    PREVIEW.findAll(text).map { PreviewFunction("$pkg.$className", it.groupValues[1]) }
                }.toList()
    }
}
