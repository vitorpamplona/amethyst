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

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy

/**
 * The options that belong to amy itself (`--json`, `--account NAME`, …), taken out of argv before a
 * command sees it. They may stand anywhere before a `--`, so `amy whoami --json` works.
 *
 * What must not happen is a value being taken for an option. A value given as a token of its own never
 * starts with `--` ([Args] has the same rule), so a `--json` is always the option and `--content --json`
 * leaves `--content` without a value, which fails. After `amy curl` nothing is amy's any more. `-v`, `-q` and `-h` can be values (`--content -v`): they are
 * the option only where the flag before them takes none.
 */
class GlobalArgs private constructor(
    val account: String?,
    val secretBackend: String?,
    val passphraseFile: String?,
    /** `--proxy URL|none`. */
    val proxy: String?,
    val verbose: Boolean,
    val connectTimeout: String?,
    val traceRelays: Boolean,
    /** How often `--quiet` was given: once silences the notices, twice everything but the exit code. */
    val quiet: Int,
    /** `--field PATH`: the one part of the result to print. */
    val field: String?,
    val mode: Output.Mode,
    /** `--auth` or `--no-auth` ([RunOptions.auth]); null when neither was given. */
    val auth: RelayAuthPolicy?,
    /** The key of this run alone, by the option that named it ([OneOffKey]). */
    val sec: String?,
    val secFile: String?,
    val promptSec: Boolean,
    val nip07: Boolean,
    val noOpen: Boolean,
    val passwordFile: String?,
    /** The key this run is to the remote signer of a `bunker://` key ([com.vitorpamplona.amethyst.cli.commands.ClientKeyFlag]). */
    val connectAs: String?,
    val connectAsFile: String?,
    val dataDir: String?,
    /** The command and its arguments, `--` and what follows included. */
    val command: List<String>,
    /** `--help`, `-h` or a leading `help` asked for usage. */
    val help: Boolean,
    /** What was wrong, if anything. Thrown by the caller once [mode] is set, so it honours `--json`. */
    val error: BadArgs?,
) {
    private enum class Option(
        val long: String,
        val takesValue: Boolean,
    ) {
        ACCOUNT("--account", true),
        SECRET_BACKEND("--secret-backend", true),
        PASSPHRASE_FILE("--passphrase-file", true),
        PROXY("--proxy", true),
        CONNECT_TIMEOUT("--connect-timeout", true),
        TRACE_RELAYS("--trace-relays", false),
        JSON("--json", false),
        JSONL("--jsonl", false),
        VERBOSE("--verbose", false),
        AUTH("--auth", false),
        NO_AUTH("--no-auth", false),
        SEC("--sec", true),
        SEC_FILE("--sec-file", true),
        PROMPT_SEC("--prompt-sec", false),
        NIP07("--nip07", false),
        NO_OPEN("--no-open", false),
        PASSWORD_FILE("--password-file", true),
        CONNECT_AS("--connect-as", true),
        CONNECT_AS_FILE("--connect-as-file", true),
        DATA_DIR("--data-dir", true),
        QUIET("--quiet", false),
        FIELD("--field", true),
    }

    private class Parser(
        private val argv: List<String>,
    ) {
        private val values = mutableMapOf<Option, String>()
        private val command = mutableListOf<String>()
        private var help = false
        private var quiet = 0
        private var error: BadArgs? = null
        private var i = 0

        /** The flag before the current token when it still waits for a value, as it was typed. */
        private var waiting: String? = null

        private fun fail(message: String) {
            if (error == null) error = BadArgs(message)
        }

        fun parse(): GlobalArgs {
            if (argv.firstOrNull() == "help") {
                help = true
                i = 1
            }
            while (i < argv.size) {
                val token = argv[i++]
                if (token == "--") {
                    command.add(token)
                    command.addAll(argv.subList(i, argv.size))
                    break
                }
                if (token == CURL && command.isEmpty()) {
                    // What follows is curl's own command line, which has a --json, a -v and a --help too.
                    command.addAll(argv.subList(i - 1, argv.size))
                    break
                }
                val option = Option.entries.firstOrNull { token == it.long || token.startsWith(it.long + "=") }
                when {
                    option != null && !isTheVerbsOwn(option) -> {
                        take(option, token)
                    }

                    token == "-v" && waiting == null -> {
                        values[Option.VERBOSE] = "true"
                    }

                    (token == "-q" || token == "-qq") && waiting == null -> {
                        quiet += token.length - 1
                    }

                    token == "--help" && waiting != null -> {
                        fail("$waiting needs a value (write $waiting=--help for that text)")
                    }

                    token == "--help" || (token == "-h" && waiting == null && !isTagFlag()) -> {
                        help = true
                    }

                    else -> {
                        command.add(token)
                        waiting = token.takeIf { waitsForValue(it) }
                    }
                }
            }
            if (command.firstOrNull() == "serve") SERVE_OWN.forEach { if (values.remove(it) != null) command.add(1, it.long) }
            if (command.take(2) in OWN_PASSWORD_FILE) values.remove(Option.PASSWORD_FILE)?.let { command.addAll(minOf(3, command.size), listOf(Option.PASSWORD_FILE.long, it)) }
            val auth = switch(Option.AUTH)
            val noAuth = switch(Option.NO_AUTH)
            if (auth && noAuth) fail("--auth and --no-auth can't be used together")
            val json = switch(Option.JSON)
            val jsonl = switch(Option.JSONL)
            val account = values[Option.ACCOUNT]
            if (account != null && account.startsWith("-")) fail("--account needs an account name")
            if (jsonl && Option.FIELD in values) fail("--field picks one part of a result and --jsonl prints whole events: use one")
            if (switch(Option.VERBOSE) && (quiet > 0 || switch(Option.QUIET))) fail("--verbose and --quiet contradict each other")
            return GlobalArgs(
                account = account,
                secretBackend = values[Option.SECRET_BACKEND],
                passphraseFile = values[Option.PASSPHRASE_FILE],
                proxy = values[Option.PROXY],
                verbose = switch(Option.VERBOSE),
                connectTimeout = values[Option.CONNECT_TIMEOUT],
                traceRelays = switch(Option.TRACE_RELAYS),
                quiet = quiet + if (switch(Option.QUIET)) 1 else 0,
                field = values[Option.FIELD],
                mode =
                    when {
                        jsonl -> Output.Mode.JSONL
                        json -> Output.Mode.JSON
                        else -> Output.Mode.TEXT
                    },
                auth =
                    when {
                        noAuth -> RelayAuthPolicy.NEVER
                        auth -> RelayAuthPolicy.ALWAYS
                        else -> null
                    },
                sec = values[Option.SEC],
                secFile = values[Option.SEC_FILE],
                promptSec = switch(Option.PROMPT_SEC),
                nip07 = switch(Option.NIP07),
                noOpen = switch(Option.NO_OPEN),
                passwordFile = values[Option.PASSWORD_FILE],
                connectAs = values[Option.CONNECT_AS],
                connectAsFile = values[Option.CONNECT_AS_FILE],
                dataDir = values[Option.DATA_DIR],
                command = command,
                help = help,
                error = error,
            )
        }

        /** `serve --auth` and `--no-auth` are the relay's: whom it serves, not how amy logs in. `login --connect-as` is part of what it saves. */
        private fun isTheVerbsOwn(option: Option): Boolean =
            when (command.firstOrNull()) {
                "serve" -> option in SERVE_OWN
                "login" -> option == Option.CONNECT_AS || option == Option.CONNECT_AS_FILE
                else -> false
            }

        private fun take(
            option: Option,
            token: String,
        ) {
            val inline = token.indexOf('=')
            if (option == Option.QUIET && option in values) quiet++
            if (option.takesValue && option in values) fail("${option.long} was given more than once")
            when {
                inline >= 0 -> values[option] = token.substring(inline + 1)
                !option.takesValue -> values[option] = "true"
                argv.getOrNull(i)?.startsWith("-") == false -> values[option] = argv[i++]
                else -> fail("${option.long} needs a value")
            }
            if (option.takesValue && values[option]?.isEmpty() == true) fail("${option.long} needs a value")
        }

        private fun switch(option: Option): Boolean =
            when (values[option]) {
                null, "false" -> {
                    false
                }

                "true" -> {
                    true
                }

                else -> {
                    // Not echoed: `--prompt-sec=nsec1…` is one mistake away.
                    fail("${option.long} takes no value")
                    false
                }
            }

        private fun aliases() = ArgNames.aliasesOf(command.firstOrNull().orEmpty())

        /** `-h VALUE` on a verb where `-h` is the `h` tag; alone it is a request for help. */
        private fun isTagFlag() = "h" in aliases() && argv.getOrNull(i)?.startsWith("-") == false

        private fun waitsForValue(token: String): Boolean {
            if ('=' in token || (waiting != null && !token.startsWith("--"))) return false
            if (!token.startsWith("--")) return token.startsWith("-") && token.substring(1) in aliases()
            val name = token.substring(2)
            return name !in ArgNames.BOOLEANS && name !in ArgNames.DUAL_USE
        }
    }

    companion object {
        private const val CURL = "curl"

        /** The verbs whose `--password-file` is not the password of a key. */
        private val OWN_PASSWORD_FILE = setOf(listOf("cordn", "backup"), listOf("namecoin", "settings"))
        private val SERVE_OWN = setOf(Option.AUTH, Option.NO_AUTH)

        fun parse(argv: Array<String>): GlobalArgs = Parser(argv.toList()).parse()
    }
}
