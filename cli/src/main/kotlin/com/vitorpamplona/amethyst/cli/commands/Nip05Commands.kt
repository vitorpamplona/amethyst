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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlin.coroutines.cancellation.CancellationException

/** `amy nip05 resolve|verify` — look a `name@domain` up, or check the one a profile claims. No account needed. */
object Nip05Commands {
    val USAGE: String =
        """
        |amy nip05 — NIP-05 addresses (read-only; no account needed)
        |
        |  nip05 resolve NAME@DOMAIN     the pubkey and relays the domain lists for the name
        |  nip05 verify [USER]           does USER's profile address point back at USER? (the check mark
        |         [--timeout SECS]       in the app). status: verified | mismatch | unreachable | none
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "nip05",
            tail,
            "nip05 <resolve|verify>",
            mapOf(
                "resolve" to { rest -> resolve(dataDir, rest) },
                "verify" to { rest -> verify(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun resolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val typed = args.positional(0, "address")
        val address = Nip05Id.parse(typed) ?: return Output.error("bad_args", "not a NIP-05 address: $typed")
        return Context.openOrAnonymous(dataDir).use { ctx ->
            val info =
                try {
                    ctx.nip05Client.get(address)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@use Output.error("unreachable", "${address.domain}: ${e.message}")
                } ?: return@use Output.error("not_found", "${address.domain} lists no ${address.name}")
            Output.emit(
                mapOf(
                    "nip05" to address.toValue(),
                    "pubkey" to info.pubkey,
                    "npub" to NPub.create(info.pubkey),
                    "relays" to info.relays,
                ),
            )
            0
        }
    }

    private suspend fun verify(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val user = args.positionalOrNull(0)
            if (user == null && ctx.anonymous) return@use Output.error("bad_args", "nip05 verify USER (there is no account to default to)")
            val pubKey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val profile = ProfileCommands.refreshProfile(ctx, pubKey, timeoutMs).metadata
            val claimed =
                profile
                    ?.contactMetaData()
                    ?.nip05
                    ?.trim()
                    ?.ifBlank { null }
            Output.emit(mapOf("pubkey" to pubKey, "npub" to NPub.create(pubKey), "found" to (profile != null), "nip05" to claimed) + check(ctx.nip05Client, claimed, pubKey))
            0
        }
    }

    /** Whether [claimed], from [pubKey]'s profile, is an address whose domain names [pubKey]. */
    suspend fun check(
        client: INip05Client,
        claimed: String?,
        pubKey: String,
    ): Map<String, Any?> {
        if (claimed == null) return mapOf("nip05_verified" to null, "nip05_status" to "none")
        val address = Nip05Id.parse(claimed) ?: return mapOf("nip05_verified" to false, "nip05_status" to "mismatch", "nip05_detail" to "not a NIP-05 address")
        return try {
            val verified = client.verify(address, pubKey)
            mapOf("nip05_verified" to verified, "nip05_status" to if (verified) "verified" else "mismatch")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The domain didn't answer, which says nothing about the claim.
            mapOf("nip05_verified" to null, "nip05_status" to "unreachable", "nip05_detail" to e.message)
        }
    }
}
