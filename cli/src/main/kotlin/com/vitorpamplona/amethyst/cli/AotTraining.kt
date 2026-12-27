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

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Not a command: scripts/train-amy-aot-cache.sh runs this once per release image, and the JVM records
 * the classes and methods it uses into the image's AOT cache. It goes through what a script calls most:
 * making an account, signing, publishing to and fetching from a relay (this process's own, on a free
 * port), decoding and verifying. It needs an empty `$HOME`, and AMY_LOCAL_ONLY keeps it off the network.
 *
 * It ends the process itself, since the relay would run on. Any command that fails fails the training.
 */
fun main() {
    check(!DataDir.DEFAULT_ROOT.exists()) { "${DataDir.DEFAULT_ROOT} exists: train with an empty HOME" }

    fun amy(vararg args: String) {
        val code = runCli(arrayOf(*args))
        check(code == 0) { "`amy ${args.joinToString(" ")}` exited $code" }
    }

    val port = ServerSocket(0).use { it.localPort }
    val relay = "ws://127.0.0.1:$port/"
    val event = File.createTempFile("amy-training", ".json").apply { deleteOnExit() }

    amy("--account", "trainer", "--secret-backend", "plaintext", "init")
    thread(isDaemon = true) { runCli(arrayOf("serve", "--port", "$port")) }
    awaitListening(port)

    amy("--json", "event", "--kind", "1", "--content", "caf\u00E9")
    amy("--json", "event", "--kind", "1", "--content", "hi", "--publish", "--relay", relay)
    amy("--json", "fetch", "--kind", "1", "--relay", relay)
    amy("--json", "fetch", "--kind", "1", "--relay", relay, "--paginate", "--limit", "0", "--out", event.path)
    amy("verify", event.readLines().first())
    amy("whoami")
    amy("key", "generate")
    amy("decode", TRAINING_NPUB)
    amy("encode", "npub", TRAINING_HEX)
    amy("store", "stat")
    amy("--help")

    // The JVM writes the recording as it exits; the relay's shutdown hook runs too.
    Runtime.getRuntime().exit(0)
}

private fun awaitListening(port: Int) {
    val deadline = System.nanoTime() + LISTEN_TIMEOUT_NANOS
    while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
        check(System.nanoTime() < deadline) { "the training relay did not start" }
        Thread.sleep(50)
    }
}

private const val LISTEN_TIMEOUT_NANOS = 60_000_000_000L
private const val TRAINING_NPUB = "npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z"
private const val TRAINING_HEX = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
