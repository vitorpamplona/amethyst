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

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The workstream folders whose files live in a container. A container workstream's volume is
 * mounted inside its container at the same path as the workstream's folder on this computer, so
 * every path the app and the agent use is the same string. Only who reads the files changes: for a
 * folder bound here, the app's git commands run in the container ([GitWorkspace.run]) instead of
 * on this computer, where the folder is empty.
 */
object ContainerFolders {
    /** Folder [root] (and everything under it) lives in [container] of [runtime]. */
    data class Binding(
        val root: File,
        val runtime: ContainerRuntime,
        val container: String,
    )

    private val bindings = ConcurrentHashMap<String, Binding>()

    fun bind(
        root: File,
        runtime: ContainerRuntime,
        container: String,
    ) {
        val key = key(root)
        bindings[key] = Binding(File(key), runtime, container)
    }

    fun unbind(root: File) {
        bindings.remove(key(root))
    }

    /** The binding [dir] is under, or null for a folder of this computer. */
    fun of(dir: File): Binding? {
        if (bindings.isEmpty()) return null
        val path = key(dir)
        return bindings.values.firstOrNull { path == it.root.path || path.startsWith(it.root.path + File.separator) }
    }

    private fun key(dir: File) = dir.absoluteFile.normalize().path

    /** Whether [command] is a git command, which runs where the files are. */
    fun isGit(command: List<String>): Boolean {
        val program = command.firstOrNull() ?: return false
        return program == "git" || File(program).name.let { it == "git" || it == "git.exe" }
    }
}
