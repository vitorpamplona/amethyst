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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import java.io.File

/**
 * `amy key …` — standalone key utilities (nak's `key`). Local, no network. All but `export`
 * need no account and never touch `~/.amy/`: they operate purely on the keys
 * passed in. Use `amy init` / `amy login` to persist an identity.
 *
 *   key generate                 mint a fresh keypair (prints nsec + npub + hex)
 *   key public <nsec|hex-priv>   derive the public key from a secret key
 *   key encrypt <nsec|hex> --password X   NIP-49 encrypt to an ncryptsec1…
 *   key decrypt <ncryptsec> --password X  NIP-49 decrypt back to a secret key
 *   key export --password X | --plain     back up the stored account's key
 *
 * Thin assembly only: key generation + bech32 derivation live in quartz
 * (reused here via [Identity] / [Nip49]).
 */
object KeyCommands {
    val USAGE: String =
        """
        |amy key — key utilities (local, no network; all but `export` need no account)
        |
        |  key generate                 mint a fresh keypair (nsec + npub + hex)
        |  key public NSEC|HEX          derive the public key from a secret key
        |  key encrypt NSEC|HEX --password X    NIP-49 encrypt to ncryptsec1…
        |  key decrypt NCRYPTSEC --password X   NIP-49 decrypt back to a secret key
        |  key validate PUBKEY          check an npub/64-hex pubkey is structurally valid
        |                                (reports {"valid": false} instead of erroring)
        |
        |  key export --password X [--out FILE]  back up THIS account's key as a NIP-49 ncryptsec1…
        |  key export --plain [--out FILE]       … or as the bare nsec: whoever reads it is you.
        |                                --out writes a new owner-only file instead of printing
        |
        |  A key or password given as `-` is read from stdin, one per line (the key first), so it
        |  never shows in `ps` or the shell history. --pw is accepted as an alias of --password.
        """.trimMargin()

    /** [account] resolves the selected account; only `export` asks for it. */
    suspend fun dispatch(
        rest: Array<String>,
        account: () -> DataDir,
    ): Int =
        route(
            "key",
            rest,
            "key <generate|public|encrypt|decrypt|validate|export>",
            mapOf(
                "generate" to { tail -> generate(tail) },
                "public" to { tail -> public(tail) },
                "encrypt" to { tail -> encrypt(tail) },
                "decrypt" to { tail -> decrypt(tail) },
                "validate" to { tail -> validate(tail) },
                "export" to { tail -> export(tail, account) },
            ),
            help = USAGE,
        )

    /**
     * `key validate PUBKEY` — nak's `key validate`. Parses an npub or 64-hex
     * public key and reports whether it is a structurally valid x-only pubkey.
     * Never errors on a bad key — it reports `{"valid": false}` so scripts can
     * branch on the field rather than the exit code.
     */
    private fun validate(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        val input = args.positional(0, "pubkey").trim()
        val hex =
            when {
                input.startsWith("npub") -> runCatching { input.bechToBytes().toHexKey() }.getOrNull()
                input.length == 64 && input.lowercase().all { it in "0123456789abcdef" } -> input.lowercase()
                else -> null
            }
        // A Nostr pubkey is a 32-byte x-only key. Confirm length after decode.
        val valid = hex != null && hex.length == 64
        if (!valid) {
            Output.emit(mapOf("valid" to false))
            return 0
        }
        val npub = hex.hexToByteArray().toNpub()
        Output.emit(mapOf("valid" to true, "pubkey" to hex, "npub" to npub))
        return 0
    }

    /** Read the private key (nsec or 64-hex) into hex, or null if unparseable. */
    private fun privHexOrNull(input: String): String? =
        when {
            input.startsWith("nsec") -> runCatching { input.bechToBytes().toHexKey() }.getOrNull()
            input.length == 64 && input.lowercase().all { it in "0123456789abcdef" } -> input.lowercase()
            else -> null
        }

    /** `--password`, or its short spelling `--pw`. Both are read, so giving both isn't an unknown flag. */
    private fun passwordFlag(args: Args): String? {
        val alias = args.flag("pw")
        return args.flag("password") ?: alias
    }

    /** Unknown flags and a second word are refused; the word is not echoed, it may be a password. */
    private fun requireOneKey(args: Args) {
        args.rejectUnknown()
        require(args.positional.size <= 1) { "expected one key; pass the password as --password X" }
    }

    /**
     * `key export` — the stored account's private key, for a backup (the app's Backup keys screen).
     * The key leaves its keychain or ncryptsec here and only here, so the form is always asked for:
     * `--password` for a NIP-49 ncryptsec1…, `--plain` for the bare nsec.
     */
    private fun export(
        rest: Array<String>,
        account: () -> DataDir,
    ): Int {
        val args = Args(rest)
        val passwordFlag = passwordFlag(args)
        val plain = args.bool("plain")
        val out = args.flag("out")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (passwordFlag != null && plain) return Output.error("bad_args", "pass --password or --plain, not both")
        if (passwordFlag == null && !plain) {
            return Output.error("bad_args", "key export needs --password X (an encrypted ncryptsec) or --plain (the bare nsec: anyone who reads it controls the account)")
        }
        val file = out?.let { File(it).absoluteFile }
        if (file != null && file.exists()) return Output.error("exists", "$file already exists; key export never overwrites a file")
        if (file != null && file.parentFile?.isDirectory != true) return Output.error("bad_args", "no such directory: ${file.parentFile}")

        val dataDir = account()
        val stored = dataDir.loadIdentityFileOrNull() ?: return Output.error("no_account", "no identity at ${dataDir.identityFile}")
        val signer = StatusReport.classifySigner(stored, fileExists = true)
        if (signer.kind != "local") {
            val why = if (signer.kind == "bunker") "its key is held by its remote signer" else "it was added without a private key"
            return Output.error("no_key", "account '${dataDir.accountName}' has no private key here: $why")
        }
        val password = passwordFlag?.let { SecretInput.read(it, "the password") }
        val identity = dataDir.loadIdentityOrNull()
        val privKey = identity?.privKeyHex ?: return Output.error("no_key", "could not read the private key of account '${dataDir.accountName}'")

        System.err.println(
            if (plain) {
                "warning: this is the private key, in the clear. Anyone who reads it controls ${identity.npub}, and it can't be revoked."
            } else {
                "warning: this backup is only as strong as its password, and it can't be revoked."
            },
        )
        val format = if (plain) "nsec" else "ncryptsec"
        val backup = if (password != null) Nip49().encrypt(privKey, password) else identity.nsec!!
        file?.let { SecureFileIO.writeTextAtomic(it, backup + "\n") }
        Output.emit(
            mapOf("npub" to identity.npub, "pubkey" to identity.pubKeyHex, "format" to format) +
                (if (file != null) mapOf("file" to file.path) else mapOf(format to backup)),
        )
        return 0
    }

    private fun encrypt(rest: Array<String>): Int {
        val args = Args(rest)
        val passwordFlag = passwordFlag(args) ?: return Output.error("bad_args", "key encrypt requires --password")
        requireOneKey(args)
        val priv = privHexOrNull(SecretInput.read(args.positional(0, "secret-key"), "the key").trim()) ?: return Output.error("bad_args", "expected an nsec or 64-char hex secret key")
        val password = SecretInput.read(passwordFlag, "the password")
        val ncryptsec = Nip49().encrypt(priv, password)
        Output.emit(mapOf("ncryptsec" to ncryptsec))
        return 0
    }

    private fun decrypt(rest: Array<String>): Int {
        val args = Args(rest)
        val passwordFlag = passwordFlag(args) ?: return Output.error("bad_args", "key decrypt requires --password")
        requireOneKey(args)
        val ncryptsec = Bech32Transcription.normalize(SecretInput.read(args.positional(0, "ncryptsec"), "the ncryptsec"))
        if (!ncryptsec.startsWith("ncryptsec")) return Output.error("bad_args", "expected an ncryptsec1… string")
        val password = SecretInput.read(passwordFlag, "the password")
        val privHex =
            try {
                Nip49().decrypt(ncryptsec, password)
            } catch (e: Exception) {
                return Output.error("decrypt_failed", e.message ?: "could not decrypt (wrong password?)")
            }
        val id = Identity.fromPrivateKey(privHex.hexToByteArray())
        Output.emit(mapOf("nsec" to id.nsec, "npub" to id.npub, "private_key" to id.privKeyHex, "pubkey" to id.pubKeyHex))
        return 0
    }

    private fun generate(rest: Array<String>): Int {
        Args(rest).rejectUnknown()
        val id = Identity.create()
        Output.emit(
            mapOf(
                "nsec" to id.nsec,
                "npub" to id.npub,
                "private_key" to id.privKeyHex,
                "pubkey" to id.pubKeyHex,
            ),
        )
        return 0
    }

    private fun public(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        val input = SecretInput.read(args.positional(0, "secret-key"), "the key").trim()
        val id =
            try {
                when {
                    input.startsWith("nsec") -> {
                        Identity.fromNsec(input)
                    }

                    input.length == 64 && input.lowercase().all { it in "0123456789abcdef" } -> {
                        Identity.fromPrivateKey(input.hexToByteArray())
                    }

                    else -> {
                        return Output.error("bad_args", "expected an nsec or a 64-char hex private key")
                    }
                }
            } catch (_: Exception) {
                // Not echoed: a key with a typo is still nearly the whole key.
                return Output.error("bad_args", "the key given is not a valid nsec or hex private key")
            }
        Output.emit(mapOf("npub" to id.npub, "pubkey" to id.pubKeyHex))
        return 0
    }
}
