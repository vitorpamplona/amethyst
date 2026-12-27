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

import com.vitorpamplona.amethyst.cli.commands.BunkerLogin
import com.vitorpamplona.amethyst.cli.commands.ClientKeyFlag
import com.vitorpamplona.amethyst.cli.nip07.BrowserSigner
import com.vitorpamplona.amethyst.cli.secrets.KeyPassword
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.amethyst.cli.secrets.readSecretFile
import com.vitorpamplona.amethyst.commons.account.LoginKeyParser
import com.vitorpamplona.amethyst.commons.account.ParsedLogin
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.runBlocking

/**
 * A key for one run, never saved: `--sec VALUE`, `--sec-file PATH`, `--prompt-sec`, `--nip07`, or the
 * `AMY_SECRET_KEY` variable. Every verb signs with it as with an account's, through a [DataDir] whose
 * account folder is temporary ([OneOffFolder]) and goes with [close], also when Ctrl-C ends the run. The
 * event store stays the shared one.
 *
 * The key is read when something first needs [identity], and not before: a mistyped command, or one that
 * signs nothing, opens no browser, dials no bunker and asks for no password.
 */
class OneOffKey private constructor(
    private val source: Source,
    globals: GlobalArgs,
) : AutoCloseable {
    private val found = lazy { runBlocking { resolve(source.text, globals) } }
    private val key: Lazy<Identity> = lazy { found.value.identity }
    val identity: Identity by key

    private val folder = lazy { OneOffFolder() }
    private val cleanup =
        Thread {
            // Deleted under a run that is still closing, the folder would be written again.
            awaitInterruptedVerb()
            delete()
        }.also(Runtime.getRuntime()::addShutdownHook)

    /** Whether the key was given as `nip07`, for `--no-open`. A key in a file or typed in is not looked at for that. */
    val namesBrowser: Boolean get() = source.shown && source.text == BROWSER

    fun dataDir(secrets: SecretStore): DataDir = DataDir.forOneOff(folder.value.dir, key, secrets)

    /** For `whoami`: whose key this is and how it signs, as added JSON fields. */
    fun describe(): Map<String, Any?> = mapOf("npub" to identity.npub, "hex" to identity.pubKeyHex, "signer" to signerKind())

    /** The same for `status`, which asks nobody anything: a key that needs a browser, a bunker, a password or typing has no `npub` yet. */
    fun describeWithoutAsking(): Map<String, Any?> {
        val signer =
            when {
                source.typed -> {
                    null
                }

                source.text == BROWSER -> {
                    "nip07"
                }

                else -> {
                    when (LoginKeyParser.parse(Bech32Transcription.normalize(source.text), bareHexIsPrivateKey = true)) {
                        is ParsedLogin.Bunker -> "bunker"
                        ParsedLogin.NeedsPassword -> "local"
                        else -> return describe()
                    }
                }
            }
        return mapOf("npub" to null, "hex" to null, "signer" to signer)
    }

    private fun signerKind(): String =
        when {
            identity.browser != null -> "nip07"
            identity.bunker != null -> "bunker"
            else -> "local"
        }

    override fun close() {
        if (found.isInitialized()) found.value.browser?.close()
        delete()
        try {
            Runtime.getRuntime().removeShutdownHook(cleanup)
        } catch (e: IllegalStateException) {
            Log.d(TAG) { "shutting down: the hook deletes the folder" }
        }
    }

    private fun delete() {
        if (folder.isInitialized()) folder.value.close()
    }

    /** Where the key comes from. [named] is what the user typed, null for the environment variable. */
    private class Source(
        val named: String?,
        /** The key itself was given, not a file that holds it or a prompt for it. */
        val shown: Boolean = false,
        /** It takes a prompt to read it. */
        val typed: Boolean = false,
        read: () -> String,
    ) {
        val text: String by lazy { read().trim() }
    }

    /** What the source named: an [identity], and the [browser] page that signs for it. */
    private class Found(
        val identity: Identity,
        val browser: BrowserSigner? = null,
    )

    companion object {
        private const val TAG = "OneOffKey"
        private const val EPHEMERAL = "ephemeral"
        private const val MACHINE = "machine"
        private const val BROWSER = "nip07"
        private const val BUNKER_TIMEOUT_MS = 120_000L

        private const val CONNECT_AS_ALONE = "--connect-as is the key amy shows a remote signer: it goes with `amy login`, or with a bunker:// address as the one-off key"

        /** What reads or changes the bunker an account keeps. */
        private val BUNKER_STATE_VERBS = setOf("clients", "forget", "rotate", "uri")

        /** Verbs about the accounts on disk, or that save one. */
        private val ACCOUNT_VERBS = setOf("init", "create", "login", "logoff", "use")

        /** Verbs whose work lives in the account's folder: a group, a wallet counter or a queue that a run throws away is lost. */
        private val STATEFUL_VERBS = setOf("marmot", "cordn", "concord", "cashu", "nwc", "schedule", "settings")

        /**
         * The key this run was given, or null to use an account. An option that can't apply to [command] is
         * `bad_args`; `AMY_SECRET_KEY` is a default instead, so `--account` and the verbs that take no key
         * pass it by. The key itself is not read yet.
         */
        fun open(
            globals: GlobalArgs,
            command: List<String>,
            usesAccount: Boolean,
        ): OneOffKey? {
            val connectAs = globals.connectAs ?: globals.connectAsFile
            val source = sourceOf(globals)
            if (source == null) {
                if (connectAs != null) throw BadArgs(CONNECT_AS_ALONE)
                return null
            }
            val verb = command.first()
            val refusal =
                when {
                    globals.account != null -> "${source.named} and --account both say who signs: use one"
                    verb in ACCOUNT_VERBS -> "`$verb` works on the accounts amy saved, and a key given with ${source.named} is not saved: `amy login` takes the key itself"
                    !usesAccount -> "`${command.take(2).joinToString(" ")}` signs nothing and takes no ${source.named}"
                    verb in STATEFUL_VERBS -> "`$verb` keeps state amy must not lose, and a run with ${source.named} saves none: `amy --account NAME login` saves the key"
                    verb == "bunker" && command.getOrNull(1) in BUNKER_STATE_VERBS -> "`bunker ${command[1]}` is about the bunker of an account, and one that runs with ${source.named} keeps nothing and can't be asked"
                    else -> null
                }
            if (refusal != null) {
                if (source.named == null) return null
                throw BadArgs(refusal)
            }
            // One that has to be read from a file or typed is looked at when it is needed, in [resolve].
            if (connectAs != null && source.shown && !isBunker(source.text)) throw BadArgs(CONNECT_AS_ALONE)
            return OneOffKey(source, globals)
        }

        private fun sourceOf(globals: GlobalArgs): Source? {
            val given =
                listOfNotNull(
                    globals.sec?.let { Source("--sec", shown = true) { it } },
                    globals.secFile?.let { Source("--sec-file") { readSecretFile(it, "--sec-file") } },
                    if (globals.promptSec) Source("--prompt-sec", typed = true) { TerminalPrompt.secret("Secret key (nsec, hex, ncryptsec or bunker://): ") ?: throw BadArgs("--prompt-sec needs a terminal to ask on") } else null,
                    if (globals.nip07) Source("--nip07", shown = true) { BROWSER } else null,
                )
            if (given.size > 1) throw BadArgs("${given.joinToString(" and ") { it.named.orEmpty() }} both name a key: use one")
            return given.singleOrNull() ?: Env[Env.SECRET_KEY]?.let { Source(named = null, shown = true) { it } }
        }

        private fun isBunker(key: String) = Bech32Transcription.normalize(key).startsWith(NostrConnectURI.BUNKER_SCHEME)

        private suspend fun resolve(
            key: String,
            globals: GlobalArgs,
        ): Found {
            if ((globals.connectAs ?: globals.connectAsFile) != null && !isBunker(key)) throw BadArgs(CONNECT_AS_ALONE)
            return find(key, globals)
        }

        private suspend fun find(
            key: String,
            globals: GlobalArgs,
        ): Found =
            when (key) {
                EPHEMERAL -> {
                    announced("a new key, for this run only", Identity.create())
                }

                MACHINE -> {
                    announced("this machine's key, which other users of the machine can work out", Identity.fromPrivateKey(MachineKey.load(DataDir.DEFAULT_ROOT)))
                }

                BROWSER -> {
                    val browser = BrowserSigner.start(open = !RunOptions.noOpen)
                    try {
                        val signer = browser.signer()
                        announced("the key of the browser's extension", Identity.fromPublicKeyHex(signer.pubKey).copy(browser = signer), browser)
                    } catch (e: Throwable) {
                        browser.close()
                        throw e
                    }
                }

                else -> {
                    Found(parse(key, globals))
                }
            }

        private fun announced(
            what: String,
            identity: Identity,
            browser: BrowserSigner? = null,
        ): Found {
            System.err.println("signing with $what: ${identity.npub}")
            return Found(identity, browser)
        }

        private suspend fun parse(
            typed: String,
            globals: GlobalArgs,
        ): Identity {
            val key = Bech32Transcription.normalize(typed)
            // Bare hex is a private key here: a public one could sign nothing.
            var parsed = LoginKeyParser.parse(key, bareHexIsPrivateKey = true)
            if (parsed == ParsedLogin.NeedsPassword) {
                parsed = KeyPassword(typed = null).unlock { password -> LoginKeyParser.parse(key, bareHexIsPrivateKey = true, password = password) as? ParsedLogin.PrivateKey }
                    ?: throw BadArgs("could not decrypt the key: wrong password")
            }
            return when (parsed) {
                is ParsedLogin.PrivateKey -> {
                    Identity.fromPrivateKey(parsed.privKey)
                }

                is ParsedLogin.Bunker -> {
                    BunkerLogin.forOneRun(parsed.uri, ClientKeyFlag.read(globals.connectAs, globals.connectAsFile)?.keyPair, BUNKER_TIMEOUT_MS)
                }

                // Never echoed: it may be a mistyped secret.
                else -> {
                    throw BadArgs("the one-off key is not an nsec, a 64-hex private key, an ncryptsec, a bunker:// address, `$EPHEMERAL`, `$MACHINE` or `$BROWSER`")
                }
            }
        }
    }
}
