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
package com.vitorpamplona.amethyst.commons.appupdate

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/**
 * Republishing an app's listing (kind 32267). It is one replaceable event that others read for more
 * than the text a release tool writes: co-publishers (`p`), zap splits, communities (`h`), the
 * platforms of older releases. A listing written from scratch would drop them all.
 */
object SoftwareListings {
    /** The `a` tag of an app's NIP-34 repository, told apart from an `a` pointing at anything else. */
    const val GIT_REPOSITORY_TAG = "a:${GitRepositoryEvent.KIND}"

    /**
     * [fresh] merged over the [published] listing, or null when that would change nothing.
     *
     * The tags [managed] names (by default, those [fresh] has) are [fresh]'s alone, so a field taken
     * out of its source goes away; `f` platforms add up; every other published tag is kept.
     */
    fun next(
        fresh: EventTemplate<SoftwareApplicationEvent>,
        published: SoftwareApplicationEvent?,
        managed: Set<String> = fresh.tags.mapTo(HashSet(), ::nameOf),
    ): EventTemplate<SoftwareApplicationEvent>? {
        if (published == null) return fresh
        val kept = published.tags.filter { nameOf(it) == PLATFORM || nameOf(it) !in managed }
        val seen = HashSet<List<String>>()
        val tags = (fresh.tags.toList() + kept).filter { seen.add(it.asList()) }
        if (fresh.content == published.content && seen == published.tags.mapTo(HashSet()) { it.asList() }) return null
        return EventTemplate(maxOf(fresh.createdAt, published.createdAt + 1), fresh.kind, tags.toTypedArray(), fresh.content)
    }

    private fun nameOf(tag: Array<String>): String {
        val name = tag.firstOrNull().orEmpty()
        return if (name == "a" && tag.getOrNull(1)?.startsWith("${GitRepositoryEvent.KIND}:") == true) GIT_REPOSITORY_TAG else name
    }

    private const val PLATFORM = "f"
}
