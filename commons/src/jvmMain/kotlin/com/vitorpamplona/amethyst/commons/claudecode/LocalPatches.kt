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

import com.vitorpamplona.amethyst.commons.nip34Git.proposal.LocalPatch
import com.vitorpamplona.quartz.nip34Git.patch.tags.Committer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A checkout's commits as NIP-34 patches, made as ngit makes them ([LocalPatch]). */
object LocalPatches {
    /**
     * The commits of [dir] after [base] up to HEAD, oldest first, each as a git email with `a/`
     * and `b/` prefixes. As ngit numbers them: `[PATCH i/n]` when [numbered] (a series with a
     * cover letter, or of more than one), `[PATCH]` otherwise. Null when git can't say, or a
     * commit has no parent (a root commit can't be sent as a patch).
     */
    suspend fun read(
        dir: File,
        base: String,
        numbered: Boolean,
    ): List<LocalPatch>? =
        withContext(Dispatchers.IO) {
            val commits =
                GitWorkspace
                    .git(dir, "rev-list", "--reverse", "$base..HEAD")
                    ?.lines()
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() } ?: return@withContext null
            commits.mapIndexed { i, sha ->
                val prefix = if (numbered) "PATCH ${i + 1}/${commits.size}" else "PATCH"
                val content =
                    GitWorkspace.git(
                        dir,
                        "-c",
                        "diff.noprefix=false",
                        "format-patch",
                        "-1",
                        "--stdout",
                        "--src-prefix=a/",
                        "--dst-prefix=b/",
                        "--subject-prefix=$prefix",
                        sha,
                    ) ?: return@withContext null
                val fields = GitWorkspace.git(dir, "log", "-1", "--format=$FORMAT", sha)?.split(SEP) ?: return@withContext null
                if (fields.size < 11) return@withContext null
                val parent =
                    fields[0]
                        .trim()
                        .split(' ')
                        .firstOrNull()
                        ?.takeIf { it.isNotEmpty() } ?: return@withContext null
                LocalPatch(
                    commit = sha,
                    parent = parent,
                    content = content,
                    summary = fields[1],
                    message = fields[2].trimEnd('\n'),
                    author = Committer(fields[3], fields[4], fields[5], offsetMinutes(fields[6])),
                    committer = Committer(fields[7], fields[8], fields[9], offsetMinutes(fields[10])),
                    pgpSignature = GitWorkspace.git(dir, "cat-file", "commit", sha)?.let(::pgpSignature).orEmpty(),
                )
            }
        }

    private const val SEP = "\u0000"

    /** Parents, subject, message, author name, email, time, ISO date, then the committer's. */
    private const val FORMAT = "%P%x00%s%x00%B%x00%an%x00%ae%x00%at%x00%ai%x00%cn%x00%ce%x00%ct%x00%ci"

    /** `+0200` at the end of git's ISO date as minutes east of UTC (`120`), as the patch tags write it. */
    internal fun offsetMinutes(isoDate: String): String? {
        val offset = isoDate.trim().substringAfterLast(' ')
        if (offset.length != 5 || (offset[0] != '+' && offset[0] != '-')) return null
        val hours = offset.substring(1, 3).toIntOrNull() ?: return null
        val minutes = offset.substring(3, 5).toIntOrNull() ?: return null
        val total = hours * 60 + minutes
        return (if (offset[0] == '-') -total else total).toString()
    }

    /** The `gpgsig` header of a raw commit, its continuation lines joined back. */
    internal fun pgpSignature(rawCommit: String): String? {
        val lines = rawCommit.substringBefore("\n\n").lines()
        val start = lines.indexOfFirst { it.startsWith("gpgsig ") }
        if (start < 0) return null
        val sig = StringBuilder(lines[start].removePrefix("gpgsig "))
        for (line in lines.drop(start + 1)) {
            if (!line.startsWith(" ")) break
            sig.append('\n').append(line.removePrefix(" "))
        }
        return sig.toString()
    }
}
