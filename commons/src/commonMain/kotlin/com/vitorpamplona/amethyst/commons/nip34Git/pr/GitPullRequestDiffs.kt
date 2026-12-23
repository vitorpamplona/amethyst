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
package com.vitorpamplona.amethyst.commons.nip34Git.pr

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip34Git.GitPrivateRepositoryAuth
import com.vitorpamplona.amethyst.commons.nip34Git.gitHttpTransport
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * A pull request's diff, computed over git smart HTTP (base = merge base, head = its tip), and the
 * last few computed. Head and base are content addresses, so an entry never goes stale; a handful
 * is enough to come back to a pull request, or review it, without fetching it again.
 */
object GitPullRequestDiffs {
    private const val MAX = 4

    // In insertion order, a read moving its key to the end: the first key is the least recently used.
    private val diffs = LinkedHashMap<Pair<String, String?>, ParsedPatch>(MAX)
    private val lock = KmpLock()

    fun get(
        head: String,
        base: String?,
    ): ParsedPatch? =
        lock.withLock {
            val key = head to base
            diffs.remove(key)?.also { diffs[key] = it }
        }

    fun put(
        head: String,
        base: String?,
        patch: ParsedPatch,
    ) = lock.withLock {
        val key = head to base
        diffs.remove(key)
        diffs[key] = patch
        while (diffs.size > MAX) diffs.remove(diffs.keys.first())
    }

    /** The http(s) clone URLs to try, each also with `.git` when it lacks it. */
    fun candidateUrls(cloneUrls: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in cloneUrls) {
            val url = raw.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            out.add(url)
            if (!url.removeSuffix("/").endsWith(".git")) out.add(url.removeSuffix("/") + ".git")
        }
        return out.toList()
    }

    /** The diff from the cache, else computed from the first of [cloneUrls] that serves it (and cached). */
    suspend fun load(
        http: IRoleBasedHttpClientBuilder,
        account: Account,
        cloneUrls: List<String>,
        headCommit: String,
        mergeBase: String?,
    ): ParsedPatch {
        get(headCommit, mergeBase)?.let { return it }
        val patch = compute(http, account, candidateUrls(cloneUrls), headCommit, mergeBase)
        put(headCommit, mergeBase, patch)
        return patch
    }

    private suspend fun compute(
        http: IRoleBasedHttpClientBuilder,
        account: Account,
        candidates: List<String>,
        headCommit: String,
        mergeBase: String?,
    ): ParsedPatch =
        withContext(Dispatchers.IO) {
            val client = GitHttpClient(http.gitHttpTransport(), GitPrivateRepositoryAuth(account.signer))
            var lastError: Exception? = null
            for (url in candidates) {
                try {
                    return@withContext client.computeDiff(url, headCommit, mergeBase?.takeIf { it.isNotBlank() })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("no usable clone URL")
        }
}
