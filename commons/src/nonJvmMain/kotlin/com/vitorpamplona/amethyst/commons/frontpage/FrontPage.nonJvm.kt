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
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

/**
 * The writer's Chat Completions call over Ktor (iOS, the web), the same steps as the JVM's
 * (FrontPageNetwork.jvmAndroid.kt): a stream first; once more whole where the provider refuses to
 * stream; and once more without the limit and Deep where it refuses those.
 */
actual suspend fun IRoleBasedHttpClientBuilder.chatComplete(
    key: AgentKeyTag,
    model: String,
    messages: List<ChatMessage>,
    maxTokens: Int?,
    effort: WritingEffort,
    onEvent: (WriterEvent) -> Unit,
): Written {
    val url = rootOf(key) + "/chat/completions"

    /** [plain]: without the limit (Anthropic keeps its required one) and without Deep. */
    fun body(
        stream: Boolean,
        plain: Boolean = false,
    ) = if (plain) chatRequestBody(key.url, model, messages, stream) else chatRequestBody(key.url, model, messages, stream, maxTokens, effort)
    // What a provider might refuse that the request before them didn't carry.
    val extras = (maxTokens != null && !isAnthropic(key.url)) || effort != WritingEffort.STANDARD

    suspend fun whole(response: HttpResponse): Written = readCompletion(response.bodyAsText()).also { onEvent(WriterEvent.Text(it.text, it.text.length)) }

    onEvent(WriterEvent.Sent(streaming = true))
    writerCall(url, key, body(stream = true)) { response ->
        val isStream = response.headers[HttpHeaders.ContentType].orEmpty().contains("text/event-stream")
        when {
            response.status.isSuccess() && isStream -> {
                val reader = StreamReader(onEvent)
                response.readLines(reader::read)
                reader.finish()
            }

            response.status.isSuccess() -> {
                // Asked for a stream, answered whole: the page comes all at once, at the end.
                onEvent(WriterEvent.AllAtOnce)
                whole(response)
            }

            // A provider that refuses streaming says so with one of these; try once without.
            response.status.value !in STREAM_REFUSALS -> {
                throw failure(response)
            }

            else -> {
                null
            }
        }
    }?.let { return it }

    onEvent(WriterEvent.Sent(streaming = false))
    onEvent(WriterEvent.AllAtOnce)
    writerCall(url, key, body(stream = false)) { response ->
        when {
            response.status.isSuccess() -> whole(response)
            !extras || response.status.value !in PLAIN_RETRY -> throw failure(response)
            else -> null
        }
    }?.let { return it }

    // Refused with the limit or Deep: once more as the plain request every provider took.
    onEvent(WriterEvent.Sent(streaming = false))
    return writerCall(url, key, body(stream = false, plain = true)) { response ->
        if (!response.status.isSuccess()) throw failure(response)
        whole(response)
    }
}

/** The statuses a provider refuses an unknown field with, so the plain request is worth one more try. */
private val PLAIN_RETRY = setOf(400, 422)

/** The writer's request: a provider's answer as the writer's failure, an unreachable one as [WriterFailure.UNREACHABLE]. */
private suspend fun <T> IRoleBasedHttpClientBuilder.writerCall(
    url: String,
    key: AgentKeyTag,
    body: String,
    read: suspend (HttpResponse) -> T,
): T =
    try {
        // A page takes minutes to write: no read timeout between streamed chunks of that size.
        post(url, key, body, WRITER_TIMEOUT_MS, read)
    } catch (e: CancellationException) {
        throw e
    } catch (e: WriterException) {
        throw e
    } catch (e: Throwable) {
        // IOException from post, or a browser's fetch that failed (offline, CORS).
        Log.w("FrontPageWriter", "Could not reach the writer", e)
        throw WriterException(WriterFailure.UNREACHABLE)
    }

private suspend fun failure(response: HttpResponse): WriterException = writerExceptionFor(response.status.value, runCatching { response.bodyAsText() }.getOrDefault(""))

private const val WRITER_TIMEOUT_MS = 5 * 60_000L

/** The weather text over the preview role, as on the JVM: https only. */
actual suspend fun IRoleBasedHttpClientBuilder.fetchWeatherText(url: String): String? {
    if (!url.startsWith("https://")) return null
    return try {
        val response = ktorClientForPreview(url).get(url)
        if (response.status.isSuccess()) response.bodyAsText() else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("ObserverWeather", "Could not fetch the weather", e)
        null
    }
}
