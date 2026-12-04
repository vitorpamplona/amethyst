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

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What a repository picker offers: the groups saved before, and the repositories to pick from for
 * what is typed (the ones cloned here, the user's GitHub ones, GitHub's search, NIP-34 ones).
 * Shared by the new workstream form and "Add repository", so both pick the same way.
 */
class RepoPickerModel(
    private val service: ClaudeCodeService,
    private val scope: CoroutineScope,
    /** The user's own GitHub repositories ([RepoCatalog.github]). */
    private val github: suspend () -> List<RepoCandidate> = { RepoCatalog.github() },
    /** GitHub's search for what was typed ([RepoCatalog.searchGitHub]). */
    private val searchGitHub: suspend (String) -> List<RepoCandidate> = { RepoCatalog.searchGitHub(it) },
) {
    private val savedGroups = MutableStateFlow(service.agentWorkspaces.groups())

    /** The repository groups saved before, the last used first. */
    val repoGroups: StateFlow<List<RepoGroup>> = savedGroups.asStateFlow()

    /** Saves [urls] under [name], to pick together next time. */
    fun saveGroup(
        name: String,
        urls: List<String>,
    ) {
        val clean = name.trim().ifEmpty { return }
        try {
            service.agentWorkspaces.saveGroup(RepoGroup(clean, urls))
        } catch (e: IOException) {
            Log.w(TAG, "Could not save the group", e)
        }
        savedGroups.value = service.agentWorkspaces.groups()
    }

    fun deleteGroup(name: String) {
        try {
            service.agentWorkspaces.deleteGroup(name)
        } catch (e: IOException) {
            Log.w(TAG, "Could not remove the group", e)
        }
        savedGroups.value = service.agentWorkspaces.groups()
    }

    private val repoQuery = MutableStateFlow("")
    private val localRepos = MutableStateFlow<List<RepoCandidate>>(emptyList())
    private val myGitHubRepos = MutableStateFlow<List<RepoCandidate>>(emptyList())
    private val foundGitHubRepos = MutableStateFlow<List<RepoCandidate>>(emptyList())
    private val nostrRepos = MutableStateFlow<List<RepoCandidate>>(emptyList())
    private var searchJob: Job? = null

    /** When [loadRepoCatalog] last read the sources, to read them again only after [CATALOG_TTL_MS]. */
    private var catalogLoadedAt = 0L

    private val _searchingGitHub = MutableStateFlow(false)

    /** Whether GitHub is being searched for what was typed. */
    val searchingGitHub: StateFlow<Boolean> = _searchingGitHub.asStateFlow()

    /**
     * The repositories to pick from for what is typed: the ones cloned here first, most used
     * first; then the user's GitHub repositories and GitHub's search; then NIP-34 ones.
     */
    val repoCandidates: StateFlow<List<RepoCandidate>> =
        combine(repoQuery, localRepos, myGitHubRepos, foundGitHubRepos, nostrRepos) { query, local, mine, found, nostr ->
            RepoCatalog.merge(query, local, mine, nostr, found)
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Reads what the picker offers: the mirrors and their use, the NIP-34 repositories seen, the user's GitHub ones. */
    fun loadRepoCatalog() {
        // `gh repo list` goes to the network: once in a while, not on every New workstream.
        val now = System.currentTimeMillis()
        if (now - catalogLoadedAt < CATALOG_TTL_MS) return
        catalogLoadedAt = now
        scope.launch {
            localRepos.value = withContext(Dispatchers.IO) { RepoCatalog.local(service.agentWorkspaces) }
            nostrRepos.value = withContext(Dispatchers.Default) { RepoCatalog.nostr() }
            myGitHubRepos.value = github()
        }
    }

    /** Filters the picker by [text], and searches GitHub for it once the typing pauses. */
    fun searchRepos(text: String) {
        repoQuery.value = text
        searchJob?.cancel()
        foundGitHubRepos.value = emptyList()
        val query = text.trim()
        // A URL is added as it is; a short word would match half of GitHub.
        if (query.length < 3 || query.contains("://") || query.contains('@')) {
            _searchingGitHub.value = false
            return
        }
        searchJob =
            scope.launch {
                delay(SEARCH_DELAY_MS)
                _searchingGitHub.value = true
                try {
                    foundGitHubRepos.value = searchGitHub(query)
                } finally {
                    // A search the typing replaced must not hide the spinner of the one now running.
                    if (searchJob === currentCoroutineContext()[Job]) _searchingGitHub.value = false
                }
            }
    }

    companion object {
        private const val TAG = "RepoPickerModel"
        private const val SEARCH_DELAY_MS = 400L
        private const val CATALOG_TTL_MS = 5 * 60_000L
    }
}
