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

import com.vitorpamplona.amethyst.cli.Aliases
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.OneOffKey
import com.vitorpamplona.amethyst.cli.Output

object InitCommands {
    val USAGE: String =
        """
        |amy init — create or import a bare identity (no defaults published)
        |
        |  init [--nsec NSEC|HEX]       mint a fresh keypair, or import a private key; idempotent
        |                                on re-run (prints the existing identity; another
        |                                key than the account's own is `exists`).
        """.trimMargin()

    val WHOAMI_USAGE: String =
        """
        |amy whoami — print the current account: name, npub, hex, data directory
        |and how it can sign (never unlocks the key); with a one-off key (--sec, …), whose key it is
        """.trimMargin()

    suspend fun init(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, sensitive = true)
        if (args.help) {
            return Output.help(USAGE)
        }
        val nsec = args.flag("nsec")
        args.rejectUnknown()
        val given =
            nsec?.let {
                // Not echoed: it may be a mistyped secret.
                Identity.fromPrivateKey(SecretKeyText.parseOrNull(it) ?: return Output.error("bad_args", "--nsec is not an nsec or a 64-hex private key"))
            }
        // On re-run we return metadata only. Unlocking the stored secret here
        // would trigger a keychain prompt / passphrase dialog even though the
        // caller clearly already has the identity set up.
        dataDir.loadIdentityFileOrNull()?.let { existing ->
            if (given != null && given.pubKeyHex != existing.pubKeyHex) {
                return Output.error("exists", "account '${dataDir.accountName}' is ${existing.npub}, not the key given (${given.npub}); use another --account")
            }
            if (given != null && !StatusReport.classifySigner(existing, fileExists = true).canSign) {
                return Output.error("exists", "account '${dataDir.accountName}' is read-only; add its key with `login NSEC --replace`")
            }
            // Idempotent self-alias upsert when the dir already exists.
            Aliases.set(dataDir, dataDir.accountName, existing.npub)
            Output.emit(
                mapOf(
                    "name" to dataDir.accountName,
                    "npub" to existing.npub,
                    "hex" to existing.pubKeyHex,
                    "nsec" to null,
                    "existing" to true,
                    "data_dir" to dataDir.root.absolutePath,
                ),
            )
            return 0
        }
        val created = given ?: Identity.create()
        dataDir.saveIdentity(created)
        // Self-alias: record `<name> -> own npub` so the user can refer
        // to their own account by name wherever a command takes a USER.
        Aliases.set(dataDir, dataDir.accountName, created.npub)
        Output.emit(
            mapOf(
                "name" to dataDir.accountName,
                "npub" to created.npub,
                "hex" to created.pubKeyHex,
                // Only a key minted here: the caller already has the one they gave.
                "nsec" to created.nsec.takeIf { given == null },
                "existing" to false,
                "data_dir" to dataDir.root.absolutePath,
            ),
        )
        return 0
    }

    suspend fun whoami(
        dataDir: DataDir,
        rest: Array<String>,
        oneOff: OneOffKey? = null,
    ): Int {
        val args = Args(rest)
        if (args.help) return Output.help(WHOAMI_USAGE)
        args.rejectUnknown()
        // Intentionally metadata-only so `whoami` doesn't pop a keychain prompt
        // or ask for a NIP-49 passphrase just to echo the npub.
        if (oneOff != null) {
            Output.emit(mapOf("name" to null) + oneOff.describe() + mapOf("one_off" to true, "data_dir" to null))
            return 0
        }
        val file = dataDir.loadIdentityFileOrNull()
        if (file == null) {
            return Output.error("no_identity", "No identity at ${dataDir.identityFile}. Run `init` first.")
        }
        Output.emit(
            mapOf(
                "name" to dataDir.accountName,
                "npub" to file.npub,
                "hex" to file.pubKeyHex,
                "data_dir" to dataDir.root.absolutePath,
            ) + StatusReport.classifySigner(file, fileExists = true).toFields(),
        )
        return 0
    }
}
