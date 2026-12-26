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

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Amethyst's own source code, for the assistant to look up how the app works and why something
 * fails: the amethyst repository and the quartz library it builds on, read from GitHub at the
 * version this app runs (its release tag, and the quartz release that tag pins), so what it
 * reads is the code that is running, not what `main` holds today.
 *
 * Each repository's file list comes in one GitHub API call per session; files come from
 * raw.githubusercontent.com and stay in a small cache, so [GREP] searches inside this device and
 * no search term leaves it. Every call only reads, and runs without asking.
 */
class SourceToolServer(
    private val fetch: suspend (url: String, headers: List<Pair<String, String>>, maxBytes: Int) -> Fetched,
    private val appVersion: () -> String,
    private val cacheChars: Long = CACHE_CHARS,
) : HostToolServer {
    /** On the app's HTTP clients (Tor, proxies) and the version of the running app. */
    constructor(accountViewModel: BaseAccountViewModel) : this(
        fetch = { url, headers, maxBytes -> fetchOn(accountViewModel.httpClientBuilder, url, headers, maxBytes) },
        appVersion = { accountViewModel.account.appVersion },
    )

    /** One HTTP answer: its status, and the body as text when it came. */
    class Fetched(
        val code: Int,
        val body: String?,
        val truncated: Boolean = false,
    )

    enum class Repo(
        val key: String,
    ) {
        AMETHYST("amethyst"),
        QUARTZ("quartz"),
    }

    /** One file or folder of a repository at its [Snapshot]'s ref. */
    class Entry(
        val path: String,
        val isDir: Boolean,
        val size: Long,
    )

    /** A repository at the ref the tools read, with its whole file list. */
    class Snapshot(
        val repo: Repo,
        val ref: String,
        /** How [ref] was picked, in words: the running version's tag, or why it fell back to main. */
        val why: String,
        val entries: List<Entry>,
        val truncated: Boolean,
    ) {
        val files: List<Entry> by lazy(LazyThreadSafetyMode.PUBLICATION) { entries.filter { !it.isDir } }
        private val byPath by lazy(LazyThreadSafetyMode.PUBLICATION) { entries.associateBy { it.path } }

        operator fun get(path: String): Entry? = byPath[path]

        val head: String get() = "${repo.key} at $ref ($why)"
    }

    override val name = NAME
    override val tools = TOOLS

    private val snapshotLock = Mutex()
    private val snapshots = HashMap<Repo, Snapshot>()

    // Files read so far, oldest first, at most [cacheChars] of text together.
    private val cacheLock = Mutex()
    private val cache = LinkedHashMap<String, String>()
    private var cachedChars = 0L

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val repo =
            when (arguments.string("repo")?.trim()?.lowercase()) {
                null, "", "amethyst" -> Repo.AMETHYST
                "quartz" -> Repo.QUARTZ
                else -> return HostToolResult("`repo` is \"amethyst\" (the app, the default) or \"quartz\" (the Nostr library).", isError = true)
            }
        return try {
            when (tool) {
                FIND -> find(repo, arguments)
                LIST -> list(repo, arguments)
                READ -> read(repo, arguments)
                GREP -> grep(repo, arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceUnavailable) {
            HostToolResult(e.message ?: "GitHub didn't answer.", isError = true)
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    // ---- tools ----

    private suspend fun find(
        repo: Repo,
        arguments: JsonObject,
    ): HostToolResult {
        val words =
            arguments
                .string("query")
                ?.lowercase()
                ?.split(' ', '/')
                ?.filter { it.isNotBlank() }
                .orEmpty()
        if (words.isEmpty()) return HostToolResult("Give `query`: words of a file's name or path, like \"RelayStats\" or \"nip42 auth\".", isError = true)
        val snapshot = snapshot(repo)
        val hits =
            snapshot.entries
                .filter { entry -> entry.path.lowercase().let { path -> words.all { it in path } } }
                // A word in the file's own name ranks first, then shorter paths.
                .sortedWith(compareBy({ entry -> words.count { it !in entry.path.substringAfterLast('/').lowercase() } }, { it.path.length }))
        val text = StringBuilder(snapshot.head).append('\n')
        if (hits.isEmpty()) return HostToolResult(text.append("No path has all of: ${words.joinToString(", ")}.").toString())
        hits.take(MAX_FIND).forEach { text.append(if (it.isDir) "${it.path}/" else it.path).append('\n') }
        if (hits.size > MAX_FIND) text.append("(${hits.size - MAX_FIND} more: add words to narrow it)\n")
        return HostToolResult(text.toString().trimEnd())
    }

    private suspend fun list(
        repo: Repo,
        arguments: JsonObject,
    ): HostToolResult {
        val folder = pathOf(arguments.string("path")).trimEnd('/')
        val snapshot = snapshot(repo)
        if (folder.isNotEmpty() && snapshot[folder]?.isDir != true) {
            return HostToolResult("${snapshot.head}\nNo folder $folder. source_find finds paths by name.", isError = true)
        }
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val children = snapshot.entries.filter { it.path.startsWith(prefix) && '/' !in it.path.substring(prefix.length) }
        val text = StringBuilder(snapshot.head).append('\n').append(folder.ifEmpty { "(the repository's root)" }).append(":\n")
        children
            .sortedWith(compareBy({ !it.isDir }, { it.path }))
            .forEach { text.append(if (it.isDir) "${it.path.substring(prefix.length)}/" else "${it.path.substring(prefix.length)} (${it.size} bytes)").append('\n') }
        return HostToolResult(text.toString().trimEnd())
    }

    private suspend fun read(
        repo: Repo,
        arguments: JsonObject,
    ): HostToolResult {
        val path = pathOf(arguments.string("path"))
        if (path.isEmpty()) return HostToolResult("Give `path`: a file's path from the repository's root, as source_find shows it.", isError = true)
        val snapshot = snapshot(repo)
        val entry = snapshot[path]
        when {
            entry == null -> return HostToolResult("${snapshot.head}\nNo file $path. source_find finds paths by name.", isError = true)
            entry.isDir -> return HostToolResult("${snapshot.head}\n$path is a folder: source_list shows what is in it.", isError = true)
        }
        val content = file(snapshot, path)
        val lines = content.lines()
        val from = arguments.longIn("from_line", 1, 1L..Long.MAX_VALUE).toInt().coerceAtMost(lines.size.coerceAtLeast(1))
        val to = arguments.longIn("to_line", (from + DEFAULT_LINES - 1).toLong(), from.toLong()..(from + MAX_LINES - 1).toLong()).toInt().coerceAtMost(lines.size)
        val text = StringBuilder(snapshot.head).append('\n').append("$path, lines $from-$to of ${lines.size}:\n")
        for (i in from..to) {
            val line = "$i: " + lines[i - 1]
            if (text.length + line.length > RelayToolServer.OUTPUT_BUDGET) {
                text.append("(stopped at line ${i - 1} to keep this answer short: read from there)\n")
                break
            }
            text.append(line).append('\n')
        }
        if (to < lines.size) text.append("(${lines.size - to} more lines: from_line ${to + 1})\n")
        return HostToolResult(text.toString().trimEnd())
    }

    private suspend fun grep(
        repo: Repo,
        arguments: JsonObject,
    ): HostToolResult {
        val pattern = arguments.string("pattern")?.takeIf { it.isNotEmpty() } ?: return HostToolResult("Give `pattern`: the text to look for.", isError = true)
        val caseSensitive = arguments.bool("case_sensitive") == true
        val matcher: (String) -> Boolean =
            if (arguments.bool("regex") == true) {
                val regex =
                    try {
                        Regex(pattern, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                    } catch (e: IllegalArgumentException) {
                        return HostToolResult("That isn't a valid regex: ${e.message}", isError = true)
                    }
                { line -> regex.containsMatchIn(line) }
            } else {
                { line -> line.contains(pattern, ignoreCase = !caseSensitive) }
            }
        val folder = pathOf(arguments.string("path")).trimEnd('/')
        if (folder.isEmpty()) return HostToolResult("Give `path`: the folder (or file) to search in, like quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client. source_find finds one.", isError = true)
        val maxMatches = arguments.longIn("max_matches", DEFAULT_MATCHES.toLong(), 1L..MAX_MATCHES.toLong()).toInt()
        val snapshot = snapshot(repo)
        val inScope =
            snapshot.files.filter { (it.path == folder || it.path.startsWith("$folder/")) && isText(it.path) && it.size <= MAX_FILE_BYTES }
        if (inScope.isEmpty()) return HostToolResult("${snapshot.head}\nNo text files under $folder. source_find finds paths by name.", isError = true)
        val searched = inScope.sortedBy { it.path }.take(MAX_GREP_FILES)

        val semaphore = Semaphore(PARALLEL_FETCHES)
        val contents =
            coroutineScope {
                searched.map { entry -> async { semaphore.withPermit { entry.path to file(snapshot, entry.path) } } }.awaitAll()
            }
        val text = StringBuilder(snapshot.head).append('\n')
        var matches = 0
        var filesWithMatches = 0
        var stopped = false
        for ((path, content) in contents) {
            var inThisFile = 0
            content.lineSequence().forEachIndexed { index, line ->
                if (stopped || !matcher(line)) return@forEachIndexed
                if (matches >= maxMatches || text.length > RelayToolServer.OUTPUT_BUDGET) {
                    stopped = true
                    return@forEachIndexed
                }
                text
                    .append(path)
                    .append(':')
                    .append(index + 1)
                    .append(": ")
                    .append(shorten(line, MATCH_CHARS))
                    .append('\n')
                matches++
                inThisFile++
            }
            if (inThisFile > 0) filesWithMatches++
            if (stopped) break
        }
        if (matches == 0) text.append("No line under $folder has \"$pattern\" (${plural(searched.size, "file")} searched).\n")
        if (stopped) text.append("(stopped at $matches matches: narrow `path` or the pattern, or raise max_matches)\n")
        if (inScope.size > searched.size) text.append("(searched the first ${searched.size} of ${inScope.size} files under $folder: give a narrower path for the rest)\n")
        if (matches > 0 && !stopped) text.append("${plural(matches, "match", "matches")} in ${plural(filesWithMatches, "file")}.\n")
        return HostToolResult(text.toString().trimEnd())
    }

    // ---- GitHub ----

    private suspend fun snapshot(repo: Repo): Snapshot {
        // Quartz's ref comes from the app's: load that first, since the lock isn't reentrant.
        val app = if (repo == Repo.QUARTZ) snapshot(Repo.AMETHYST) else null
        return snapshotLock.withLock {
            snapshots[repo] ?: load(repo, app).also { snapshots[repo] = it }
        }
    }

    /** The repository at the running version's release tag, or main when there is no such tag; [app] is amethyst's, for quartz. */
    private suspend fun load(
        repo: Repo,
        app: Snapshot?,
    ): Snapshot {
        val (tags, wanted) =
            when (repo) {
                Repo.AMETHYST -> {
                    val version = appVersion()
                    tagsFor(version) to "the app runs $version"
                }

                Repo.QUARTZ -> {
                    checkNotNull(app)
                    val pinned = quartzVersionIn(file(app, VERSIONS_FILE))
                    if (pinned == null) emptyList<String>() to "the app's $VERSIONS_FILE names no quartz version" else listOf("v$pinned") to "${app.repo.key} ${app.ref} builds on quartz $pinned"
                }
            }
        for (tag in tags) {
            tree(repo, tag)?.let { (entries, truncated) -> return Snapshot(repo, tag, "$wanted, its release tag", entries, truncated) }
        }
        val (entries, truncated) =
            tree(repo, MAIN) ?: throw SourceUnavailable("GitHub has no ${repo.key} at $MAIN either: is github.com reachable from this device?")
        val why = "$wanted, with no release tag for it: this is today's $MAIN, which may differ from the running code"
        return Snapshot(repo, MAIN, why, entries, truncated)
    }

    /** The file list of [repo] at [ref], or null when GitHub has no such ref. */
    private suspend fun tree(
        repo: Repo,
        ref: String,
    ): Pair<List<Entry>, Boolean>? {
        val answer = fetch("$API/repos/$OWNER/${repo.key}/git/trees/$ref?recursive=1", API_HEADERS, MAX_TREE_BYTES)
        when (answer.code) {
            200 -> {}

            404, 422 -> {
                return null
            }

            403, 429 -> {
                throw SourceUnavailable("GitHub is limiting this device's API calls (60 an hour without a login); the file lists already loaded still work. Try again later.")
            }

            else -> {
                throw SourceUnavailable("GitHub answered ${answer.code} for the ${repo.key} file list at $ref.")
            }
        }
        val body = answer.body ?: throw SourceUnavailable("GitHub sent an empty ${repo.key} file list.")
        if (answer.truncated) throw SourceUnavailable("The ${repo.key} file list is larger than ${MAX_TREE_BYTES / 1_000_000} MB.")
        val root = Json.parseToJsonElement(body).jsonObject
        val entries =
            root["tree"]?.jsonArray.orEmpty().mapNotNull { element ->
                val item = element.jsonObject
                val path = item["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                when (item["type"]?.jsonPrimitive?.contentOrNull) {
                    "blob" -> Entry(path, isDir = false, size = item["size"]?.jsonPrimitive?.longOrNull ?: 0)
                    "tree" -> Entry(path, isDir = true, size = 0)
                    else -> null
                }
            }
        return entries to (root["truncated"]?.jsonPrimitive?.booleanOrNull == true)
    }

    /** [path]'s text at [snapshot]'s ref, from the cache when it was read before. */
    private suspend fun file(
        snapshot: Snapshot,
        path: String,
    ): String {
        val key = "${snapshot.repo.key}@${snapshot.ref}:$path"
        cacheLock.withLock {
            cache.remove(key)?.let {
                cache[key] = it
                return it
            }
        }
        val answer = fetch("$RAW/$OWNER/${snapshot.repo.key}/${snapshot.ref}/$path", emptyList(), MAX_FILE_BYTES)
        if (answer.code != 200) throw SourceUnavailable("GitHub answered ${answer.code} for ${snapshot.repo.key}/$path at ${snapshot.ref}.")
        val text = (answer.body ?: "") + if (answer.truncated) "\n(the file goes on past ${MAX_FILE_BYTES / 1_000_000} MB)" else ""
        cacheLock.withLock {
            if (cache.put(key, text) == null) cachedChars += text.length
            while (cachedChars > cacheChars && cache.size > 1) {
                val oldest = cache.keys.first()
                cachedChars -= cache.remove(oldest)?.length ?: 0
            }
        }
        return text
    }

    private class SourceUnavailable(
        message: String,
    ) : Exception(message)

    companion object {
        const val NAME = "amethyst-source"
        const val FIND = "source_find"
        const val LIST = "source_list"
        const val READ = "source_read"
        const val GREP = "source_grep"

        private const val TAG = "SourceToolServer"

        const val OWNER = "vitorpamplona"
        const val MAIN = "main"
        private const val API = "https://api.github.com"
        private const val RAW = "https://raw.githubusercontent.com"
        private val API_HEADERS =
            listOf(
                "Accept" to "application/vnd.github+json",
                "X-GitHub-Api-Version" to "2022-11-28",
                // GitHub refuses API calls without one; it names the client, nothing about the user.
                "User-Agent" to "Amethyst",
            )

        /** Where the app pins the quartz version it builds on. */
        const val VERSIONS_FILE = "gradle/libs.versions.toml"

        private const val MAX_TREE_BYTES = 32_000_000
        private const val MAX_FILE_BYTES = 2_000_000
        private const val CACHE_CHARS = 8_000_000L
        private const val MAX_FIND = 100
        private const val DEFAULT_LINES = 300
        private const val MAX_LINES = 1_000
        private const val DEFAULT_MATCHES = 80
        private const val MAX_MATCHES = 400
        private const val MATCH_CHARS = 240
        private const val MAX_GREP_FILES = 300
        private const val PARALLEL_FETCHES = 8

        private val TEXT_EXTENSIONS =
            setOf("kt", "kts", "java", "md", "xml", "json", "toml", "gradle", "properties", "swift", "py", "sh", "txt", "yml", "yaml", "pro", "cfg", "html", "js", "css")

        internal fun isText(path: String): Boolean = path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS

        private val VERSION = Regex("""(\d+\.\d+\.\d+)(-[0-9A-Za-z.]+)?""")

        /** The release tags [appVersion] could be built from: the whole version first, then without a build suffix. */
        internal fun tagsFor(appVersion: String): List<String> {
            val match = VERSION.find(appVersion) ?: return emptyList()
            return listOf("v" + match.value, "v" + match.groupValues[1]).distinct()
        }

        private val QUARTZ_VERSION = Regex("""(?m)^\s*quartzKmp\s*=\s*"([^"]+)"""")

        internal fun quartzVersionIn(versionsToml: String): String? = QUARTZ_VERSION.find(versionsToml)?.groupValues?.get(1)

        /** A path from the repository's root, however it was written. */
        internal fun pathOf(text: String?): String =
            text
                ?.trim()
                ?.removePrefix("https://github.com/")
                ?.trimStart('/')
                .orEmpty()

        private suspend fun fetchOn(
            clients: IRoleBasedHttpClientBuilder,
            url: String,
            headers: List<Pair<String, String>>,
            maxBytes: Int,
        ): Fetched {
            val response = clients.sendRaw(RawRequest("GET", url, headers), upload = false, maxBytes = maxBytes)
            return Fetched(response.code, response.body?.decodeToString(), response.truncated)
        }

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        private const val REPO_SCHEMA =
            """"repo":{"type":"string","enum":["amethyst","quartz"],"description":"amethyst: the app (default); quartz: the Nostr protocol library it builds on"}"""

        val TOOLS =
            listOf(
                HostTool(
                    FIND,
                    "Finds files and folders in Amethyst's source (or quartz's) by words of their path, at the version this app runs: " +
                        "\"RelayStats\", \"nip42 auth\", \"relayClient diagnostics\". Every word must be in the path.",
                    schema("""{"type":"object","properties":{"query":{"type":"string","description":"Words of the path"},$REPO_SCHEMA},"required":["query"]}"""),
                ),
                HostTool(
                    LIST,
                    "Lists a folder of Amethyst's source (or quartz's) at the version this app runs: its subfolders and files with sizes. " +
                        "Without `path`, the repository's root.",
                    schema("""{"type":"object","properties":{"path":{"type":"string","description":"A folder from the repository's root"},$REPO_SCHEMA}}"""),
                ),
                HostTool(
                    READ,
                    "Reads a file of Amethyst's source (or quartz's) at the version this app runs, with line numbers, 300 lines at a time by " +
                        "default (at most 1000). Cite what you find as path:line.",
                    schema(
                        """{"type":"object","properties":{"path":{"type":"string","description":"The file's path from the repository's root"},$REPO_SCHEMA,"from_line":{"type":"integer","description":"First line, from 1"},"to_line":{"type":"integer","description":"Last line"}},"required":["path"]}""",
                    ),
                ),
                HostTool(
                    GREP,
                    "Searches the text files under one folder (or one file) of Amethyst's source (or quartz's) at the version this app runs " +
                        "for a text, or a regex with `regex`, and returns each matching line as path:line: text. Case-insensitive unless " +
                        "`case_sensitive`. It reads up to 300 files, so give the narrowest folder that holds what you look for.",
                    schema(
                        """{"type":"object","properties":{"pattern":{"type":"string"},"path":{"type":"string","description":"The folder or file to search, from the repository's root"},$REPO_SCHEMA,"regex":{"type":"boolean"},"case_sensitive":{"type":"boolean"},"max_matches":{"type":"integer","description":"Default 80, at most 400"}},"required":["pattern","path"]}""",
                    ),
                ),
            )

        /**
         * Where things are in the code, so the assistant knows where to start. Every path here is
         * checked against the repositories by SourceToolServerTest.
         */
        internal val MAP =
            listOf(
                Repo.AMETHYST to "commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons",
                Repo.AMETHYST to "commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/relayClient",
                Repo.AMETHYST to "commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/relays",
                Repo.AMETHYST to "commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/model/Account.kt",
                Repo.AMETHYST to "commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/ui",
                Repo.AMETHYST to "assistant/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/claudecode",
                Repo.QUARTZ to "quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client",
                Repo.QUARTZ to "quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/pool",
                Repo.QUARTZ to "quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/auth",
                Repo.QUARTZ to "quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip01Core/relay/client/stats",
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = listOf(FIND, LIST, READ, GREP),
                brief =
                    "Amethyst is open source (github.com/vitorpamplona/amethyst, MIT), one Kotlin Multiplatform codebase for Android, iOS and " +
                        "desktop; its Nostr protocol code is the quartz library (github.com/vitorpamplona/quartz). When something fails or " +
                        "behaves oddly and the user wants to know why, read the code instead of guessing (amethyst-source: source_find, " +
                        "source_list, source_read, source_grep, at the version this app runs; repo \"quartz\" for the library), and cite what " +
                        "you find as path:line. Where to start, in amethyst: commons/…/commons/ holds the app's logic (accounts, feeds, " +
                        "ViewModels), with relayClient/ for which relays each feed and screen asks and relays/ for relay health, checkups and " +
                        "lists; model/Account.kt wires the account; commonsUI/…/commons/ui/ has every screen; the assistant's own tools are in " +
                        "assistant/…/claudecode/. In quartz, quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nipXX…/ are the NIPs, and " +
                        "nip01Core/relay/client/ is the relay pool: NostrClient.kt, pool/ (REQs, the outbox of events to send), auth/ (NIP-42), " +
                        "reqs/, stats/ (what relay_diagnostics reads). Pair it with relay_diagnostics and relay_watch: see what a relay " +
                        "said, then find the code that sent the request or handled the answer.",
            )
    }
}
