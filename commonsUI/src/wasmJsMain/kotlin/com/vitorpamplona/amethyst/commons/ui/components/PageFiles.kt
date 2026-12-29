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
@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import com.vitorpamplona.amethyst.commons.ui.platform.BrowserFile
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.toList

/** Starts handing the files pasted into or dropped on the page to the fields that take them. */
fun listenForPageFiles() = PageFiles.listen()

/**
 * The clipboard for text fields' "Paste" menu item. An image in it, with no text beside it, goes to
 * the focused field if that one takes files; the menu itself only pastes text.
 */
@Composable
fun rememberFilePasteClipboard(): Clipboard {
    val clipboard = LocalClipboard.current
    return remember(clipboard) { FilePasteClipboard(clipboard) }
}

/** A field on screen that takes files. */
internal class FileField(
    val onFiles: (List<BrowserFile>) -> Unit,
) : DragAndDropTarget {
    /** What shows of it, in the page's physical pixels; empty when scrolled away. */
    var bounds = Rect.Zero
    var focused = false

    /** Whether files dragged over the page would land here. */
    var hovered by mutableStateOf(false)

    /** Whether nothing modal covers it, as of the last [PageFiles.probe]. */
    var reachable = true

    fun answerProbe(): Boolean {
        reachable = true
        return false
    }

    // Never called: answerProbe takes no drag.
    override fun onDrop(event: DragAndDropEvent) = false
}

/**
 * The page's `paste`, `dragover` and `drop` events, heard before Compose hears them: it reads only
 * their text. Events without files go on to it untouched.
 */
internal object PageFiles {
    private val fields = mutableListOf<FileField>()
    private var listening = false

    fun add(field: FileField) {
        fields.add(field)
    }

    fun remove(field: FileField) {
        fields.remove(field)
    }

    fun listen() {
        if (listening) return
        listening = true
        listenForFiles(
            onPaste = { files -> paste(files) },
            onDragEnter = { probe() },
            onDragOver = { x, y -> hover(fieldFor(x, y)) != null },
            onDragEnd = { hover(null) },
            onDrop = { files, x, y ->
                probe()
                hover(null)
                val dropped = files.toList()
                if (dropped.isNotEmpty()) fieldFor(x, y)?.onFiles?.invoke(dropped)
            },
        )
    }

    /** The focused field; a field under a dialog keeps its focus, but the paste isn't meant for it. */
    private fun paste(files: JsArray<BrowserFile>): Boolean {
        if (fields.none { it.focused }) return false
        probe()
        val field = fields.lastOrNull { it.focused && it.reachable } ?: return false
        field.onFiles(files.toList())
        return true
    }

    /** From a field's own menu, so there is no need to [probe]: the menu may still cover the field. */
    fun pasteFromMenu(files: List<BrowserFile>): Boolean {
        val field = fields.lastOrNull { it.focused } ?: return false
        field.onFiles(files)
        return true
    }

    fun hasFocusedField() = fields.any { it.focused }

    /** The field under the pointer, else the only one on screen. The pointer is in CSS pixels. */
    private fun fieldFor(
        x: Double,
        y: Double,
    ): FileField? {
        val scale = devicePixelRatio()
        val pointer = Offset((x * scale).toFloat(), (y * scale).toFloat())
        val shown = fields.filter { it.reachable && !it.bounds.isEmpty }
        return shown.lastOrNull { it.bounds.contains(pointer) } ?: shown.singleOrNull()
    }

    private fun hover(field: FileField?): FileField? {
        fields.forEach { it.hovered = it === field }
        return field
    }

    /**
     * Finds out which fields a dialog or a menu covers. Compose asks only the topmost layer's drag
     * and drop targets whether they take a drag, so a drag is announced to it, which none takes.
     */
    private fun probe() {
        fields.forEach { it.reachable = false }
        if (!announceDrag()) fields.forEach { it.reachable = true }
    }
}

private class FilePasteClipboard(
    private val clipboard: Clipboard,
) : Clipboard by clipboard {
    override suspend fun getClipEntry(): ClipEntry? {
        val entry = clipboard.getClipEntry() ?: return null
        if (!PageFiles.hasFocusedField()) return entry
        val images =
            suspendCancellableCoroutine { continuation ->
                imagesWithoutText(entry.clipboardItems) { if (continuation.isActive) continuation.resume(it) }
            }.toList()
        return if (images.isNotEmpty() && PageFiles.pasteFromMenu(images)) null else entry
    }
}

private fun devicePixelRatio(): Double = js("globalThis.devicePixelRatio || 1")

/** Tells Compose's canvas that a drag entered it. False when there is no canvas to tell. */
private fun announceDrag(): Boolean =
    js(
        """(() => {
            for (const element of document.body.querySelectorAll('*')) {
                const canvas = element.shadowRoot && element.shadowRoot.querySelector('canvas')
                if (canvas) {
                    canvas.dispatchEvent(new DragEvent('dragenter'))
                    return true
                }
            }
            return false
        })()""",
    )

/**
 * Files copied in a file manager come with their names or paths as text, and still are files; an
 * image next to any other text is that text's picture (a spreadsheet's cells), and the text wins.
 *
 * A drop is always taken, so that the browser never opens the file in place of the app.
 */
private fun listenForFiles(
    onPaste: (JsArray<BrowserFile>) -> Boolean,
    onDragEnter: () -> Unit,
    onDragOver: (Double, Double) -> Boolean,
    onDragEnd: () -> Unit,
    onDrop: (JsArray<BrowserFile>, Double, Double) -> Unit,
): Unit =
    js(
        """{
            const claim = event => { event.preventDefault(); event.stopImmediatePropagation() }
            const dragsFiles = event => !!event.dataTransfer && Array.from(event.dataTransfer.types).includes('Files')
            const filesIn = data => {
                const files = []
                for (const item of data.items) {
                    if (item.kind !== 'file') continue
                    const entry = item.webkitGetAsEntry ? item.webkitGetAsEntry() : null
                    const file = entry && entry.isDirectory ? null : item.getAsFile()
                    if (file) files.push(file)
                }
                return files
            }
            const isListOf = (files, text) => text.split('\n').every(line => {
                const last = line.trim().split('/').pop().split('\\').pop()
                return files.some(file => last === file.name || last === encodeURIComponent(file.name) || last === encodeURI(file.name))
            })
            // A drag over the page repeats its event several times a second, even when it stands still.
            let quiet = 0
            const endDrag = () => { clearTimeout(quiet); onDragEnd() }
            const listen = (type, handler) => globalThis.addEventListener(type, handler, { capture: true })
            listen('paste', event => {
                if (!event.clipboardData) return
                const files = filesIn(event.clipboardData)
                if (files.length === 0) return
                const text = event.clipboardData.getData('text/plain').trim()
                if (text && !isListOf(files, text)) return
                if (onPaste(files)) claim(event)
            })
            listen('dragenter', event => {
                if (!dragsFiles(event)) return
                claim(event)
                onDragEnter()
            })
            listen('dragover', event => {
                if (!dragsFiles(event)) return
                claim(event)
                event.dataTransfer.dropEffect = onDragOver(event.clientX, event.clientY) ? 'copy' : 'none'
                clearTimeout(quiet)
                quiet = setTimeout(onDragEnd, 1000)
            })
            // No element is entered next when the drag leaves the page or is cancelled.
            listen('dragleave', event => { if (!event.relatedTarget) endDrag() })
            listen('drop', event => {
                if (!dragsFiles(event)) return
                claim(event)
                clearTimeout(quiet)
                onDrop(filesIn(event.dataTransfer), event.clientX, event.clientY)
            })
        }""",
    )

private fun imagesWithoutText(
    items: JsAny,
    onDone: (JsArray<BrowserFile>) -> Unit,
): Unit =
    js(
        """{
            const list = Array.from(items)
            const hasText = list.some(item => item.types.includes('text/plain'))
            const images = hasText ? [] : list.flatMap(item => {
                const type = item.types.find(type => type.startsWith('image/'))
                return type ? [item.getType(type).then(blob => new File([blob], 'image.' + type.slice(6).split('+')[0], { type: type }))] : []
            })
            Promise.all(images).then(files => onDone(files), () => onDone([]))
        }""",
    )
