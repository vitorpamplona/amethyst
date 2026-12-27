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
import com.vitorpamplona.amethyst.cli.stores.ConcordStore
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordAdmins
import com.vitorpamplona.amethyst.commons.actions.ConcordModeration
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy concord admin add|remove COMMUNITY USER` — the app's "Make admin" ([ConcordAdmins]): the
 * community's one Admin Role, every management permission, added to or taken from what the member
 * already holds. Owner only.
 */
object ConcordAdminCommands {
    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "concord admin",
            tail,
            "concord admin <add|remove> COMMUNITY USER",
            routes =
                mapOf(
                    "add" to { rest -> change(dataDir, rest, add = true) },
                    "remove" to { rest -> change(dataDir, rest, add = false) },
                ),
        )

    private suspend fun change(
        dataDir: DataDir,
        rest: Array<String>,
        add: Boolean,
    ): Int {
        val args = Args(rest)
        val handle = args.positional(0, "community")
        val userRef = args.positional(1, "user")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)
        val store = ConcordStore(dataDir.concordFile)
        val sc = store.find(handle) ?: return ConcordCommands.notFound(handle)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val member = ctx.requireUserHex(userRef).lowercase()
            val loaded = ConcordPrivateChannelCommands.loadCurrentKeys(ctx, store, sc, dataDir)
            val cp = loaded.keys
            ConcordModCommands.writeGuard(cp)?.let { return it }
            val state = loaded.state()
            val authority = state.authority
            if (authority.isOwner(member)) return Output.error("forbidden", "the owner already holds every permission (CORD-04 §3)")
            // Admin sits right under the owner, and a Grant takes a rank strictly above the Role.
            if (!authority.isOwner(ctx.signer.pubKey)) return Output.error("forbidden", "only the owner outranks the Admin role, so only they can give or take it (CORD-04 §3)")
            val held = ConcordAdmins.isAdmin(state, member)
            if (held == add) {
                Output.emit(mapOf("member" to member, "admin" to held, "changed" to false))
                return 0
            }
            val communityId = sc.communityId.hexToByteArray()
            val relays = ConcordCommands.relaysFor(ctx, sc)
            // Taking a Role away reduces the member's authority: their Tenure goes first (CORD-04 §9).
            val editions = if (add) loaded.editions else ConcordModCommands.publishTenure(ctx, cp, sc, member, loaded.editions, relays)
            val wraps =
                if (add) {
                    val root =
                        loaded.community.controlRoot
                            .ifBlank { null }
                            ?.hexToByteArray()
                    ConcordAdmins.promote(ctx.signer, cp, communityId, member, state, editions, TimeUtils.now(), sc.owner, root, sc.rootEpoch)
                } else {
                    listOf(ConcordModeration.grant(ctx.signer, cp, communityId, member, ConcordAdmins.rolesWithoutAdmin(state, member).toList(), editions, TimeUtils.now(), owner = sc.owner))
                }
            var ackFields: Map<String, Any?> = emptyMap()
            for (wrap in wraps) {
                val ack = ctx.publish(wrap, relays)
                RawEventSupport.publishGuard(ack, wrap.id)?.let { return it }
                ackFields = RawEventSupport.ackFields(ack)
            }
            val after = editions + ConcordActions.controlEditions(wraps, cp)
            val access = ConcordPrivateChannelCommands.reconcileAccess(ctx, store, loaded.community, state, after)
            val folded = ConcordModCommands.fold(loaded.community, after)
            Output.emit(
                mapOf("member" to member, "admin" to ConcordAdmins.isAdmin(folded, member), "changed" to true, "roles" to folded.authority.rolesOf(member).toList(), "event_id" to wraps.last().id) + access + ackFields,
            )
            return 0
        }
    }
}
