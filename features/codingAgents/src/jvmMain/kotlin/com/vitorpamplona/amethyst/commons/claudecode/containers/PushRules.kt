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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import com.vitorpamplona.amethyst.commons.claudecode.PushGuard
import com.vitorpamplona.amethyst.commons.claudecode.PushScope

/** One ref a push wants to change: from [oldId] to [newId], all zeros for a ref that isn't there. */
data class RefUpdate(
    val oldId: String,
    val newId: String,
    val ref: String,
) {
    val isDelete get() = newId.all { it == '0' }
    val isCreate get() = oldId.all { it == '0' }
}

/**
 * The push guard's rules ([PushGuard.script]) as the GitHub proxy applies them to a push's ref
 * updates: only branches; never a deletion; never a protected branch; the session's own branches
 * in any way; the branches it may only move forward, and new `agent/…` / `claude/…` ones, only
 * forward. [isAncestor] says whether the old commit is in the new one's history, read from the
 * pushed objects themselves.
 */
object PushRules {
    /** Why [update] is refused, in the guard's words; null when it may go. */
    fun refusal(
        scope: PushScope,
        update: RefUpdate,
        isAncestor: (old: String, new: String) -> Boolean,
    ): String? {
        val ref = update.ref
        if (ref.startsWith("refs/tags/")) return "$ref: publishing a tag is the user's to do; if they asked you to, call create_tag"
        if (!ref.startsWith("refs/heads/")) return "$ref: only branches are pushed"
        val branch = ref.removePrefix("refs/heads/")
        return when {
            update.isDelete -> {
                "$branch: deleting a branch is the user's to do; if they asked you to, call delete_branch"
            }

            branch in scope.protectedBranches -> {
                "$branch: the default branch only moves by the user's hand"
            }

            branch in scope.ownBranches -> {
                null
            }

            branch in scope.forwardBranches -> {
                if (!update.isCreate && !isAncestor(update.oldId, update.newId)) "$branch: the remote had it before this session started, so it only moves forward" else null
            }

            PushGuard.AGENT_BRANCH_PREFIXES.any { branch.startsWith(it) } -> {
                if (!update.isCreate && !isAncestor(update.oldId, update.newId)) "$branch: not this session's branch, so it only moves forward" else null
            }

            else -> {
                "$branch: not this session's branch; push yours or a new ${PushGuard.AGENT_BRANCH_PREFIXES.joinToString(" or ") { "$it…" }} branch"
            }
        }
    }

    /** Whether any of [updates] needs [isAncestor]: only those need the pushed objects read. */
    fun needsHistory(
        scope: PushScope,
        updates: List<RefUpdate>,
    ): Boolean =
        updates.any { u ->
            val branch = u.ref.removePrefix("refs/heads/")
            u.ref.startsWith("refs/heads/") && !u.isDelete && !u.isCreate && branch !in scope.ownBranches && branch !in scope.protectedBranches
        }
}
