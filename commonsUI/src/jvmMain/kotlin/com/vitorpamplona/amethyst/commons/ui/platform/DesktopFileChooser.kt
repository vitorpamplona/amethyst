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
package com.vitorpamplona.amethyst.commons.ui.platform

import com.vitorpamplona.amethyst.commons.service.portal.FileChooserPortal
import com.vitorpamplona.amethyst.commons.service.portal.FileFilter
import com.vitorpamplona.amethyst.commons.service.portal.FlatpakSandbox
import com.vitorpamplona.amethyst.commons.service.portal.PortalUnavailableException
import com.vitorpamplona.quartz.utils.Log
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The desktop's file dialogs, for every picker in the app.
 *
 * Inside a Flatpak ([FileChooserPortal.preferred]) they go through the XDG file chooser portal:
 * the sandbox holds no `--filesystem` permission, so an AWT dialog there would see nothing of the
 * user's files, while the portal's dialog runs outside the sandbox and hands back each chosen file.
 * Elsewhere, or when no portal answers, they are AWT's [FileDialog], opened through
 * [showModalDialog]; except a save inside a Flatpak, which then saves nothing ([saveFile]).
 *
 * One dialog at a time: the portal's has no parent window to be modal to, so the app stays
 * clickable behind it, and a second click while one is open gets nothing instead of a second dialog.
 */
object DesktopFileChooser {
    private const val TAG = "DesktopFileChooser"

    private val open = AtomicBoolean(false)

    // Runs [block] unless a dialog is already open; [busy] otherwise.
    private inline fun <T> oneAtATime(
        busy: T,
        block: () -> T,
    ): T {
        if (!open.compareAndSet(false, true)) {
            Log.d(TAG) { "A file dialog is already open" }
            return busy
        }
        try {
            return block()
        } finally {
            open.set(false)
        }
    }

    /**
     * Files to open: one, or several when [multiple]. [filter] narrows what the dialog shows (AWT
     * honours only its extensions, and shows everything when it names MIME types). Empty when the
     * user cancelled.
     */
    suspend fun openFiles(
        title: String,
        multiple: Boolean = false,
        filter: FileFilter? = null,
        owner: () -> Frame? = { null },
    ): List<File> =
        oneAtATime(emptyList()) {
            if (FileChooserPortal.preferred) {
                try {
                    return@oneAtATime FileChooserPortal.openFiles(title, multiple, listOfNotNull(filter))
                } catch (e: PortalUnavailableException) {
                    Log.w(TAG, "No file chooser portal; using AWT's dialog", e)
                }
            }
            showModalDialog {
                val dialog =
                    FileDialog(owner(), title, FileDialog.LOAD).apply {
                        isMultipleMode = multiple
                        filter?.let(::awtFilter)?.let { filenameFilter = it }
                    }
                dialog.isVisible = true
                dialog.files?.toList().orEmpty()
            }
        }

    /**
     * Where to save a file, offering [suggestedName] ([currentFolder] is a hint only the portal
     * takes). Null when the user cancelled. The file may not exist yet, and a file the portal
     * returned may be the only one this process can write in its folder: write it in place, or stage
     * the bytes somewhere else and copy them over.
     *
     * Null too inside a Flatpak with no portal to ask: AWT's dialog there shows the sandbox's own
     * folders, whose files are gone once the app exits, so a save into them would look done and be lost.
     */
    suspend fun saveFile(
        title: String,
        suggestedName: String? = null,
        currentFolder: File? = null,
        owner: () -> Frame? = { null },
    ): File? =
        oneAtATime(null) {
            if (FileChooserPortal.preferred) {
                try {
                    return@oneAtATime FileChooserPortal.saveFile(title, suggestedName, currentFolder)
                } catch (e: PortalUnavailableException) {
                    if (FlatpakSandbox.isActive) {
                        Log.e(TAG, "No file chooser portal in the Flatpak: nowhere to save that outlives the sandbox", e)
                        return@oneAtATime null
                    }
                    Log.w(TAG, "No file chooser portal; using AWT's dialog", e)
                }
            }
            showModalDialog {
                val dialog =
                    FileDialog(owner(), title, FileDialog.SAVE).apply {
                        suggestedName?.let { file = it }
                    }
                dialog.isVisible = true
                val name = dialog.file ?: return@showModalDialog null
                File(dialog.directory ?: return@showModalDialog null, name)
            }
        }

    /** A filter of [extensions] (no dot), named after them so it needs no translation. */
    fun extensions(extensions: Collection<String>): FileFilter = FileFilter(extensions.joinToString(", ") { "*.$it" }, extensions)

    /**
     * A filter for [mimeTypes] (blank ones skipped); null (show everything) when none is left or any
     * of them is the any-type wildcard, so a list that adds the wildcard to `application/json` still
     * shows every file.
     */
    fun mimeTypes(mimeTypes: Collection<String>): FileFilter? {
        val types = mimeTypes.map { it.trim() }.filter { it.isNotEmpty() }
        if (types.isEmpty() || ANY_TYPE in types) return null
        return FileFilter(types.joinToString(", "), mimeTypes = types)
    }

    /** The MIME wildcard that takes any file. */
    const val ANY_TYPE = "*/*"

    /** [filter] for AWT: its extensions; null (show everything) when it has none or names MIME types. */
    private fun awtFilter(filter: FileFilter): FilenameFilter? {
        if (filter.extensions.isEmpty() || filter.mimeTypes.isNotEmpty()) return null
        val wanted = filter.extensions.map { it.removePrefix(".").lowercase() }.toSet()
        return FilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in wanted }
    }
}
