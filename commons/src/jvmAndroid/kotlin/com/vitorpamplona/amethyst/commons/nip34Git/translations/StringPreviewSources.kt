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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.File

/** Where the JVM apps read the string preview catalog from. */
object StringPreviewSources {
    /** Points the app at a catalog of its own: a folder the generator wrote, or a web address. */
    const val OVERRIDE_ENV = "AMETHYST_STRING_PREVIEWS"

    /**
     * The catalog at [location] (a folder or an http(s) address), else at [OVERRIDE_ENV], else the
     * published one; [StringPreviewSource.None] when there is none.
     */
    fun of(
        client: (url: String) -> OkHttpClient,
        location: String? = System.getenv(OVERRIDE_ENV)?.ifBlank { null } ?: StringPreviewCatalog.PUBLISHED_URL,
    ): StringPreviewSource =
        when {
            location == null -> StringPreviewSource.None
            location.startsWith("https://") || location.startsWith("http://") -> web(location.trimEnd('/'), client)
            else -> folder(File(location))
        }

    fun folder(dir: File): StringPreviewSource =
        StringPreviewSource { name ->
            withContext(Dispatchers.IO) { safeName(name)?.let { File(dir, it) }?.takeIf { it.isFile }?.readBytes() }
        }

    fun web(
        baseUrl: String,
        client: (url: String) -> OkHttpClient,
    ): StringPreviewSource =
        StringPreviewSource { name ->
            val file = safeName(name) ?: return@StringPreviewSource null
            val url = "$baseUrl/$file"
            client(url).newCall(Request.Builder().url(url).build()).executeAsync().use { response ->
                if (!response.isSuccessful) return@use null
                withContext(Dispatchers.IO) {
                    // A catalog's files are small: a server sending more isn't one.
                    val body = response.body.source()
                    if (body.request(MAX_BYTES + 1)) null else body.buffer.readByteArray()
                }
            }
        }

    /** Only a plain file name: the manifest names the pictures, and it must not reach outside the catalog. */
    private fun safeName(name: String): String? = name.takeIf { SAFE.matches(it) }

    private val SAFE = Regex("[A-Za-z0-9._-]+")

    private const val MAX_BYTES = 16L * 1024 * 1024
}
