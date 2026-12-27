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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.JsonSplitter
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomUploadTokens
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `blossom mirror SOURCE…`: asks servers to pull blobs (BUD-04). A source is a blob URL, a blob
 * descriptor, or a whole `amy --json blossom list` result, as arguments or on stdin; `--from` lists
 * them itself.
 */
internal object BlossomMirrorCommand {
    /** Blobs asked for at the same time: each server downloads them, so more only queue there. */
    private const val PARALLEL = 4

    private sealed interface Source {
        class Blob(
            val url: String,
            val hash: String,
            val type: String?,
        ) : Source

        class Bad(
            val reason: String,
        ) : Source
    }

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val servers = BlossomArgs.servers(args)
        val from = BlossomArgs.server(args, "from")
        val user = if (from != null) args.positionalOrNull(0) else null
        val given = if (from == null) args.positional else emptyList()
        args.rejectUnknown()
        if (from == null && given.isEmpty()) Stdin.requirePiped("source url")
        val single = given.size == 1 && given[0] != "-"
        val sources = if (from == null) sourcesOf(given.ifEmpty { listOf("-") }) else emptyList()
        // As before there were several: one source that is no blob is bad_args before any account is opened.
        (sources.singleOrNull() as? Source.Bad)?.let { return Output.error("bad_args", it.reason) }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val listed = if (servers.isEmpty()) ctx.accountBlossomServers() else emptyList()
            if (from == null) return mirror(ctx, sources, servers, listed, single)

            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val blobs =
                try {
                    ctx.blossom.list(from, pubkey, BlossomAuth.createListAuth("List blobs", ctx.signer, servers = listOf(from)))
                } catch (e: Exception) {
                    return blossomError(e, from)
                }
            if (blobs.isEmpty()) return Output.emit(mapOf("from" to from, "pubkey" to pubkey, "count" to 0)).let { 0 }
            return mirror(ctx, blobs.map(::sourceOf), servers, listed, single = blobs.size == 1)
        }
    }

    /** Mirrors [sources] a few at a time and reports them in order, one result each. */
    private suspend fun mirror(
        ctx: Context,
        sources: List<Source>,
        named: List<String>,
        listed: List<String>,
        single: Boolean,
    ): Int {
        fun targetsOf(blob: Source.Blob) = named.ifEmpty { BlossomUploadMirror.targets(blob.url, listed) }
        if (named.isEmpty() && sources.filterIsInstance<Source.Blob>().all { targetsOf(it).isEmpty() }) {
            return Output.error("no_servers", "no --server given and no other Blossom server in your kind:10063 list")
        }
        val tokens = BlossomUploadTokens(ctx.signer, named.ifEmpty { listed }, "Mirror files")
        val slots = Semaphore(PARALLEL)
        val running = HashMap<Int, Deferred<List<BlossomUploadMirror.MirrorOutcome>>>()

        return supervisorScope {
            // One token per group, signed when the group's turn comes: a token lasts an hour.
            fun startGroup(first: Int) {
                val blobs = (first until minOf(first + BlossomAuth.MAX_HASHES_PER_TOKEN, sources.size)).mapNotNull { i -> (sources[i] as? Source.Blob)?.let { i to it } }
                val batch = async(start = CoroutineStart.LAZY) { tokens.batch(blobs.map { it.second.hash }) }
                for ((i, blob) in blobs) {
                    running[i] =
                        async {
                            slots.withPermit { BlossomUploadMirror.mirror(blob.url, blob.hash, blob.type, targetsOf(blob), tokens, batch.await()) { ctx.blossom } }
                        }
                }
            }
            val code =
                forEachInput(Inputs("source url", single, sources.indices.map { Input.Value(it.toString()) }.asFlow())) { position ->
                    val i = position.toInt()
                    if (i % BlossomAuth.MAX_HASHES_PER_TOKEN == 0) startGroup(i)
                    when (val source = sources[i]) {
                        is Source.Bad -> Output.error("bad_args", source.reason)
                        is Source.Blob -> report(source, named.singleOrNull(), running.remove(i)!!.await())
                    }
                }
            // Stdout closed half-way: what is still running has no one to report to.
            currentCoroutineContext().cancelChildren()
            code
        }
    }

    private fun report(
        blob: Source.Blob,
        server: String?,
        outcomes: List<BlossomUploadMirror.MirrorOutcome>,
    ): Int {
        Output.emit(
            mapOf(
                "sha256" to blob.hash,
                "source" to blob.url,
                "server" to server,
                "mirrored" to outcomes.filter { it.error == null }.map { it.server },
                "failed" to outcomes.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
            ),
        )
        return if (outcomes.all { it.error == null }) 0 else 1
    }

    // ── Reading sources ──────────────────────────────────────────────────

    private suspend fun sourcesOf(given: List<String>): List<Source> {
        val found = mutableListOf<Source>()
        for (argument in given) {
            val json = JsonSplitter()
            val read: (String) -> Unit = { line -> found += sourcesIn(line, json) }
            if (argument == "-") Stdin.lines().collect(read) else argument.lines().forEach(read)
            json.end()?.let { found += sourcesOf(it) }
        }
        return found
    }

    /** A line that starts a URL, or a piece of JSON; one that is neither is an input of its own that fails. */
    private fun sourcesIn(
        line: String,
        json: JsonSplitter,
    ): List<Source> {
        val text = line.trim()
        return when {
            text.isEmpty() -> emptyList()
            json.isIdle && !text.startsWith("{") && !text.startsWith("[") -> listOf(blob(text, null, null))
            else -> json.line(line).flatMap(::sourcesOf)
        }
    }

    private fun sourcesOf(input: Input): List<Source> =
        when (input) {
            is Input.Broken -> listOf(Source.Bad(input.reason))
            is Input.Value -> descriptorsIn(CliJson.parse(input.text))
        }

    /** One descriptor, a list of them, or the result of `blossom list`, which holds them in `blobs`. */
    private fun descriptorsIn(json: JsonElement): List<Source> =
        when (json) {
            is JsonArray -> json.flatMap(::descriptorsIn)
            is JsonObject -> (json["blobs"] as? JsonArray)?.flatMap(::descriptorsIn) ?: listOf(blob(json.text("url"), json.text("sha256"), json.text("type")))
            else -> listOf(Source.Bad("expected a blob URL or a blob descriptor"))
        }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun sourceOf(descriptor: BlossomUploadResult) = blob(descriptor.url, descriptor.sha256, descriptor.type)

    private fun blob(
        url: String?,
        sha256: String?,
        type: String?,
    ): Source {
        if (url == null) return Source.Bad("a blob descriptor needs a url")
        if (!BlossomArgs.isUrl(url)) return Source.Bad("expected the http(s) URL of a blob, got '${url.take(80)}'")
        val inUrl = BlossomArgs.hashIn(url)
        val said = sha256?.let { BlossomArgs.hashIn(it) ?: return Source.Bad("the descriptor of $url has no valid sha256") }
        if (inUrl != null && said != null && inUrl != said) return Source.Bad("the descriptor of $url says its sha256 is $said")
        val hash = said ?: inUrl ?: return Source.Bad("could not extract a sha256 from the source url '$url'")
        return Source.Blob(url, hash, type)
    }
}
