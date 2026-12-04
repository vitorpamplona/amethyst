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
package com.vitorpamplona.amethyst.commons.service.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.toUri
import com.vitorpamplona.amethyst.commons.service.http.EmptyRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomServerResolver
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileSystem
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * A `blossom:` URI's answer is filed under the blob's sha256, where every note naming that hash
 * finds it. The `xs` server hint is anyone's to write, so the bytes a server sends must hash to
 * the name before they are kept, or one note pointing a popular hash at its own server replaces
 * that picture everywhere.
 */
class BlossomFetcherVerifyTest {
    private val real = "the real picture".encodeToByteArray()
    private val sha = sha256(real).toHexKey()
    private val uri = "blossom:$sha.png?xs=evil.example.com"
    private val server = "https://evil.example.com/$sha.png"

    private val loader = ImageLoader.Builder(PlatformContext.INSTANCE).diskCache(null).build()
    private val options = Options(context = PlatformContext.INSTANCE)

    private fun resolver() =
        BlossomServerResolver(
            loggedInUsers = { emptyList() },
            blossomServers = { emptyList() },
            httpClientBuilder = EmptyRoleBasedHttpClientBuilder(),
        ).apply { uriToUrlCache.put(uri, BlossomServerResolver.BlossomUriServer(BlossomUri.parse(uri)!!, server)) }

    private fun serving(bytes: ByteArray): (String, String) -> Fetcher =
        { _, _ ->
            object : Fetcher {
                override suspend fun fetch(): FetchResult = SourceFetchResult(ImageSource(Buffer().write(bytes), FileSystem.SYSTEM), "image/png", DataSource.NETWORK)
            }
        }

    private fun fetcher(
        bytes: ByteArray,
        isEncrypted: (String) -> Boolean = { false },
    ): BlossomFetcher {
        val data: Uri = uri.toUri()
        return BlossomFetcher(options, data, loader, ::resolver, serving(bytes), isEncrypted)
    }

    @Test
    fun aServerThatSendsOtherBytesIsRefused() =
        runTest {
            assertFailsWith<IOException> { fetcher("an attacker's picture".encodeToByteArray()).fetch() }
        }

    @Test
    fun theRealBlobLoads() =
        runTest {
            assertNotNull(fetcher(real).fetch())
        }

    @Test
    fun encryptedMediaIsCheckedByItsDecryptorInstead() =
        runTest {
            assertNotNull(fetcher("decrypted bytes".encodeToByteArray(), isEncrypted = { true }).fetch())
        }
}
