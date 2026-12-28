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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import kotlinx.coroutines.runBlocking
import java.util.Collections
import kotlin.test.assertEquals

/** A relay on this machine that serves nobody before a NIP-42 login, and remembers who logged in. */
class AuthRelay : AutoCloseable {
    /** The pubkey of every AUTH this relay was sent. */
    val logins: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val engine = RelayEngine(url = "ws://127.0.0.1:7783/".normalizeRelayUrl(), policyBuilder = { VerifyPolicy + Recording() })
    private val relay: KtorRelay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    val url: String get() = relay.url

    private inner class Recording : FullAuthPolicy(relay.url.normalizeRelayUrl()) {
        override fun accept(cmd: AuthCmd): PolicyResult<AuthCmd> {
            logins.add(cmd.event.pubKey)
            return super.accept(cmd)
        }
    }

    fun hold(event: Event) = runBlocking { engine.store.insert(event) }

    override fun close() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }
}

class OpenRelay : AutoCloseable {
    val engine = RelayEngine(url = "ws://127.0.0.1:7784/".normalizeRelayUrl())
    private val relay: KtorRelay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
    val url: String get() = relay.url

    fun hold(event: Event) = runBlocking { engine.store.insert(event) }

    override fun close() {
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }
}

/** Runs [body] with [vars] in the environment amy sees ([Env]). */
fun <T> withEnv(
    vararg vars: Pair<String, String>,
    body: () -> T,
): T {
    val before = Env.read
    val set = vars.toMap()
    Env.read = { name -> set[name] ?: before(name) }
    return try {
        body()
    } finally {
        Env.read = before
    }
}

/** A run that must succeed, as its one JSON result. */
fun amyJson(vararg argv: String): JsonNode {
    val r = amy("--json", *argv)
    assertEquals(0, r.exit, r.stderr)
    return JsonNode.parse(r.stdoutLines.single())
}

/** The JSON error of a failed run. */
fun CliResult.error(): JsonNode = JsonNode.parse(stderr.lines().last { it.startsWith("{") })

/** A plaintext-stored account in the shared home. */
fun initAccount(name: String = "me"): JsonNode = amyJson("--secret-backend", "plaintext", "--account", name, "init")
