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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.ui.platform

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

private const val TAG = "BrowserFiles"

/** A `File` the user picked. */
internal external interface BrowserFile : JsAny {
    val name: String

    /** The MIME type, or empty when the browser can't tell. */
    val type: String

    /** In bytes. */
    val size: Double
}

private external interface BrowserFileList : JsAny {
    val length: Int
}

/**
 * The browser's file dialog, for files of [mimeTypes], wildcards included. With
 * [camera], a phone opens its camera instead. Empty when the user cancels, and when the browser
 * won't open a dialog because no click or key press led here.
 */
internal suspend fun pickBrowserFiles(
    mimeTypes: List<String>,
    multiple: Boolean,
    camera: Boolean = false,
): List<BrowserFile> {
    // An empty `accept` takes any file; `*/*` isn't a value it knows.
    // A system without a MIME type for zip files would show them greyed out, so they go by name too.
    val accepted = if ("application/zip" in mimeTypes) mimeTypes + ".zip" else mimeTypes
    val accept = if (mimeTypes.any { it == "*/*" }) "" else accepted.joinToString(",")
    val files =
        suspendCancellableCoroutine<BrowserFileList?> { continuation ->
            val input =
                openFileInput(accept, multiple, camera) { files ->
                    if (continuation.isActive) continuation.resume(files)
                }
            if (input == null) {
                Log.w(TAG) { "The browser opens a file dialog only right after a click or a key press" }
                if (continuation.isActive) continuation.resume(null)
            } else {
                continuation.invokeOnCancellation { removeElement(input) }
            }
        } ?: return emptyList()
    return List(files.length) { fileAt(files, it) }
}

/** The whole file, or null when the browser can't read it (it was moved or deleted since). */
internal suspend fun BrowserFile.readBytes(): ByteArray? {
    val file = this
    return suspendCancellableCoroutine { continuation ->
        readFile(file) { bytes -> if (continuation.isActive) continuation.resume(bytes?.toByteArray()) }
    }
}

/** Saves [bytes] as [fileName] to the browser's downloads. */
fun downloadFile(
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
) = downloadBytes(fileName, mimeType, bytes.toJsBytes())

/** Where a "save as" dialog's file goes. */
internal external interface SaveTarget : JsAny

/** What the "save as" dialog answered. */
internal sealed interface SaveChoice {
    class Chosen(
        val target: SaveTarget,
    ) : SaveChoice

    data object Canceled : SaveChoice

    /** This browser has no such dialog (Firefox, Safari, phones) or won't open it now. */
    data object Unsupported : SaveChoice
}

/** The browser's "save as" dialog. */
internal suspend fun askWhereToSave(suggestedName: String): SaveChoice =
    suspendCancellableCoroutine { continuation ->
        showSaveDialog(suggestedName) { target, canceled ->
            if (continuation.isActive) {
                continuation.resume(
                    when {
                        target != null -> SaveChoice.Chosen(target)
                        canceled -> SaveChoice.Canceled
                        else -> SaveChoice.Unsupported
                    },
                )
            }
        }
    }

/** Writes [bytes] to the file the user chose; null once written, the browser's reason otherwise. */
internal suspend fun SaveTarget.write(
    bytes: ByteArray,
    offset: Int = -1,
): String? {
    val target = this
    return suspendCancellableCoroutine { continuation ->
        writeToTarget(target, bytes.toJsBytes(), offset) { error -> if (continuation.isActive) continuation.resume(error) }
    }
}

/** What became of something handed to the browser's share sheet. */
internal enum class ShareOutcome { SHARED, CANCELED, FAILED }

/** Whether the share sheet takes a file like this one; most computers' browsers refuse most types. */
internal fun canShareFile(
    fileName: String,
    mimeType: String,
): Boolean = canShareFileNamed(fileName, mimeType)

internal fun shareFile(
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    onOutcome: (ShareOutcome) -> Unit,
) = shareBytes(fileName, mimeType, bytes.toJsBytes()) { shared, canceled -> onOutcome(outcomeOf(shared, canceled)) }

internal fun canShareText(): Boolean = js("typeof globalThis.navigator.share === 'function'")

internal fun shareText(
    text: String,
    title: String?,
    onOutcome: (ShareOutcome) -> Unit,
) = shareTextWith(text, title) { shared, canceled -> onOutcome(outcomeOf(shared, canceled)) }

private fun outcomeOf(
    shared: Boolean,
    canceled: Boolean,
): ShareOutcome =
    when {
        shared -> ShareOutcome.SHARED
        canceled -> ShareOutcome.CANCELED
        else -> ShareOutcome.FAILED
    }

// Without a click behind it the browser drops the dialog and fires no event at all, so that is
// asked first: the caller would wait forever.
private fun openFileInput(
    accept: String,
    multiple: Boolean,
    camera: Boolean,
    onDone: (BrowserFileList?) -> Unit,
): JsAny? =
    js(
        """(() => {
            const activation = globalThis.navigator.userActivation
            if (activation && !activation.isActive) return null
            const input = document.createElement('input')
            input.type = 'file'
            input.accept = accept
            input.multiple = multiple
            if (camera) input.setAttribute('capture', 'environment')
            input.style.display = 'none'
            // The listeners go with the answer: through them the input would hold on to what was picked.
            const listening = new AbortController()
            const finish = files => { listening.abort(); input.remove(); onDone(files) }
            input.addEventListener('change', () => finish(input.files), { signal: listening.signal })
            input.addEventListener('cancel', () => finish(null), { signal: listening.signal })
            document.body.appendChild(input)
            input.click()
            return input
        })()""",
    )

private fun removeElement(element: JsAny): Unit = js("{ element.remove(); }")

private fun fileAt(
    files: BrowserFileList,
    index: Int,
): BrowserFile = js("files[index]")

private fun readFile(
    file: BrowserFile,
    onDone: (JsBytes?) -> Unit,
): Unit = js("{ file.arrayBuffer().then(buffer => onDone(new Uint8Array(buffer)), () => onDone(null)); }")

private fun downloadBytes(
    fileName: String,
    mimeType: String,
    bytes: JsBytes,
): Unit =
    js(
        """{
            const url = URL.createObjectURL(new Blob([bytes], { type: mimeType }))
            const link = document.createElement('a')
            link.href = url
            link.download = fileName
            link.style.display = 'none'
            document.body.appendChild(link)
            link.click()
            link.remove()
            setTimeout(() => URL.revokeObjectURL(url), 60000)
        }""",
    )

private fun showSaveDialog(
    suggestedName: String,
    onDone: (SaveTarget?, Boolean) -> Unit,
): Unit =
    js(
        """{
            if (typeof globalThis.showSaveFilePicker !== 'function') {
                onDone(null, false)
            } else {
                globalThis.showSaveFilePicker({ suggestedName: suggestedName })
                    .then(target => onDone(target, false), error => onDone(null, error.name === 'AbortError'))
            }
        }""",
    )

private fun writeToTarget(
    target: SaveTarget,
    bytes: JsBytes,
    offset: Int,
    onDone: (String?) -> Unit,
): Unit =
    js(
        """{
            target.createWritable({ keepExistingData: offset >= 0 })
                .then(stream => stream.write(offset >= 0 ? { type: 'write', position: offset, data: bytes } : bytes).then(() => stream.close()))
                .then(() => onDone(null), error => onDone(String(error)))
        }""",
    )

private fun canShareFileNamed(
    fileName: String,
    mimeType: String,
): Boolean =
    js(
        """(() => {
            try {
                const file = new File([new Uint8Array(1)], fileName, { type: mimeType })
                return !!globalThis.navigator.canShare && globalThis.navigator.canShare({ files: [file] })
            } catch (e) {
                return false
            }
        })()""",
    )

private fun shareBytes(
    fileName: String,
    mimeType: String,
    bytes: JsBytes,
    onDone: (Boolean, Boolean) -> Unit,
): Unit =
    js(
        """{
            const file = new File([bytes], fileName, { type: mimeType })
            globalThis.navigator.share({ files: [file] })
                .then(() => onDone(true, false), error => onDone(false, error.name === 'AbortError'))
        }""",
    )

private fun shareTextWith(
    text: String,
    title: String?,
    onDone: (Boolean, Boolean) -> Unit,
): Unit =
    js(
        """{
            const data = { text: text }
            if (title) data.title = title
            globalThis.navigator.share(data)
                .then(() => onDone(true, false), error => onDone(false, error.name === 'AbortError'))
        }""",
    )
