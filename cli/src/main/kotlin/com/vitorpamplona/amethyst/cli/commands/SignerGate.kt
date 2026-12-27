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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer.Companion.toSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The request gate `amy bunker` and `amy signer` share, from `--perms` and `--interactive`.
 *
 * Ungated (neither flag) every op is approved: the signer hosts the operator's own key. Gated, an
 * op is allowed if [allowAllSignKinds] covers it or it is in [allowedOps]; otherwise it is denied,
 * unless [interactive] is set, and then the operator is asked on the terminal. Prompts are
 * serialized because both signers answer requests concurrently.
 */
class SignerGate(
    val allowedOps: List<NostrSignerOp>,
    val allowAllSignKinds: Boolean,
    val interactive: Boolean,
    /** False with neither flag: approve everything. */
    val gated: Boolean,
    /** The log prefix, such as `bunker`. */
    private val tag: String,
) {
    private val promptLock = Mutex()

    /** May [who] do [request]? Metadata ops (ping, get_public_key, get_relays) need no grant. */
    suspend fun allows(
        who: String,
        request: BunkerRequest,
    ): Boolean {
        if (!gated) return true
        val op = request.toSignerOp() ?: return true
        val statically = (op is NostrSignerOp.SignKind && allowAllSignKinds) || op in allowedOps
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
            ?.take(160)
            ?.trim()
            ?.ifEmpty { null }
            ?.replace('\n', ' ')

    private suspend fun ask(
        question: String,
        content: String?,
    ): Boolean =
        promptLock.withLock {
            withContext(Dispatchers.IO) {
                System.err.println("[$tag] $question")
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
            perms != null && interactive -> System.err.println("[$tag] gate: auto-allow [$perms], prompt for the rest")
            perms != null -> System.err.println("[$tag] gate: allow only [$perms], reject the rest")
            interactive -> System.err.println("[$tag] gate: prompt on the terminal for every op")
            else -> System.err.println("[$tag] gate: auto-approve every request")
        }
    }

    companion object {
        /** Builds the gate from `--perms` / `--interactive`. */
        fun fromArgs(
            args: Args,
            tag: String,
        ): SignerGate {
            val perms = permsOf(args)
            // parsePerms drops a bare `sign_event` (Amethyst grants per kind), so detect it here for "any kind".
            val allowAllSignKinds =
                perms
                    ?.split(',')
                    ?.any { it.trim().lowercase() == "sign_event" || it.trim().lowercase() == "sign" } ?: false
            return SignerGate(
                allowedOps = Nip46PermissionAuthorizer.parsePerms(perms),
                allowAllSignKinds = allowAllSignKinds,
                interactive = args.bool("interactive"),
                gated = perms != null || args.bool("interactive"),
                tag = tag,
            )
        }

        fun permsOf(args: Args): String? = args.flag("perms")?.ifBlank { null }

        /**
         * `--interactive` asks on the terminal, so it needs a real TTY; a piped stdin would make
         * [readlnOrNull] return null and silently deny everything. Fail fast instead.
         */
        fun interactiveTtyError(args: Args): Int? =
            if (args.bool("interactive") && !Stdin.isTerminal()) {
                Output.error("no_tty", "--interactive needs a terminal (stdin/stdout is not a TTY); use --perms for headless gating")
            } else {
                null
            }
    }
}
