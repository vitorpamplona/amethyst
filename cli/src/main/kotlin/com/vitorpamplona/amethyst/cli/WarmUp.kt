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

/**
 * Runs a few common verbs so their classes are loaded, in the java the launcher starts to make its
 * class archive (`cli/launcher/class-archive.sh`): what is loaded here starts faster in every later
 * run. The launcher gives it an empty home and throws the output away.
 */
internal object WarmUp {
    const val PROPERTY = "amy.warmup"

    private val VERBS =
        listOf(
            "init",
            "whoami",
            "status",
            "relay list",
            "relay outbox set ws://127.0.0.1:1",
            "notes post hello",
            "notes feed --following --timeout 1",
            "notifications --timeout 1",
            "dm list --timeout 1",
            "search user nobody --local",
            "profile show --refresh",
        )

    fun run(): Int {
        // Never on a real account, and never over the network.
        check(LocalOnly.enabled && !System.getProperty("amy.home").isNullOrEmpty()) { "only the launcher starts this" }
        VERBS.forEach { verb -> runCli((listOf("--account", "warmup", "--secret-backend", "plaintext", "--json") + verb.split(' ')).toTypedArray()) }
        return 0
    }
}
