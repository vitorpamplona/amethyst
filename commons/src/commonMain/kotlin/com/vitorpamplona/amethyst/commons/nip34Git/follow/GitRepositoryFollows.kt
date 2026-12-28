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
package com.vitorpamplona.amethyst.commons.nip34Git.follow

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.utils.TimeUtils

/** Changes to the list of followed repositories (kind 10018), as the app's star and `amy git follow` both make them. */
object GitRepositoryFollows {
    /**
     * [list] with [repository] added, or a new list holding it: in the encrypted section for a
     * private repository (GRASP-08), whose coordinate must not appear in public tags, else publicly.
     */
    suspend fun follow(
        list: GitRepositoryListEvent?,
        repository: AddressBookmark,
        isPrivate: Boolean,
        signer: NostrSigner,
    ): GitRepositoryListEvent =
        when {
            list != null -> GitRepositoryListEvent.add(earlierVersion = list, repository = repository, isPrivate = isPrivate, signer = signer)
            isPrivate -> GitRepositoryListEvent.create(privateRepositories = listOf(repository), signer = signer)
            else -> GitRepositoryListEvent.create(publicRepositories = listOf(repository), signer = signer)
        }

    /** [list] without [repository], from the private section too when it is [followedPrivately]. Null when it wasn't there. */
    suspend fun unfollow(
        list: GitRepositoryListEvent,
        repository: AddressBookmark,
        followedPrivately: Boolean,
        signer: NostrSigner,
    ): GitRepositoryListEvent? {
        if (followedPrivately) return GitRepositoryListEvent.remove(list, repository, signer)
        val newTags = list.tags.remove(repository.toTagIdOnly())
        if (newTags.size == list.tags.size) return null
        return GitRepositoryListEvent.resign(content = list.content, tags = newTags, signer = signer, createdAt = TimeUtils.nextCreatedAt(list.createdAt))
    }
}
