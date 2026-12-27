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

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.platform.awtClipboard
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Color
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.awt.datatransfer.Clipboard as AwtClipboard

/** An image pasted into a composer on the desktop, from a clipboard of the test's own. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class MediaClipboardTest {
    private val awt = AwtClipboard("test")
    private val system = SystemClipboard(awt)
    private val received = mutableListOf<List<SelectedMedia>>()
    private val clipboard = MediaClipboard(system) { received.add(it) }
    private val toDelete = mutableListOf<File>()

    private val picture =
        BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB).apply { setRGB(1, 1, Color.RED.rgb) }

    @AfterTest
    fun cleanUp() {
        // What the test pasted is its own temp file; a copied file is one of toDelete.
        received.flatten().forEach { File(it.uri.toString()).delete() }
        toDelete.forEach { it.delete() }
    }

    private fun tempFile(suffix: String) = File.createTempFile("paste-test", suffix).also { toDelete += it }

    private fun copy(vararg data: Pair<DataFlavor, Any>) = awt.setContents(Copied(mapOf(*data)), null)

    private fun paste(): String? =
        runBlocking {
            clipboard.getClipEntry()?.asAwtTransferable?.getTransferData(DataFlavor.stringFlavor) as? String
        }

    @Test
    fun aPictureBecomesAPngFile() {
        copy(DataFlavor.imageFlavor to picture)

        assertNull(paste())

        val media = received.single().single()
        assertEquals("image/png", media.mimeType)
        val saved = assertNotNull(ImageIO.read(File(media.uri.toString())))
        assertEquals(3, saved.width)
        assertEquals(2, saved.height)
        assertEquals(Color.RED.rgb, saved.getRGB(1, 1))
    }

    @Test
    fun copiedMediaFilesArriveTogetherAndWhereTheyAre() {
        val png = tempFile(".png")
        val mp4 = tempFile(".mp4")
        val pdf = tempFile(".pdf")
        copy(DataFlavor.javaFileListFlavor to listOf(png, pdf, mp4), DataFlavor.stringFlavor to png.path, DataFlavor.imageFlavor to picture)

        assertNull(paste())

        assertEquals(listOf(png.absolutePath, mp4.absolutePath), received.single().map { it.uri.toString() })
        assertEquals(listOf<String?>("image/png", "video/mp4"), received.single().map { it.mimeType })
    }

    @Test
    fun textStillPastesAsText() {
        awt.setContents(StringSelection("hello"), null)
        assertEquals("hello", paste())

        copy(DataFlavor.stringFlavor to "A1\tB1", DataFlavor.imageFlavor to picture)
        assertEquals("A1\tB1", paste())

        copy(DataFlavor.stringFlavor to "/tmp/notes.pdf", DataFlavor.javaFileListFlavor to listOf(tempFile(".pdf")))
        assertEquals("/tmp/notes.pdf", paste())

        assertTrue(received.isEmpty())
    }

    @Test
    fun theMenuOffersPasteForAPicture() {
        val asked = assertNotNull(clipboard.awtClipboard)
        assertFalse(asked.isDataFlavorAvailable(DataFlavor.stringFlavor))

        copy(DataFlavor.imageFlavor to picture)
        assertTrue(asked.isDataFlavorAvailable(DataFlavor.stringFlavor))

        awt.setContents(StringSelection("hello"), null)
        assertTrue(asked.isDataFlavorAvailable(DataFlavor.stringFlavor))
    }

    @Test
    fun ctrlVInTheFieldHandsThePictureOver() {
        copy(DataFlavor.imageFlavor to picture)
        val pasted = CompletableDeferred<List<SelectedMedia>>()
        val field = TextFieldState("hi")
        val scene =
            ImageComposeScene(width = 400, height = 200, density = Density(1f)).apply {
                setContent {
                    val focus = remember { FocusRequester() }
                    CompositionLocalProvider(LocalClipboard provides system) {
                        ThinPaddingTextField(
                            state = field,
                            modifier = Modifier.focusRequester(focus),
                            onContentReceived = { pasted.complete(it) },
                        )
                    }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
                render()
                render()
            }
        try {
            val mac = System.getProperty("os.name").startsWith("Mac")
            scene.sendKeyEvent(KeyEvent(Key.V, KeyEventType.KeyDown, isCtrlPressed = !mac, isMetaPressed = mac))
            received += runBlocking { withTimeout(10_000) { pasted.await() } }
            assertEquals("image/png", received.single().single().mimeType)
            assertEquals("hi", field.text.toString())
        } finally {
            scene.close()
        }
    }

    private class Copied(
        private val data: Map<DataFlavor, Any>,
    ) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = data.keys.toTypedArray()

        override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor in data

        override fun getTransferData(flavor: DataFlavor): Any = data[flavor] ?: throw UnsupportedFlavorException(flavor)
    }

    private class SystemClipboard(
        private val awt: AwtClipboard,
    ) : Clipboard {
        @Suppress("OVERRIDE_DEPRECATION")
        override val nativeClipboard: NativeClipboard get() = awt

        override suspend fun getClipEntry(): ClipEntry? = awt.getContents(null)?.let { ClipEntry(it) }

        override suspend fun setClipEntry(clipEntry: ClipEntry?) = awt.setContents(clipEntry?.asAwtTransferable, null)
    }
}
