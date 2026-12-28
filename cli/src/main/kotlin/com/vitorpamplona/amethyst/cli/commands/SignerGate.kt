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
import com.vitorpamplona.amethyst.cli.KindInput
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer.Companion.toSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The request gate `amy bunker` and `amy signer` share, from `--perms` and `--interactive`, and
 * `amy bunker`'s `--trust`.
 *
 * Ungated (neither flag) every op is approved: the signer hosts the operator's own key. Gated, an
 * op is allowed if [signKinds] or [methods] has it; otherwise it is denied, unless [interactive] is
 * set, and then the operator is asked on the terminal. Prompts are serialized because both signers
 * answer requests concurrently, and what they quote of a request is made fit to print ([printable]).
 */
class SignerGate private constructor(
    /** Null allows signing every kind. */
    private val signKinds: Set<Int>?,
    /** The other methods allowed, each by its own name: NIP-04 is not what someone who listed NIP-44 agreed to. */
    private val methods: Set<String>,
    val interactive: Boolean,
    /** False with neither flag: approve everything. */
    val gated: Boolean,
    /** The log prefix, such as `bunker`. */
    private val tag: String,
    /**
     * `--trust`: run by the trust level and overrides stored for each client, giving a new one this
     * level, and refuse (or ask, when [interactive]) what they don't allow. Null without the flag.
     */
    val trust: AppSignerPolicy? = null,
) {
    /** `--perms` / `--interactive` without [trust]: this run's gate decides every op, whatever is stored. */
    val decidesEveryOp: Boolean get() = gated && trust == null

    private val promptLock = Mutex()

    /** May [who] do [request]? Metadata ops (ping, get_public_key, get_relays) need no grant. */
    suspend fun allows(
        who: String,
        request: BunkerRequest,
    ): Boolean {
        if (!gated) return true
        if (request.toSignerOp() == null) return true
        val statically = if (request is BunkerRequestSign) signKinds == null || request.event.kind in signKinds else request.method in methods
        if (statically) return true
        return if (interactive) ask("$who requests ${request.method}${kindOf(request)}", contentOf(request)) else false
    }

    /** Asks the operator about [question] when interactive; true otherwise. */
    suspend fun confirm(question: String): Boolean = if (interactive) ask(question, null) else true

    private fun kindOf(request: BunkerRequest) = (request as? BunkerRequestSign)?.let { " (kind:${it.event.kind})" } ?: ""

    private fun contentOf(request: BunkerRequest) =
        (request as? BunkerRequestSign)
            ?.event
            ?.content
            ?.replace('\n', ' ')
            ?.let { printable(it, 160) }
            ?.ifEmpty { null }

    private suspend fun ask(
        question: String,
        content: String?,
    ): Boolean =
        promptLock.withLock {
            withContext(Dispatchers.IO) {
                System.err.println("[$tag] ${printable(question, 400)}")
                content?.let { System.err.println("         content: $it") }
                System.err.print("[$tag] approve? [y/N] ")
                System.err.flush()
                val answer = readlnOrNull()?.trim()?.lowercase()
                val approved = answer == "y" || answer == "yes"
                System.err.println(if (approved) "[$tag] → approved" else "[$tag] → denied")
                approved
            }
        }

    /** Tells the operator which gate is active, so an unexpectedly restrictive run is obvious. */
    fun logPolicy(perms: String?) {
        when {
            trust != null -> System.err.println("[$tag] gate: each client's stored trust (new clients: ${levelName(trust)}), ${if (interactive) "prompt for" else "reject"} the rest")
            perms != null && interactive -> System.err.println("[$tag] gate: auto-allow [$perms], prompt for the rest")
            perms != null -> System.err.println("[$tag] gate: allow only [$perms], reject the rest")
            interactive -> System.err.println("[$tag] gate: prompt on the terminal for every op")
            else -> System.err.println("[$tag] gate: auto-approve every request")
        }
    }

    companion object {
        /** Builds the gate from `--perms` / `--interactive` / `--trust`. */
        fun fromArgs(
            args: Args,
            tag: String,
        ): SignerGate {
            val perms = permsOf(args)
            val trust = args.flag("trust")?.let(::trustLevel)
            if (trust != null && perms != null) throw BadArgs("--trust and --perms can't be combined: --perms decides by itself what this run allows")
            val interactive = args.bool("interactive")
            val kinds = HashSet<Int>()
            var everyKind = false
            val methods = HashSet<String>()
            tokensOf(perms).forEach { token ->
                when (token) {
                    "sign_event", "sign" -> everyKind = true
                    "encrypt" -> methods += ENCRYPT
                    "decrypt" -> methods += DECRYPT
                    in ENCRYPT, in DECRYPT -> methods += token
                    in ALWAYS_ALLOWED -> Unit
                    else -> kinds += kindOf(token)
                }
            }
            return SignerGate(if (everyKind) null else kinds, methods, interactive, gated = perms != null || trust != null || interactive, tag = tag, trust = trust)
        }

        private val ENCRYPT = setOf(BunkerRequestNip04Encrypt.METHOD_NAME, BunkerRequestNip44Encrypt.METHOD_NAME)
        private val DECRYPT = setOf(BunkerRequestNip04Decrypt.METHOD_NAME, BunkerRequestNip44Decrypt.METHOD_NAME)

        /** Methods that need no grant, which clients list in their `perms` all the same. */
        private val ALWAYS_ALLOWED = setOf("connect", "get_public_key", "get_relays", "ping", "switch_relays", "logout")

        private fun tokensOf(perms: String?) =
            perms
                .orEmpty()
                .split(',')
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }

        private fun kindOf(token: String): Int =
            token.takeIf { it.startsWith("sign_event:") }?.let { KindInput.numberOrNull(it.removePrefix("sign_event:")) }
                ?: throw BadArgs("--perms does not know '${printable(token)}': it takes sign_event, sign_event:KIND, nip04_encrypt, nip04_decrypt, nip44_encrypt, nip44_decrypt, encrypt and decrypt")

        /** `--perms`, or null without it. One that lists nothing is refused: it would read as no gate at all. */
        fun permsOf(args: Args): String? {
            val perms = args.flag("perms") ?: return null
            if (tokensOf(perms).isEmpty()) throw BadArgs("--perms lists nothing: name what to allow, or leave it out to approve everything")
            return perms
        }

        /** The levels `--trust` and `bunker trust` take, as typed. */
        const val TRUST_LEVELS = "full|reasonable|paranoid"

        fun trustLevel(raw: String): AppSignerPolicy =
            AppSignerPolicy.entries.firstOrNull { levelName(it) == raw.trim().lowercase() }
                ?: throw BadArgs("a trust level is $TRUST_LEVELS, got '$raw'")

        fun levelName(policy: AppSignerPolicy): String =
            when (policy) {
                AppSignerPolicy.FULL_TRUST -> "full"
                AppSignerPolicy.REASONABLE -> "reasonable"
                AppSignerPolicy.PARANOID -> "paranoid"
            }

        /** Refuses gate flags that can't work before anything is opened or bound. */
        fun check(
            args: Args,
            tag: String,
        ): Int? {
            fromArgs(args, tag)
            return interactiveTtyError(args)
        }

        /**
         * `--interactive` asks on the terminal, so it needs a real TTY; a piped stdin would make
         * [readlnOrNull] return null and silently deny everything. Fail fast instead.
         */
        private fun interactiveTtyError(args: Args): Int? =
            if (args.bool("interactive") && !Stdin.isTerminal()) {
                Output.error("no_tty", "--interactive needs a terminal (stdin/stdout is not a TTY); use --perms for headless gating")
            } else {
                null
            }
    }
}
