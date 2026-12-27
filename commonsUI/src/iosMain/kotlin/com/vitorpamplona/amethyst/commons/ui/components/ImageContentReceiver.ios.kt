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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import com.vitorpamplona.amethyst.commons.service.uploads.PasteKind
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.StringMediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.pasteKind
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path
import platform.Foundation.NSData
import platform.Foundation.NSIndexSet
import platform.Foundation.NSUUID
import platform.Foundation.writeToFile
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIPasteboard
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.conformsToType
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

private const val TAG = "ImageContentReceiver"

/** Dropping media on a field is not wired here yet; pastes come through [mediaPasteProviders]. */
actual fun Modifier.imageContentReceiver(onMedia: (ImmutableList<SelectedMedia>) -> Unit): Modifier = this

@Composable
actual fun mediaPasteProviders(
    editable: Boolean,
    onMedia: ((ImmutableList<SelectedMedia>) -> Unit)?,
): Array<out ProvidedValue<*>> {
    if (onMedia == null) return emptyArray()
    val system = LocalClipboard.current
    val toolbar = LocalTextToolbar.current
    val scope = rememberCoroutineScope()
    val currentOnMedia by rememberUpdatedState(onMedia)
    val currentEditable by rememberUpdatedState(editable)
    val clipboard = remember(system) { MediaClipboard(system) { currentOnMedia(it) } }
    val mediaToolbar =
        remember(toolbar, clipboard, scope) {
            MediaTextToolbar(
                system = toolbar,
                canPaste = { currentEditable && UIPasteboard.generalPasteboard.offersPicture() },
                paste = { scope.launch { clipboard.pasteMedia() } },
            )
        }
    return arrayOf(LocalClipboard provides clipboard, LocalTextToolbar provides mediaToolbar)
}

/**
 * [system] for a field that takes media. A text field reads the clip entry only to paste it (the edit
 * menu, Cmd+V, accessibility), so that is where a picture goes to [onMedia] instead.
 */
private class MediaClipboard(
    private val system: Clipboard,
    private val onMedia: (ImmutableList<SelectedMedia>) -> Unit,
) : Clipboard {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override val nativeClipboard: NativeClipboard get() = system.nativeClipboard

    override suspend fun getClipEntry(): ClipEntry? = if (pasteMedia()) null else system.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) = system.setClipEntry(clipEntry)

    /** Hands over the pictures on the pasteboard, or says there are none to take. */
    suspend fun pasteMedia(): Boolean {
        val media = readPastedPictures()
        if (media.isEmpty()) return false
        onMedia(media.toImmutableList())
        return true
    }
}

/** The field's edit menu, with a Paste for a picture: the field itself offers one only for text. */
private class MediaTextToolbar(
    private val system: TextToolbar,
    private val canPaste: () -> Boolean,
    private val paste: () -> Unit,
) : TextToolbar {
    override val status: TextToolbarStatus get() = system.status

    override fun hide() = system.hide()

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) = system.showMenu(rect, onCopyRequested, onPasteRequested ?: pastePicture(), onCutRequested, onSelectAllRequested, onAutofillRequested)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = system.showMenu(rect, onCopyRequested, onPasteRequested ?: pastePicture(), onCutRequested, onSelectAllRequested)

    private fun pastePicture(): (() -> Unit)? =
        if (canPaste()) {
            {
                hide()
                paste()
            }
        } else {
            null
        }
}

private const val GIF_TYPE = "com.compuserve.gif"
private const val WEBP_TYPE = "org.webmproject.webp"

/** What goes up as it was copied, best first: a copied GIF also comes as a still. The rest becomes a JPEG. */
private val KEPT_TYPES = listOf("image/gif", "image/webp", "image/png", "image/jpeg")

/** Whether a picture is there. It asks only for the types, which shows the user no paste prompt. */
private fun UIPasteboard.offersPicture(): Boolean = hasImages || containsPasteboardTypes(listOf(GIF_TYPE, WEBP_TYPE))

private class PastedPicture(
    val data: NSData,
    val type: UTType,
)

/** Writes the copied pictures to the temp folder. Reading the pasteboard can prompt: call it only on a paste. */
private suspend fun readPastedPictures(): List<SelectedMedia> {
    val pasteboard = UIPasteboard.generalPasteboard
    if (!pasteboard.offersPicture()) return emptyList()
    val text = if (pasteboard.hasStrings) pasteboard.string else null
    if (pasteKind(hasMediaFiles = false, hasOtherFiles = false, hasPicture = true, text = text) != PasteKind.PICTURE) return emptyList()

    val pictures = (0 until pasteboard.numberOfItems.toInt()).mapNotNull { pasteboard.pictureAt(it) }
    return withContext(Dispatchers.IO) {
        try {
            val folder = pastedFolder()
            pictures.mapNotNull { it.save(folder) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save the pasted picture", e)
            emptyList()
        }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun UIPasteboard.pictureAt(index: Int): PastedPicture? {
    val item = NSIndexSet.indexSetWithIndex(index.toULong())
    val types = (pasteboardTypesForItemSet(item)?.firstOrNull() as? List<*>).orEmpty().filterIsInstance<String>()
    val (id, type) =
        types
            .mapNotNull { id -> UTType.typeWithIdentifier(id)?.takeIf { it.conformsToType(UTTypeImage) }?.let { id to it } }
            .minByOrNull { (_, type) -> KEPT_TYPES.indexOf(type.preferredMIMEType.orEmpty()).let { if (it < 0) KEPT_TYPES.size else it } }
            ?: return null
    val data = dataForPasteboardType(id, inItemSet = item)?.firstOrNull() as? NSData ?: return null
    return PastedPicture(data, type)
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun PastedPicture.save(folder: Path): SelectedMedia? {
    val kept = type.preferredMIMEType?.takeIf { it in KEPT_TYPES }
    val bytes = if (kept != null) data else UIImage.imageWithData(data)?.let { UIImageJPEGRepresentation(it, 0.92) }
    val extension = if (kept != null) type.preferredFilenameExtension ?: kept.substringAfter('/') else "jpg"
    val path = (folder / "${NSUUID().UUIDString}.$extension").toString()
    if (bytes == null || !bytes.writeToFile(path, atomically = true)) {
        Log.w(TAG) { "Could not save the pasted ${type.identifier}" }
        return null
    }
    return SelectedMedia(StringMediaUri(path), kept ?: "image/jpeg")
}

/** Where pasted pictures wait until they go up, without those left from earlier days. */
private fun pastedFolder(): Path {
    val fs = FileSystem.SYSTEM
    val folder = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "pasted"
    fs.createDirectories(folder)
    val cutoff = Clock.System.now().toEpochMilliseconds() - 1.days.inWholeMilliseconds
    fs.list(folder).forEach { old ->
        val written = fs.metadataOrNull(old)?.lastModifiedAtMillis
        if (written != null && written < cutoff) fs.delete(old, mustExist = false)
    }
    return folder
}
