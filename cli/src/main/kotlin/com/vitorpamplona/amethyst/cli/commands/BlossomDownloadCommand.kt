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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.upload.BlossomDownload
import com.vitorpamplona.amethyst.commons.service.upload.BlossomHashMismatchException
import com.vitorpamplona.amethyst.commons.service.upload.BlossomSaveException
import com.vitorpamplona.amethyst.commons.service.upload.ServedBlob
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

/**
 * `blossom download URL|HASH…`: streams each blob to where it goes, hashed on the way, so its size
 * doesn't matter. A name that is a hash is a promise about the bytes: when they hash to something else
 * nothing is saved.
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

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = BlossomArgs.server(args)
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
        Context.openOrAnonymous(dataDir).use { ctx ->
            var index = 0
            return forEachInput(inputs) { input -> download(ctx, input, server, targets?.get(index++) ?: outDir?.let(Target::Directory) ?: Target.Nowhere) }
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

    private suspend fun download(
        ctx: Context,
        input: String,
        server: String?,
        target: Target,
    ): Int {
        val isUrl = BlossomArgs.isUrl(input)
        if (!isUrl && server == null) return Output.error("bad_args", "'${input.take(80)}' is not an http(s) URL; to download by hash, add --server URL")
        val extension = BlossomArgs.extensionIn(input)
        val hash = if (isUrl) BlossomArgs.promisedHash(input) else BlossomArgs.requireHash(input)
        val url = if (isUrl) input else BlossomServerUrl.blob(server!!, hash!!, extension)

        val transfer =
            try {
                var savedTo: String? = null
                val ask: suspend (String?) -> BlossomDownload = { auth -> transfer(ctx, url, auth, hash, extension, target).also { savedTo = it.savedTo }.answer }
                // Only a blob's own URL is worth a signature: there is a hash to scope it to.
                val answer = if (hash != null) ctx.askSigned(hash, url, ask) else ask(null)
                Transfer(answer, savedTo)
            } catch (e: BlossomHashMismatchException) {
                return Output.error("hash_mismatch", e.message, mapOf("url" to url, "expected" to e.expected, "sha256" to e.actual))
            } catch (e: BlossomSaveException) {
                return writeFailed((target as? Target.Path)?.asTyped ?: outDirOf(target), e.cause ?: e)
            } catch (e: IOException) {
                if (Output.isClosed) throw e
                return blossomError(e, url)
            }

        val blob = transfer.answer.blob
        if (blob == null) {
            val answer = transfer.answer
            val fields = mapOf("url" to url) + answer.fields()
            if (answer.status == 404) return Output.error("not_found", "server returned no blob for $url", fields)
            return Output.error("http_error", "HTTP ${answer.status} for $url" + (answer.reason?.let { ": $it" } ?: ""), fields)
        }

        val result =
            mapOf(
                "url" to url,
                "size_bytes" to blob.size,
                "sha256" to blob.sha256,
                "type" to blob.contentType,
                "saved_to" to transfer.savedTo,
            ) + if (target == Target.Nowhere) mapOf("note" to "the bytes were not saved: add --out FILE, --out - or --out-dir DIR") else emptyMap()
        // `--out -`: stdout is the blob.
        if (target == Target.Stdout) Output.aside(result) else Output.emit(result)
        return 0
    }

    private suspend fun transfer(
        ctx: Context,
        url: String,
        auth: String?,
        hash: String?,
        extension: String,
        target: Target,
    ): Transfer =
        when (target) {
            Target.Nowhere -> {
                Transfer(checked(url, hash, ctx.blossom.stream(url, auth)), null)
            }

            Target.Stdout -> {
                Transfer(checked(url, hash, ctx.blossom.stream(url, auth) { buffer, count -> Output.bytes(buffer, count) }), STDOUT)
            }

            is Target.Directory -> {
                var name = ""
                val answer =
                    ctx.blossom.downloadInto(url, target.dir.toOkioPath(), auth, hash) { blob ->
                        (blob.sha256 + if (extension.isEmpty()) "" else ".$extension").also { name = it }
                    }
                Transfer(answer, File(target.dir, name).path.takeIf { answer.blob != null })
            }

            is Target.Path -> {
                val file = target.file
                val answer =
                    if (file.exists() && !file.isFile) {
                        // /dev/null, /dev/stdout, a named pipe: written to, never replaced.
                        saving(file) { file.outputStream() }.use { out ->
                            checked(url, hash, ctx.blossom.stream(url, auth) { buffer, count -> saving(file) { out.write(buffer, 0, count) } })
                        }
                    } else {
                        ctx.blossom.downloadInto(url, file.parentFile.toOkioPath(), auth, hash) { file.name }
                    }
                Transfer(answer, target.asTyped.takeIf { answer.blob != null })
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
