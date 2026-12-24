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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.utils.Log
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI

/**
 * The owner's own domain for this server, beside its IP address, over the owner-only `setdomain`
 * NIP-86 method. Kept in `<data_dir>/domain`, so it outlives a restart and an update.
 *
 * The relays and Blossom answer at both addresses from then on: a client's NIP-42 and NIP-98
 * tokens may name either ([aliases]), and Blossom's links use the domain. The owner points the
 * domain's A record at the machine; Caddy gets its certificate on demand, the first time a client
 * asks for it, after asking geode's [AskServer] whether that name is the one the owner set. That
 * check is what keeps strangers from making the server request certificates for names it doesn't
 * serve. It listens on its own port, which only Caddy can reach: nothing on the relay's port changes.
 *
 * A stolen owner key can at worst name another domain, which gets no certificate unless its DNS
 * points here too.
 */
class PersonalDomain(
    private val file: File?,
) {
    @Volatile
    var current: String? = read()
        private set

    private fun read(): String? =
        file
            ?.takeIf { it.isFile }
            ?.readText()
            ?.trim()
            ?.let(::parse)

    /** `["relay.example.com"]` sets it; `[]` or `[null]` drops it. Answers the domain now in use, or null. */
    fun set(params: JsonArray): JsonElement {
        val raw =
            params
                .firstOrNull()
                ?.takeIf { it !is JsonNull }
                ?.jsonPrimitive
                ?.contentOrNull
                ?.trim()
        val domain =
            if (raw.isNullOrEmpty()) {
                null
            } else {
                requireNotNull(parse(raw)) { "invalid: expected [\"<domain name>\"] or [null]" }
            }
        file?.let { f ->
            if (domain == null) {
                if (!f.delete() && f.exists()) error("cannot delete $f")
            } else {
                f.parentFile?.let { if (!it.isDirectory && !it.mkdirs()) error("cannot create $it") }
                val tmp = File(f.path + ".tmp")
                tmp.writeText(domain + "\n")
                if (!tmp.renameTo(f)) error("cannot write $f")
            }
        }
        current = domain
        Log.i(TAG) { "domain ${domain ?: "removed"}" }
        return domain?.let(::JsonPrimitive) ?: JsonNull
    }

    /** [url] at the domain instead of its own host, when one is set. */
    fun aliases(url: NormalizedRelayUrl): List<NormalizedRelayUrl> = listOfNotNull(current?.let { url.onHost(it) })

    /**
     * Answers Caddy's on-demand TLS `ask`: 200 for `?domain=` the owner set, 404 for anything else.
     * Bind it where only the proxy reaches it (the setup's Docker network; the port is never
     * published).
     */
    inner class AskServer(
        private val host: String,
        private val port: Int,
    ) : AutoCloseable {
        private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

        /** The port it listens on, once started: [port], or the one picked for 0. */
        var boundPort: Int = -1
            private set

        fun start(): AskServer {
            val started =
                embeddedServer(CIO, port = port, host = host) {
                    routing {
                        get("/") {
                            val asked =
                                call.request.queryParameters["domain"]
                                    ?.trim()
                                    ?.lowercase()
                            val ok = asked != null && asked == current
                            call.respond(if (ok) HttpStatusCode.OK else HttpStatusCode.NotFound)
                        }
                    }
                }.start(wait = false)
            server = started
            boundPort =
                runBlocking {
                    started.engine
                        .resolvedConnectors()
                        .first()
                        .port
                }
            return this
        }

        override fun close() {
            server?.stop(500, 1000)
        }
    }

    companion object {
        const val METHOD = "setdomain"
        const val FILE = "domain"
        private const val TAG = "PersonalDomain"

        private val LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
        private val IPV4 = Regex("^[0-9.]+$")

        /** [raw] as a lower-case host name of two labels or more, or null: no IP, port, path or scheme. */
        fun parse(raw: String): String? {
            val name = raw.lowercase().removeSuffix(".")
            if (name.length > 253 || IPV4.matches(name)) return null
            val labels = name.split('.')
            if (labels.size < 2 || !labels.all { LABEL.matches(it) }) return null
            return name
        }
    }
}

/** This address with [host] in place of its host and port. */
fun NormalizedRelayUrl.onHost(host: String): NormalizedRelayUrl {
    val uri = URI(url)
    return URI(uri.scheme, host, uri.rawPath, null).toString().normalizeRelayUrl()
}
