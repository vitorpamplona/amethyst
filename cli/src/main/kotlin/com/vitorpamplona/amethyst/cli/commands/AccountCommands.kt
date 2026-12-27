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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** `amy account rename OLD NEW` — an account's local name. Local only; nothing about the user changes. */
object AccountCommands {
    val USAGE: String =
        """
        |amy account — the accounts on this machine (`status` lists them, `use` picks one)
        |
        |  account rename OLD NEW        rename the local account: its directory, the `use` pin and its
        |                                own alias. The key and everything on relays stay as they are
        """.trimMargin()

    suspend fun dispatch(tail: Array<String>): Int =
        route(
            "account",
            tail,
            "account <rename>",
            mapOf("rename" to { rest -> rename(rest) }),
            help = USAGE,
        )

    private fun rename(rest: Array<String>): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val old = DataDir.validateName(args.positional(0, "old name"))
        val new = DataDir.validateName(args.positional(1, "new name"))
        val root = DataDir.DEFAULT_ROOT
        val from = File(root, old)
        val to = File(root, new)
        if (!from.isDirectory) return Output.error("no_account", "no account '$old' in ${root.absolutePath}")
        if (to.exists()) return Output.error("exists", "account '$new' already exists")

        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)

        val marker = File(root, DataDir.CURRENT_MARKER_NAME)
        val wasPinned = marker.isFile && marker.readText().trim() == old
        if (wasPinned) SecureFileIO.writeTextAtomic(marker, new)

        val dataDir = DataDir.resolve(new, SecretStore.from(backendFlag = null, passphraseFile = null))
        val npub = dataDir.loadIdentityFileOrNull()?.npub
        if (npub != null && Aliases.load(dataDir)[old] == npub) {
            Aliases.remove(dataDir, old)
            Aliases.setSelf(dataDir, npub)
        }
        Output.emit(mapOf("name" to new, "previous" to old, "npub" to npub, "pinned" to wasPinned, "data_dir" to to.absolutePath))
        return 0
    }
}
