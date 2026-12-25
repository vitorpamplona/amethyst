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

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.claudecode.containers.RuntimeInfo
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** What the storage screen says about containers. */
@Immutable
data class ContainersState(
    /** Null when no runtime answers. */
    val runtime: RuntimeInfo?,
    val installed: Boolean,
    val workstreams: Int,
    val running: Int,
    val setupImages: Int,
    /** Containers and volumes no workstream owns. */
    val leftovers: List<String>,
    val hasLogin: Boolean,
)

/** The Containers part of the storage screen: the runtime, the images, and what is left behind. */
class ClaudeCodeContainersViewModel(
    private val service: ClaudeCodeService,
) : ViewModel() {
    private val containers get() = service.agentContainers

    private val _state = MutableStateFlow<ContainersState?>(null)
    val state: StateFlow<ContainersState?> = _state.asStateFlow()

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    /** The image build's last lines while Rebuild runs. */
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val runtime = containers.runtime()
            val info = runtime?.info()
            val mine = service.agentWorkspaces.list().mapNotNull { it.container }
            _state.value =
                ContainersState(
                    runtime = info,
                    installed = runtime != null,
                    workstreams = mine.size,
                    running = if (info != null) mine.count { runtime.state(it.name) == "running" } else 0,
                    setupImages = if (info != null) containers.setupImages().size else 0,
                    leftovers = if (info != null) containers.leftovers(mine.map { it.name }.toSet()) else emptyList(),
                    hasLogin = containers.credentials.hasClaudeLogin(),
                )
        }
    }

    private fun work(block: () -> Unit) {
        if (_working.value) return
        _working.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: IOException) {
                Log.w("Containers", "Containers action failed", e)
                _log.value = _log.value + (e.message ?: "failed")
            } finally {
                _working.value = false
                refresh()
            }
        }
    }

    fun rebuildImage() =
        work {
            _log.value = emptyList()
            containers.rebuildImage { line -> _log.value = (_log.value + line).takeLast(8) }
        }

    fun clearSetupImages() = work { containers.clearSetupImages() }

    fun removeLeftovers() = work { _state.value?.leftovers?.let(containers::removeLeftovers) }

    fun saveToken(token: String) = work { containers.credentials.saveClaudeToken(token) }
}
