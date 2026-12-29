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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.BuildConfig
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.index.TrustNetworkHeader
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * What the owner's app shows about their server, as the `stats` NIP-86 method answers it (owner
 * only, over NIP-98): the version, how much each store and the blobs take, the disk left, the trust
 * network held how far each pulled relay is caught up, the image update the host last ran ([PersonalUpdate]),
 * the server's own key (`self`), how far a copy from another server got (`import`, [com.vitorpamplona.geode.transfer.RelayTransfer]) and the
 * latest health sample (`health`, [PersonalHealth]). Sizes are bytes, times unix seconds,
 * and a part the server doesn't run is null.
 */
object PersonalStatus {
    const val METHOD = "stats"

    fun of(
        startedAt: Long,
        dataDir: File?,
        trust: PersonalTrust,
        network: TrustNetworkHeader?,
        pull: Map<String, Long>?,
        update: JsonObject? = null,
        self: String? = null,
        transfer: JsonObject? = null,
        health: JsonObject? = null,
        domain: String? = null,
        domainReady: Boolean = false,
    ): JsonObject =
        buildJsonObject {
            put("version", BuildConfig.VERSION)
            // The owner's own domain ([PersonalDomain]), or null while it answers only at its IP.
            put("domain", domain)
            // Whether a domain can work here at all: the proxy asks geode before it gets a certificate.
            put("domain_ready", domainReady)
            // The server's own key: what the owner grants reads to on the server this one copies.
            put("self", self)
            put("started_at", startedAt)
            if (dataDir == null) {
                put("disk", null)
                put("stores", null)
                put("blobs", null)
            } else {
                putJsonObject("disk") {
                    put("free", dataDir.usableSpace)
                    put("total", dataDir.totalSpace)
                }
                putJsonObject("stores") {
                    STORES.forEach { name -> put(name, storeBytes(dataDir, name)) }
                }
                val blobs = File(dataDir, "blobs/blobs")
                if (blobs.isDirectory) {
                    val files = blobs.walkTopDown().filter { it.isFile && !it.name.endsWith(".meta") }.toList()
                    putJsonObject("blobs") {
                        put("count", files.size)
                        put("bytes", files.sumOf { it.length() })
                    }
                } else {
                    put("blobs", null)
                }
            }
            putJsonObject("trust") {
                put("follows", trust.follows.size)
                put("network", trust.network?.size)
                put("min_rank", trust.minRank)
                put("provider", network?.provider)
                put("last_full_check", network?.lastFullCheck)
                put("last_update", network?.lastUpdate)
            }
            if (pull == null) {
                put("pull", null)
            } else {
                putJsonObject("pull") { pull.toSortedMap().forEach { (url, since) -> put(url, since) } }
            }
            put("update", update ?: JsonNull)
            put("import", transfer ?: JsonNull)
            put("health", health ?: JsonNull)
        }

    val STORES = listOf("inbox", "dm", "private")

    /** A store's database with its write-ahead log and shared-memory files. */
    fun storeBytes(
        dir: File,
        name: String,
    ): Long = listOf("", "-wal", "-shm").sumOf { File(dir, "$name.sqlite$it").takeIf(File::isFile)?.length() ?: 0L }
}
