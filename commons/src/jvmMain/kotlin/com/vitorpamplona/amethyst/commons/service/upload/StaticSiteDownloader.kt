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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.text.Normalizer
import java.util.UUID

/**
 * Writes every file of a NIP-5A site into a directory. The manifest is someone else's and the servers
 * are untrusted, so:
 *
 * - every path is judged before anything is downloaded ([layout]): none may leave the directory, name
 *   a file twice, or mean something else on another system. One bad path refuses the whole site;
 * - a blob is kept only when it hashes to what the manifest pins, and one of more than
 *   [SiteBlobServers.MAX_FILE_BYTES] is given up on;
 * - the files are written to a new directory beside the target, where no link can be waiting, and it
 *   takes the target's name at the end: a failure leaves nothing, never half a site.
 */
class StaticSiteDownloader(
    private val client: BlossomClient,
) {
    class DownloadedFile(
        val path: String,
        val sha256: HexKey,
        val size: Long,
        val server: String,
    )

    /** No server had the blob [path] names. */
    class UnresolvableFileException(
        val path: String,
        val sha256: HexKey,
        val servers: List<String>,
    ) : IOException("no server returned a blob matching the manifest hash of $path")

    /** Downloads [paths] into [target], which must not exist; its parents are created. Returns the files in path order. */
    suspend fun download(
        paths: List<PathTag>,
        servers: SiteBlobServers,
        target: File,
    ): List<DownloadedFile> =
        withContext(Dispatchers.IO) {
            val files = layout(paths)
            val directory = target.absoluteFile.toPath().normalize()
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) throw FileAlreadyExistsException(target.path)
            val parent = Files.createDirectories(directory.parent ?: throw IOException("$target has no parent directory"))
            val part = parent.resolve(".${directory.fileName}.${UUID.randomUUID()}.part")
            PartialFiles.shared.track(part.toOkioPath())
            try {
                Files.createDirectory(part)
                val slots = Semaphore(PARALLEL)
                val done =
                    coroutineScope {
                        files
                            .groupBy { it.sha256 }
                            .map { (hash, sharing) -> async { slots.withPermit { fetch(hash, sharing, servers, part) } } }
                            .awaitAll()
                            .flatten()
                    }
                // REPLACE_EXISTING is left out: a directory that appeared meanwhile is not ours to replace.
                Files.move(part, directory)
                val byPath = done.associateBy { it.path }
                files.map { byPath.getValue(it.webPath) }
            } finally {
                val left = part.toFile()
                if (left.exists() && !left.deleteRecursively()) Log.w(TAG) { "could not delete $left" }
                PartialFiles.shared.forget(part.toOkioPath())
            }
        }

    private suspend fun fetch(
        hash: HexKey,
        sharing: List<SiteFile>,
        servers: SiteBlobServers,
        part: Path,
    ): List<DownloadedFile> {
        val first = sharing.first()
        val firstFile = place(part, first)
        val fetched = servers.fetch(client, hash, firstFile.toOkioPath()) ?: throw UnresolvableFileException(first.webPath, hash, servers.known)
        sharing.drop(1).forEach { Files.copy(firstFile, place(part, it)) }
        return sharing.map { DownloadedFile(it.webPath, hash, fetched.size, fetched.server) }
    }

    /** Where [file] goes under [part], its directories made. [layout] judged the names; this is the check on what they became. */
    private fun place(
        part: Path,
        file: SiteFile,
    ): Path {
        val path = file.segments.fold(part) { directory, segment -> directory.resolve(segment) }
        if (path.normalize() != path || !path.startsWith(part)) throw UnsafeSitePathException(file.webPath, "it leaves the directory")
        val directory = Files.createDirectories(path.parent)
        if (!directory.toRealPath().startsWith(part.toRealPath())) throw UnsafeSitePathException(file.webPath, "it leaves the directory")
        return path
    }

    /** One file of the manifest: its [webPath] as signed, and the names of its directories and itself. */
    class SiteFile internal constructor(
        val webPath: String,
        val sha256: HexKey,
        val segments: List<String>,
    )

    companion object {
        private const val TAG = "StaticSiteDownloader"
        private const val PARALLEL = 4
        private const val MAX_NAME_BYTES = 255

        // What Linux takes as one path. Deeper than any site is, a manifest only costs memory.
        private const val MAX_PATH_BYTES = 4096
        private const val MAX_DEPTH = 64
        private val DRIVE = Regex("^[A-Za-z]:")
        private val WINDOWS_FORBIDDEN = Regex("[<>:\"|?*]|[. ]$|^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\.|$)", RegexOption.IGNORE_CASE)

        /**
         * The files [paths] stand for, or an [UnsafeSitePathException] naming the first path that can't
         * be written safely. Paths are taken literally: `%2e%2e` is a name with percent signs in it.
         */
        fun layout(
            paths: List<PathTag>,
            windows: Boolean = File.separatorChar == '\\',
        ): List<SiteFile> {
            // Compared the way a case-insensitive disk that normalizes names would.
            val byName = HashMap<String, SiteFile>()
            val directories = HashMap<String, String>()
            for (tag in paths) {
                val file = SiteFile(tag.path, tag.hash.lowercase(), segmentsOf(tag.path, windows))
                val folded = file.segments.map(::folded)
                val name = folded.joinToString("/")
                val taken = byName[name]
                if (taken != null) {
                    if (taken.webPath == file.webPath && taken.sha256 == file.sha256) continue
                    throw UnsafeSitePathException(file.webPath, "it is the same file as ${taken.webPath} on some disks")
                }
                byName[name] = file
                for (depth in 1 until folded.size) directories.putIfAbsent(folded.take(depth).joinToString("/"), file.webPath)
            }
            byName.forEach { (name, file) -> directories[name]?.let { throw UnsafeSitePathException(file.webPath, "it is also the directory of $it") } }
            return byName.values.sortedBy { it.webPath }
        }

        private fun folded(name: String) = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()

        private fun segmentsOf(
            path: String,
            windows: Boolean,
        ): List<String> {
            fun refuse(why: String): Nothing = throw UnsafeSitePathException(path, why)
            if (path.length > MAX_PATH_BYTES || path.encodeToByteArray().size > MAX_PATH_BYTES) refuse("it is longer than $MAX_PATH_BYTES bytes")
            if (path.any { it.code < 0x20 || it.code == 0x7f }) refuse("it has a control character")
            if ('\\' in path) refuse("it has a backslash")
            val segments = path.removePrefix("/").split('/')
            if (segments.size > MAX_DEPTH) refuse("it is more than $MAX_DEPTH names deep")
            for (segment in segments) {
                when {
                    segment.isEmpty() -> refuse("it has an empty name")
                    segment == "." || segment == ".." -> refuse("it has a '$segment' in it")
                    DRIVE.containsMatchIn(segment) -> refuse("it has a drive letter")
                    segment.encodeToByteArray().size > MAX_NAME_BYTES -> refuse("a name in it is too long")
                    windows && WINDOWS_FORBIDDEN.containsMatchIn(segment) -> refuse("Windows can't have a file named '$segment'")
                }
            }
            return segments
        }
    }
}

/** A manifest path that can't be written to disk safely, and why. */
class UnsafeSitePathException(
    val path: String,
    why: String,
) : IOException("the manifest path '${path.take(200)}' can't be saved: $why")
