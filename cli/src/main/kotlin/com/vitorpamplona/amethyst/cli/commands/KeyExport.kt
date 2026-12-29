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
import com.vitorpamplona.amethyst.cli.NoAccountException
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.RunOptions
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.cli.secrets.KeyPassword
import java.io.File

/**
 * `amy key export` (`key default`): the active account's own private key, to back up or move to another app.
 * In the clear unless `--ncryptsec` or a password asks for a NIP-49 one.
 */
object KeyExport {
    fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, sensitive = true)
        val plain = args.bool("plain")
        val cost = KeyCommands.costOf(args)
        val typed = KeyCommands.typedPassword(args)
        val encrypt = args.bool("ncryptsec") || typed != null || RunOptions.keyPasswordFile != null
        val out = args.flag("out")
        args.rejectUnknown()
        if (plain && encrypt) return Output.error("bad_args", "--plain prints the bare key: it can't go with --ncryptsec or a password")
        if (!encrypt && cost != null) return Output.error("bad_args", "--logn goes with --ncryptsec")
        val file = out?.let { File(it).absoluteFile }
        if (file != null && file.exists()) return Output.error("exists", "$file already exists; key export never overwrites a file")
        if (file != null && file.parentFile?.isDirectory != true) return Output.error("bad_args", "no such directory: ${file.parentFile}")
        require(dataDir.hasAccount) { dataDir.noAccountDetail ?: "no account selected; pass --account <name> or run `amy use <name>`" }

        val identity = dataDir.loadIdentityOrNull() ?: throw NoAccountException(dataDir.accountName)
        val key =
            identity.privKeyHex
                ?: return Output.error("no_private_key", if (identity.canSign) "this account signs through a remote signer, which holds the key: export it there" else "this account is read-only: amy never had its private key")
        val fields =
            if (encrypt) {
                val password = KeyPassword(typed?.let { SecretInput.read(it, "the password") })
                mapOf("ncryptsec" to KeyCommands.ncryptsecOf(key, password, cost), "npub" to identity.npub, "pubkey" to identity.pubKeyHex)
            } else {
                KeyCommands.fieldsOf(identity)
            }
        if (encrypt) {
            Output.warn("this backup is only as strong as its password, and it can't be revoked")
        } else {
            Output.warn("this is the private key, in the clear: anyone who reads it controls ${identity.npub}, and it can't be revoked")
        }
        if (file == null) {
            Output.emit(fields)
            return 0
        }
        val format = if (encrypt) "ncryptsec" else "nsec"
        SecureFileIO.writeTextAtomic(file, "${fields[format]}\n")
        Output.emit(mapOf("npub" to identity.npub, "pubkey" to identity.pubKeyHex, "format" to format, "file" to file.path))
        return 0
    }
}
