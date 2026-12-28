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
package com.vitorpamplona.amethyst.commons.gitRepositories

import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/** How a list of repositories shows them. */
object GitRepositoryCards {
    /**
     * Co-maintainers each publish an announcement under the same identifier; once they confirm each
     * other (GitRepositoryMembership) they are one repository, so it gets one card: the newest of
     * their announcements, whose name and description are the repository's current ones. A
     * same-identifier announcement nobody confirmed stays a card of its own.
     */
    fun <T> onePerRepository(
        items: Collection<T>,
        authority: GitAuthority,
        announcementOf: (T) -> GitRepositoryEvent?,
    ): Set<T> {
        val result = LinkedHashSet<T>()
        val byRepository = LinkedHashMap<String, Pair<T, Long>>()
        for (item in items) {
            val event = announcementOf(item)
            val maintainers = event?.let { authority.membership(Address(GitRepositoryEvent.KIND, it.pubKey, it.dTag()))?.confirmedMaintainers }
            if (event == null || maintainers == null || maintainers.size < 2 || event.pubKey !in maintainers) {
                result.add(item)
                continue
            }
            val key = event.dTag() + ":" + maintainers.sorted().joinToString(",")
            val kept = byRepository[key]
            if (kept == null || event.createdAt > kept.second) byRepository[key] = item to event.createdAt
        }
        byRepository.values.mapTo(result) { it.first }
        return result
    }
}
