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

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.nio.file.Files

/**
 * Applies patches from events (`git format-patch` text) to a checkout with the user's `git am`. It
 * never touches an `am` or rebase the user already has open, and a failed one is undone only when
 * this class started it.
 */
class LocalGitPatches(
    private val git: LocalGit,
    private val dir: File,
) {
    private val repository = LocalGitRepository(git, dir)

    /** Whether the user has an `am` or a rebase waiting to be finished: a new one would fail, and aborting it would lose theirs. */
    fun isSessionOpen(): Boolean =
        listOf("rebase-apply", "rebase-merge").any { name ->
            git.line(dir, "rev-parse", "--git-path", name)?.let { dir.resolve(it).isDirectory } == true
        }

    /** What applying would do, tried on a copy of HEAD's index: no file, commit or index of the checkout changes. */
    class Trial(
        val applies: Boolean,
        /** Whether some patch needed the three-way merge, its context having moved. */
        val threeWay: Boolean,
        val conflicts: List<String>,
        val output: String,
    ) {
        val clean get() = applies && !threeWay
    }

    fun tryOut(patches: List<String>): Trial =
        withFiles(patches) { files, scratch ->
            val index = File(scratch, "index")
            val head = repository.commitOf("HEAD")
            git.runOnIndex(dir, index, "read-tree", head ?: "--empty").orThrow("read-tree")
            var threeWay = false
            val said = StringBuilder()
            for (file in files) {
                if (git.runOnIndex(dir, index, "apply", "--cached", "--", file).ok) continue
                threeWay = true
                val merged = git.runOnIndex(dir, index, "apply", "--cached", "--3way", "--", file)
                said.append(merged.stderr)
                val conflicts =
                    git
                        .runOnIndex(dir, index, "ls-files", "--unmerged", "-z")
                        .stdout
                        .split('\u0000')
                        .mapNotNull { it.substringAfter('\t', "").takeIf { path -> path.isNotEmpty() } }
                        .distinct()
                if (!merged.ok || conflicts.isNotEmpty()) return@withFiles Trial(false, conflicts.isNotEmpty(), conflicts, said.toString())
            }
            Trial(true, threeWay, emptyList(), said.toString())
        }

    /** What `git am` left. [commits] are the ones it made, oldest first. */
    class Applied(
        val ok: Boolean,
        val commits: List<String>,
        val conflicts: List<String>,
        /** Whether a stopped `am` was left open for `git am --continue` or `--abort`. */
        val sessionOpen: Boolean,
        val output: String,
    )

    /**
     * Commits [patches] in order. When one stops, the whole run is undone, unless [keepSession]:
     * then the conflict is in the files, to be resolved. Call [isSessionOpen] first.
     */
    fun apply(
        patches: List<String>,
        keepSession: Boolean = false,
    ): Applied =
        withFiles(patches) { files, _ ->
            val before = repository.commitOf("HEAD")
            val am = git.run(dir, "am", "--3way", "--", *files.toTypedArray())
            val output = am.stdout + am.stderr
            if (am.ok) return@withFiles Applied(true, commitsSince(before), emptyList(), false, output)
            val stopped = isSessionOpen()
            val conflicts = repository.conflictedFiles()
            if (stopped && keepSession && conflicts.isNotEmpty()) return@withFiles Applied(false, commitsSince(before), conflicts, true, output)
            if (stopped) git.run(dir, "am", "--abort").orThrow("am --abort")
            Applied(false, emptyList(), conflicts, false, output)
        }

    private fun commitsSince(before: String?): List<String> =
        git
            .run(dir, "rev-list", "--reverse", if (before == null) "HEAD" else "$before..HEAD", "--")
            .stdout
            .lines()
            .filter { it.isNotBlank() }

    private fun <T> withFiles(
        patches: List<String>,
        work: (files: List<String>, scratch: File) -> T,
    ): T {
        val scratch = Files.createTempDirectory("nostr-patch").toFile()
        return try {
            val files =
                patches.mapIndexed { i, patch ->
                    // `git am` wants the last line ended, and an event's content may have lost it.
                    File(scratch, "%04d.patch".format(i)).apply { writeText(if (patch.endsWith("\n")) patch else patch + "\n") }.absolutePath
                }
            work(files, scratch)
        } finally {
            if (!FileSystem.SYSTEM.deleteRecursivelyQuietly(scratch.toOkioPath())) Log.w("LocalGitPatches") { "could not delete $scratch" }
        }
    }
}
