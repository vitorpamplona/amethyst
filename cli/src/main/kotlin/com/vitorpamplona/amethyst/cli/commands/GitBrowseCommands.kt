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
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitSafety
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.amethyst.commons.nip34Git.state.PEELED_SUFFIX
import com.vitorpamplona.quartz.nip34Git.git.GitCommit
import com.vitorpamplona.quartz.nip34Git.git.GitFileHistory
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.nip34Git.git.GitHttpException
import com.vitorpamplona.quartz.nip34Git.git.GitRepoSnapshot
import com.vitorpamplona.quartz.nip34Git.git.GitSmartHttpTransport
import com.vitorpamplona.quartz.nip34Git.git.GitTreeEntry
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy git browse|cat|download|log|blame|show-commit|grep|find` — read a repository's actual git content over the
 * git smart-HTTP v2 protocol (the same [GitHttpClient] the Android repo browser
 * uses). Resolves the http(s) clone URL from the kind:30617 announcement and
 * does a shallow fetch, so this is read-only and needs a reachable git host, not a `git`.
 *
 * Without `--ref` it reads the branch the maintainers signed as HEAD, preferring the server that
 * has the tip they signed; the result says whether what it read is that commit.
 */
object GitBrowseCommands {
    /** `git browse REPO [PATH]` — list the tree entries at PATH (default: repo root). */
    suspend fun browse(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = Source.of(args, rest = 1)
        val path = source.textOrNull(0).orEmpty()
        RawEventSupport.rejectUnknown(args)

        return withSnapshot(dataDir, source, args) { opened ->
            val segments = splitPath(path)
            val entries =
                if (segments.isEmpty()) {
                    opened.snapshot.rootEntries()
                } else {
                    opened.snapshot.entriesAt(segments)
                        ?: return@withSnapshot Output.error("not_found", "no directory at path '$path'")
                }
            Output.emit(
                opened.fields +
                    mapOf(
                        "head_commit" to opened.snapshot.headCommit,
                        "path" to path,
                        "count" to entries.size,
                        "entries" to entries.map(::entrySummary),
                    ),
            )
            0
        }
    }

    /** `git cat REPO PATH` — print a file's contents at a ref, or write its exact bytes to `--out FILE` or stdout. */
    suspend fun cat(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = Source.of(args, rest = 1)
        val path = source.textOrNull(0) ?: return Output.error("bad_args", "git cat needs the PATH of a file")
        val out = args.flag("out")
        val raw = args.bool("raw")
        RawEventSupport.rejectUnknown(args)
        if (raw && out != null && out != STDOUT) return Output.error("bad_args", "--raw writes to stdout: leave out --out $out")
        return read(dataDir, source, path, if (raw) STDOUT else out, args)
    }

    /** `git download REPO PATH` — [cat] into a file named as in the repository. */
    suspend fun download(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = Source.of(args, rest = 1)
        val path = source.textOrNull(0) ?: return Output.error("bad_args", "git download needs the PATH of a file")
        val out = args.flag("out") ?: splitPath(path).lastOrNull().orEmpty()
        RawEventSupport.rejectUnknown(args)
        if (out.isEmpty() || out == "." || out == "..") return Output.error("bad_args", "'$path' names no file to save: pass --out FILE")
        return read(dataDir, source, path, out, args)
    }

    /** Reads the file at [path] and prints it, or writes it to [out] ([STDOUT] for its bytes alone). */
    private suspend fun read(
        dataDir: DataDir,
        source: Source,
        path: String,
        out: String?,
        args: Args,
    ): Int {
        val toStdout = out == STDOUT
        if (toStdout && Output.mode != Output.Mode.TEXT) return Output.error("bad_args", "the file's bytes and --json can't share stdout: leave out --json, or write to --out FILE")
        val file = out?.takeUnless { toStdout }?.let { File(it).absoluteFile }
        if (file?.isDirectory == true) return Output.error("bad_args", "--out $out is a folder: name the file to write")
        if (file?.parentFile?.isDirectory == false) return Output.error("bad_args", "--out $out: ${file.parentFile} is not a folder")

        return withSnapshot(dataDir, source, args) { opened ->
            val entry =
                opened.snapshot.entryAt(splitPath(path))
                    ?: return@withSnapshot Output.error("not_found", "no file at path '$path'")
            if (entry.isFolder) return@withSnapshot Output.error("bad_args", "'$path' is a directory (use `git browse`)")
            if (entry.isSubmodule) return@withSnapshot Output.error("bad_args", "'$path' is a submodule: its files are in another repository")
            val bytes = opened.snapshot.readBlob(entry.oid)
            val binary = isBinary(bytes)
            if (file != null) replace(file, bytes)
            val about =
                opened.fields +
                    mapOf(
                        "path" to path,
                        "type" to typeOf(entry),
                        "oid" to entry.oid,
                        "size_bytes" to bytes.size,
                        "binary" to binary,
                        "written_to" to out,
                        // Text content is inlined only when it isn't binary and wasn't written to a file.
                        "content" to if (!binary && out == null) bytes.decodeToString() else null,
                    )
            if (toStdout) {
                Output.aside(about - "content")
                Output.bytes(bytes, bytes.size)
            } else {
                Output.emit(about)
            }
            0
        }
    }

    /** Writes [file] whole or not at all: a failed write leaves what was there. */
    private fun replace(
        file: File,
        bytes: ByteArray,
    ) {
        val temporary = File(file.parentFile, ".${file.name.take(MAX_TEMPORARY_NAME)}.amy-${ProcessHandle.current().pid()}")
        try {
            temporary.writeBytes(bytes)
            // Through a symlink, so that it keeps pointing at the file it names.
            val target = if (file.exists()) file.toPath().toRealPath() else file.toPath()
            Files.move(temporary.toPath(), target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    /** `git log REPO [--path P]` — recent commit history (most recent first), or one file's. */
    suspend fun log(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = Source.of(args)
        val depthFlag = args.intFlagOrNull("depth", min = 1)
        val all = args.bool("all")
        val path = args.flag("path")?.let(::splitPath)
        RawEventSupport.rejectUnknown(args)
        if (path != null && path.isEmpty()) return Output.error("bad_args", "--path names no file")
        if (all && depthFlag != null) return Output.error("bad_args", "--all and --depth exclude each other")

        return withSnapshot(dataDir, source, args, historyOnly = true) { opened ->
            if (all && !opened.transport.fetchCapabilities(opened.url).supportsFilter) {
                Output.warn("[git] ${opened.url} can't leave files out, so the whole history comes with every folder listing")
            }
            // git's own number for an unlimited depth.
            val depth = if (all) Int.MAX_VALUE else depthFlag ?: DEFAULT_DEPTH
            if (path != null) {
                val shown = path.joinToString("/")
                val versions = opened.http.files.history(opened.url, opened.commit, path, depth)
                if (versions.isEmpty()) return@withSnapshot Output.error("not_found", "nothing in the ${if (all) "" else "last $depth generations of "}history touched '$shown'")
                Output.emit(
                    opened.fields +
                        mapOf(
                            "path" to shown,
                            "count" to versions.size,
                            // The file may be older than what was read: ask again with a larger --depth.
                            "truncated" to versions.any { it.atHistoryEdge },
                            "commits" to versions.map { commitSummary(it.commit) + mapOf("blob" to it.blobOid, "deleted" to (it.blobOid == null)) },
                        ),
                )
                return@withSnapshot 0
            }
            val commits = opened.http.loadHistory(opened.url, opened.commit, depth)
            if (commits.isEmpty()) return@withSnapshot Output.error("not_found", "${source.ref ?: opened.commit} is not a commit on ${opened.url}")
            val returned = commits.mapTo(HashSet()) { it.oid }
            Output.emit(
                opened.fields +
                    mapOf(
                        "count" to commits.size,
                        "truncated" to commits.any { commit -> commit.parents.any { it !in returned } },
                        "commits" to commits.map(::commitSummary),
                    ),
            )
            0
        }
    }

    /** `git blame REPO PATH` — the commit that last changed each line, as runs of lines. */
    suspend fun blame(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = Source.of(args, rest = 1)
        val path = splitPath(source.textOrNull(0) ?: return Output.error("bad_args", "git blame needs the PATH of a file"))
        val depth = args.intFlag("depth", GitFileHistory.DEFAULT_DEPTH, min = 1)
        RawEventSupport.rejectUnknown(args)

        return withSnapshot(dataDir, source, args) { opened ->
            val snapshot = opened.snapshot
            val shown = path.joinToString("/")
            val entry = snapshot.entryAt(path) ?: return@withSnapshot Output.error("not_found", "no file at path '$shown'")
            if (entry.isFolder) return@withSnapshot Output.error("bad_args", "'$shown' is a directory")
            if (entry.isSubmodule) return@withSnapshot Output.error("bad_args", "'$shown' is a submodule: its files are in another repository")
            val blame = opened.http.files.blame(opened.url, opened.commit, path, depth) ?: return@withSnapshot Output.error("not_found", "no history of '$shown' in the last $depth generations")
            val text = snapshot.readBlob(entry.oid).decodeToString().lines()
            val runs = ArrayList<IntRange>()
            blame.lines.forEachIndexed { i, version ->
                val last = runs.lastOrNull()
                if (last != null && blame.lines[last.first] == version) runs[runs.lastIndex] = last.first..i else runs.add(i..i)
            }
            Output.emit(
                opened.fields +
                    mapOf(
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
        val source = Source.of(args, rest = 1, takesRef = false)
        val oid = source.textOrNull(0)?.lowercase() ?: return Output.error("bad_args", "git show-commit needs a full commit id")
        val stat = args.bool("stat")
        val nameOnly = args.bool("name-only")
        RawEventSupport.rejectUnknown(args)
        if (!GitSafety.isCommitId(oid)) return Output.error("bad_args", "expected a full commit id, got '$oid'")
        if (stat && nameOnly) return Output.error("bad_args", "--stat and --name-only don't go together")

        return withSnapshot(dataDir, source, args, commitId = oid) { opened ->
            val url = opened.url
            val commit = opened.http.loadHistory(url, oid, 1).firstOrNull() ?: return@withSnapshot Output.error("not_found", "$oid is not a commit on $url")
            val parent = commit.parents.firstOrNull()
            val patch = parent?.let { opened.http.computeDiff(url, oid, it) }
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
        val source = Source.of(args, rest = 1)
        val query = source.textOrNull(0)
        val limit = args.intFlag("limit", 200, min = 1)
        RawEventSupport.rejectUnknown(args)
        if (query.isNullOrBlank()) return Output.error("bad_args", "nothing to look for: give the text after REPO")

        return withSnapshot(dataDir, source, args) { opened ->
            val matches = find(opened.snapshot, query, limit)
            Output.emit(
                opened.fields +
                    mapOf(
                        "head_commit" to opened.snapshot.headCommit,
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

    /** What to read: a repository, or a git server's own URL, which needs no Nostr lookup. */
    private class Source(
        val url: String?,
        val repository: GitRepoArg?,
        private val after: List<String>,
        val ref: String?,
        val cloneOverride: String?,
    ) {
        fun textOrNull(index: Int): String? = repository?.textOrNull(index) ?: after.getOrNull(index)

        companion object {
            fun of(
                args: Args,
                rest: Int = 0,
                takesRef: Boolean = true,
            ): Source {
                val ref = if (takesRef) args.flag("ref") else null
                val clone = args.flag("clone")
                val url = args.positionalOrNull(0)?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                val repository = if (url == null) GitRepoArg.of(args, rest) else null
                return Source(url, repository, if (url == null) emptyList() else (1..rest).mapNotNull { args.positionalOrNull(it) }, ref, clone)
            }
        }
    }

    /** A server's copy of the repository at the ref asked for. */
    private class Opened(
        val http: GitHttpClient,
        val transport: GitSmartHttpTransport,
        val url: String,
        val commit: String,
        private val opened: GitRepoSnapshot?,
        /** What the maintainers signed for this ref; null when they signed nothing for it. */
        val signedCommit: String?,
        private val ref: String?,
        private val refType: String,
    ) {
        /** Null only for a history read from a commit id. */
        val snapshot: GitRepoSnapshot get() = checkNotNull(opened)

        val matches: Boolean? get() = signedCommit?.let { it == commit }

        /** `stale: true` when [signedCommit] may not be the newest. */
        var staleField: Map<String, Any?> = emptyMap()

        val fields: Map<String, Any?> get() =
            mapOf(
                "clone_url" to url,
                "branch" to opened?.branch,
                "ref" to ref,
                "ref_type" to refType,
                "signed_commit" to signedCommit,
                "matches_signed" to matches,
            ) + staleField
    }

    /**
     * Opens the first server that has what was asked for, one that has the signed commit before one
     * that hasn't, and hands it to [block]. Emits a `not_found` / `unreachable` error when the
     * repository or a working clone URL can't be found. With [commitId], the server is one that has
     * that commit, whatever its branches, and [Opened.snapshot] is not there to read.
     */
    private suspend fun withSnapshot(
        dataDir: DataDir,
        source: Source,
        args: Args,
        historyOnly: Boolean = false,
        commitId: String? = null,
        block: suspend (Opened) -> Int,
    ): Int {
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val repo = source.repository?.let { GitSupport.load(ctx, it.resolve(ctx), args, withStates = true) }
            val lead = if (repo == null) null else repo.requireLead(source.repository.text)
            // --clone names where to read it from; it is still the same repository, so the signature still says.
            val candidates = candidateUrls(source.cloneOverride?.let { listOf(it) } ?: source.url?.let { listOf(it) } ?: lead?.clones().orEmpty())
            if (candidates.isEmpty()) {
                return Output.error("bad_args", "repository has no http(s) clone URL (pass --clone URL)")
            }
            val signed = repo?.state?.signed
            val servers = repo?.let { GitMergeTargets.of(it.confirmed).grasp }.orEmpty().mapTo(HashSet()) { it.cloneUrl }
            // The caller's signature goes to the repository's own servers, never to a URL that merely was passed in.
            val auth = if (ctx.anonymous) null else repo?.httpAuth(ctx)

            val errors = ArrayList<String>()
            var refMissing = false
            var best: Opened? = null
            for (url in candidates) {
                val opened =
                    try {
                        val own = auth?.takeIf { url in servers }
                        if (commitId != null) openCommit(ctx, url, own, commitId) else open(ctx, url, own, source.ref, signed, historyOnly)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: GitFailure) {
                        refMissing = true
                        errors += "$url → ${e.message}"
                        null
                    } catch (e: Exception) {
                        errors += "$url → ${e.message ?: e}"
                        null
                    }
                if (opened == null || (best != null && opened.matches != true)) continue
                best = opened
                if (opened.matches != false) break
            }
            if (best == null) {
                // Every server that answered lacks it: trying again won't help.
                return if (refMissing) Output.error("not_found", errors.joinToString("\n")) else Output.error("unreachable", "could not clone any candidate URL:\n${errors.joinToString("\n")}")
            }
            if (best.matches == false) {
                Output.warn("[git] ${best.url} is at ${best.commit.take(SHORT_ID)}…, not the ${best.signedCommit?.take(SHORT_ID)}… the maintainers signed")
            }
            best.staleField = repo?.staleField.orEmpty()
            return block(best)
        }
    }

    /** [url] at [wanted] (else the signed default branch, else its own), or a [GitFailure] when it answers but hasn't got it. */
    private suspend fun open(
        ctx: Context,
        url: String,
        auth: GitHttpAuth?,
        wanted: String?,
        signed: GitSignedState?,
        historyOnly: Boolean,
    ): Opened {
        val http = OkHttpGitTransport { ctx.okhttp }
        val transport = GitSmartHttpTransport(http, auth)
        val client = GitHttpClient(http, auth)

        val tips =
            signed
                ?.event
                ?.refs()
                .orEmpty()
                .associate { it.name to it.commit }

        fun opened(
            snapshot: GitRepoSnapshot,
            ref: String?,
            type: String,
        ): Opened {
            // The commit an annotated tag points at, as ngit signs it beside the tag, else the tag's own object.
            val expected = ref?.let { if (type == TAG) tips["$it$PEELED_SUFFIX"] ?: tips[it] else tips[it] }
            return Opened(client, transport, url, snapshot.headCommit, snapshot, expected, ref, type)
        }
        if (wanted == null) {
            val branch = signed?.headBranch
            if (branch != null) {
                try {
                    return opened(client.open(url, RefTag.PREFIX_HEADS + branch), RefTag.PREFIX_HEADS + branch, BRANCH)
                } catch (_: GitHttpException) {
                    // The server doesn't have the signed branch (or can't be read, which the next try says).
                }
            }
            val snapshot = client.open(url, null)
            return opened(snapshot, snapshot.branch?.let { RefTag.PREFIX_HEADS + it.removePrefix(RefTag.PREFIX_HEADS) }, BRANCH)
        }

        // A branch named like a tag or a commit id wins, as it does on the git hosts.
        val names = if (wanted.startsWith("refs/")) listOf(wanted) else listOf(RefTag.PREFIX_HEADS + wanted, RefTag.PREFIX_TAGS + wanted)
        val refs = transport.lsRefs(url, transport.fetchCapabilities(url)).mapTo(HashSet()) { it.name }
        val name = names.firstOrNull { it in refs }
        if (name != null) {
            return try {
                opened(client.open(url, name), name, if (name.startsWith(RefTag.PREFIX_TAGS)) TAG else BRANCH)
            } catch (e: GitHttpException) {
                if (e.message?.endsWith("is not a commit") != true) throw e
                // Until quartz follows an annotated tag to its commit.
                throw GitFailure("not_found", "$wanted is an annotated tag, which can't be read over HTTP yet: use `amy git clone`, then git", emptyMap())
            }
        }
        if (GitSafety.isCommitId(wanted)) {
            if (historyOnly) return Opened(client, transport, url, wanted.lowercase(), null, null, wanted, COMMIT)
            throw GitFailure("not_found", "a commit id can only be read by `git log` until the tip of a branch or tag is at it: name a branch or tag")
        }
        throw GitFailure("not_found", "no branch or tag '$wanted'")
    }

    /** [url] at the commit [oid], or a failure when the server doesn't have it. */
    private suspend fun openCommit(
        ctx: Context,
        url: String,
        auth: GitHttpAuth?,
        oid: String,
    ): Opened {
        val http = OkHttpGitTransport { ctx.okhttp }
        val client = GitHttpClient(http, auth)
        if (client.loadHistory(url, oid, 1).isEmpty()) throw GitFailure("not_found", "no commit $oid")
        return Opened(client, GitSmartHttpTransport(http, auth), url, oid, null, null, oid, COMMIT)
    }

    /** http(s) clone URLs to try, in order, adding a `.git` variant when missing. */
    private fun candidateUrls(cloneUrls: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in cloneUrls) {
            val url = raw.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            out.add(url)
            if (!url.removeSuffix("/").endsWith(".git")) out.add(url.removeSuffix("/") + ".git")
        }
        return out.toList()
    }

    private fun splitPath(path: String): List<String> =
        path
            .trim()
            .trim('/')
            .split('/')
            .filter { it.isNotEmpty() }

    private fun typeOf(entry: GitTreeEntry): String =
        when {
            entry.isFolder -> "dir"
            entry.isSubmodule -> "submodule"
            entry.isSymlink -> "symlink"
            else -> "file"
        }

    private fun entrySummary(entry: GitTreeEntry): Map<String, Any?> = mapOf("name" to entry.name, "type" to typeOf(entry), "oid" to entry.oid)

    /** A blob is treated as binary when it contains a NUL byte in its head. */
    private fun isBinary(bytes: ByteArray): Boolean {
        val end = minOf(8000, bytes.size)
        for (i in 0 until end) if (bytes[i].toInt() == 0) return true
        return false
    }

    private const val STDOUT = "-"
    private const val BRANCH = "branch"
    private const val TAG = "tag"
    private const val COMMIT = "commit"
    private const val DEFAULT_DEPTH = 50
    private const val SHORT_ID = 10
    private const val MAX_TEMPORARY_NAME = 100
}
