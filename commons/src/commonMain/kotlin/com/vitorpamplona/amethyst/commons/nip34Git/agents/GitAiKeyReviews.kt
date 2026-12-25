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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestDiffs
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * What a review on the AI key reads: a pull request's diff, fetched from its clone URLs between
 * [mergeBase] and [headCommit], or a patch's own text ([patch]).
 */
@Immutable
class GitAiReviewDiff(
    val cloneUrls: List<String> = emptyList(),
    val headCommit: String? = null,
    val mergeBase: String? = null,
    val patch: String? = null,
)

/**
 * The reviews running on the user's AI key, by item, on the account's scope so a review goes on
 * after its screen closes. A finished one lands in [GitAgentReviews] as a draft.
 */
object GitAiKeyReviews {
    sealed interface Run {
        data object Running : Run

        data class Failed(
            val reason: String,
        ) : Run
    }

    private val state = MutableStateFlow<Map<HexKey, Run>>(emptyMap())

    val runs: StateFlow<Map<HexKey, Run>> = state.asStateFlow()

    fun start(
        item: Note,
        repository: Address,
        diff: GitAiReviewDiff,
        account: Account,
        http: IRoleBasedHttpClientBuilder,
    ) {
        val event = item.event ?: return
        val key = account.agentKeys.preferred() ?: return
        if (state.value[item.idHex] == Run.Running) return
        state.update { it + (item.idHex to Run.Running) }
        account.scope.launch {
            try {
                val patch =
                    diff.patch?.let(UnifiedDiffParser::parse)
                        ?: GitPullRequestDiffs.load(http, account, diff.cloneUrls, diff.headCommit ?: throw IllegalStateException("The pull request names no commit."), diff.mergeBase)
                if (!patch.hasDiff) throw IllegalStateException("The change has no diff to review.")
                val review =
                    GitAiKeyReviewer.review(
                        http = http,
                        key = key,
                        itemId = event.id,
                        commit = diff.headCommit,
                        title = GitItemTitles.titleOf(item, LocalCache.gitAuthority) ?: "",
                        description = if (diff.patch != null) patch.message else event.content,
                        repository = repository.dTag,
                        patch = patch,
                    )
                GitAgentReviews.put(review)
                state.update { it - item.idHex }
            } catch (e: CancellationException) {
                state.update { it - item.idHex }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "The AI key review failed", e)
                state.update { it + (item.idHex to Run.Failed(e.message ?: e::class.simpleName ?: "")) }
            }
        }
    }

    private const val TAG = "GitAiKeyReviews"
}
