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
package com.vitorpamplona.amethyst.commons.service.uploads

/** What a paste into a composer takes from a clipboard that can offer the same copy in several forms. */
enum class PasteKind {
    /** The media files copied in a file manager. */
    MEDIA_FILES,

    /** The picture itself: a screenshot, or an image copied in a browser or an editor. */
    PICTURE,

    /** The text, as if the field took no media. Also when there is nothing to take. */
    TEXT,
}

private val ADDRESS_SCHEMES = listOf("http://", "https://", "file://", "data:", "blob:")

/** One address and nothing else: what a browser adds as the text of a copied picture. */
private fun isAnAddress(text: String): Boolean {
    val trimmed = text.trim()
    return trimmed.none { it.isWhitespace() } && ADDRESS_SCHEMES.any { trimmed.startsWith(it, ignoreCase = true) }
}

/**
 * Picks the form the user meant to paste, as other apps do:
 *  - Copied media files win over everything: file managers add the names as text and, on macOS, the
 *    file's icon as a picture. Files that are not media ([hasOtherFiles]) paste as that text, never
 *    as the icon.
 *  - Real text wins over a picture: Word and Excel add a rendering of the copied words or cells.
 *  - A picture wins when there is no text, or only an address: "Copy image" in a browser gives the
 *    picture, its HTML and sometimes its URL.
 */
fun pasteKind(
    hasMediaFiles: Boolean,
    hasOtherFiles: Boolean,
    hasPicture: Boolean,
    text: String?,
): PasteKind =
    when {
        hasMediaFiles -> PasteKind.MEDIA_FILES
        hasOtherFiles -> PasteKind.TEXT
        hasPicture && (text.isNullOrBlank() || isAnAddress(text)) -> PasteKind.PICTURE
        else -> PasteKind.TEXT
    }
