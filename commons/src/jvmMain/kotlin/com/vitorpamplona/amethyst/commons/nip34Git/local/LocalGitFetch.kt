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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** Runs a blocking git command off the caller's thread; cancelling the caller stops the command. */
internal suspend fun <T> blockingGit(work: () -> T): T = runInterruptible(Dispatchers.IO) { work() }

/** What became of fetching from one server; [error] is null when it answered. */
class GitServerFetch(
    val remote: GitManagedRemote,
    val error: String?,
)

/** How long a server may say nothing. git's own limits start only once it is connected, and connecting may take minutes to fail. */
class GitPatience(
    /** Before the next server is tried beside it, when any one of them will do. */
    val tryNextMillis: Long = 10_000,
    /** Before one that never said anything is given up on. */
    val giveUpMillis: Long = 30_000,
)

/** What came of asking servers for the same history: those that were [tried], the one that had it last if any did, and those never needed. */
class GitFirstFetch(
    val tried: List<GitServerFetch>,
    val untried: List<GitManagedRemote>,
)

/** One fetch from [server]. */
private class Attempt(
    val server: GitManagedRemote,
    private val patience: GitPatience,
    private val fetch: suspend (GitManagedRemote, GitActivity) -> GitOutput,
) {
    val activity = GitActivity()

    suspend fun run(): GitServerFetch =
        coroutineScope {
            val work = async { fetch(server, activity) }
            var output: GitOutput? = null
            while (output == null && (activity.answered || activity.quietMillis() < patience.giveUpMillis)) {
                output = withTimeoutOrNull(TICK_MILLIS) { work.await() }
            }
            if (output == null) work.cancelAndJoin()
            GitServerFetch(server, if (output == null) "sent nothing for ${patience.giveUpMillis / 1_000}s" else output.reason().takeUnless { output.ok })
        }
}

private const val TICK_MILLIS = 200L

private fun LocalGitRepository.attempt(
    server: GitManagedRemote,
    timeoutSeconds: Long?,
    showProgress: Boolean,
    patience: GitPatience,
    authorization: (suspend (String) -> String?)?,
) = Attempt(server, patience) { remote, activity -> fetch(remote, timeoutSeconds, showProgress, activity, authorization) }

/**
 * Fetches from the first of [servers] that has the repository, so the same history isn't downloaded
 * from every one. They are tried in turn; when none of those tried has said anything for a while, the
 * next is tried beside them, and the first to finish ends the others.
 */
suspend fun LocalGitRepository.fetchFirst(
    servers: List<GitManagedRemote>,
    timeoutSeconds: Long? = null,
    showProgress: Boolean = true,
    patience: GitPatience = GitPatience(),
    authorization: (suspend (String) -> String?)? = null,
): GitFirstFetch =
    coroutineScope {
        val untried = ArrayDeque(servers)
        val running = LinkedHashMap<Attempt, Deferred<GitServerFetch>>()
        val tried = ArrayList<GitServerFetch>()
        while (tried.none { it.error == null } && (running.isNotEmpty() || untried.isNotEmpty())) {
            if (untried.isNotEmpty() && running.keys.all { it.activity.quietMillis() >= patience.tryNextMillis }) {
                start(attempt(untried.removeFirst(), timeoutSeconds, showProgress, patience, authorization), running)
            }
            withTimeoutOrNull(TICK_MILLIS) { select { running.values.forEach { work -> work.onAwait {} } } }
            running.filterValues { it.isCompleted }.forEach { (attempt, work) ->
                running -= attempt
                tried += work.await()
            }
        }
        running.forEach { (attempt, work) ->
            work.cancelAndJoin()
            tried += GitServerFetch(attempt.server, "stopped: it had gone quiet, and another server was done first")
        }
        GitFirstFetch(tried, untried)
    }

private fun CoroutineScope.start(
    attempt: Attempt,
    running: MutableMap<Attempt, Deferred<GitServerFetch>>,
) {
    running[attempt] = async { attempt.run() }
}

/**
 * Fetches this checkout from each of [servers], all at once. A repository with no commit yet takes
 * the history from one first ([fetchFirst]), and then only what differs from the rest.
 */
suspend fun LocalGitRepository.fetchAll(
    servers: List<GitManagedRemote>,
    timeoutSeconds: Long? = null,
    showProgress: Boolean = true,
    patience: GitPatience = GitPatience(),
    authorization: (suspend (String) -> String?)? = null,
): List<GitServerFetch> {
    val first = if (isEmpty()) fetchFirst(servers, timeoutSeconds, showProgress, patience, authorization) else GitFirstFetch(emptyList(), servers)
    val rest = coroutineScope { first.untried.map { async { attempt(it, timeoutSeconds, showProgress, patience, authorization).run() } }.awaitAll() }
    return (first.tried + rest).sortedBy { servers.indexOf(it.remote) }
}
