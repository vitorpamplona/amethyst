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

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.awtClipboard
import com.vitorpamplona.amethyst.commons.service.upload.AmethystTempDir
import com.vitorpamplona.amethyst.commons.service.uploads.PasteKind
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.pasteKind
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.toSelectedMedia
import com.vitorpamplona.quartz.utils.Log
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Image
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.FlavorListener
import java.awt.datatransfer.Transferable
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import java.awt.datatransfer.Clipboard as AwtClipboard

private const val TAG = "ImageContentReceiver"

@OptIn(ExperimentalComposeUiApi::class)
actual fun Modifier.imageContentReceiver(onMedia: (ImmutableList<SelectedMedia>) -> Unit): Modifier =
    composed {
        val scope = rememberCoroutineScope()
        val currentOnMedia by rememberUpdatedState(onMedia)
        val target =
            remember(scope) {
                object : DragAndDropTarget {
                    override fun onDrop(event: DragAndDropEvent): Boolean {
                        // The source takes the data back once this returns: read it all here.
                        val dropped = droppedMedia(event) ?: return false
                        scope.launch {
                            val media = withContext(Dispatchers.IO) { dropped.save() }
                            if (media.isNotEmpty()) currentOnMedia(media.toImmutableList())
                        }
                        return true
                    }
                }
            }
        dragAndDropTarget(shouldStartDragAndDrop = ::mayBringMedia, target = target)
    }

@OptIn(ExperimentalComposeUiApi::class)
private fun mayBringMedia(event: DragAndDropEvent): Boolean {
    val drag = event.nativeEvent as? DropTargetDragEvent ?: return false
    return drag.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || drag.isDataFlavorSupported(DataFlavor.imageFlavor)
}

@OptIn(ExperimentalComposeUiApi::class)
private fun droppedMedia(event: DragAndDropEvent): ReceivedMedia? =
    try {
        // Any text that came along is the picture's address: a drag of text never reaches this field.
        (event.nativeEvent as? DropTargetDropEvent)?.transferable?.takeMedia(textCounts = false)
    } catch (e: Exception) {
        // The source can refuse to hand over what it offered.
        Log.w(TAG, "Could not read what was dropped", e)
        null
    }

@Composable
actual fun mediaPasteProviders(
    editable: Boolean,
    onMedia: ((ImmutableList<SelectedMedia>) -> Unit)?,
): Array<out ProvidedValue<*>> {
    // A field that can't be edited never pastes, so [editable] needs no check here.
    if (onMedia == null) return emptyArray()
    val system = LocalClipboard.current
    val currentOnMedia by rememberUpdatedState(onMedia)
    val clipboard = remember(system) { MediaClipboard(system) { currentOnMedia(it) } }
    return arrayOf(LocalClipboard provides clipboard)
}

/**
 * [system] for a field that takes media. A text field reads the clip entry only to paste it (Ctrl/Cmd+V,
 * the context menu, accessibility), so that is where an image goes to [onMedia] instead; it asks
 * [nativeClipboard] whether to enable the menu's Paste.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class MediaClipboard(
    private val system: Clipboard,
    private val onMedia: (ImmutableList<SelectedMedia>) -> Unit,
) : Clipboard {
    private val awt: AwtClipboard? = system.awtClipboard

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override val nativeClipboard: NativeClipboard = awt?.let { PastesMediaClipboard(it) } ?: system.nativeClipboard

    override suspend fun getClipEntry(): ClipEntry? {
        // Off the UI thread: X11 asks the app that owns the clipboard, then the whole picture is copied and encoded.
        val media = withContext(Dispatchers.IO) { if (awt?.offersMedia() == true) awt.readMedia() else emptyList() }
        if (media.isEmpty()) return system.getClipEntry()
        onMedia(media.toImmutableList())
        return null
    }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) = system.setClipEntry(clipEntry)
}

/** [real], saying it has text when it has media: the only question the field asks before it enables Paste. */
private class PastesMediaClipboard(
    private val real: AwtClipboard,
) : AwtClipboard("pastes media") {
    override fun isDataFlavorAvailable(flavor: DataFlavor): Boolean = real.isDataFlavorAvailable(flavor) || (flavor == DataFlavor.stringFlavor && real.offersMedia())

    override fun getAvailableDataFlavors(): Array<DataFlavor> = real.getAvailableDataFlavors()

    override fun getContents(requestor: Any?): Transferable? = real.getContents(requestor)

    override fun getData(flavor: DataFlavor): Any = real.getData(flavor)

    override fun setContents(
        contents: Transferable?,
        owner: ClipboardOwner?,
    ) = real.setContents(contents, owner)

    override fun addFlavorListener(listener: FlavorListener?) = real.addFlavorListener(listener)

    override fun removeFlavorListener(listener: FlavorListener?) = real.removeFlavorListener(listener)

    override fun getFlavorListeners(): Array<FlavorListener> = real.getFlavorListeners()
}

/** Whether the clipboard may hold media; only the formats are asked for, so it is quick. */
private fun AwtClipboard.offersMedia(): Boolean =
    try {
        isDataFlavorAvailable(DataFlavor.javaFileListFlavor) || isDataFlavorAvailable(DataFlavor.imageFlavor)
    } catch (e: IllegalStateException) {
        Log.w(TAG, "The clipboard is busy", e)
        false
    }

private fun AwtClipboard.readMedia(): List<SelectedMedia> =
    try {
        getContents(null)?.takeMedia(textCounts = true)?.save().orEmpty()
    } catch (e: Exception) {
        // The clipboard can be busy, or hold something it then fails to hand over.
        Log.w(TAG, "Could not read the clipboard", e)
        emptyList()
    }

/** Media taken from its source, before a picture is written to a file. */
private sealed interface ReceivedMedia {
    class Files(
        val media: List<SelectedMedia>,
    ) : ReceivedMedia

    class Picture(
        val image: Image,
    ) : ReceivedMedia
}

/** The media to receive from this, or null to leave it to the field. */
private fun Transferable.takeMedia(textCounts: Boolean): ReceivedMedia? {
    val files = (dataOrNull(DataFlavor.javaFileListFlavor) as? List<*>)?.filterIsInstance<File>().orEmpty()
    val media = files.filter { it.isFile }.map { it.toSelectedMedia() }.filter { it.isImage() == true || it.isVideo() == true }
    val kind =
        pasteKind(
            hasMediaFiles = media.isNotEmpty(),
            hasOtherFiles = files.isNotEmpty(),
            hasPicture = isDataFlavorSupported(DataFlavor.imageFlavor),
            text = if (textCounts) dataOrNull(DataFlavor.stringFlavor) as? String else null,
        )
    return when (kind) {
        PasteKind.MEDIA_FILES -> ReceivedMedia.Files(media)
        PasteKind.PICTURE -> (dataOrNull(DataFlavor.imageFlavor) as? Image)?.let { ReceivedMedia.Picture(it) }
        PasteKind.TEXT -> null
    }
}

private fun Transferable.dataOrNull(flavor: DataFlavor): Any? = if (isDataFlavorSupported(flavor)) getTransferData(flavor) else null

/** The files where they are, like the picker's; a picture as a PNG that a later run sweeps away. */
private fun ReceivedMedia.save(): List<SelectedMedia> =
    when (this) {
        is ReceivedMedia.Files -> media
        is ReceivedMedia.Picture -> listOfNotNull(writePng(image))
    }

private fun writePng(image: Image): SelectedMedia? {
    var file: File? = null
    return try {
        // The per-user temp dir, whose files are swept once a day old.
        file = AmethystTempDir.createTempFile("amethyst_paste_", ".png")
        file.deleteOnExit()
        if (!ImageIO.write(image.toBuffered(), "png", file)) throw IOException("No PNG writer")
        SelectedMedia(StringMediaUri(file.absolutePath), "image/png")
    } catch (e: Exception) {
        Log.w(TAG, "Could not save the picture", e)
        file?.let { if (!it.delete() && it.exists()) Log.w(TAG) { "Could not delete $it" } }
        null
    }
}

private fun Image.toBuffered(): BufferedImage {
    if (this is BufferedImage) return this
    val width = getWidth(null)
    val height = getHeight(null)
    if (width <= 0 || height <= 0) throw IOException("The picture is not loaded")
    val copy = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val graphics = copy.createGraphics()
    graphics.drawImage(this, 0, 0, null)
    graphics.dispose()
    return copy
}
