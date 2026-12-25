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
package com.vitorpamplona.amethyst.commons.service.uploads.nip96

import com.vitorpamplona.quartz.nip96FileStorage.info.ServerInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The error a refused upload shows. Here and not in commonTest: its text comes from the Compose
 * resources, which the Android host tests cannot load.
 */
class Nip96ClientMessageTest {
    @Test
    fun aRefusedUploadNamesTheServersReason() =
        runTest {
            val transport = FakeNip96Transport()
            transport.postReply = Nip96HttpResponse(413, """{"status":"error","message":"too big"}""")
            val bytes = byteArrayOf(1, 2, 3)

            val error =
                assertFailsWith<RuntimeException> {
                    Nip96Client(transport).upload(bytes, 3, "image/png", null, null, ServerInfo(apiUrl = "https://files.example.com/api"), {}, { _, _, _ -> null })
                }
            assertTrue(error.message.orEmpty().contains("too big"), error.message)
            assertTrue(error.message.orEmpty().contains("files.example.com/api"), error.message)
        }
}
