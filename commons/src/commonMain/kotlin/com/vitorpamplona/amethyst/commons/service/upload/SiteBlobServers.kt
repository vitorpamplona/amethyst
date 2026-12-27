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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.BlobFetcher
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.StaticSiteResolution
import com.vitorpamplona.quartz.nip5aStaticWebsites.resolver.StaticSiteResolver
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Blossom servers a site's files are looked for on: the ones its manifest [named] first, and only
 * when a file is on none of them the [others] (the author's kind 10063 list, then what the caller
 * adds), asked for once. A manifest needs no `server` tag at all.
 */
class SiteBlobServers(
    val named: List<String>,
    private val others: suspend () -> List<String> = { emptyList() },
) {
    private val lock = Mutex()
    private var found: List<String>? = null

    private suspend fun others(): List<String> = lock.withLock { found ?: (others.invoke() - named.toSet()).distinct().also { found = it } }

    /** Every server there is to ask, once [others] had to be looked up; before that, the [named] ones. */
    val known: List<String> get() = named + found.orEmpty()

    /** Whether there is no server to ask at all. */
    suspend fun isEmpty(): Boolean = named.isEmpty() && others().isEmpty()

    /** [attempt] on the named servers, then on the others, until one gives an answer. */
    suspend fun <T : Any> firstOf(attempt: suspend (servers: List<String>) -> T?): T? {
        if (named.isNotEmpty()) attempt(named)?.let { return it }
        val more = others()
        return if (more.isEmpty()) null else attempt(more)
    }

    /** [StaticSiteResolver.resolve] over all of them. */
    suspend fun resolve(
        requestPath: String,
        paths: List<PathTag>,
        fetch: BlobFetcher,
    ): StaticSiteResolution {
        var last: StaticSiteResolution? = null
        val answer =
            firstOf { servers ->
                val resolution = StaticSiteResolver.resolve(requestPath, paths, servers, fetch)
                last = resolution
                resolution.takeUnless { it is StaticSiteResolution.Unresolvable }
            }
        return answer ?: last ?: StaticSiteResolver.resolve(requestPath, paths, emptyList(), fetch)
    }
}
