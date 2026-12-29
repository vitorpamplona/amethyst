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
package com.vitorpamplona.amethyst.commons.nip34Git.translations

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where a string shows on one preview picture: the preview, and the label's box in its pixels when known. */
@Serializable
class StringPreviewPlace(
    val preview: String,
    /** left, top, right, bottom, in the picture's pixels; null when the label was drawn but not placed. */
    val box: List<Int>? = null,
)

/**
 * The string preview catalog: the app's previews drawn in English, built by commonsUI's
 * `StringPreviewCatalogGenerator`, with the string keys each drew and where. It lets a translator
 * who asks about a key see where it shows without finding the screen in the app.
 */
@Serializable
class StringPreviewCatalog(
    /** Each preview's picture, by preview id. */
    val previews: Map<String, Preview>,
    /** Where each key shows, by key. */
    val keys: Map<String, List<StringPreviewPlace>>,
) {
    @Serializable
    class Preview(
        /** The PNG's file name: its SHA-256, the way a Blossom server names it. */
        val image: String,
        val width: Int,
        val height: Int,
    )

    /** The places [key] shows, placed ones first. */
    fun placesOf(key: String): List<StringPreviewPlace> = keys[key].orEmpty().sortedBy { if (it.box != null) 0 else 1 }

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val MANIFEST = "manifest.json"

        /**
         * Where the published catalog lives (`<url>/manifest.json`, `<url>/<sha256>.png`): none yet.
         * A platform may point at one of its own ([StringPreviewSource]), e.g. a local build.
         */
        val PUBLISHED_URL: String? = null

        private val JSON = Json { ignoreUnknownKeys = true }

        fun parse(json: String): StringPreviewCatalog = JSON.decodeFromString(serializer(), json)
    }
}

/** Reads the catalog's files by name ([StringPreviewCatalog.MANIFEST], a picture); null when it has none. */
fun interface StringPreviewSource {
    suspend fun read(name: String): ByteArray?

    companion object {
        val None = StringPreviewSource { null }
    }
}

/** A label's preview: the picture it shows on and the label's box there. */
class StringPreview(
    val preview: String,
    val png: ByteArray,
    val box: List<Int>?,
)

/** The catalog of [source], read once when first asked. */
class StringPreviews(
    private val source: StringPreviewSource,
) {
    private val mutex = Mutex()
    private var catalog: StringPreviewCatalog? = null
    private var tried = false

    private suspend fun catalog(): StringPreviewCatalog? =
        mutex.withLock {
            if (!tried) {
                tried = true
                catalog =
                    try {
                        source.read(StringPreviewCatalog.MANIFEST)?.decodeToString()?.let(StringPreviewCatalog::parse)
                    } catch (e: CancellationException) {
                        tried = false
                        throw e
                    } catch (e: Exception) {
                        Log.w("StringPreviews", "Could not read the string preview catalog", e)
                        null
                    }
            }
            catalog
        }

    /** The first preview [key] shows on, with its picture; null when the catalog has none. */
    suspend fun of(key: String): StringPreview? {
        val catalog = catalog() ?: return null
        val place = catalog.placesOf(key).firstOrNull() ?: return null
        val image = catalog.previews[place.preview]?.image ?: return null
        val png = mutex.withLock { pictures[image] } ?: source.read(image)?.also { read -> mutex.withLock { keep(image, read) } } ?: return null
        return StringPreview(place.preview, png, place.box)
    }

    /** The last few pictures read: many keys share a preview, and a search asks for several at once. */
    private val pictures = LinkedHashMap<String, ByteArray>()

    private fun keep(
        name: String,
        png: ByteArray,
    ) {
        pictures.remove(name)
        pictures[name] = png
        while (pictures.size > MAX_PICTURES) pictures.remove(pictures.keys.first())
    }

    private companion object {
        const val MAX_PICTURES = 8
    }
}
