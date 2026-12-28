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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.BlossomDownload
import com.vitorpamplona.amethyst.commons.service.upload.BlossomHashMismatchException
import com.vitorpamplona.amethyst.commons.service.upload.BlossomSaveException
import com.vitorpamplona.amethyst.commons.service.upload.ServedBlob
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

/**
 * `blossom download URL|HASH…`: streams each blob to where it goes, hashed on the way, so its size
 * doesn't matter. A name that is a hash is a promise about the bytes: when they hash to something else
 * nothing is saved. A hash or a `blossom:` URI is looked for on several servers, until one has it.
 */
internal object BlossomDownloadCommand {
    private const val STDOUT = "-"

    /** Where the bytes of one input go. */
    private sealed interface Target {
        /** Hashed and dropped. */
        data object Nowhere : Target

        data object Stdout : Target

        class Path(
            val file: File,
            val asTyped: String,
        ) : Target

        /** Into a directory, under the blob's own hash. */
        class Directory(
            val dir: File,
        ) : Target
    }

    /** One finished transfer: what came, and the path it was saved under. */
    private class Transfer(
        val answer: BlossomDownload,
        val savedTo: String?,
    )

    /** The target of one input, and whether bytes went where they can't be taken back: stdout, a pipe. */
    private class Sink(
        val target: Target,
    ) {
        var wrote = false

        fun writing(write: () -> Unit) {
            wrote = true
            write()
        }
    }

    private class Options(
        val servers: List<String>,
        val author: String?,
        /** Sign the first request, not only one a server refused. */
        val sign: Boolean,
    )

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val options = Options(BlossomArgs.servers(args), args.flag("author"), args.bool("auth"))
        val out = args.flag("out")
        val outDir = args.flag("out-dir")?.let(::File)
        val count = args.positionalCount
        val inputs = InputReader.lines(args, "url or sha256")
        val given = args.positional
        args.rejectUnknown()
        if (out != null && outDir != null) return Output.error("bad_args", "--out and --out-dir are two places: give one")

        val outs =
            when {
                out == null -> null
                count == 0 || STDOUT in given -> return Output.error("bad_args", "--out names the file of one blob; for a list from stdin use --out-dir DIR")
                count == 1 -> listOf(out)
                else -> out.split(',').map { it.trim() }
            }
        if (outs != null && outs.size != count) return Output.error("bad_args", "--out has ${outs.size} names for $count blobs; give one each, separated by commas, or --out-dir DIR")
        if (outs != null && count > 1 && STDOUT in outs) return Output.error("bad_args", "--out - writes one blob to stdout, not $count")
        val targets = outs?.map { if (it == STDOUT) Target.Stdout else fileTarget(it) ?: return 2 }
        if (outDir != null && !outDir.isDirectory && !outDir.mkdirs()) return Output.error("bad_args", "--out-dir: could not create $outDir")

        // Public reads: they run without an account, and sign only when a server insists.
        val open = if (options.sign) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            if (options.sign) ctx.prepare()
            var index = 0
            return forEachInput(inputs) { input -> download(ctx, input, options, targets?.get(index++) ?: outDir?.let(Target::Directory) ?: Target.Nowhere) }
        }
    }

    private fun fileTarget(typed: String): Target? {
        // A link is written through, as `>` would, so the file it points to is the one replaced.
        val file = File(typed).canonicalFile
        val problem =
            when {
                typed.isEmpty() -> "--out has an empty name in it"
                file.isDirectory -> "--out: $typed is a directory (use --out-dir)"
                file.parentFile?.isDirectory != true -> "--out: no directory ${file.parentFile}"
                else -> return Target.Path(file, typed)
            }
        Output.error("bad_args", problem)
        return null
    }

    /** A blob to get: [urls] are tried in order, and [hash] is what the bytes must be, when it is known. */
    private class Wanted(
        val urls: List<String>,
        val hash: String?,
        val extension: String,
        val client: BlossomClient,
    )

    /**
     * Where [input] is looked for: at its own URL; else, for a hash or a `blossom:` URI, on `--server`,
     * the servers and people the URI names, and the kind:10063 list of `--author` (without either, the
     * account's own). A server that someone else names can't lead to this machine or its network.
     */
    private suspend fun locate(
        ctx: Context,
        input: String,
        options: Options,
    ): Wanted {
        if (BlossomArgs.isUrl(input)) return Wanted(listOf(input), BlossomArgs.promisedHash(input), BlossomArgs.extensionIn(input), ctx.blossom)
        val uri = if (input.startsWith("blossom:", ignoreCase = true)) BlossomUri.parse(input) ?: throw BadArgs("not a blossom: URI: '${input.take(80)}'") else null
        val hash = uri?.sha256?.lowercase() ?: BlossomArgs.requireHash(input)
        // `bin` is what a URI says when it doesn't know.
        val extension = BlossomArgs.extensionIn(if (uri == null) input else "$hash.${uri.extension}").takeIf { uri == null || it != "bin" }.orEmpty()

        val strangers = SiteLocator.usable(uri?.servers.orEmpty().map { if ("://" in it) it else "https://$it" }, options.servers)
        var holders = options.servers + strangers
        var own = emptyList<String>()
        if (holders.isEmpty() || options.author != null) {
            val authors = (listOfNotNull(options.author?.let { ctx.requireUserHex(it) }) + uri?.authors.orEmpty()).distinct()
            val whose = authors.ifEmpty { if (ctx.anonymous) emptyList() else listOf(ctx.identity.pubKeyHex) }
            for (author in whose) {
                val listed = BlossomServersCommands.serverList(ctx, author, StaticSiteManifests.relaysFor(ctx, author))?.servers().orEmpty()
                if (author == ctx.identity.pubKeyHex) own = listed
                holders = holders + SiteLocator.usable(listed, options.servers + own)
            }
        }
        return Wanted(holders.distinct().map { BlossomServerUrl.blob(it, hash, extension) }, hash, extension, ctx.siteBlossom(options.servers + own))
    }

    private suspend fun download(
        ctx: Context,
        input: String,
        options: Options,
        target: Target,
    ): Int {
        val wanted = locate(ctx, input, options)
        val hash = wanted.hash
        if (wanted.urls.isEmpty()) return Output.error("no_servers", "nowhere to look for $hash: add --server URL or --author USER", mapOf("sha256" to hash))

        val tried = mutableListOf<Failure>()
        for (url in wanted.urls) {
            val sink = Sink(target)
            var savedTo: String? = null
            val failure =
                try {
                    val ask: suspend (String?) -> BlossomDownload = { auth -> transfer(wanted, url, auth, sink).also { savedTo = it.savedTo }.answer }
                    val answer =
                        when {
                            options.sign -> ask(BlossomAuth.createGetAuth(hash, "Get ${hash ?: url}", ctx.signer, servers = listOf(url)))

                            // Only a blob's own URL is worth a signature nobody asked for: there is a hash to scope it to.
                            hash != null -> ctx.askSigned(hash, url, ask)

                            else -> ask(null)
                        }
                    val blob = answer.blob
                    if (blob != null) return done(url, blob, hash, savedTo, target)
                    Failure(url, if (answer.status == 404) "not found" else "HTTP ${answer.status}") { refused(url, answer) }
                } catch (e: BlossomHashMismatchException) {
                    Failure(url, "served other bytes (${e.actual})", forged = true) { Output.error("hash_mismatch", e.message, mapOf("url" to url, "expected" to e.expected, "sha256" to e.actual)) }
                } catch (e: BlossomSaveException) {
                    return writeFailed((target as? Target.Path)?.asTyped ?: outDirOf(target), e.cause ?: e)
                } catch (e: IOException) {
                    if (Output.isClosed) throw e
                    Failure(url, e.message ?: "unreachable") { blossomError(e, url) }
                }
            tried += failure
            // What was written through can't be taken back: another server's bytes would only follow it.
            if (wanted.urls.size == 1 || sink.wrote) return failure.report()
        }
        return Output.error(
            if (tried.any { it.forged }) "hash_mismatch" else "not_found",
            "no server returned the blob: ${tried.joinToString("; ") { "${it.url}: ${it.error}" }}",
            mapOf("sha256" to hash, "tried" to tried.map { mapOf("url" to it.url, "error" to it.error) }),
        )
    }

    /** Why [url] did not give the blob; [report] is the error when it was the only one asked. */
    private class Failure(
        val url: String,
        val error: String,
        val forged: Boolean = false,
        val report: () -> Int,
    )

    private fun refused(
        url: String,
        answer: BlossomDownload,
    ): Int {
        val fields = mapOf("url" to url) + answer.fields()
        if (answer.status == 404) return Output.error("not_found", "server returned no blob for $url", fields)
        return Output.error("http_error", "HTTP ${answer.status} for $url" + (answer.reason?.let { ": $it" } ?: ""), fields)
    }

    private fun done(
        url: String,
        blob: ServedBlob,
        hash: String?,
        savedTo: String?,
        target: Target,
    ): Int {
        val result =
            mapOf(
                "url" to url,
                "size_bytes" to blob.size,
                "sha256" to blob.sha256,
                // False when the address names no hash to check the bytes against.
                "verified" to (hash != null),
                "type" to blob.contentType,
                "saved_to" to savedTo,
            ) + if (target == Target.Nowhere) mapOf("note" to "the bytes were not saved: add --out FILE, --out - or --out-dir DIR") else emptyMap()
        // `--out -`: stdout is the blob.
        if (target == Target.Stdout) Output.aside(result) else Output.emit(result)
        return 0
    }

    private suspend fun transfer(
        wanted: Wanted,
        url: String,
        auth: String?,
        sink: Sink,
    ): Transfer {
        val hash = wanted.hash
        val blossom = wanted.client
        return when (val target = sink.target) {
            Target.Nowhere -> {
                Transfer(checked(url, hash, blossom.stream(url, auth)), null)
            }

            Target.Stdout -> {
                Transfer(checked(url, hash, blossom.stream(url, auth) { buffer, count -> sink.writing { Output.bytes(buffer, count) } }), STDOUT)
            }

            is Target.Directory -> {
                var name = ""
                val answer =
                    blossom.downloadInto(url, target.dir.toOkioPath(), auth, hash) { blob ->
                        (blob.sha256 + if (wanted.extension.isEmpty()) "" else ".${wanted.extension}").also { name = it }
                    }
                Transfer(answer, File(target.dir, name).path.takeIf { answer.blob != null })
            }

            is Target.Path -> {
                val file = target.file
                val answer =
                    if (file.exists() && !file.isFile) {
                        // /dev/null, /dev/stdout, a named pipe: written to, never replaced.
                        saving(file) { file.outputStream() }.use { out ->
                            checked(url, hash, blossom.stream(url, auth) { buffer, count -> sink.writing { saving(file) { out.write(buffer, 0, count) } } })
                        }
                    } else {
                        blossom.downloadInto(url, file.parentFile.toOkioPath(), auth, hash) { file.name }
                    }
                Transfer(answer, target.asTyped.takeIf { answer.blob != null })
            }
        }
    }

    private fun outDirOf(target: Target): String? = (target as? Target.Directory)?.dir?.path

    /** What fails in [write] is about [file], and must not read as the server being out of reach. */
    private inline fun <T> saving(
        file: File,
        write: () -> T,
    ): T =
        try {
            write()
        } catch (e: IOException) {
            throw BlossomSaveException(file.toOkioPath(), e)
        }

    /** The bytes are already where they went: all that is left is to say they are not the ones asked for. */
    private fun checked(
        url: String,
        hash: String?,
        answer: BlossomDownload,
    ): BlossomDownload {
        val blob: ServedBlob = answer.blob ?: return answer
        if (hash != null && !blob.sha256.equals(hash, ignoreCase = true)) throw BlossomHashMismatchException(url, hash, blob.sha256)
        return answer
    }
}
