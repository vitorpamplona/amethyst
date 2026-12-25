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
package com.vitorpamplona.amethyst.commons.nip34Git.agents

import com.vitorpamplona.amethyst.commons.frontpage.isAnthropic
import com.vitorpamplona.amethyst.commons.frontpage.isOpenAI
import com.vitorpamplona.amethyst.commons.frontpage.listChatModelIds
import com.vitorpamplona.amethyst.commons.frontpage.postChatCompletion
import com.vitorpamplona.amethyst.commons.frontpage.rankModels
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okio.IOException

/**
 * A pull request review on the user's own AI key (NIP-FA), on any platform: one request with the
 * diff, answered with a verdict, a summary and inline comments ([GitAgentReviewPrompt]). It reads
 * only the diff, with no clone to build or test, and publishes nothing: the answer becomes a draft
 * in [GitAgentReviews] for the user to take as their review, change, or discard.
 */
object GitAiKeyReviewer {
    /** The most an answer may take: a summary and a few dozen comments. */
    private const val MAX_OUTPUT_TOKENS = 8_000

    /** The model a review uses: the provider's strongest chat model, as the Observer ranks them. */
    fun pickModel(ids: List<String>): String? = rankModels(ids).firstOrNull()

    suspend fun review(
        http: IRoleBasedHttpClientBuilder,
        key: AgentKeyTag,
        itemId: HexKey,
        commit: String?,
        title: String,
        description: String,
        repository: String,
        patch: ParsedPatch,
    ): GitAgentReview {
        val model = pickModel(http.listChatModelIds(key)) ?: throw IOException("This AI key's provider lists no model to review with.")
        val body =
            buildJsonObject {
                put("model", model)
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "system")
                        put("content", GitAgentReviewPrompt.SYSTEM_MESSAGE)
                    }
                    addJsonObject {
                        put("role", "user")
                        put("content", GitAgentReviewPrompt.userMessage(title, description, repository, patch))
                    }
                }
                if (isAnthropic(key.url)) put("max_tokens", MAX_OUTPUT_TOKENS)
                if (isOpenAI(key.url)) put("max_completion_tokens", MAX_OUTPUT_TOKENS)
            }
        val answer = answerText(http.postChatCompletion(key, body.toString()))
        val parsed = GitAgentReviewPrompt.parseAnswer(answer) ?: throw IOException("The model's answer had no review in it.")
        return GitAgentReview(
            itemId = itemId,
            commit = commit,
            verdict = parsed.verdict.code,
            summary = parsed.summary,
            comments = GitAgentReviewPrompt.onDiff(parsed.comments, patch),
            by = model,
            createdAt = TimeUtils.now(),
        )
    }

    /** The text of a chat-completions response: its first choice's content, a string or a list of text parts. */
    fun answerText(response: String): String {
        val obj =
            try {
                Json.parseToJsonElement(response) as? JsonObject
            } catch (e: IllegalArgumentException) {
                throw IOException("The AI provider's answer wasn't JSON.", e)
            } ?: throw IOException("The AI provider sent no answer.")
        (obj["error"] as? JsonObject)?.let { throw IOException((it["message"] as? JsonPrimitive)?.contentOrNull ?: it.toString()) }
        val message = ((obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject ?: throw IOException("The AI provider sent no answer.")
        return when (val content = message["content"]) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            is JsonArray -> content.joinToString("") { part -> ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }
            else -> ""
        }
    }
}
