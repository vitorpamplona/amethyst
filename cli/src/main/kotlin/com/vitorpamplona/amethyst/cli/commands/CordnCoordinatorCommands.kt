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
import com.vitorpamplona.amethyst.cli.CordnArgException
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnKeyPackages
import com.vitorpamplona.cordn.spec00Coordinator.CordnCoordinatorDiscovery

/**
 * `amy cordn coordinator …` and `amy cordn keypackage …`.
 *
 * ## Why a coordinator has to be remembered at all
 *
 * A coordinator has no address beyond its pubkey (`spec/00.md` §8.5), so
 * "which relays reach it" is knowledge the client holds and nothing on the
 * network can supply. Losing it does not degrade to a slow lookup — it
 * degrades to a coordinator you cannot reach and groups you cannot open.
 * That is why `coordinator add` exists as its own verb and why the list is
 * encrypted at rest alongside the group state.
 *
 * ## Why publishing a KeyPackage is a separate, explicit verb
 *
 * It is the one attributable thing a client does before anyone has invited it
 * anywhere (§8.4): a signed, re-servable record that this npub uses cordn on
 * this coordinator. Doing it implicitly — at `coordinator add`, say — would
 * make being told about a coordinator indistinguishable from announcing
 * yourself to it.
 */
internal object CordnCoordinatorCommands {
    suspend fun coordinator(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn coordinator",
            tail,
            "cordn coordinator <add|list|info|discover|relabel|forget|purge>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "add" to { rest -> add(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "info" to { rest -> info(dataDir, rest) },
                    "discover" to { rest -> discover(dataDir, rest) },
                    "relabel" to { rest -> relabel(dataDir, rest) },
                    "forget" to { rest -> forget(dataDir, rest) },
                    "purge" to { rest -> purge(dataDir, rest) },
                ),
        )

    private suspend fun add(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val pubKey = args.flag("coordinator") ?: return Output.error("bad_args", "cordn coordinator add needs --coordinator")
        val label = args.flag("label")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            try {
                val relays = ctx.cordn.relayFlag(args)
                if (relays.isEmpty()) return@use Output.error("bad_args", "cordn coordinator add needs --relay URL[,URL…]")

                val config = CoordinatorConfig(pubKey = ctx.cordn.coordinatorKey(pubKey), relays = relays, label = label)
                ctx.cordn.remember(config)

                Output.emit(
                    mapOf(
                        "coordinator" to config.pubKey,
                        "relays" to config.relays.map { it.url },
                        "label" to config.label,
                        "known" to ctx.cordn.coordinators().size,
                        // Said here because this is where a person decides. The
                        // list is local knowledge; nothing has been told to the
                        // coordinator by adding it.
                        "announced" to false,
                    ),
                )
                0
            } catch (e: IllegalArgumentException) {
                Output.error("bad_args", e.message ?: "bad coordinator")
            }
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            Output.emit(
                mapOf(
                    "coordinators" to
                        ctx.cordn.coordinators().map {
                            mapOf(
                                "coordinator" to it.pubKey,
                                "relays" to it.relays.map { relay -> relay.url },
                                "label" to it.label,
                                "origin" to it.origin.name,
                            )
                        },
                ),
            )
            0
        }
    }

    /**
     * `cordn coordinator info` — the MCP `initialize` handshake.
     *
     * Every field it returns is a claim signed with nothing but the key that
     * was already signing the response (§8.5). Reported with the pubkey beside
     * it so the two are never confused: the pubkey is the identity, the name is
     * what the operator typed.
     */
    private suspend fun info(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val info = scope.session.serverInfo()
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "reachable" to (info != null),
                    "name" to info?.name,
                    "version" to info?.version,
                    "protocol_version" to info?.protocolVersion,
                    "capabilities" to info?.capabilities?.keys?.sorted(),
                    // `tools/list` names `msg_post_live`: cordn's draft live signals (online, typing).
                    "live_signals" to (info != null && scope.manager.liveSignalsSupported()),
                    // The one field worth branching on, and the reason the rest
                    // are not: a coordinator answering a protocol this client
                    // does not implement is one whose later answers may not
                    // mean what they appear to.
                    "claims_are_unverified" to true,
                    // What went wrong when it was not reachable, in the client's words.
                    "last_failure" to scope.session.health.state.value.lastFailure,
                ),
            )
            if (info == null) 1 else 0
        }
    }

    /**
     * `cordn coordinator discover [--relay URL[,URL…]] [--limit N]` — coordinators announcing
     * themselves (CEP-6), newest first.
     *
     * Reads relays and touches no coordinator, so nothing found learns this account exists. With
     * no `--relay` it asks this account's outbox relays, as the app does.
     */
    private suspend fun discover(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val limit = args.intFlag("limit", CordnCoordinatorDiscovery.DEFAULT_LIMIT)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(0)
        if (limit < 1) return Output.error("bad_args", "--limit must be at least 1")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays =
                try {
                    ctx.cordn.relayFlag(args).toSet()
                } catch (e: CordnArgException) {
                    return@use Output.error("bad_args", e.message)
                }.ifEmpty { ctx.outboxRelays() }
            if (relays.isEmpty()) return@use Output.error("no_relays", "no relay to ask: pass --relay URL[,URL…]")

            val found = CordnCoordinatorDiscovery(ctx.client).discover(relays, limit)
            val known = ctx.cordn.coordinators().mapTo(mutableSetOf()) { it.pubKey }
            Output.emit(
                mapOf(
                    "coordinators" to
                        found.coordinators.map {
                            mapOf(
                                "coordinator" to it.pubKey,
                                "relays" to it.relays.map { relay -> relay.url },
                                "name" to it.surface.name,
                                "about" to it.surface.about,
                                "website" to it.surface.website,
                                "tools" to it.tools.sorted(),
                                "announced_at" to it.announcedAt,
                                "known" to (it.pubKey in known),
                            )
                        },
                    "asked" to relays.map { it.url },
                    // An empty list means nobody announces only when this is empty too.
                    "unreachable" to found.unreachable.map { it.url },
                    // Anyone can publish any name: only the pubkey is proven.
                    "claims_are_unverified" to true,
                ),
            )
            if (found.coordinators.isEmpty() && found.unreachable.containsAll(relays)) 1 else 0
        }
    }

    /** `cordn coordinator relabel --coordinator PK [--label L]` — what you call it; no label clears it. */
    private suspend fun relabel(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val raw = args.requireFlag("coordinator")
        val label = args.flag("label")?.trim()?.ifEmpty { null }
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            val pubKey = ctx.cordn.coordinatorKey(raw)
            val config =
                ctx.cordn.coordinators().firstOrNull { it.pubKey == pubKey }
                    ?: return@use Output.error("not_found", "coordinator $pubKey is not known here")
            ctx.cordn.remember(config.copy(label = label))
            Output.emit(mapOf("coordinator" to pubKey, "label" to label, "changed" to (config.label != label)))
            0
        }
    }

    private suspend fun forget(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val raw = args.flag("coordinator") ?: return Output.error("bad_args", "cordn coordinator forget needs --coordinator")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        return Context.open(dataDir).use { ctx ->
            val pubKey = ctx.cordn.coordinatorKey(raw)
            val forgotten = ctx.cordn.forget(pubKey)
            Output.emit(
                mapOf(
                    "coordinator" to pubKey,
                    "forgotten" to forgotten,
                    // Forgetting is local. The coordinator still holds every
                    // message of every group it served, and still holds any
                    // KeyPackage published to it — `keypackage withdraw` is
                    // the verb for that, and it is a different act.
                    "state_on_disk_kept" to true,
                ),
            )
            if (forgotten) 0 else 1
        }
    }

    /**
     * `cordn coordinator purge --coordinator PK --yes` — forgets it and deletes what is stored here.
     *
     * The groups, their messages and the KeyPackage private halves: those groups can only be
     * entered again by a new invitation. The coordinator is not told and keeps what it has.
     */
    private suspend fun purge(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val raw = args.requireFlag("coordinator")
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)

        if (!yes) return Output.error("confirm", "this deletes every group and message stored for $raw, and only a new invitation brings a group back; re-run with --yes")

        return Context.open(dataDir).use { ctx ->
            val pubKey = ctx.cordn.coordinatorKey(raw)
            val hadState = ctx.cordn.hasStateFor(pubKey)
            val forgotten = ctx.cordn.purge(pubKey)
            Output.emit(
                mapOf(
                    "coordinator" to pubKey,
                    "forgotten" to forgotten,
                    "deleted" to (hadState && !ctx.cordn.hasStateFor(pubKey)),
                    "state_on_disk_kept" to ctx.cordn.hasStateFor(pubKey),
                ),
            )
            if (forgotten || hadState) 0 else 1
        }
    }

    suspend fun keyPackage(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn keypackage",
            tail,
            "cordn keypackage <publish|list|check|maintain|withdraw>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "publish" to { rest -> publish(dataDir, rest) },
                    "list" to { rest -> keyPackageList(dataDir, rest) },
                    "check" to { rest -> check(dataDir, rest) },
                    "maintain" to { rest -> maintain(dataDir, rest) },
                    "withdraw" to { rest -> withdraw(dataDir, rest) },
                ),
        )

    private suspend fun publish(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val lastResort = "last-resort" in args.booleans
        val count = args.intFlag("count", 1)
        args.rejectUnknown("coordinator", "relay", "last-resort")
        args.rejectExtraPositionals(0)

        if (count < 1) return Output.error("bad_args", "--count must be at least 1")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val published = (1..count).map { scope.keyPackages.publishNew(lastResort = lastResort) }
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "published" to
                        published.map {
                            mapOf("kp_ref" to it.keyPackageRef, "last_resort" to it.lastResort, "at" to it.at)
                        },
                    // Worth printing every time, not once in a doc: this is the
                    // call that tells the coordinator this npub exists here.
                    "attributable" to true,
                ),
            )
            0
        }
    }

    private suspend fun keyPackageList(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val onCoordinator = scope.keyPackages.inventory()
            val held = scope.keyPackages.published.value

            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "on_coordinator" to
                        onCoordinator.map {
                            mapOf(
                                "kp_ref" to it.keyPackageRef,
                                "last_resort" to it.lastResort,
                                "at" to it.at,
                                // A package the coordinator will serve but we
                                // have no private half for cannot open the
                                // Welcome it produces. It belongs to another
                                // device of this account, or to a wiped one.
                                "openable_here" to it.openableHere,
                            )
                        },
                    "held_locally" to held.size,
                ),
            )
            0
        }
    }

    /**
     * `cordn keypackage check --pubkey PK[,PK…]` — who can be invited here, spending nothing.
     *
     * `invite` takes one of the person's single-use KeyPackages, so it is not a way to ask.
     */
    private suspend fun check(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val raw = CordnMessageCommands.commaList(args.requireFlag("pubkey"))
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)
        if (raw.isEmpty()) return Output.error("bad_args", "cordn keypackage check needs --pubkey PK[,PK…]")

        return CordnRun.withSession(dataDir, args) { ctx, scope ->
            val people = raw.map { ctx.requireUserHex(it) }.distinct()
            // A call that fails ends the run: unanswered is not "cannot be invited".
            val identities = scope.keyPackages.refresh().identities
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "people" to people.map { mapOf("pubkey" to it, "can_be_invited" to (it in identities)) },
                ),
            )
            if (people.all { it in identities }) 0 else 1
        }
    }

    /**
     * `cordn keypackage maintain [--count N]` — tops the single-use pool up to N and makes sure
     * there is a last-resort one, as the app does for a coordinator it published to before.
     */
    private suspend fun maintain(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val count = args.intFlag("count", CordnKeyPackages.DEFAULT_POOL)
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)
        if (count < 0) return Output.error("bad_args", "--count cannot be negative")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val published = scope.keyPackages.topUp(count)
            val lastResort = scope.keyPackages.ensureLastResort()
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "published" to published,
                    "last_resort" to lastResort,
                    "on_coordinator" to scope.keyPackages.inventory().size,
                    "attributable" to true,
                ),
            )
            0
        }
    }

    /**
     * `cordn keypackage withdraw --kp-ref REF[,REF…] | --orphans | --all`
     *
     * `--all` is every one of ours the coordinator lists, another device's too, plus any only held
     * here. `--orphans` is the ones this home cannot open: anyone invited with one gets a Welcome
     * nobody reads, unless another device of this account holds it.
     */
    private suspend fun withdraw(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val refs =
            args
                .flag("kp-ref")
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
        val all = args.bool("all")
        val orphans = args.bool("orphans")
        args.rejectUnknown("coordinator", "relay")
        args.rejectExtraPositionals(0)
        if (listOf(refs != null, all, orphans).count { it } != 1) {
            return Output.error("bad_args", "cordn keypackage withdraw needs one of --kp-ref REF[,REF…], --orphans and --all")
        }

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val target =
                when {
                    refs != null -> {
                        refs
                    }

                    orphans -> {
                        scope.keyPackages
                            .inventory()
                            .filterNot { it.openableHere }
                            .map { it.keyPackageRef }
                    }

                    else -> {
                        (scope.keyPackages.inventory().map { it.keyPackageRef } + scope.keyPackages.published.value).distinct()
                    }
                }

            val removed = if (target.isEmpty()) emptyList() else scope.keyPackages.withdraw(target)
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "requested" to target,
                    "removed" to removed,
                    // Withdrawing removes the package, not the record that it
                    // was once published: §8.4's exposure is a past event and
                    // no call undoes it.
                    "exposure_is_not_undone" to true,
                ),
            )
            0
        }
    }
}
