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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub

/** `amy alias list|set|remove` — this account's short names for users, taken wherever a command wants a USER. */
object AliasCommands {
    val USAGE: String =
        """
        |amy alias — short names for users, in ~/.amy/<account>/aliases.json (local, never published)
        |
        |  alias list                    every name and the npub it stands for
        |  alias set NAME USER           add or change one (USER: npub|nprofile|hex|name@domain);
        |                                then `amy dm send NAME "hi"` and every other USER slot take it
        |  alias remove NAME
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "alias",
            tail,
            "alias <list|set|remove>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "set" to { rest -> set(dataDir, rest) },
                "remove" to { rest -> remove(dataDir, rest) },
            ),
            help = USAGE,
        )

    private fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        noAccount(dataDir)?.let { return it }
        Output.emit(mapOf("aliases" to Aliases.load(dataDir).map { (name, npub) -> mapOf("name" to name, "npub" to npub) }))
        return 0
    }

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val name = args.positional(0, "name")
        val user = args.positional(1, "user")
        noAccount(dataDir)?.let { return it }
        if (!Aliases.isValidName(name)) {
            return Output.error("bad_args", "an alias is 1-64 letters, digits, _ or -, and not a key itself (got '$name')")
        }
        val npub = Context.openOrAnonymous(dataDir).use { NPub.create(it.requireUserHex(user)) }
        val previous = Aliases.load(dataDir)[name]
        Aliases.set(dataDir, name, npub)
        Output.emit(mapOf("name" to name, "npub" to npub, "previous" to previous))
        return 0
    }

    private fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val name = args.positional(0, "name")
        noAccount(dataDir)?.let { return it }
        val npub = Aliases.remove(dataDir, name) ?: return Output.error("not_found", "no alias '$name'")
        Output.emit(mapOf("name" to name, "npub" to npub, "removed" to true))
        return 0
    }

    private fun noAccount(dataDir: DataDir): Int? = if (dataDir.hasAccount && dataDir.identityExists()) null else Output.error("no_account", dataDir.noAccountDetail ?: "no identity at ${dataDir.identityFile}")
}
