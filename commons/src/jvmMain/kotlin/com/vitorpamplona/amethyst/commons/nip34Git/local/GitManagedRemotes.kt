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

import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/** A git server of a repository as a remote of a checkout. */
data class GitManagedRemote(
    val name: String,
    val url: String,
)

/**
 * The remotes a checkout of a Nostr repository has, one per server its announcements name, under
 * names of their own so the user's remotes are never touched: `nip34/grasp/<host>` for the
 * selected announcement's GRASP servers (nak's names), `nostr-maintainer/<8 hex>/<host>` for a
 * co-maintainer's, and `nostr-clone/<host>` for the plain hosts of a repository on no GRASP server.
 */
object GitManagedRemotes {
    const val GRASP = "nip34/grasp/"
    const val MAINTAINER = "nostr-maintainer/"
    const val PLAIN = "nostr-clone/"

    /** Where the signed branch tips are kept: `nostr-state/main` in a git command. */
    const val SIGNED_TIPS = "refs/remotes/nostr-state/"

    /** Each server's tags, out of `refs/tags` until the signed state vouches for them. */
    const val SERVER_TAGS = "refs/nostr-server-tags/"

    fun isManaged(name: String) = name.startsWith(GRASP) || name.startsWith(MAINTAINER) || name.startsWith(PLAIN)

    /** What a checkout has to change to match its repository; remotes that are not managed never appear. */
    class Plan(
        val add: List<GitManagedRemote>,
        val setUrl: List<GitManagedRemote>,
        val remove: List<String>,
    ) {
        val isEmpty get() = add.isEmpty() && setUrl.isEmpty() && remove.isEmpty()
    }

    /** The servers of [lead] and the other [confirmed] announcements, the lead's first. Only http(s) ones. */
    fun wanted(
        lead: GitRepositoryEvent,
        confirmed: List<GitRepositoryEvent>,
    ): List<GitManagedRemote> {
        val own = GitMergeTargets.of(listOf(lead)).grasp.map { remote(GRASP, it.cloneUrl) }
        val others =
            confirmed.filter { it.pubKey != lead.pubKey }.flatMap { announcement ->
                GitMergeTargets.of(listOf(announcement)).grasp.map { remote("$MAINTAINER${announcement.pubKey.take(8)}/", it.cloneUrl) }
            }
        val grasp = own + others
        val servers = grasp.ifEmpty { GitMergeTargets.of(listOf(lead) + confirmed).others.map { remote(PLAIN, it) } }
        return servers.filter { GitSafety.isHttpUrl(it.url) }.distinctBy { it.url }.distinctBy { it.name }
    }

    /** The changes that make [existing] (name to URL) hold [wanted]. */
    fun plan(
        wanted: List<GitManagedRemote>,
        existing: Map<String, String>,
    ): Plan {
        val names = wanted.mapTo(HashSet()) { it.name }
        return Plan(
            add = wanted.filter { it.name !in existing },
            setUrl = wanted.filter { existing[it.name] != null && existing[it.name] != it.url },
            remove = existing.keys.filter { isManaged(it) && it !in names }.sorted(),
        )
    }

    private fun remote(
        prefix: String,
        url: String,
    ) = GitManagedRemote(prefix + hostOf(url), url)

    /** `host:8080` as nak writes it in a remote's name, `host__8080`: a refspec can't hold a colon. */
    private fun hostOf(url: String): String =
        url
            .substringAfter("://")
            .substringBefore("/npub1")
            .substringBefore('/')
            .lowercase()
            .replace(":", "__")
            .replace(UNSAFE, "_")
            .replace("..", "_")
            .trim('.', '-')
            .ifEmpty { "server" }

    private val UNSAFE = Regex("[^a-z0-9._-]")
}
