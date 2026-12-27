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
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzAgentRoleGrants
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRole
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrantEvent
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrants
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull

/**
 * `amy buzz agent grant|retire|grants` — Buzz agent role grants (kind 30181, NIP-OA §Delegation).
 * The signed-in account is the agent's recorded owner: `grant` delegates the agent's `admin` role
 * (the group's members may add the `owner_only` agent to channels and remove it) or `use` role to
 * one group on RELAY, `retire` revokes it (the only way to), and `grants` reads the current grant
 * at each address. Relays take new active grants only while their operator turns
 * `BUZZ_AGENT_BINDINGS` on, and always take retirements.
 */
object BuzzAgentGrantCommands {
    const val USAGE =
        """amy buzz agent grant RELAY AGENT GROUP [--role admin|use]  delegate my agent's role to a group (kind 30181)
amy buzz agent retire RELAY AGENT GROUP [--role admin|use] retire that grant
amy buzz agent grants RELAY (--agent P | --group G)     the current grants (with state) on RELAY"""

    private fun pubkeyArg(input: String?): HexKey? = input?.let { decodePublicKeyAsHexOrNull(it.trim())?.takeIf { hex -> hex.isValid() } }

    private fun roleArg(args: Args): AgentRole? = AgentRole.parse(args.flag("role", AgentRole.ADMIN.code)?.lowercase())

    private suspend fun grantsOn(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        timeoutMs: Long = 8_000,
    ): List<AgentRoleGrantEvent> =
        ctx
            .drain(mapOf(relay to listOf(filter)), timeoutMs)
            .map { it.second }
            .filterIsInstance<AgentRoleGrantEvent>()

    suspend fun grant(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = change(dataDir, rest, retire = false)

    suspend fun retire(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = change(dataDir, rest, retire = true)

    private suspend fun change(
        dataDir: DataDir,
        rest: Array<String>,
        retire: Boolean,
    ): Int {
        val usage = if (retire) "buzz agent retire RELAY AGENT GROUP [--role admin|use]" else "buzz agent grant RELAY AGENT GROUP [--role admin|use]"
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let { normalizeGroupRelay(it) } ?: return Output.error("bad_args", usage)
        val agent = pubkeyArg(args.positionalOrNull(1)) ?: return Output.error("bad_args", usage)
        val group = args.positionalOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: return Output.error("bad_args", usage)
        val role = roleArg(args) ?: return Output.error("bad_args", "--role is admin or use")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val owner = ctx.signer.pubKey
            val grants = grantsOn(ctx, relay, BuzzAgentRoleGrants.agentFilter(agent))
            val template =
                if (retire) {
                    BuzzAgentRoleGrants.retireTemplate(grants, owner, agent, role, group)
                        ?: return Output.error("no_active_grant", "no active ${role.code} grant on $agent to $group from this account on ${relay.url}")
                } else {
                    val relayKey = ctx.relayInfo(relay)?.self ?: return Output.error("no_relay_key", "the relay's NIP-11 names no `self` key, which a grant's `a` tag needs")
                    BuzzAgentRoleGrants.grantTemplate(grants, owner, agent, role, relayKey, group)
                }
            val signed = ctx.signer.sign(template)
            return BuzzMessageCommands.publishOne(
                ctx,
                relay,
                signed,
                mapOf(
                    "agent" to agent,
                    "role" to role.code,
                    "group_id" to group,
                    "state" to signed.stateName(),
                    "retires" to signed.retires(),
                    "other_admin_groups" to if (!retire && role == AgentRole.ADMIN) BuzzAgentRoleGrants.otherAdminGroups(grants, owner, agent, group) else null,
                ),
            )
        }
    }

    /** `buzz agent grants RELAY --agent P | --group G` — the current grant at each address, retired ones included. */
    suspend fun grants(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz agent grants RELAY (--agent P | --group G) [--timeout SECS]"
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let { normalizeGroupRelay(it) } ?: return Output.error("bad_args", usage)
        val agent = args.flag("agent")?.let { pubkeyArg(it) ?: return Output.error("bad_args", "invalid --agent public key") }
        val group = args.flag("group")?.trim()?.takeIf { it.isNotEmpty() }
        val timeoutMs = args.intFlag("timeout", 8, min = 0) * 1000L
        args.rejectUnknown()
        if ((agent == null) == (group == null)) return Output.error("bad_args", usage)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filter =
                if (agent != null) {
                    BuzzAgentRoleGrants.agentFilter(agent)
                } else {
                    val relayKey = ctx.relayInfo(relay)?.self ?: return Output.error("no_relay_key", "the relay's NIP-11 names no `self` key")
                    BuzzAgentRoleGrants.groupFilter(relayKey, group!!)
                }
            val current = AgentRoleGrants.current(grantsOn(ctx, relay, filter, timeoutMs)).sortedBy { it.dTag() }
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "grants" to
                        current.map {
                            mapOf(
                                "id" to it.id,
                                "owner" to it.pubKey,
                                "agent" to it.agent(),
                                "role" to it.roleName(),
                                "group_id" to it.groupId(),
                                "relay_key" to it.relayPubKey(),
                                "state" to it.stateName(),
                                "retires" to it.retires(),
                                "created_at" to it.createdAt,
                            )
                        },
                ),
            )
            return 0
        }
    }
}
