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
package com.vitorpamplona.amethyst.commons.service.http

/**
 * The type and file name an encrypted attachment (a NIP-17 DM file, a Marmot or Cordn media)
 * gets once it is decrypted and saved outside of Nostr. Its URL names the ciphertext (a Blossom
 * hash, often with no extension or a `.bin`/`.enc` one), so the name is rebuilt from the type the
 * event declared or, when it declared none, from the decrypted bytes themselves.
 */
object MediaFileTypes {
    /** Types that say nothing about the bytes: the server's guess for a ciphertext. */
    private val UNINFORMATIVE = setOf("application/octet-stream", "binary/octet-stream", "application/binary", "application/unknown")

    /** [mimeType] without its parameters, lowercased; null when blank or uninformative. */
    fun clean(mimeType: String?): String? =
        mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() && '/' in it && it !in UNINFORMATIVE }

    /**
     * The type of a decrypted file: what the event declared, else what its first bytes say.
     * Null when neither knows.
     */
    fun resolve(
        declared: String?,
        head: ByteArray,
    ): String? = clean(declared) ?: sniff(head)

    /** The usual extension of [mimeType], without the dot, or null when it is not a known one. */
    fun extensionFor(mimeType: String?): String? = clean(mimeType)?.let { EXTENSIONS[it] }

    /**
     * The name to save the decrypted file at [url] under: the URL's last path segment without
     * its extension (or [fallbackBase] when there is none), with the extension of [mimeType].
     * Keeps the URL's own extension only when the type has no known one.
     */
    fun fileNameFor(
        url: String,
        mimeType: String?,
        fallbackBase: String = "file",
    ): String {
        val noQuery = url.substringBefore('#').substringBefore('?')
        // The path only: a URL with none ("https://host/") must not be named after its host.
        val schemeEnd = noQuery.indexOf("://")
        val path = if (schemeEnd >= 0) noQuery.substring(schemeEnd + 3).substringAfter('/', "") else noQuery
        val segment = path.trimEnd('/').substringAfterLast('/').substringAfterLast(':')
        val dot = segment.lastIndexOf('.')
        val base = (if (dot > 0) segment.substring(0, dot) else segment).ifBlank { fallbackBase }
        val urlExtension = if (dot > 0) segment.substring(dot + 1).takeIf { it.isNotBlank() } else null
        val extension = extensionFor(mimeType) ?: urlExtension?.takeUnless { it.lowercase() in CIPHERTEXT_EXTENSIONS }
        return if (extension != null) "$base.$extension" else base
    }

    /** Extensions a ciphertext is uploaded under, which say nothing about the decrypted file. */
    private val CIPHERTEXT_EXTENSIONS = setOf("bin", "enc", "encrypted", "aes", "dat")

    /** How many leading bytes [sniff] looks at. */
    const val SNIFF_BYTES = 64

    /** The type the magic number at the start of [head] announces, or null when it is not one we know. */
    fun sniff(head: ByteArray): String? {
        fun at(
            offset: Int,
            vararg bytes: Int,
        ): Boolean = head.size >= offset + bytes.size && bytes.indices.all { head[offset + it].toInt() and 0xFF == bytes[it] }

        fun ascii(
            offset: Int,
            text: String,
        ): Boolean = at(offset, *IntArray(text.length) { text[it].code })

        return when {
            at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
            at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> "image/gif"
            ascii(0, "RIFF") && ascii(8, "WEBP") -> "image/webp"
            ascii(0, "RIFF") && ascii(8, "WAVE") -> "audio/wav"
            ascii(0, "RIFF") && ascii(8, "AVI ") -> "video/x-msvideo"
            ascii(0, "BM") && head.size >= 14 -> "image/bmp"
            at(0, 0x49, 0x49, 0x2A, 0x00) || at(0, 0x4D, 0x4D, 0x00, 0x2A) -> "image/tiff"
            ascii(4, "ftyp") -> isoBrand(head)
            at(0, 0x1A, 0x45, 0xDF, 0xA3) -> if (containsAscii(head, "webm")) "video/webm" else "video/x-matroska"
            ascii(0, "%PDF-") -> "application/pdf"
            ascii(0, "OggS") -> if (containsAscii(head, "OpusHead")) "audio/opus" else "audio/ogg"
            ascii(0, "fLaC") -> "audio/flac"
            ascii(0, "ID3") || at(0, 0xFF, 0xFB) || at(0, 0xFF, 0xF3) || at(0, 0xFF, 0xF2) -> "audio/mpeg"
            at(0, 0xFF, 0xF1) || at(0, 0xFF, 0xF9) -> "audio/aac"
            at(0, 0x50, 0x4B, 0x03, 0x04) -> "application/zip"
            at(0, 0x1F, 0x8B) -> "application/gzip"
            at(0, 0x00, 0x00, 0x01, 0x00) -> "image/x-icon"
            looksLikeSvg(head) -> "image/svg+xml"
            else -> null
        }
    }

    // ISO base media (MP4, MOV, HEIC, AVIF, M4A, 3GP): the major brand right after "ftyp".
    private fun isoBrand(head: ByteArray): String {
        if (head.size < 12) return "video/mp4"
        val brand = head.decodeToString(8, 12).lowercase()
        return when (brand) {
            "qt  " -> "video/quicktime"
            "avif", "avis" -> "image/avif"
            "heic", "heix", "heim", "heis", "hevc", "hevx" -> "image/heic"
            "mif1", "msf1" -> "image/heif"
            "m4a ", "m4b ", "m4p " -> "audio/mp4"
            "3gp4", "3gp5", "3gp6", "3g2a" -> "video/3gpp"
            else -> "video/mp4"
        }
    }

    private fun containsAscii(
        head: ByteArray,
        text: String,
    ): Boolean = head.decodeToString().contains(text)

    private fun looksLikeSvg(head: ByteArray): Boolean {
        val text = head.decodeToString().trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return text.startsWith("<svg") || (text.startsWith("<?xml") && text.contains("<svg"))
    }

    private val EXTENSIONS =
        mapOf(
            "image/jpeg" to "jpg",
            "image/jpg" to "jpg",
            "image/pjpeg" to "jpg",
            "image/png" to "png",
            "image/gif" to "gif",
            "image/webp" to "webp",
            "image/bmp" to "bmp",
            "image/tiff" to "tiff",
            "image/avif" to "avif",
            "image/heic" to "heic",
            "image/heif" to "heif",
            "image/svg+xml" to "svg",
            "image/x-icon" to "ico",
            "image/vnd.microsoft.icon" to "ico",
            "video/mp4" to "mp4",
            "video/x-m4v" to "m4v",
            "video/quicktime" to "mov",
            "video/webm" to "webm",
            "video/x-matroska" to "mkv",
            "video/x-msvideo" to "avi",
            "video/3gpp" to "3gp",
            "video/mpeg" to "mpeg",
            "audio/mpeg" to "mp3",
            "audio/mp3" to "mp3",
            "audio/mp4" to "m4a",
            "audio/x-m4a" to "m4a",
            "audio/m4a" to "m4a",
            "audio/aac" to "aac",
            "audio/ogg" to "ogg",
            "audio/opus" to "opus",
            "audio/wav" to "wav",
            "audio/x-wav" to "wav",
            "audio/wave" to "wav",
            "audio/flac" to "flac",
            "audio/webm" to "weba",
            "application/pdf" to "pdf",
            "application/zip" to "zip",
            "application/gzip" to "gz",
            "application/json" to "json",
            "text/plain" to "txt",
            "text/markdown" to "md",
            "text/html" to "html",
            "text/csv" to "csv",
        )
}
