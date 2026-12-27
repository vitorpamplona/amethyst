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
     * cover letter, or of more than one), `[PATCH]` otherwise; null [numbered] numbers a series of
     * more than one. Null when git can't say, or the range holds a merge or a root commit, which
     * have no single parent to send a patch against. Three git runs, however long the branch.
     */
    suspend fun read(
        dir: File,
        base: String,
        numbered: Boolean?,
        git: LocalGit = SystemGit,
    ): List<LocalPatch>? =
        withContext(Dispatchers.IO) {
            val records =
                git
                    .git(dir, "log", "--reverse", "--format=$FORMAT%x1e", "$base..HEAD")
                    ?.split(RECORD)
                    ?.map { it.trimStart('\n') }
                    ?.filter { it.isNotEmpty() }
                    ?.map { it.split(SEP) } ?: return@withContext null
            if (records.isEmpty() || records.any { it.size < 12 }) return@withContext null
            // A merge (two parents) or a root (none) can't go as a patch.
            if (records.any {
                    it[1]
                        .trim()
                        .split(' ')
                        .filter(String::isNotEmpty)
                        .size != 1
                }
            ) {
                return@withContext null
            }
            val number = numbered ?: (records.size > 1)
            val mails =
                git
                    .git(
                        dir,
                        "-c",
                        "diff.noprefix=false",
                        "format-patch",
                        "--stdout",
                        if (number) "--numbered" else "--no-numbered",
                        "--subject-prefix=PATCH",
                        "--src-prefix=a/",
                        "--dst-prefix=b/",
                        "$base..HEAD",
                    )?.let(::splitMails) ?: return@withContext null
            val signatures = signatures(dir, records.map { it[0] }, git)
            records.map { f ->
                val sha = f[0]
                LocalPatch(
                    commit = sha,
                    parent = f[1].trim(),
                    content = mails[sha] ?: return@withContext null,
                    summary = f[2],
                    message = f[3].trimEnd('\n'),
                    author = Committer(f[4], f[5], f[6], offsetMinutes(f[7])),
                    committer = Committer(f[8], f[9], f[10], offsetMinutes(f[11])),
                    pgpSignature = signatures[sha].orEmpty(),
                )
            }
        }

    private const val SEP = "\u0000"
    private const val RECORD = "\u001e"

    /** Hash, parents, subject, message, author name, email, time, ISO date, then the committer's. */
    private const val FORMAT = "%H%x00%P%x00%s%x00%B%x00%an%x00%ae%x00%at%x00%ai%x00%cn%x00%ce%x00%ct%x00%ci"

    /** Where each mail of `format-patch --stdout` starts: its commit's hash, git's fixed date. */
    private val MAIL_START = Regex("(?m)^From ([0-9a-f]{40}) Mon Sep 17 00:00:00 2001$")

    /** `format-patch --stdout` output split back into one mail per commit, by hash. */
    fun splitMails(output: String): Map<String, String> {
        val starts = MAIL_START.findAll(output).toList()
        return starts.withIndex().associate { (i, m) ->
            val end = starts.getOrNull(i + 1)?.range?.first ?: output.length
            m.groupValues[1] to output.substring(m.range.first, end)
        }
    }

    /** Each commit's PGP signature, read in one `cat-file --batch`. */
    private fun signatures(
        dir: File,
        commits: List<String>,
        git: LocalGit,
    ): Map<String, String> {
        val out = git.run(dir, listOf("git", "cat-file", "--batch"), input = commits.joinToString("\n", postfix = "\n"))
        if (out.code != 0) return emptyMap()
        val result = HashMap<String, String>()
        var rest = out.output
        while (rest.isNotEmpty()) {
            val header = rest.substringBefore('\n')
            val parts = header.split(' ')
            val size = parts.getOrNull(2)?.toIntOrNull() ?: break
            val body = rest.substring(header.length + 1).take(size)
            pgpSignature(body)?.let { result[parts[0]] = it }
            rest = rest.substring((header.length + 1 + size).coerceAtMost(rest.length)).removePrefix("\n")
        }
        return result
    }

    /** `+0200` at the end of git's ISO date as minutes east of UTC (`120`), as the patch tags write it. */
    fun offsetMinutes(isoDate: String): String? {
        val offset = isoDate.trim().substringAfterLast(' ')
        if (offset.length != 5 || (offset[0] != '+' && offset[0] != '-')) return null
        val hours = offset.substring(1, 3).toIntOrNull() ?: return null
        val minutes = offset.substring(3, 5).toIntOrNull() ?: return null
        val total = hours * 60 + minutes
        return (if (offset[0] == '-') -total else total).toString()
    }

    /** The `gpgsig` header of a raw commit, its continuation lines joined back. */
    fun pgpSignature(rawCommit: String): String? {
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
