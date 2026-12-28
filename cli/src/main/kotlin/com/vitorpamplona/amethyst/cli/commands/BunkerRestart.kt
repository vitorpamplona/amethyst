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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * How to start a bunker that keeps nothing (`amy --sec KEY bunker`) again, for the apps paired with it:
 * its address is the same, but its secret and its pairings end with the run, so each app is named with
 * `-k`. Neither the hosted key nor a secret the user chose is in it, only where they go.
 */
class BunkerRestart(
    private val relays: Set<NormalizedRelayUrl>,
    private val perms: String?,
    private val interactive: Boolean,
    private val oneTime: Boolean,
    authorized: Set<HexKey>,
    /** `--trust`, as typed. */
    private val trust: String? = null,
) {
    private val clients = LinkedHashSet(authorized)

    /** Says how to start again, now that [client] is one of the apps to name. */
    fun paired(client: HexKey) {
        if (clients.add(client)) System.err.println("[bunker] to start it again for the apps it has now: ${command()}")
    }

    fun command(): String =
        buildList {
            add("amy --sec KEY bunker")
            relays.forEach { add(quoted(it.url)) }
            // Left out, the next run would allow more than this one does.
            perms?.let { add("--perms ${quoted(it)}") }
            trust?.let { add("--trust $it") }
            if (interactive) add("--interactive")
            if (oneTime) add("--one-time")
            clients.forEach { add("-k $it") }
        }.joinToString(" ")

    private fun quoted(text: String) = if (SHELL_SAFE.matches(text)) text else "'" + text.replace("'", "'\\''") + "'"

    private companion object {
        val SHELL_SAFE = Regex("[A-Za-z0-9_:/.,@%+=-]+")
    }
}
