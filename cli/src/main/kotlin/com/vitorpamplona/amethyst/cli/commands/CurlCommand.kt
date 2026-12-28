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
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Proxies
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/**
 * NIP-98 HTTP auth from the shell. `amy curl` runs the system's curl with a signed `Authorization`
 * header: stdin, stdout, stderr and the exit code are curl's own, the one verb outside amy's `--json`
 * contract. `amy http-auth` only prints the header, and keeps that contract.
 */
object CurlCommand {
    val USAGE: String =
        """
        |HTTP with NIP-98 auth:
        |  curl [CURL OPTIONS] URL                     run curl with a signed Authorization header for
        |                                                this URL, method and body. Everything after `curl`
        |                                                is curl's, so amy's own options (--account, …) go
        |                                                before it: amy --account bob curl -d hi URL.
        |                                                Output and exit code are curl's. One URL at a
        |                                                time, and no option that would send the header
        |                                                elsewhere or log in another way. ~/.curlrc is
        |                                                not read.
        |  http-auth URL [--method M]                  print the header, for any other HTTP client. With
        |          [--payload FILE|-]                    --payload the body's sha256 is signed too, and
        |                                                the method defaults to POST instead of GET
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.singleOrNull() in setOf("--help", "-h")) return Output.help(USAGE)
        val curl = CurlArgs.parse(rest.toList())
        if (LocalOnly.enabled) {
            // curl does not go through amy's guarded HTTP client, so only what can't leave the URL's host passes.
            curl.options.firstOrNull { it !in CurlArgs.LOCAL_ONLY }?.let { throw BadArgs("${LocalOnly.ENV} is set: curl's --$it could reach another host") }
            val host = LocalOnly.hostOf(curl.url)
            if (host == null || !LocalOnly.allows(host)) return Output.error("refused", "${LocalOnly.ENV} is set: refusing to reach $host")
        }

        // Closed before curl starts: a long transfer must not hold the relays and the store open.
        val authorization =
            Context.open(dataDir).use { ctx ->
                ctx.prepare()
                Nip98Auth.header(ctx.signer, curl.url, curl.method, curl.body)
            }
        return withContext(Dispatchers.IO) { exec(curl, authorization) }
    }

    private fun exec(
        curl: CurlArgs,
        authorization: String,
    ): Int {
        // In a file only this user can read: arguments show in every process list.
        val header = Files.createTempFile("amy-curl", null).toFile()
        header.deleteOnExit()
        try {
            header.writeText("Authorization: $authorization\n")
            // -q comes first or not at all: ~/.curlrc could add a URL, a proxy or --location-trusted.
            val command = listOf("curl", "-q", "--header", "@${header.path}") + (if (LocalOnly.enabled) listOf("--noproxy", "*") else emptyList()) + curl.argv
            val process = ProcessBuilder(command).withoutKeys().inheritIO()
            Proxies.applyTo(process.environment())
            return try {
                process.start().waitFor()
            } catch (e: IOException) {
                Log.d(TAG, "could not start curl", e)
                Output.error("curl_not_found", "curl is not installed or not on the PATH; `amy http-auth URL` prints the header for another client")
            }
        } finally {
            if (!header.delete()) Log.w(TAG) { "could not delete $header" }
        }
    }

    suspend fun httpAuth(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.singleOrNull() == "--help") return Output.help(USAGE)
        val args = Args(rest)
        val url = args.positional(0, "url")
        val payload = args.flag("payload")
        val method = args.flag("method")?.uppercase() ?: if (payload != null) "POST" else "GET"
        args.rejectUnknown()
        if (!BlossomArgs.isUrl(url)) return Output.error("bad_args", "http-auth takes an http(s) URL, got '${url.take(80)}'")
        if (!METHOD.matches(method)) return Output.error("bad_args", "--method takes an HTTP method")
        val payloadHash =
            when (payload) {
                null -> {
                    null
                }

                "-" -> {
                    Stdin.requirePiped("the request body")
                    hashOf(Stdin.bytes())
                }

                else -> {
                    val file = File(payload)
                    if (!file.isFile) return Output.error("bad_args", "no such file: $payload")
                    try {
                        hashOf(file.inputStream())
                    } catch (e: IOException) {
                        return Output.error("bad_args", "could not read $payload: ${e.message}")
                    }
                }
            }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = Nip98Auth.signHashed(ctx.signer, url, method, payloadHash)
            val token = event.toAuthToken()
            Output.emit(
                mapOf(
                    "authorization" to token,
                    "url" to url,
                    "method" to method,
                    "payload_sha256" to payloadHash,
                    "pubkey" to event.pubKey,
                    "event_id" to event.id,
                    "created_at" to event.createdAt,
                ),
            ) { "Authorization: $token" }
            return 0
        }
    }

    /** Read as a stream: a body can be larger than the memory. */
    private suspend fun hashOf(body: InputStream): String = withContext(Dispatchers.IO) { body.use { sha256StreamWithCount(it).first.toHexKey() } }

    private const val TAG = "CurlCommand"
    private val METHOD = Regex("[A-Z-]+")
}
