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
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import okio.Buffer
import okio.IOException

/** The same headers as the JVM's (FrontPageNetwork.jvmAndroid.kt): a bearer key, and Anthropic's own pair. */
internal fun HttpRequestBuilder.auth(key: AgentKeyTag) {
    if (key.hasKey()) header("Authorization", "Bearer ${key.key}")
    if (isAnthropic(key.url)) {
        if (key.hasKey()) header("x-api-key", key.key)
        header("anthropic-version", "2023-06-01")
    }
}

/** NIP-FA: a key is never sent in cleartext to a host off this device. */
internal fun rootOf(key: AgentKeyTag): String {
    if (!key.isUrlAllowed()) throw WriterException(WriterFailure.INSECURE_URL)
    return key.apiRoot()
}

actual suspend fun IRoleBasedHttpClientBuilder.postChatCompletion(
    key: AgentKeyTag,
    body: String,
    onText: ((String) -> Unit)?,
): String {
    val url =
        try {
            rootOf(key) + "/chat/completions"
        } catch (e: WriterException) {
            throw IOException("This key's address isn't secure (http to another computer), so it isn't used.")
        }
    if (onText != null) post(url, key, streamingRequestBody(body)) { readStreamed(it, onText) }?.let { return it }
    return post(url, key, body) { readWhole(it) }
}

/** Sends [body] and hands the open response to [read], so a stream is read as it comes. */
internal suspend fun <T> IRoleBasedHttpClientBuilder.post(
    url: String,
    key: AgentKeyTag,
    body: String,
    timeoutMs: Long = COMPLETION_TIMEOUT_MS,
    read: suspend (HttpResponse) -> T,
): T =
    try {
        ktorClientForMoney(url)
            .preparePost(url) {
                auth(key)
                contentType(ContentType.Application.Json)
                setBody(body)
                // A model can think for minutes before the first byte, as on the JVM.
                timeout { socketTimeoutMillis = timeoutMs }
            }.execute { read(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: WriterException) {
        // The front page's own failures, raised while [read] reads the answer.
        throw e
    } catch (e: Throwable) {
        // A browser's connection that breaks off mid-answer is not an Exception there.
        throw IOException("Could not reach the AI provider: ${e.message}", e)
    }

private suspend fun readWhole(response: HttpResponse): String {
    val text = response.bodyAsText()
    if (!response.status.isSuccess()) throw IOException("The AI provider answered ${response.status.value}: ${text.take(400)}")
    return text
}

/** The streamed answer, the whole one where the provider didn't stream, or null when it refused to. */
private suspend fun readStreamed(
    response: HttpResponse,
    onText: (String) -> Unit,
): String? {
    if (response.status.value in STREAM_REFUSALS) return null
    if (!response.status.isSuccess() || !response.headers["Content-Type"].orEmpty().contains("text/event-stream")) return readWhole(response)
    val stream = ChatCompletionStream(onText)
    response.readLines(stream::read)
    return stream.finish()
}

/** Hands [read] each line of the body as it arrives, until it says the stream ended (true) or the body does. */
internal suspend fun HttpResponse.readLines(read: (String) -> Boolean) {
    val channel = bodyAsChannel()
    val chunk = ByteArray(CHUNK_BYTES)
    // Lines are cut from bytes: a chunk may end inside a character.
    val pending = Buffer()
    while (true) {
        val n = channel.readAvailable(chunk, 0, chunk.size)
        if (n < 0) break
        pending.write(chunk, 0, n)
        while (pending.indexOf(NEW_LINE) >= 0) {
            if (read(pending.readUtf8Line().orEmpty())) return
        }
    }
    // The last line, when the body ends without a newline: whether it ends the stream no longer matters.
    val last = pending.readUtf8Line() ?: return
    if (read(last)) return
}

actual suspend fun IRoleBasedHttpClientBuilder.listAgentModels(key: AgentKeyTag): List<AgentModel> {
    val url = rootOf(key) + "/models"
    val response =
        try {
            ktorClientForMoney(url).get(url) { auth(key) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw WriterException(WriterFailure.UNREACHABLE)
        }
    val text = response.bodyAsText()
    if (!response.status.isSuccess()) throw writerExceptionFor(response.status.value, text)
    return readModels(text)
}

private const val COMPLETION_TIMEOUT_MS = 180_000L
private const val CHUNK_BYTES = 8 * 1024
private const val NEW_LINE = '\n'.code.toByte()
