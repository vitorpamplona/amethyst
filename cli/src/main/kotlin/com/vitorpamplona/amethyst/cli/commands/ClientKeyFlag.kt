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

import com.vitorpamplona.amethyst.cli.Env
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.decodePrivateKeyAsHexOrNull
import java.io.File
import java.io.IOException

/**
 * The key amy is to a remote signer (NIP-46's client key), when the user chooses it: a signer that
 * authorized a key by hand (nak's `-k`) knows only that one. Without it every login mints its own,
 * so one signer can't tell which of its accounts sit on one machine.
 */
object ClientKeyFlag {
    const val ENV = "NOSTR_CLIENT_KEY"

    class ClientKey(
        val keyPair: KeyPair,
        /** Given on the command line, not found in the environment: an error where it can't be used. */
        val explicit: Boolean,
    )

    /** `--connect-as`, then `--connect-as-file`, then [ENV]; null with none of them. Never echoes the key. */
    fun read(args: Args): ClientKey? = read(args.flag("connect-as"), args.flag("connect-as-file"))

    fun read(
        inline: String?,
        file: String?,
    ): ClientKey? {
        if (inline != null && file != null) throw BadArgs("give --connect-as or --connect-as-file, not both")
        if (inline != null) return ClientKey(parse(inline, "--connect-as"), explicit = true)
        if (file != null) return ClientKey(parse(readFile(file), "--connect-as-file"), explicit = true)
        return Env[ENV]?.let { ClientKey(parse(it, ENV), explicit = false) }
    }

    private fun readFile(path: String): String =
        try {
            File(path).readText()
        } catch (e: IOException) {
            throw BadArgs("--connect-as-file: could not read $path (${e::class.simpleName})")
        }

    private fun parse(
        raw: String,
        source: String,
    ): KeyPair {
        val key = raw.trim()
        val hex =
            if (HEX_KEY.matches(key)) {
                key.lowercase()
            } else if (key.startsWith("nsec1")) {
                decodePrivateKeyAsHexOrNull(key)
            } else {
                null
            }
        return hex?.takeIf { it.any { digit -> digit != '0' } }?.let { runCatching { KeyPair(privKey = it.hexToByteArray()) }.getOrNull() }
            ?: throw BadArgs("$source expects a private key (nsec or 64 hex characters)")
    }

    private val HEX_KEY = Regex("^[0-9a-fA-F]{64}$")
}
