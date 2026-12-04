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

import com.vitorpamplona.amethyst.commons.ui.actions.uploads.topViewController
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

/**
 * The system share sheet (`UIActivityViewController`): AirDrop, Save to Files, Mail, Messages and
 * the apps the user has, for what the shared UI hands the platform.
 */
internal object IosShareSheet {
    private const val TAG = "IosShareSheet"

    /**
     * Shows the sheet for [items] (`NSURL`s of files, links or strings) over whatever is on screen.
     * [onDone] runs once, when the sheet is gone, and says whether the user sent them somewhere; it
     * never runs when nothing could present the sheet, which the false return reports instead.
     */
    fun present(
        items: List<Any>,
        onDone: (completed: Boolean) -> Unit = {},
    ): Boolean {
        val top = topViewController() ?: return false
        val sheet = UIActivityViewController(activityItems = items, applicationActivities = null)
        // The handler also runs when one activity is cancelled and the sheet stays up for another
        // choice (iOS 13+); the sheet is gone only once an activity completed or none was chosen.
        sheet.completionWithItemsHandler = { activityType, completed, _, _ ->
            if (completed || activityType == null) onDone(completed)
        }
        // On iPad the sheet is a popover and must point at something.
        sheet.popoverPresentationController?.sourceView = top.view
        top.presentViewController(sheet, animated = true, completion = null)
        return true
    }

    /**
     * Writes [bytes] to a fresh folder as [fileName], so the receiver sees that name, and shares
     * the file. The folder goes once the sheet closes: every target has its own copy by then.
     */
    fun shareFile(
        fileName: String,
        bytes: ByteArray,
    ): Boolean {
        val fs = FileSystem.SYSTEM
        val folder = NSTemporaryDirectory().toPath() / "shared" / NSUUID().UUIDString
        val file = folder / fileName.safeFileName()
        return try {
            fs.createDirectories(folder)
            fs.write(file) { write(bytes) }
            val shown = present(listOf(NSURL.fileURLWithPath(file.toString()))) { removeQuietly(folder) }
            if (!shown) removeQuietly(folder)
            shown
        } catch (e: Exception) {
            Log.w(TAG, "Could not share $fileName", e)
            removeQuietly(folder)
            false
        }
    }

    private fun removeQuietly(folder: Path) {
        try {
            FileSystem.SYSTEM.deleteRecursively(folder)
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete $folder", e)
        }
    }

    // A name from the app (an event title, say) must stay one file in the folder.
    private fun String.safeFileName(): String = replace('/', '_').replace('\u0000', '_').ifBlank { "shared" }
}
