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
package com.vitorpamplona.amethyst.ios.browser

import com.vitorpamplona.amethyst.ios.playback.topViewController
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.darwin.NSObject

/** What the browser's menu hands to iOS: the share sheet, the pasteboard, Safari, and Save to Files. */
internal object IosBrowserFiles {
    /** The share sheet for a page: its address (and title, for the apps that take a subject). */
    fun share(
        url: String,
        title: String?,
    ) {
        val link = NSURL.URLWithString(url) ?: return
        present(UIActivityViewController(activityItems = listOfNotNull(link, title?.takeIf { it.isNotBlank() }), applicationActivities = null))
    }

    fun copy(text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    /** Whether the pasteboard holds text (asked without reading it, so iOS shows no paste banner). */
    fun pasteboardHasText(): Boolean = UIPasteboard.generalPasteboard.hasStrings

    /** The pasteboard's text: iOS tells the user the app read it. */
    fun pasteboardText(): String? = UIPasteboard.generalPasteboard.string

    /** Opens [url] in the user's default browser (Safari, unless they picked another). */
    fun openInSystemBrowser(url: String) {
        val link = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(link, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    // Each picker's delegate, held while it is up: UIKit keeps only a weak reference. One per
    // picker, so a second export can't drop the first's and leave its caller waiting forever.
    private val pending = mutableSetOf<ExportDelegate>()

    /** "Save to Files" for the downloaded file at [path]; [done] says whether the user saved it. */
    fun export(
        path: String,
        done: (Boolean) -> Unit,
    ) {
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(path)), asCopy = true)
        lateinit var delegate: ExportDelegate
        delegate =
            ExportDelegate { saved ->
                pending.remove(delegate)
                done(saved)
            }
        pending.add(delegate)
        picker.delegate = delegate
        if (!present(picker)) {
            pending.remove(delegate)
            done(false)
        }
    }

    private fun present(controller: UIViewController): Boolean {
        val top = topViewController() ?: return false
        // On iPad a sheet must point at something.
        controller.popoverPresentationController?.sourceView = top.view
        top.presentViewController(controller, animated = true, completion = null)
        return true
    }

    private class ExportDelegate(
        private val done: (Boolean) -> Unit,
    ) : NSObject(),
        UIDocumentPickerDelegateProtocol {
        override fun documentPicker(
            controller: UIDocumentPickerViewController,
            didPickDocumentsAtURLs: List<*>,
        ) = done(didPickDocumentsAtURLs.isNotEmpty())

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = done(false)
    }
}
