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
        |                                on re-run (prints the existing identity).
        """.trimMargin()

    val WHOAMI_USAGE: String =
        """
        |amy whoami — print the current account: name, npub, hex and data directory;
        |with a one-off key (--sec, …), whose key it is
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
        // On re-run we return metadata only. Unlocking the stored secret here
        // would trigger a keychain prompt / passphrase dialog even though the
        // caller clearly already has the identity set up.
        dataDir.loadIdentityFileOrNull()?.let { existing ->
            // Idempotent self-alias upsert when the dir already exists
            // (e.g. user re-runs `init --name alice`).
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
        val created =
            if (nsec != null) {
                // Not echoed: it may be a mistyped secret.
                Identity.fromPrivateKey(SecretKeyText.parseOrNull(nsec) ?: return Output.error("bad_args", "--nsec is not an nsec or a 64-hex private key"))
            } else {
                Identity.create()
            }
        dataDir.saveIdentity(created)
        // Self-alias: record `<name> -> own npub` so the user can refer
        // to their own account by name in scripts and (once the resolver
        // lands) in recipient slots like `dm send`.
        Aliases.set(dataDir, dataDir.accountName, created.npub)
        Output.emit(
            mapOf(
                "name" to dataDir.accountName,
                "npub" to created.npub,
                "hex" to created.pubKeyHex,
                "nsec" to created.nsec,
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
            ),
        )
        return 0
    }
}
