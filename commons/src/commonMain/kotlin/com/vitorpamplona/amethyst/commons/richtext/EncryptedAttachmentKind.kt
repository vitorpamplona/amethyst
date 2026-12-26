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
package com.vitorpamplona.amethyst.commons.richtext

/** Which viewer an encrypted chat attachment opens in. */
enum class EncryptedAttachmentKind {
    IMAGE,
    AUDIO,
    VIDEO,

    /** Anything no media viewer can show (a vCard, a PDF, an archive): drawn as a file card. */
    FILE,
}

/**
 * The viewer for an encrypted attachment that declares [mimeType] and lives at [url].
 *
 * The encrypted renderers used to split on "image, else video", so a White Noise contact
 * (`m text/vcard`) or any other file landed in the video player as a blank "Media" bubble that
 * buffers forever. A declared type decides; with none, the URL's extension does, and an
 * attachment neither names as media is a file.
 */
fun encryptedAttachmentKind(
    mimeType: String?,
    url: String,
): EncryptedAttachmentKind {
    val mime = normalizeMimeType(mimeType?.ifBlank { null })
    return when {
        RichTextParser.isAudioContent(mime, url) -> EncryptedAttachmentKind.AUDIO
        mime?.startsWith("image/") == true || RichTextParser.isImageUrl(url) -> EncryptedAttachmentKind.IMAGE
        mime == null -> if (RichTextParser.isVideoUrl(url)) EncryptedAttachmentKind.VIDEO else EncryptedAttachmentKind.FILE
        mime.startsWith("video/") || RichTextParser.isHlsMimeType(mime) -> EncryptedAttachmentKind.VIDEO
        else -> EncryptedAttachmentKind.FILE
    }
}
