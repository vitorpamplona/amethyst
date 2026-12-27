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
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nipB7Blossom.BlossomReport
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * `amy blossom …`: Blossom blob storage (nak's `blossom`, but fuller). Auth'd operations use the
 * active account (BUD-01/02/04/05/09 kind:24242 events); downloads and HEAD checks are public.
 *
 * Thin assembly only: all HTTP + auth live in commons `BlossomClient` / `BlossomAuth` and quartz
 * `BlossomAuthorizationEvent` / `BlossomReport`; this file wires flags and shapes output. The
 * upload is [MediaUploads], the server list [BlossomServersCommands], the account's files across
 * its servers [BlossomLibraryCommands].
 */
object BlossomCommands {
    val USAGE: String =
        """
        |Blossom blobs (NIP-B7 / BUD-01/02/04/05/09):
        |  blossom upload [--server URL] FILE           upload a file as the apps do: to --server (default:
        |          [--mime-type M] [--mirror]            your first kind:10063 server), falling back through
        |          [--keep-metadata] [--alt TEXT]        the rest of that list, checking what the server
        |          [--quality low|medium|high|           serves; --mirror then mirrors it to the others.
        |             desktop_high]                      A JPEG loses its camera metadata (GPS position,
        |                                                time, device) unless --keep-metadata; `metadata`
        |                                                in the output says what was done. --quality
        |                                                re-encodes an image. Prints a ready `imeta`.
        |  blossom media [--server URL] FILE …          the same through BUD-05 /media: the server may
        |                                                optimize the media (transcode/strip).
        |  blossom download URL|HASH [--out FILE]       download a blob and check it against its hash: a
        |          [--server URL[,URL]] [--author USER]  URL, a blossom: URI, or a HASH from --server, else
        |          [--auth]                              --author's (default: your) kind:10063 servers;
        |                                                --auth signs the request for a private server
        |  blossom list --server URL [USER]             list a user's blobs (defaults to self)
        |  blossom delete HASH[,HASH]                   delete blobs you own from --server
        |          --server URL[,URL]                    (--all-servers --yes: from every server of your
        |                                                kind:10063 list)
        |  blossom check --server URL HASH[,HASH]       HEAD-check blobs exist (fails if any missing)
        |  blossom check --server URL --upload FILE     ask whether the server would take FILE (BUD-06)
        |  blossom mirror [--server URL] SOURCE-URL     ask --server (default: every kind:10063 server
        |                                                but the source's) to mirror a blob (BUD-04),
        |                                                downloading and re-uploading where /mirror is missing
        |  blossom report --server URL HASH             PUT a signed NIP-56 blob report (BUD-09);
        |          [--type T] [--comment C]              --type is a NIP-56 code (spam, illegal,
        |          [--uploader HEX]                      nudity, malware, …; default: other)
        """.trimMargin() + "\n" + BlossomServersCommands.USAGE + "\n" + BlossomLibraryCommands.USAGE

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "blossom",
            tail,
            "blossom <upload|media|download|list|delete|check|mirror|report|servers|files|sync|import>",
            help = USAGE,
            routes =
                mapOf(
                    "upload" to { rest -> upload(dataDir, rest, media = false) },
                    "media" to { rest -> upload(dataDir, rest, media = true) },
                    "download" to { rest -> download(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                    "check" to { rest -> check(dataDir, rest) },
                    "mirror" to { rest -> mirror(dataDir, rest) },
                    "report" to { rest -> report(dataDir, rest) },
                    "servers" to { rest -> BlossomServersCommands.dispatch(dataDir, rest) },
                    "files" to { rest -> BlossomLibraryCommands.files(dataDir, rest) },
                    "sync" to { rest -> BlossomLibraryCommands.sync(dataDir, rest) },
                    "import" to { rest -> BlossomLibraryCommands.import(dataDir, rest) },
                ),
        )

    /** `blossom check --server URL HASH[,HASH]` — HEAD each blob; fail if any is missing (BUD-01). */
    private suspend fun check(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = args.flag("server") ?: return Output.error("bad_args", "blossom check requires --server URL")
        args.flag("upload")?.let { return preflight(dataDir, args, server, MediaUploads.requireFile(it)) }
        val hashes = hashes(args)
        args.rejectUnknown()

        // Read-only HEAD probe — no auth, so it runs anonymously without an account.
        Context.openOrAnonymous(dataDir).use { ctx ->
            val client = ctx.blossom
            val results =
                hashes.map { hash ->
                    val found = client.has(hash, server)
                    mapOf("sha256" to hash, "found" to found)
                }
            val allFound = results.all { it["found"] == true }
            Output.emit(mapOf("server" to server, "all_found" to allFound, "results" to results))
            return if (allFound) 0 else 1
        }
    }

    /** `blossom check --server URL --upload FILE`: BUD-06, whether the server would take the file as it is. */
    private suspend fun preflight(
        dataDir: DataDir,
        args: Args,
        server: String,
        file: File,
    ): Int {
        val type = args.flag("mime-type") ?: MediaUploads.mimeTypeOf(file)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val hash = withContext(Dispatchers.IO) { file.inputStream().use { sha256StreamWithCount(it).first.toHexKey() } }
            val auth = BlossomAuth.createUploadAuth(hash, file.length(), "Upload ${file.name}", ctx.signer)
            val answer = ctx.blossom.preflight(hash, file.length(), type, server, auth)
            Output.emit(mapOf("server" to server, "sha256" to hash, "size_bytes" to file.length(), "type" to type, "accepted" to answer.accepted, "status" to answer.status, "reason" to answer.reason))
            return if (answer.accepted) 0 else 1
        }
    }

    /** Every sha256 given, as words or comma lists. */
    private fun hashes(args: Args): List<String> {
        val hashes = args.positional.flatMap { StaticSiteFetch.commaList(it) }.map { it.lowercase() }
        require(hashes.isNotEmpty()) { "missing positional arg: sha256" }
        hashes.forEach { require(isHash(it)) { "not a sha256: $it" } }
        return hashes
    }

    private fun isHash(text: String) = text.length == 64 && text.all { it in "0123456789abcdef" }

    /** The sha256 a blob URL names: its last path segment that is one (`/<hash>.jpg`, `/<hash>/photo.jpg`). */
    private fun hashIn(url: String): String? =
        url
            .substringBefore('?')
            .substringBefore('#')
            .split('/')
            .map { it.substringBefore('.').lowercase() }
            .lastOrNull(::isHash)

    /**
     * `blossom mirror --server URL SOURCE-URL` — ask the server to mirror the
     * blob at SOURCE-URL (BUD-04). The sha256 (last path segment of the source
     * URL) is signed into the upload auth.
     */
    private suspend fun mirror(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = args.flag("server")
        val sourceUrl = args.positional(0, "source-url")
        val hash = hashIn(sourceUrl) ?: return Output.error("bad_args", "could not extract a sha256 from the source url '$sourceUrl'")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The apps' mirror: every server of the list but the one the blob came from.
            val targets = if (server != null) listOf(server) else BlossomUploadMirror.targets(sourceUrl, ctx.accountBlossomServers())
            if (targets.isEmpty()) return Output.error("no_servers", "no --server given and no other Blossom server in your kind:10063 list")
            val outcomes = BlossomUploadMirror.mirror(sourceUrl, hash, null, null, targets, ctx.signer) { ctx.blossom }
            Output.emit(
                mapOf(
                    "sha256" to hash,
                    "source" to sourceUrl,
                    "server" to server,
                    "mirrored" to outcomes.filter { it.error == null }.map { it.server },
                    "failed" to outcomes.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
                ),
            )
            return if (outcomes.all { it.error == null }) 0 else 1
        }
    }

    /**
     * The apps' upload ([MediaUploads]): the camera metadata of a photo removed, the chosen server,
     * then the rest of the kind:10063 list, the served file checked, a held or identical blob
     * counted, and with `--mirror` the other servers asked to pull it.
     */
    private suspend fun upload(
        dataDir: DataDir,
        rest: Array<String>,
        media: Boolean,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("mirror"))
        val file = MediaUploads.requireFile(args.positional(0, "file"))
        val options = MediaUploads.options(args, optimize = media)
        val alt = args.flag("alt")
        val dimension = MediaUploads.dimension(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(MediaUploads.upload(ctx, file, options, alt ?: file.name, dimension).fields(alt))
            return 0
        }
    }

    /**
     * A blob by URL, `blossom:` URI or hash. The bytes are checked against the hash the caller or
     * the address names, so a server that answers with something else is passed over.
     */
    private suspend fun download(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "url-or-hash").trim()
        val servers = StaticSiteFetch.commaList(args.flag("server"))
        val author = args.flag("author")
        val out = args.flag("out")
        val sign = args.bool("auth")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        val uri = if (target.startsWith("blossom:")) BlossomUri.parse(target) ?: return Output.error("bad_args", "not a blossom: URI: $target") else null
        val isUrl = target.startsWith("http://") || target.startsWith("https://")
        val bare = target.lowercase()
        if (uri == null && !isUrl && !isHash(bare)) return Output.error("bad_args", "expected a URL, a blossom: URI or a sha256, got '$target'")
        val expected = uri?.sha256?.lowercase() ?: if (isUrl) hashIn(target) else bare

        // A public download needs no account.
        val open = if (sign) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            ctx.prepare()
            val urls =
                if (isUrl) {
                    listOf(target)
                } else {
                    val hash = requireNotNull(expected)
                    val known = servers + uri?.servers.orEmpty().map { if (it.contains("://")) it else "https://$it" }
                    val owners = listOfNotNull(author?.let { ctx.requireUserHex(it) }) + uri?.authors.orEmpty()
                    val holders =
                        known.ifEmpty {
                            val whose = owners.ifEmpty { if (ctx.anonymous) emptyList() else listOf(ctx.identity.pubKeyHex) }
                            whose.flatMap { BlossomServersCommands.serverList(ctx, it, StaticSiteManifests.relaysFor(ctx, it))?.servers().orEmpty() }
                        }
                    if (holders.isEmpty()) return Output.error("no_servers", "nowhere to look for $hash: pass --server URL or --author USER")
                    holders.distinct().map { BlossomServerUrl.blob(it, hash, uri?.extension?.takeIf { ext -> ext.isNotEmpty() && ext != "bin" }.orEmpty()) }
                }

            val tried = mutableListOf<Map<String, String>>()
            for (url in urls) {
                val auth = if (sign) BlossomAuth.createGetAuth(expected, "Get blob", ctx.signer) else null
                val bytes =
                    try {
                        ctx.blossom.download(url, auth)
                    } catch (e: IOException) {
                        // With one address the failure keeps its own code; with several the next may answer.
                        if (urls.size == 1) throw e
                        tried += mapOf("url" to url, "error" to (e.message ?: "unreachable"))
                        continue
                    }
                if (bytes == null) {
                    tried += mapOf("url" to url, "error" to "not served")
                    continue
                }
                val hash = sha256(bytes).toHexKey()
                if (expected != null && hash != expected) {
                    tried += mapOf("url" to url, "error" to "served other bytes ($hash)")
                    continue
                }
                if (out != null) File(out).writeBytes(bytes)
                Output.emit(mapOf("url" to url, "size_bytes" to bytes.size, "sha256" to hash, "verified" to (expected != null), "saved_to" to out))
                return 0
            }
            val code = if (tried.any { it["error"].orEmpty().startsWith("served other") }) "hash_mismatch" else "not_found"
            return Output.error(code, "no server returned the blob: ${tried.joinToString("; ") { "${it["url"]}: ${it["error"]}" }}", mapOf("sha256" to expected, "tried" to tried))
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = args.flag("server") ?: return Output.error("bad_args", "blossom list requires --server URL")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pubkey = args.positionalOrNull(0)?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val auth = BlossomAuth.createListAuth("List blobs", ctx.signer, servers = listOf(server))
            val blobs = ctx.blossom.list(server, pubkey, auth)
            Output.emit(mapOf("server" to server, "pubkey" to pubkey, "count" to blobs.size, "blobs" to blobs))
            return 0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val named = StaticSiteFetch.commaList(args.flag("server"))
        val everywhere = args.bool("all-servers")
        val confirmed = args.bool("yes")
        val hashes = hashes(args)
        args.rejectUnknown()
        require(everywhere != named.isNotEmpty()) { "blossom delete requires --server URL (or --all-servers)" }
        require(!everywhere || confirmed) { "--all-servers deletes the blob from every server of your list; pass --yes to confirm" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val servers = named.ifEmpty { ctx.accountBlossomServers() }
            if (servers.isEmpty()) return Output.error("no_servers", "no Blossom server in your kind:10063 list")
            val results =
                hashes.flatMap { hash ->
                    servers.map { server ->
                        val auth = BlossomAuth.createDeleteAuth(hash, "Delete blob", ctx.signer, servers = listOf(server))
                        val error =
                            try {
                                if (ctx.blossom.delete(hash, server, auth)) null else "refused, or not held"
                            } catch (e: IOException) {
                                e.message ?: "unreachable"
                            }
                        mapOf("sha256" to hash, "server" to server, "deleted" to (error == null), "error" to error)
                    }
                }
            // One blob on one server keeps its flat shape; `results` has every pair.
            val deleted = results.all { it["deleted"] == true }
            Output.emit(mapOf("sha256" to hashes.singleOrNull(), "server" to servers.singleOrNull(), "deleted" to deleted, "results" to results))
            return if (deleted) 0 else 1
        }
    }

    /**
     * `blossom report --server URL HASH [--type T] [--comment C] [--uploader HEX]`
     * — PUT a signed NIP-56 (kind 1984) blob report to the server's /report
     * endpoint (BUD-09). [type] is a NIP-56 report code (spam, illegal, nudity,
     * malware, …), defaulting to `other`.
     */
    private suspend fun report(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = args.flag("server") ?: return Output.error("bad_args", "blossom report requires --server URL")
        val hash = args.positional(0, "sha256")
        val type =
            args.flag("type")?.let { code ->
                ReportType.entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
                    ?: return Output.error("bad_args", "unknown --type '$code' (use ${ReportType.entries.joinToString("|") { it.code }})")
            } ?: ReportType.OTHER
        val comment = args.flag("comment") ?: ""
        val uploader = args.flag("uploader")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = ctx.signer.sign(BlossomReport.build(hash, type, uploader, comment))
            val ok = ctx.blossom.report(server, event.toJson())
            Output.emit(mapOf("server" to server, "sha256" to hash, "type" to type.code, "reported" to ok))
            return if (ok) 0 else 1
        }
    }
}
