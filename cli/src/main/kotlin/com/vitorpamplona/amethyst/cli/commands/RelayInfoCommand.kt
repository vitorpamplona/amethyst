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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relays.nip66.ServedNip11
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * `amy relay info URL…`: the NIP-11 document of each relay, exactly as it serves it: a key amy does
 * not know or a number out of range is what someone looking at a relay wants to see. No account, no store.
 */
internal object RelayInfoCommand {
    suspend fun run(rest: Array<String>): Int {
        val args = Args(rest)
        val checks = args.flag("nip66")?.let(RelayChecksCommand::parse)
        val relays = InputReader.lines(args, "relay-url")
        args.rejectUnknown()
        if (checks != null) return RelayChecksCommand.run(relays, checks)
        val http = LocalOnly.httpClient()
        return forEachInput(relays) { info(http, RawEventSupport.relayUrl(it)) }
    }

    private suspend fun info(
        http: OkHttpClient,
        relay: NormalizedRelayUrl,
    ): Int {
        val url = relay.toHttp()
        val answer =
            try {
                Answer.fetch(http, relay)
            } catch (e: IOException) {
                return Output.error("http_error", "could not fetch NIP-11 from $url: ${e.message}")
            }
        if (answer.document == null) {
            return Output.error("http_error", if (answer.ok) "$url did not answer with a JSON object" else "relay returned HTTP ${answer.status} for $url")
        }
        Output.emit(
            linkedMapOf(
                "relay" to relay.url,
                "url" to url,
                "info" to answer.document,
                "status" to answer.status.takeUnless { answer.ok },
                "warning" to answer.typed.exceptionOrNull()?.let { "apps that read NIP-11 strictly will reject this document: ${it.message?.lineSequence()?.first()}" },
            ).filterValues { it != null },
        )
        return 0
    }

    /** The document as a check needs it, or an [IOException] that says why there is none. */
    suspend fun served(
        http: OkHttpClient,
        relay: NormalizedRelayUrl,
    ): ServedNip11 {
        val answer = Answer.fetch(http, relay)
        if (!answer.ok) throw IOException("HTTP ${answer.status}")
        val document = answer.document ?: throw IOException("not a JSON object")
        return ServedNip11(document.toString(), answer.typed.getOrElse { throw IOException("cannot be read as NIP-11: ${it.message?.lineSequence()?.first()}", it) })
    }

    private class Answer(
        val status: Int,
        val ok: Boolean,
        body: String,
    ) {
        val document = CliJson.parseOrNull(body) as? JsonObject
        val typed: Result<Nip11RelayInformation> = runCatching { Nip11RelayInformation.fromJson(body) }

        companion object {
            suspend fun fetch(
                http: OkHttpClient,
                relay: NormalizedRelayUrl,
            ): Answer =
                runInterruptible(Dispatchers.IO) {
                    val request =
                        Request
                            .Builder()
                            .url(relay.toHttp())
                            .header("Accept", Nip11RelayInformation.CONTENT_TYPE)
                            .build()
                    http.newCall(request).execute().use { Answer(it.code, it.isSuccessful, it.body.string()) }
                }
        }
    }
}
