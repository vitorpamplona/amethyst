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
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull

/** Who may pair in one run of `amy bunker`, and what the run reports. Nothing here outlives it. */
class BunkerRunOptions(
    val oneTime: Boolean,
    val logRequests: Boolean,
    val qrCode: Boolean,
    val clients: Set<HexKey>,
    private val secrets: Set<String>,
) {
    /** The first flag that only the account's own bunker understands, for `--dev-transport-self` to refuse. */
    val given: String? =
        when {
            oneTime -> "--one-time"
            logRequests -> "--log-requests"
            qrCode -> "--qrcode"
            clients.isNotEmpty() -> "--authorized-keys"
            secrets.isNotEmpty() -> "--authorized-secrets"
            else -> null
        }

    /** Before the listener starts, so its first request already meets these. [level] is `--trust`'s, for the clients named here. */
    fun applyTo(
        state: Nip46SignerState,
        level: AppSignerPolicy? = null,
    ) {
        if (oneTime) state.useOneTimeSecrets()
        state.acceptForRun(secrets, clients, level)
        if (clients.isNotEmpty()) System.err.println("[bunker] ${clients.size} client key(s) allowed for this run without a secret")
        if (secrets.isNotEmpty()) System.err.println("[bunker] ${secrets.size} more secret(s) accepted for this run, each as often as it is used")
    }

    companion object {
        /** Shorter than this, a piece of a key names nobody. */
        const val MIN_KEY_PREFIX = 6
        private val KEY_PREFIX = Regex("[0-9a-f]{$MIN_KEY_PREFIX,63}")

        fun from(args: Args): BunkerRunOptions {
            val oneTime = args.bool("one-time")
            if (oneTime && args.given("secret")) throw BadArgs("--one-time makes a secret for each app: leave --secret out")
            // Never split on commas, and never repeated in an error: each is one secret.
            val secrets = args.flagAll("authorized-secrets").toSet()
            if (secrets.any { it.isBlank() }) throw BadArgs("--authorized-secrets needs a value: an empty secret would let anyone in")
            return BunkerRunOptions(
                oneTime = oneTime,
                logRequests = args.bool("log-requests"),
                qrCode = args.bool("qrcode"),
                clients = args.listFlag("authorized-keys").mapTo(LinkedHashSet(), ::clientKey),
                secrets = secrets,
            )
        }

        /** [clientKey], or the first characters of its hex as the logs show them (`6efe970e…`), for the verbs about paired clients. */
        fun pairedClient(raw: String): String = raw.removeSuffix("…").lowercase().takeIf(KEY_PREFIX::matches) ?: clientKey(raw)

        /** A client's pubkey as hex, from hex, npub or nprofile. An nsec given by mistake is not repeated. */
        fun clientKey(raw: String): HexKey =
            decodePublicKeyAsHexOrNull(raw)?.takeIf { it.length == 64 && !raw.startsWith("nsec") }?.lowercase()
                ?: throw BadArgs("not a client's public key (hex, npub or nprofile)${if (raw.startsWith("npub") || raw.startsWith("nprofile")) ": $raw" else ""}")
    }
}
