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

import com.vitorpamplona.amethyst.cli.AmyPlatformFactories
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzHeldAttestations
import com.vitorpamplona.amethyst.commons.model.buzz.ParsedAttestation
import com.vitorpamplona.amethyst.commons.model.preferences.BuzzAttestationStore
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.AttestationConditions
import com.vitorpamplona.quartz.buzz.oaOwnerAttestation.OwnerAttestation
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy buzz attest …` — both sides of an owner attestation (NIP-OA). The owner issues the `auth` tag
 * to an agent; the agent holds it, and every sign-in it makes to a workspace carries it, so the
 * relay lets it in while its owner is a member.
 */
object BuzzAttestCommands {
    private val USAGE =
        """
        |amy buzz attest AGENT [--kind K] [--after UNIX] [--before UNIX]  issue one (offline; prints the auth tag)
        |amy buzz attest hold TAG_JSON               keep the one my owner gave me: '["auth",OWNER,CONDITIONS,SIG]'
        |amy buzz attest show                        the one I hold, and whether it is valid now
        |amy buzz attest clear --yes                 drop it
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val rest = if (tail.isEmpty()) tail else tail.copyOfRange(1, tail.size)
        return when (tail.firstOrNull()) {
            "hold" -> hold(dataDir, rest)
            "show" -> show(dataDir, rest)
            "clear" -> clear(dataDir, rest)
            else -> issue(dataDir, tail)
        }
    }

    /**
     * `buzz attest AGENT [--kind K] [--after T] [--before T]` → signs a NIP-OA
     * [OwnerAttestation] authorizing AGENT and prints the `auth` tag. Offline (the
     * signature covers a hashed commitment, not an event) and needs a local private key.
     */
    private suspend fun issue(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val agentInput = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val agentHex =
            decodePublicKeyAsHexOrNull(agentInput.trim())?.takeIf { it.isValid() }
                ?: return Output.error("bad_args", "invalid agent public key (npub or 64-char hex): $agentInput")
        val kind = args.flag("kind")?.let { it.toIntOrNull() ?: return Output.error("bad_args", "kind must be an integer") }
        val after = args.flag("after")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "after must be a unix time") }
        val before = args.flag("before")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "before must be a unix time") }
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            val keyPair = ctx.identity.keyPair()
            if (keyPair.privKey == null) return Output.error("no_private_key", "attestation signing needs a local private key")
            val conditions = AttestationConditions(kind = kind, createdAtBefore = before, createdAtAfter = after)
            val attestation =
                try {
                    OwnerAttestation.sign(agentHex, conditions, keyPair)
                } catch (e: IllegalArgumentException) {
                    return Output.error("bad_args", e.message ?: "could not sign the attestation")
                }
            Output.emit(
                mapOf(
                    "agent" to agentHex,
                    "owner" to attestation.ownerPubKey,
                    "conditions" to attestation.conditions.ifEmpty { null },
                    "sig" to attestation.sig,
                    "auth_tag" to attestation.toTag().toList(),
                ),
            )
            return 0
        }
    }

    private suspend fun hold(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val tag = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            val me = ctx.identity.pubKeyHex
            val attestation =
                when (val parsed = BuzzHeldAttestations.parse(tag, me)) {
                    is ParsedAttestation.Valid -> parsed.attestation
                    ParsedAttestation.NotJson -> return Output.error("bad_args", "not a JSON array of strings: pass the auth_tag `buzz attest AGENT` printed, in quotes")
                    ParsedAttestation.NotAuthTag -> return Output.error("bad_args", "not an auth tag: expected [\"auth\", OWNER, CONDITIONS, SIG]")
                    ParsedAttestation.NotForThisKey -> return Output.error("not_for_this_account", "the owner's signature does not authorize this account ($me)")
                }
            BuzzAttestationStore.save(AmyPlatformFactories.sharedSettings(dataDir), me, attestation)
            Output.emit(mapOf("held" to true) + row(attestation))
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectExtraPositionals(0)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            val held = held(ctx)
            Output.emit(mapOf("held" to (held != null)) + held?.let(::row).orEmpty())
            return 0
        }
    }

    private suspend fun clear(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val yes = args.bool("yes")
        args.rejectExtraPositionals(0)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "this drops the attestation; only its owner can issue it again: pass --yes")
        Context.open(dataDir).use { ctx ->
            val before = held(ctx)
            BuzzAttestationStore.save(AmyPlatformFactories.sharedSettings(dataDir), ctx.identity.pubKeyHex, null)
            Output.emit(mapOf("cleared" to (before != null), "owner" to before?.ownerPubKey))
            return 0
        }
    }

    private suspend fun held(ctx: Context): OwnerAttestation? =
        BuzzAttestationStore
            .load(AmyPlatformFactories.sharedSettings(ctx.dataDir), ctx.identity.pubKeyHex)
            ?.takeIf { it.verify(ctx.identity.pubKeyHex) }

    private fun row(attestation: OwnerAttestation): Map<String, Any?> =
        mapOf(
            "owner" to attestation.ownerPubKey,
            "conditions" to attestation.conditions.ifEmpty { null },
            "valid_from" to attestation.validFrom(),
            "valid_until" to attestation.validUntil(),
            "valid_now" to attestation.isValidAt(TimeUtils.now()),
            "auth_tag" to attestation.toTag().toList(),
        )
}
