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
package com.vitorpamplona.geode.transfer

import com.vitorpamplona.geode.blossom.BlobStore
import com.vitorpamplona.geode.blossom.FileBlobStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropyStoreSync
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.IEventStore.InsertOutcome
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Copies another relay's events, and its Blossom files, into this one: how a person moves their
 * server to a new machine, and how any two geodes can copy each other. The source does nothing
 * new: it is read like any client reads it.
 *
 *  - Each relay is synced down over NIP-77 ([NegentropyStoreSync]): only what this store lacks is
 *    fetched, so running it again later copies just what arrived since. A source without NIP-77
 *    is paged instead.
 *  - The copier signs in over NIP-42 as [signer], this relay's own key, so a private relay that
 *    granted that key ([ReadGrants]) answers it.
 *  - Files are listed with a BUD-11 `list` token signed by [signer] and fetched by hash; each is
 *    stored only once its hash matches, with the type and upload time the source gave.
 *
 * One copy runs at a time. [status] says how far it got; parts fail on their own, each with its
 * reason, so one unreachable relay doesn't stop the rest.
 */
class RelayTransfer(
    private val signer: NostrSigner,
    /** Every connection the copier makes: sockets and file fetches. Production passes one that only reaches public addresses. */
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val idleTimeoutMs: Long = 30_000,
) {
    /**
     * One relay to copy: [source] into [store], named [name] in [status]. Only events [admits]
     * takes are stored: the target's ban list, so what its owner took out doesn't come back.
     */
    class Relay(
        val name: String,
        val source: NormalizedRelayUrl,
        val store: IEventStore,
        val admits: (Event) -> Boolean = { true },
    )

    /** The files [owner] uploaded to the Blossom server at [source] (`https://host`), into [store]. */
    class Files(
        val source: String,
        val owner: HexKey,
        val store: BlobStore,
    )

    private class RelayProgress(
        val relay: Relay,
    ) {
        @Volatile var state = State.WAITING

        @Volatile var need = 0

        @Volatile var downloaded = 0

        @Volatile var paged = false

        @Volatile var error: String? = null
    }

    private class FilesProgress(
        val files: Files,
    ) {
        @Volatile var state = State.WAITING

        @Volatile var total = 0

        @Volatile var copied = 0

        @Volatile var present = 0

        @Volatile var failed = 0

        @Volatile var bytes = 0L

        @Volatile var error: String? = null
    }

    enum class State { WAITING, RUNNING, DONE, FAILED }

    private class Run(
        val relays: List<RelayProgress>,
        val files: FilesProgress?,
        val startedAt: Long,
    ) {
        @Volatile var finishedAt: Long? = null

        @Volatile var job: Job? = null
    }

    @Volatile private var current: Run? = null

    val running: Boolean get() = current?.let { it.finishedAt == null } == true

    /** Starts copying; false when a copy is already running. */
    @Synchronized
    fun start(
        relays: List<Relay>,
        files: Files?,
    ): Boolean {
        if (running) return false
        val run = Run(relays.map(::RelayProgress), files?.let(::FilesProgress), TimeUtils.now())
        current = run
        run.job =
            scope.launch(Dispatchers.IO) {
                val client = NostrClient(BasicOkHttpWebSocket.Builder { http }, this)
                RelayAuthenticator(client, this) { _, template, _ -> listOf(signer.sign(template)) }
                try {
                    run.relays.forEach { copy(client, it) }
                    run.files?.let { copy(it) }
                } finally {
                    client.disconnect()
                    run.finishedAt = TimeUtils.now()
                }
            }
        return true
    }

    private suspend fun copy(
        client: NostrClient,
        progress: RelayProgress,
    ) {
        progress.state = State.RUNNING
        val source = progress.relay.source
        try {
            // A first read signs in (a private relay asks for AUTH before anything), so the
            // reconcile after it runs on a connection the relay already knows. A relay that
            // refuses it would answer the copy with nothing, which must not read as done.
            val probe = client.fetchAllWithHooks(mapOf(source to listOf(Filter(limit = 1))), idleTimeoutMs = idleTimeoutMs) { _, _ -> true }
            val reason = probe.doneReasons[source]
            if (reason == null || reason != "eose") {
                progress.error = reason?.substringAfter(':')?.ifBlank { null } ?: reason ?: "${source.url} did not answer"
                progress.state = State.FAILED
                return
            }
            val sync = NegentropyStoreSync(client, AdmittingStore(progress.relay.store, progress.relay.admits), NegentropyStoreSync.Config(down = true, up = false, syncDeletions = false, idleTimeoutMs = idleTimeoutMs))
            val result = sync.syncGroup(source, Filter())
            progress.need = result.need
            progress.downloaded = result.downloaded
            progress.paged = result.pagedFallback
            progress.error = result.error
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Copying ${source.url} failed", e)
            progress.error = e.message ?: e::class.simpleName
        }
        progress.state = if (progress.error == null) State.DONE else State.FAILED
    }

    private suspend fun copy(progress: FilesProgress) {
        progress.state = State.RUNNING
        val files = progress.files
        val base = files.source.trimEnd('/')
        try {
            val token = BlossomAuthorizationEvent.createListAuth(signer, "Copying the files", listOf(base)).toAuthorizationHeader()
            val listed = withContext(Dispatchers.IO) { get("$base/list/${files.owner}", token) }
            val blobs = Json.parseToJsonElement(listed).jsonArray.mapNotNull(::descriptor)
            progress.total = blobs.size
            for (blob in blobs) {
                if (files.store.meta(blob.sha256) != null) {
                    files.store.addOwner(blob.sha256, files.owner)
                    progress.present += 1
                    continue
                }
                val stored = withContext(Dispatchers.IO) { fetch(base, blob, files) }
                if (stored) {
                    progress.copied += 1
                    progress.bytes += blob.size
                } else {
                    progress.failed += 1
                }
            }
            if (progress.failed > 0) progress.error = "${progress.failed} files could not be copied"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Copying the files from $base failed", e)
            progress.error = e.message ?: e::class.simpleName
        }
        progress.state = if (progress.error == null) State.DONE else State.FAILED
    }

    private class Descriptor(
        val sha256: HexKey,
        val size: Long,
        val type: String,
        val uploaded: Long,
    )

    private fun descriptor(element: JsonElement): Descriptor? {
        val json = element as? JsonObject ?: return null
        val sha256 =
            json["sha256"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.lowercase()
                ?.takeIf(FileBlobStore::isHash) ?: return null
        return Descriptor(
            sha256 = sha256,
            size = json["size"]?.jsonPrimitive?.longOrNull ?: 0,
            type = json["type"]?.jsonPrimitive?.contentOrNull ?: FileBlobStore.DEFAULT_TYPE,
            uploaded = json["uploaded"]?.jsonPrimitive?.longOrNull ?: TimeUtils.now(),
        )
    }

    private fun get(
        url: String,
        authorization: String,
    ): String {
        val request =
            Request
                .Builder()
                .url(url)
                .header("Authorization", authorization)
                .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$url answered ${response.code} ${response.header("X-Reason").orEmpty()}".trim())
            return response.body.string()
        }
    }

    /** Fetches one blob by hash into the store; false when the source doesn't serve it or the bytes aren't it. */
    private fun fetch(
        base: String,
        blob: Descriptor,
        files: Files,
    ): Boolean =
        try {
            http.newCall(Request.Builder().url("$base/${blob.sha256}").build()).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG) { "$base/${blob.sha256} answered ${response.code}" }
                    return false
                }
                when (val result = files.store.write(response.body.byteStream(), blob.sha256, blob.type, files.owner, blob.uploaded)) {
                    is BlobStore.WriteResult.Stored -> true
                    is BlobStore.WriteResult.HashMismatch -> false.also { Log.w(TAG) { "$base/${blob.sha256} served ${result.actual}" } }
                    is BlobStore.WriteResult.Refused -> false
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Fetching $base/${blob.sha256} failed", e)
            false
        }

    /** `{state, started_at, finished_at, relays: [...], files: {...}}`; `state` is `idle` before the first copy. */
    fun status(): JsonObject {
        val run = current ?: return buildJsonObject { put("state", "idle") }
        val parts = run.relays.map { it.state } + listOfNotNull(run.files?.state)
        val state =
            when {
                run.finishedAt == null -> "running"
                parts.any { it == State.FAILED } -> "failed"
                else -> "done"
            }
        return buildJsonObject {
            put("state", state)
            put("started_at", run.startedAt)
            put("finished_at", run.finishedAt)
            putJsonArray("relays") {
                run.relays.forEach { p ->
                    add(
                        buildJsonObject {
                            put("name", p.relay.name)
                            put("source", p.relay.source.url)
                            put("state", p.state.name.lowercase())
                            put("need", p.need)
                            put("downloaded", p.downloaded)
                            put("paged", p.paged)
                            put("error", p.error)
                        },
                    )
                }
            }
            val files = run.files
            if (files == null) {
                put("files", null)
            } else {
                putJsonObject("files") {
                    put("source", files.files.source)
                    put("state", files.state.name.lowercase())
                    put("total", files.total)
                    put("copied", files.copied)
                    put("present", files.present)
                    put("failed", files.failed)
                    put("bytes", files.bytes)
                    put("error", files.error)
                }
            }
        }
    }

    fun close() {
        current?.job?.cancel()
    }

    companion object {
        private const val TAG = "RelayTransfer"
        const val METHOD_START = "importfrom"
        const val METHOD_STATUS = "importstatus"

        /** A relay address from an admin's call: `ws://` or `wss://` only. */
        fun relayParam(value: String?): NormalizedRelayUrl? {
            val trimmed = value?.trim()?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") } ?: return null
            return trimmed.normalizeRelayUrlOrNull()
        }

        /** A Blossom base from an admin's call: `https://` or `http://` only. */
        fun filesParam(value: String?): String? = value?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.trimEnd('/')

        fun stringAt(
            params: JsonArray,
            index: Int,
        ): String? =
            params
                .getOrNull(index)
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
    }
}

/** [inner], except that an insert [admits] refuses is dropped: the copy skips it like a duplicate. */
private class AdmittingStore(
    private val inner: IEventStore,
    private val admits: (Event) -> Boolean,
) : IEventStore by inner {
    override suspend fun insert(event: Event) {
        if (admits(event)) inner.insert(event)
    }

    override suspend fun batchInsert(events: List<Event>): List<InsertOutcome> {
        val keep = events.map(admits)
        val outcomes = inner.batchInsert(events.filterIndexed { i, _ -> keep[i] }).iterator()
        return keep.map { if (it) outcomes.next() else InsertOutcome.Rejected("blocked: banned on this relay") }
    }
}
