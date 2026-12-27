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
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzCommunityGrants
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminAddMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminChangeRoleEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminRemoveMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminSetGrantEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.CommunityGrant
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent

/**
 * `amy buzz community …` — a Buzz community (the whole relay tenant, not one channel): its
 * relay-signed kind:13534 roster with each member's role and grants, and the owner/admin commands
 * that change it (9030 add, 9031 remove, 9032 role, 9034 grant). Each command goes to RELAY alone;
 * the relay validates the sender's standing and answers with its OK, then republishes the roster.
 */
object BuzzCommunityCommands {
    private val USAGE =
        """
        |amy buzz community members RELAY             the roster: each member's role and grants (kind 13534)
        |amy buzz community add RELAY PUBKEY [--role admin|member]  add a member (kind 9030)
        |amy buzz community remove RELAY PUBKEY       remove a member (kind 9031)
        |amy buzz community role RELAY PUBKEY admin|member  change a member's role (kind 9032, owner)
        |amy buzz community grant RELAY PUBKEY GRANT [--revoke]  appoint or revoke a grant, e.g. maintainer (kind 9034)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz community",
            tail,
            USAGE,
            mapOf(
                "members" to { rest -> members(dataDir, rest) },
                "add" to { rest -> add(dataDir, rest) },
                "remove" to { rest -> remove(dataDir, rest) },
                "role" to { rest -> role(dataDir, rest) },
                "grant" to { rest -> grant(dataDir, rest) },
            ),
        )

    private fun pubkeyArg(input: String?): HexKey? = input?.let { decodePublicKeyAsHexOrNull(it.trim())?.takeIf { hex -> hex.isValid() } }

    /**
     * `buzz community members RELAY` — the newest kind:13534 the relay itself signed (its NIP-11
     * `self`), as `members: [{pubkey, role, grants}]`, plus whether the relay advertises grants.
     */
    private suspend fun members(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz community members RELAY [--timeout SECS]"
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let { normalizeGroupRelay(it) } ?: return Output.error("bad_args", usage)
        val timeoutMs = args.intFlag("timeout", 8, min = 0) * 1000L
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val info = ctx.relayInfo(relay)
            val self = info?.self ?: return Output.error("no_relay_key", "the relay's NIP-11 names no `self` key, so its roster can't be told apart")
            val roster =
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = listOf(RelayMembershipListEvent.KIND), authors = listOf(self), limit = 1))), timeoutMs)
                    .map { it.second }
                    .filterIsInstance<RelayMembershipListEvent>()
                    .filter { it.pubKey == self }
                    .maxByOrNull { it.createdAt }
            val standing = roster?.let { BuzzCommunityGrants.standingsOf(it) }.orEmpty()
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "relay_key" to self,
                    "roster_id" to roster?.id,
                    "created_at" to roster?.createdAt,
                    "grants_supported" to (info.supportsExtension(CommunityGrant.NIP11_EXTENSION)),
                    "members" to standing.map { (pubkey, s) -> mapOf("pubkey" to pubkey, "role" to s.role, "grants" to s.grants) },
                ),
            )
            return 0
        }
    }

    private suspend fun add(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = command(dataDir, rest, "buzz community add RELAY PUBKEY [--role admin|member]") { pubkey, args -> RelayAdminAddMemberEvent.build(pubkey, args.flag("role")) }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = command(dataDir, rest, "buzz community remove RELAY PUBKEY") { pubkey, _ -> RelayAdminRemoveMemberEvent.build(pubkey) }

    private suspend fun role(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        command(dataDir, rest, "buzz community role RELAY PUBKEY admin|member") { pubkey, args ->
            val role = args.positionalOrNull(2) ?: throw IllegalArgumentException("buzz community role RELAY PUBKEY admin|member")
            RelayAdminChangeRoleEvent.build(pubkey, role)
        }

    private suspend fun grant(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        command(dataDir, rest, "buzz community grant RELAY PUBKEY GRANT [--revoke]") { pubkey, args ->
            val grant = args.positionalOrNull(2) ?: throw IllegalArgumentException("buzz community grant RELAY PUBKEY GRANT [--revoke]")
            RelayAdminSetGrantEvent.build(pubkey, grant, enabled = !args.bool("revoke"))
        }

    /** Parse RELAY + PUBKEY, build the command, sign, publish to RELAY alone and print the relay's answer. */
    private suspend fun command(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        build: (HexKey, Args) -> EventTemplate<out Event>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let { normalizeGroupRelay(it) } ?: return Output.error("bad_args", usage)
        val pubkey = pubkeyArg(args.positionalOrNull(1)) ?: return Output.error("bad_args", usage)
        val template =
            try {
                build(pubkey, args)
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: usage)
            }
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(template)
            return BuzzMessageCommands.publishOne(ctx, relay, signed, mapOf("member" to pubkey))
        }
    }
}
