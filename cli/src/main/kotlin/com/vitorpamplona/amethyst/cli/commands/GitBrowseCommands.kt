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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.checkout.GitCheckoutCommands
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestDiffs
import com.vitorpamplona.quartz.nip34Git.git.GitCommit
import com.vitorpamplona.quartz.nip34Git.git.GitFileHistory
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.nip34Git.git.GitRepoSnapshot
import com.vitorpamplona.quartz.nip34Git.git.GitTreeEntry
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy git browse|cat|log|blame|show-commit|grep|find` — read a repository's actual git content over the
 * git smart-HTTP v2 protocol (the same [GitHttpClient] the Android repo browser
 * uses). Resolves the http(s) clone URL from the kind:30617 announcement and
 * does a shallow fetch, so this is read-only and needs a reachable git host.
 * This is the git-object read side of `nak git download` / a shallow `clone`. A private
 * repository's requests carry this account's authorization (GRASP-08).
 */
object GitBrowseCommands {
    /** Name of the first positional argument: the repository, in any form, or a clone URL. */
    private const val ARG_REPO_COORD = "repository"

    /** `git browse REPO [PATH]` — list the tree entries at PATH (default: repo root). */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val path = args.positionalOrNull(1).orEmpty()
        val ref = args.flag("ref")
        val cloneOverride = args.flag("clone")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        return withSnapshot(dataDir, coord, ref, cloneOverride, args) { _, snapshot ->
            val segments = splitPath(path)
            val entries =
                if (segments.isEmpty()) {
                    snapshot.rootEntries()
                } else {
                    snapshot.entriesAt(segments)
                        ?: return@withSnapshot Output.error("not_found", "no directory at path '$path'")
                }
            Output.emit(
                mapOf(
                    "clone_url" to snapshot.cloneUrl,
                    "branch" to snapshot.branch,
                    "head_commit" to snapshot.headCommit,
                    "path" to path,
                    "count" to entries.size,
                    "entries" to entries.map(::entrySummary),
                ),
            )
            0
        }
    }

    /** `git cat REPO PATH` — print (or `--out FILE`) a file's contents at a ref. */
    suspend fun cat(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val path = args.positional(1, "file-path")
        val ref = args.flag("ref")
        val cloneOverride = args.flag("clone")
        val out = args.flag("out")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        return withSnapshot(dataDir, coord, ref, cloneOverride, args) { _, snapshot ->
            val entry =
                snapshot.entryAt(splitPath(path))
                    ?: return@withSnapshot Output.error("not_found", "no file at path '$path'")
            if (entry.isFolder) return@withSnapshot Output.error("bad_args", "'$path' is a directory (use `git browse`)")
            val bytes = snapshot.readBlob(entry.oid)
            val binary = isBinary(bytes)
            if (out != null) {
                File(out).writeBytes(bytes)
            }
            Output.emit(
                mapOf(
                    "clone_url" to snapshot.cloneUrl,
                    "path" to path,
                    "oid" to entry.oid,
                    "size_bytes" to bytes.size,
                    "binary" to binary,
                    "written_to" to out,
                    // Text content is inlined only when it isn't binary and wasn't written to a file.
                    "content" to if (!binary && out == null) bytes.decodeToString() else null,
                ),
            )
            0
        }
    }

    /** `git log REPO [--path P]` — recent commit history (most recent first), or one file's. */
    suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val ref = args.flag("ref")
        val cloneOverride = args.flag("clone")
        val depth = args.intFlag("depth", 50)
        val path = args.flag("path")?.let(::splitPath)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        require(depth > 0) { "--depth must be at least 1" }

        return withSnapshot(dataDir, coord, ref, cloneOverride, args) { http, snapshot ->
            val base = mapOf("clone_url" to snapshot.cloneUrl, "branch" to snapshot.branch)
            if (path == null) {
                val commits = http.loadHistory(snapshot.cloneUrl, snapshot.headCommit, depth)
                Output.emit(base + mapOf("count" to commits.size, "commits" to commits.map(::commitSummary)))
            } else {
                val versions = http.files.history(snapshot.cloneUrl, snapshot.headCommit, path, depth)
                if (versions.isEmpty()) return@withSnapshot Output.error("not_found", "nothing in the last $depth generations of history touched '${path.joinToString("/")}'")
                Output.emit(
                    base +
                        mapOf(
                            "path" to path.joinToString("/"),
                            "count" to versions.size,
                            // The file may be older than what was read: ask again with a larger --depth.
                            "truncated" to versions.any { it.atHistoryEdge },
                            "commits" to versions.map { commitSummary(it.commit) + mapOf("blob" to it.blobOid, "deleted" to (it.blobOid == null)) },
                        ),
                )
            }
            0
        }
    }

    /** `git blame REPO PATH` — the commit that last changed each line, as runs of lines. */
    suspend fun blame(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val path = splitPath(args.positional(1, "file-path"))
        val ref = args.flag("ref")
        val cloneOverride = args.flag("clone")
        val depth = args.intFlag("depth", GitFileHistory.DEFAULT_DEPTH)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        require(depth > 0) { "--depth must be at least 1" }

        return withSnapshot(dataDir, coord, ref, cloneOverride, args) { http, snapshot ->
            val shown = path.joinToString("/")
            val entry = snapshot.entryAt(path) ?: return@withSnapshot Output.error("not_found", "no file at path '$shown'")
            if (entry.isFolder) return@withSnapshot Output.error("bad_args", "'$shown' is a directory")
            val blame = http.files.blame(snapshot.cloneUrl, snapshot.headCommit, path, depth) ?: return@withSnapshot Output.error("not_found", "no history of '$shown' in the last $depth generations")
            val text = snapshot.readBlob(entry.oid).decodeToString().lines()
            val runs = ArrayList<IntRange>()
            blame.lines.forEachIndexed { i, version ->
                val last = runs.lastOrNull()
                if (last != null && blame.lines[last.first] == version) runs[runs.lastIndex] = last.first..i else runs.add(i..i)
            }
            Output.emit(
                mapOf(
                    "clone_url" to snapshot.cloneUrl,
                    "path" to shown,
                    "line_count" to blame.lines.size,
                    // True when the oldest commit named may not be the one that wrote its lines.
                    "truncated" to blame.truncated,
                    "blocks" to
                        runs.map { run ->
                            val commit = blame.versions[blame.lines[run.first]].commit
                            mapOf(
                                "start_line" to run.first + 1,
                                "end_line" to run.last + 1,
                                "oid" to commit.oid,
                                "summary" to commit.summary,
                                "author" to commit.authorName,
                                "author_time" to commit.authorTimeSec,
                                "text" to run.mapNotNull { text.getOrNull(it) }.joinToString("\n"),
                            )
                        },
                ),
            )
            0
        }
    }

    /** `git show-commit REPO OID [--stat|--name-only]` — one commit: who, why, and what it changed against its first parent. */
    suspend fun showCommit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val oid = args.positional(1, "commit-id").lowercase()
        val cloneOverride = args.flag("clone")
        val stat = args.bool("stat")
        val nameOnly = args.bool("name-only")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        require(GitCheckoutCommands.isCommitId(oid)) { "expected a full commit id, got '$oid'" }

        return withServer(dataDir, coord, cloneOverride, args, { http, url -> http.loadHistory(url, oid, 1).first() }) { http, url, commit ->
            val parent = commit.parents.firstOrNull()
            val patch = parent?.let { http.computeDiff(url, oid, it) }
            Output.emit(
                mapOf("clone_url" to url) + commitSummary(commit) + mapOf("message" to commit.message, "parent" to parent) +
                    if (patch == null) {
                        // Nothing to compare the first commit with; every file in it is new (`git browse --ref`).
                        mapOf("root_commit" to true, "files" to null)
                    } else {
                        mapOf(
                            "file_count" to patch.files.size,
                            "additions" to patch.totalAdditions,
                            "deletions" to patch.totalDeletions,
                            "files" to
                                when {
                                    nameOnly -> patch.files.map { it.displayPath }
                                    stat -> patch.files.map(GitDiffCommand::statOf)
                                    else -> patch.files.map(GitDiffCommand::fileOf)
                                },
                        )
                    },
            )
            0
        }
    }

    /** `git grep REPO TEXT` — lines of any file that contain TEXT, in any case. */
    suspend fun grep(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        search(dataDir, rest) { snapshot, query, limit ->
            snapshot.searchContents(query, limit).map { mapOf("path" to it.path.joinToString("/"), "line" to it.line, "text" to it.text) }
        }

    /** `git find REPO NAME` — files whose name contains NAME, in any case. */
    suspend fun find(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = search(dataDir, rest) { snapshot, query, limit -> snapshot.searchFiles(query, limit).map { it.joinToString("/") } }

    private suspend fun search(
        dataDir: DataDir,
        rest: Array<String>,
        find: suspend (GitRepoSnapshot, String, Int) -> List<Any>,
    ): Int {
        val args = Args(rest)
        val coord = args.positional(0, ARG_REPO_COORD)
        val query = args.positional(1, "text")
        val ref = args.flag("ref")
        val cloneOverride = args.flag("clone")
        val limit = args.intFlag("limit", 200)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        require(query.isNotBlank()) { "nothing to look for" }
        require(limit > 0) { "--limit must be at least 1" }

        return withSnapshot(dataDir, coord, ref, cloneOverride, args) { _, snapshot ->
            val matches = find(snapshot, query, limit)
            Output.emit(
                mapOf(
                    "clone_url" to snapshot.cloneUrl,
                    "branch" to snapshot.branch,
                    "head_commit" to snapshot.headCommit,
                    "query" to query,
                    "count" to matches.size,
                    // The search stops at --limit: there may be more.
                    "truncated" to (matches.size >= limit),
                    "matches" to matches,
                ),
            )
            0
        }
    }

    private fun commitSummary(commit: GitCommit): Map<String, Any?> =
        mapOf(
            "oid" to commit.oid,
            "short_oid" to commit.shortOid,
            "summary" to commit.summary,
            "author" to commit.authorName,
            "author_email" to commit.authorEmail,
            "author_time" to commit.authorTimeSec,
            "parents" to commit.parents,
        )

    // ------------------------------------------------------------------

    /** [withServer] with the snapshot of [ref] (default: the server's HEAD) as what is read. */
    private suspend fun withSnapshot(
        dataDir: DataDir,
        coord: String,
        ref: String?,
        cloneOverride: String?,
        args: Args,
        block: suspend (GitHttpClient, GitRepoSnapshot) -> Int,
    ): Int = withServer(dataDir, coord, cloneOverride, args, { http, url -> http.open(url, ref) }) { http, _, snapshot -> block(http, snapshot) }

    /**
     * Resolves the repository's clone URLs, reads something from the first that answers ([read])
     * and hands it to [block]. Emits a `not_found` / `unreachable` error when the repository or
     * a working clone URL can't be resolved.
     */
    private suspend fun <T : Any> withServer(
        dataDir: DataDir,
        coord: String,
        cloneOverride: String?,
        args: Args,
        read: suspend (GitHttpClient, String) -> T,
        block: suspend (GitHttpClient, String, T) -> Int,
    ): Int {
        // REPO may be a raw http(s) clone URL, or any form of repository reference.
        val directUrl = coord.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val ref = if (directUrl == null) GitSupport.requireRepository(args) else null

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val repo = ref?.let { GitSupport.fetchRepo(ctx, it.address, args, it.relays) }
            if (ref != null && repo == null && cloneOverride == null) return Output.error("not_found", "no repository announcement found for $coord")
            val cloneUrls = listOfNotNull(cloneOverride ?: directUrl).ifEmpty { repo?.clones().orEmpty() }
            val candidates = GitPullRequestDiffs.candidateUrls(cloneUrls)
            if (candidates.isEmpty()) return Output.error("bad_args", "repository has no http(s) clone URL (pass --clone URL)")
            val http = GitSupport.gitClient(ctx, listOfNotNull(repo))
            val errors = StringBuilder()
            for (url in candidates) {
                val found =
                    try {
                        read(http, url)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors
                            .append(url)
                            .append(" → ")
                            .append(e.message ?: e.toString())
                            .append('\n')
                        null
                    }
                if (found != null) return block(http, url, found)
            }
            return Output.error("unreachable", "could not read any candidate URL:\n${errors.toString().trim()}")
        }
    }

    private fun splitPath(path: String): List<String> =
        path
            .trim()
            .trim('/')
            .split('/')
            .filter { it.isNotEmpty() }

    private fun entrySummary(entry: GitTreeEntry): Map<String, Any?> =
        mapOf(
            "name" to entry.name,
            "type" to
                when {
                    entry.isFolder -> "dir"
                    entry.isSubmodule -> "submodule"
                    entry.isSymlink -> "symlink"
                    else -> "file"
                },
            "oid" to entry.oid,
        )

    /** A blob is treated as binary when it contains a NUL byte in its head. */
    private fun isBinary(bytes: ByteArray): Boolean {
        val end = minOf(8000, bytes.size)
        for (i in 0 until end) if (bytes[i].toInt() == 0) return true
        return false
    }
}
