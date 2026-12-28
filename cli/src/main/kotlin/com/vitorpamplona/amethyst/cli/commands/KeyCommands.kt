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
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.cli.secrets.KeyPassword
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import com.vitorpamplona.quartz.utils.Secp256k1Instance

/**
 * `amy key …` — standalone key utilities (nak's `key`). Local, no network, no account: they work on the
 * keys passed in and never touch `~/.amy/`. The exception is `key export` ([KeyExport]), about the
 * account's own key.
 *
 * Thin assembly only: keys, NIP-19 and NIP-49 live in quartz. An input that can't be read is never
 * repeated in an error, since it may be a mistyped secret.
 */
object KeyCommands {
    val USAGE: String =
        """
        |amy key — key utilities (local, no network; all but `export` need no account)
        |
        |  key generate                 mint a fresh keypair (nsec + npub + hex)
        |  key public NSEC|HEX…         derive the public key from a secret key; `compressed` is
        |                                the 33-byte form (02/03 first), for apps outside nostr
        |  key encrypt NSEC|HEX…        NIP-49 encrypt to ncryptsec1…
        |    [--logn 1..22]              scrypt cost, 2^N rounds (default 16, 64 MiB; +1 doubles both)
        |  key decrypt NCRYPTSEC…       NIP-49 decrypt back to a secret key
        |  key validate PUBKEY…         check that an npub/64-hex is a point on the curve
        |                                (reports {"valid": false} instead of erroring)
        |  key expand HEX…              left-pad a short hex key to 64 digits
        |  key export [--plain]         print the active account's private key, in the clear with a
        |                                warning (alias: key default)
        |  key export --ncryptsec       … or encrypted for a backup; a password given says so too
        |    [--logn 1..22]
        |    [--out FILE]                write it to a new owner-only file instead of printing it
        |
        |  The password of an ncryptsec: --password-file PATH, AMY_KEY_PASSWORD, or typed at a
        |  prompt. --password X (alias --pw) works too, but shows in `ps`. amy's own storage
        |  passphrase (AMY_PASSPHRASE) is never used for it. `--password -` reads it from stdin,
        |  after the key when that is a `-` too.
        |
        |  Several inputs, as arguments or lines on stdin, print one result each and exit 1 when
        |  any failed (for validate, when any is invalid; one alone still exits 0).
        """.trimMargin()

    private const val MAX_LOG_N = 22

    suspend fun dispatch(rest: Array<String>): Int =
        route(
            "key",
            rest,
            "key <generate|public|encrypt|decrypt|validate|expand|export>",
            mapOf(
                "generate" to { tail -> generate(tail) },
                "public" to { tail -> public(tail) },
                "encrypt" to { tail -> encrypt(tail) },
                "decrypt" to { tail -> decrypt(tail) },
                "validate" to { tail -> validate(tail) },
                "expand" to { tail -> expand(tail) },
                // Main sends these to [KeyExport], with the account; listed so that a typo of them is named.
                "export" to { _ -> error("answered by KeyExport") },
                "default" to { _ -> error("answered by KeyExport") },
            ),
            help = USAGE,
        )

    /** The result of a verb that makes or opens a key pair. */
    internal fun fieldsOf(id: Identity): Map<String, Any?> =
        mapOf(
            "nsec" to id.nsec,
            "npub" to id.npub,
            "private_key" to id.privKeyHex,
            "pubkey" to id.pubKeyHex,
            "compressed" to compressedOf(id),
        )

    private fun compressedOf(id: Identity): String? = id.privKeyHex?.let { Secp256k1Instance.compressedPubKeyFor(it.hexToByteArray()).toHexKey() }

    internal fun costOf(args: Args): Int? {
        val cost = args.intFlagOrNull("logn", min = 1)
        if (cost != null && cost > MAX_LOG_N) throw BadArgs("--logn takes 1 to $MAX_LOG_N: 2^$MAX_LOG_N rounds already need 4 GiB of memory")
        return cost
    }

    internal fun ncryptsecOf(
        privKeyHex: String,
        password: KeyPassword,
        cost: Int?,
    ): String = Nip49().encrypt(privKeyHex, password.forNewKey(), cost ?: Nip49.DEFAULT_LOG_N)

    /** `--password` or its short spelling; both are read, so that neither is an unknown flag. */
    internal fun typedPassword(args: Args): String? {
        val alias = args.flag("pw")
        return args.flag("password") ?: alias
    }

    /** The keys to work on and the password for them. When both are a `-`, stdin has one key and then the password. */
    private fun keysAndPassword(
        args: Args,
        what: String,
    ): Pair<Inputs, KeyPassword> {
        val typed = typedPassword(args)
        if (typed != "-") return InputReader.lines(args, what) to KeyPassword(typed)
        val given = args.positional.ifEmpty { listOf("-") }
        if ("-" in given && given.size > 1) throw BadArgs("--password - takes the keys as arguments, or one key on stdin")
        val keys = given.map { SecretInput.read(it, "the $what") }
        return InputReader.lines(keys, what) to KeyPassword(SecretInput.read(typed, "the password"))
    }

    /**
     * `key validate PUBKEY…` — whether an npub or 64-hex is a public key at all: half of all 32-byte
     * strings are no point's x coordinate. A bad key is an answer, not an error, so scripts can branch on
     * the field; only a batch also says it with exit 1.
     */
    private suspend fun validate(rest: Array<String>): Int {
        val args = Args(rest, sensitive = true)
        val inputs = InputReader.lines(args, "pubkey")
        args.rejectUnknown()
        var seen = 0
        var onlyInvalid = false
        val code =
            forEachInput(inputs) { input ->
                seen++
                val hex = pubKeyOrNull(input)
                if (hex == null) {
                    Output.emit(mapOf("valid" to false))
                    onlyInvalid = seen == 1
                    1
                } else {
                    Output.emit(mapOf("valid" to true, "pubkey" to hex, "npub" to hex.hexToByteArray().toNpub()))
                    0
                }
            }
        return if (seen == 1 && onlyInvalid) 0 else code
    }

    private fun pubKeyOrNull(input: String): String? {
        val bytes =
            when {
                input.length == 64 && SecretKeyText.isHex(input) -> input.lowercase().hexToByteArray()
                else -> Bech32Transcription.normalize(input).takeIf { it.startsWith("npub1") }?.let { npub -> runCatching { npub.bechToBytes() }.getOrNull() }
            }
        return bytes?.takeIf { it.size == 32 && isOnCurve(it) }?.toHexKey()
    }

    /** Multiplying by one changes nothing, but libsecp256k1 parses the point first and refuses one that is not on the curve. */
    private fun isOnCurve(xOnly: ByteArray): Boolean {
        val one = ByteArray(32).also { it[31] = 1 }
        return try {
            Secp256k1Instance.pubKeyTweakMulCompact(xOnly, one)
            true
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun encrypt(rest: Array<String>): Int {
        val args = Args(rest, sensitive = true)
        val cost = costOf(args)
        val (inputs, password) = keysAndPassword(args, "secret key")
        args.rejectUnknown()
        // Asked for once, and only when there is a key to encrypt.
        val chosen by lazy(LazyThreadSafetyMode.NONE) { password.forNewKey() }
        return forEachInput(inputs) { input ->
            val key = SecretKeyText.parseOrNull(input) ?: return@forEachInput notASecretKey()
            Output.emit(mapOf("ncryptsec" to Nip49().encrypt(key.toHexKey(), chosen, cost ?: Nip49.DEFAULT_LOG_N)))
            0
        }
    }

    private suspend fun decrypt(rest: Array<String>): Int {
        val args = Args(rest, sensitive = true)
        val (inputs, password) = keysAndPassword(args, "ncryptsec")
        args.rejectUnknown()
        return forEachInput(inputs) { input -> decryptOne(Bech32Transcription.normalize(input), password) }
    }

    private fun decryptOne(
        ncryptsec: String,
        password: KeyPassword,
    ): Int {
        if (!ncryptsec.startsWith("ncryptsec")) return Output.error("bad_args", "expected an ncryptsec1… string")
        var problem: String? = null
        val privHex =
            password.unlock { typed ->
                try {
                    Nip49().decrypt(ncryptsec, typed)
                } catch (e: Exception) {
                    problem = e.message
                    null
                }
            } ?: return Output.error("decrypt_failed", problem ?: "could not decrypt (wrong password?)")
        Output.emit(fieldsOf(Identity.fromPrivateKey(privHex.hexToByteArray())))
        return 0
    }

    private fun generate(rest: Array<String>): Int {
        Args(rest, sensitive = true).rejectUnknown()
        Output.emit(fieldsOf(Identity.create()))
        return 0
    }

    private suspend fun public(rest: Array<String>): Int {
        val args = Args(rest, sensitive = true)
        val inputs = InputReader.lines(args, "secret key")
        args.rejectUnknown()
        return forEachInput(inputs) { input ->
            val id = Identity.fromPrivateKey(SecretKeyText.parseOrNull(input) ?: return@forEachInput notASecretKey())
            Output.emit(mapOf("npub" to id.npub, "pubkey" to id.pubKeyHex, "compressed" to compressedOf(id)))
            0
        }
    }

    /** `key expand HEX…` — nak's: the zeroes a tool dropped from the front of a key. */
    private suspend fun expand(rest: Array<String>): Int {
        val args = Args(rest, sensitive = true)
        val inputs = InputReader.lines(args, "hex key")
        args.rejectUnknown()
        return forEachInput(inputs) { input ->
            if (!SecretKeyText.isHex(input) || input.length > 64) return@forEachInput Output.error("bad_args", "expected up to 64 hex digits")
            Output.emit(mapOf("hex" to input.lowercase().padStart(64, '0')))
            0
        }
    }

    private fun notASecretKey(): Int = Output.error("bad_args", "expected an nsec or a 64-char hex secret key, between 1 and the curve order")
}
