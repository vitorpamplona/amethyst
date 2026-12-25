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

import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviewPrompt
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem

/**
 * What a workstream started from a git item tells its agent, beside the workstream's own brief:
 * which item it is for, and what its role lets it do. The first message (the user's, or the
 * policy's) says what to do; this says how far it may go.
 */
object GitItemBriefs {
    fun brief(item: GitWorkItem): String =
        buildString {
            val what = if (item.isIssue) "issue" else "pull request"
            append("This workstream is for a Nostr (NIP-34) $what, event id ${item.id}")
            item.title?.let { append(", \"").append(it).append('"') }
            append(", in the repository ").append(item.repository).append(". ")
            when (item.role) {
                GitAgentRole.WORK -> {
                    if (item.isIssue) {
                        append("Fix it on this workstream's branch. When the work is ready, ask the user to publish it as a pull request; never publish it yourself.")
                    } else {
                        append("The clone is on the pull request's tip. Address what the user asks on this branch; publishing the update is the user's.")
                    }
                }

                GitAgentRole.REVIEW -> {
                    append("Your job is to review it: the clone is on the pull request's tip")
                    item.commit?.let { append(" (").append(it.take(12)).append(')') }
                    append(". Read the change against the default branch, build it and run its tests if you can. ")
                    append(ReviewToolServer.SMALL_FIXES).append(' ')
                    append(GitAgentReviewPrompt.GUIDANCE).append(' ').append(ReviewToolServer.BRIEF)
                }

                GitAgentRole.TRIAGE -> {
                    append(
                        "Your job is to triage it: read the issue and the code it is about, and find what is wrong and where. If " +
                            "the fix is small and plainly right, make it on this workstream's branch and commit it. Otherwise change " +
                            "nothing, and say how big a fix it is and how you would make it. ",
                    )
                    append(ReviewToolServer.TRIAGE_BRIEF)
                }
            }
        }

    /** The first message a repository's policy sends for [item], when no user writes one. */
    fun automatedMessage(
        item: GitWorkItem,
        content: String,
    ): String =
        buildString {
            when (item.role) {
                GitAgentRole.REVIEW -> append("Review this pull request")
                GitAgentRole.TRIAGE -> append("Triage this issue")
                GitAgentRole.WORK -> append("Work on this issue")
            }
            item.title?.let { append(": ").append(it) }
            append(".\n\n")
            if (content.isNotBlank()) append(content.trim().take(MAX_CONTENT)).append("\n\n")
            append("(Started by this repository's agent settings in Amethyst.)")
        }

    private const val MAX_CONTENT = 20_000
}
