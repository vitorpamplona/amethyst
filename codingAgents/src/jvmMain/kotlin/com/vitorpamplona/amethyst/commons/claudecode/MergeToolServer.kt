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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.cancellation.CancellationException

/** What merging a pull request would do, looked up before the user is asked. */
sealed interface MergePlan {
    /** [card] is what the user approves; [merge] does exactly that, or says what changed since. */
    class Ready(
        val card: ApprovalCard,
        val merge: suspend () -> MergeOutcome,
    ) : MergePlan

    /** It can't be merged now, and why, for the agent to pass on. */
    class Refused(
        val reason: String,
    ) : MergePlan
}

sealed interface MergeOutcome {
    /** What happened, for the agent to tell the user. */
    class Merged(
        val summary: String,
    ) : MergeOutcome

    class Failed(
        val reason: String,
    ) : MergeOutcome
}

/** Merges the pull requests of one place: GitHub ([GitHubMerger]) or Nostr ([NostrMerger]). */
interface PullRequestMerger {
    /** Whether [reference] (a link or an id, as the agent gave it) is one of this place's. */
    fun handles(reference: String): Boolean

    /** Reads the pull request and what merging it would do. Changes nothing. [method]: merge, squash or rebase. */
    suspend fun plan(
        reference: String,
        method: String?,
    ): MergePlan
}

/**
 * How an agent merges a pull request once the user asks it to: [MERGE] looks it up, the app asks
 * the user with what it found ([confirm]), and on their yes the app merges it, through the user's
 * `gh` or by signing with their Nostr key. The agent's own commands still can't merge
 * ([SessionCommandGuard]).
 *
 * The app asks, not the agent's program: a permission mode that asks nothing (a container's
 * bypass) or answers by itself (auto) would otherwise merge on the agent's reading of the chat.
 */
class MergeToolServer(
    private val mergers: () -> List<PullRequestMerger>,
    /** Shows the user the card and waits for their answer; false when they decline or the turn ends. */
    private val confirm: suspend (tool: String, arguments: JsonObject, card: ApprovalCard) -> Boolean,
) : HostToolServer {
    override val name = NAME

    override val tools =
        listOf(
            HostTool(
                MERGE,
                "Merges a pull request, on GitHub or Nostr. The app looks it up, shows the user what would be merged and asks them; " +
                    "on their yes it merges with their own sign-in. Call it only when the user asks you to merge, once per pull " +
                    "request; it is the only way to merge from here (gh pr merge, ngit and amy merges are refused). If the user " +
                    "declines, leave it be.",
                Json
                    .parseToJsonElement(
                        """{"type":"object","properties":{""" +
                            """"pull_request":{"type":"string","description":"A GitHub pull request's URL, or a Nostr proposal's nevent, note or hex event id (a gitworkshop.dev link to it works too)"},""" +
                            """"method":{"type":"string","enum":["merge","squash","rebase"],"description":"GitHub only: how to merge. Leave it out for the repository's default, unless the user said how"}},""" +
                            """"required":["pull_request"]}""",
                    ).jsonObject,
            ),
        )

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool != MERGE) return HostToolResult("No tool named $tool", isError = true)
        val reference = arguments.string("pull_request")?.trim().orEmpty()
        val method = arguments.string("method")?.trim()?.lowercase()
        if (method != null && method !in METHODS) return HostToolResult("The method is one of ${METHODS.joinToString()}.", isError = true)
        val merger =
            mergers().firstOrNull { it.handles(reference) }
                ?: return HostToolResult("Give a GitHub pull request's URL (https://github.com/owner/name/pull/1), or a Nostr proposal's nevent, note or hex event id.", isError = true)
        return try {
            when (val plan = merger.plan(reference, method)) {
                is MergePlan.Refused -> {
                    HostToolResult("Not merged: ${plan.reason}", isError = true)
                }

                is MergePlan.Ready -> {
                    if (!confirm(qualifiedName(MERGE), arguments, plan.card)) {
                        return HostToolResult("Not merged: the user did not approve it. Don't merge it another way.", isError = true)
                    }
                    // One at a time: a second merge into the same branch must see the first.
                    when (val outcome = merging.withLock { plan.merge() }) {
                        is MergeOutcome.Merged -> HostToolResult(outcome.summary)
                        is MergeOutcome.Failed -> HostToolResult("Not merged: ${outcome.reason}", isError = true)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HostToolResult("The merge failed: ${e.message ?: e::class.simpleName}. Check whether it went through before trying again.", isError = true)
        }
    }

    companion object {
        const val NAME = "amethyst-merge"
        const val MERGE = "merge_pull_request"
        private val METHODS = listOf("merge", "squash", "rebase")

        private val merging = Mutex()

        /** Added to a guarded session's instructions when the agent has the tool. */
        const val BRIEF =
            "When the user asks you to merge a pull request, call $MERGE with its link: the app shows them what would be merged " +
                "and merges it once they approve. It is the only way to merge from here; never merge unasked."
    }
}
