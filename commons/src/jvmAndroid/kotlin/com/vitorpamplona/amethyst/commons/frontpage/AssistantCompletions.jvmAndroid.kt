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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.IOException
import java.util.concurrent.TimeUnit

actual suspend fun IRoleBasedHttpClientBuilder.postChatCompletion(
    key: AgentKeyTag,
    body: String,
    onText: ((String) -> Unit)?,
): String =
    withContext(Dispatchers.IO) {
        val url =
            try {
                root(key) + "/chat/completions"
            } catch (e: WriterException) {
                throw IOException("This key's address isn't secure (http to another computer), so it isn't used.")
            }

        fun request(json: String) =
            try {
                Request
                    .Builder()
                    .url(url)
                    .post(json.toRequestBody(JSON_TYPE))
                    .auth(key)
                    .build()
            } catch (e: IllegalArgumentException) {
                throw IOException("The key's address isn't a valid URL: ${key.url}")
            }
        val client = okHttpClientForMoney(url).newBuilder().readTimeout(3, TimeUnit.MINUTES).build()
        if (onText != null) {
            val call = client.newCall(request(streamingRequestBody(body)))
            call.executeAsync().use { response ->
                val isStream =
                    response.body
                        .contentType()
                        ?.toString()
                        .orEmpty()
                        .contains("text/event-stream")
                when {
                    response.isSuccessful && isStream -> return@withContext call.stoppable { readStream(response, onText) }
                    response.code !in STREAM_REFUSALS -> return@withContext call.stoppable { readWhole(response) }
                }
            }
        }
        val call = client.newCall(request(body))
        call.executeAsync().use { response -> call.stoppable { readWhole(response) } }
    }

private fun readWhole(response: Response): String {
    val text = response.body.string()
    if (!response.isSuccessful) throw IOException("The AI provider answered ${response.code}: ${text.take(400)}")
    return text
}

private fun readStream(
    response: Response,
    onText: (String) -> Unit,
): String {
    val stream = ChatCompletionStream(onText)
    val source = response.body.source()
    while (true) {
        val line = source.readUtf8Line() ?: break
        if (stream.read(line)) break
    }
    return stream.finish()
}

private val JSON_TYPE = "application/json".toMediaType()
