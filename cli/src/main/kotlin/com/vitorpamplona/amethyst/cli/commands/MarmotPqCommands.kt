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
import com.vitorpamplona.amethyst.commons.marmot.pq.PqFingerprint
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqIdentity
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedUnavailableException
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyPins
import com.vitorpamplona.marmot.client.MarmotIngestResult
import com.vitorpamplona.marmot.client.MarmotPushCoordinator
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * `amy marmot pq-key` and `amy marmot group pq-status|require-pq`: the account's post-quantum
 * identity (`app-components/account-identity-proof-v3.md`, component `0x8011`) and the pins this
 * device keeps of its peers' post-quantum keys.
 */
object MarmotPqCommands {
    val USAGE: String =
        """
        |amy marmot pq-key — the account's post-quantum (ML-DSA-44) identity and peer key pins
        |
        |  marmot pq-key show [--full]                this account's key: status, fingerprint
        |                                              (--full adds the 1,312-byte public key)
        |  marmot pq-key pins                         every pinned peer key and open alert
        |  marmot pq-key alerts [GID]                 open key-change / downgrade alerts
        |  marmot pq-key confirm NPUB (HASH|--clear)  trust NPUB's new key HASH (or clear the pin);
        |                                              held Welcomes are joined again
        |  marmot pq-key dismiss NPUB [--group GID]   drop NPUB's alerts, keep the pin
        |  marmot pq-key refresh                      replace KeyPackages and leaves that do not
        |                                              carry the current key (the app does this on
        |                                              its own; amy runs it when asked)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "pq-key",
            tail,
            "pq-key <show|pins|alerts|confirm|dismiss|refresh> …",
            mapOf(
                "show" to { rest -> show(dataDir, rest) },
                "pins" to { rest -> pins(dataDir, rest) },
                "alerts" to { rest -> alerts(dataDir, rest) },
                "confirm" to { rest -> confirm(dataDir, rest) },
                "dismiss" to { rest -> dismiss(dataDir, rest) },
                "refresh" to { rest -> refresh(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** The fingerprint as the app shows it: the 64 hex digits of SHA-256(pq_pubkey), in groups of four. */
    fun fingerprint(hash: HexKey): String = PqFingerprint.full(hash, groupsPerLine = 16)

    private suspend fun refresh(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val identity = ctx.marmot.pqIdentity ?: return Output.error("no_pq_identity", "this account has no post-quantum identity (read-only, or AMY_MARMOT_PQ=off)")
            try {
                identity.keyPair()
            } catch (e: AccountPqSeedUnavailableException) {
                return Output.error("pq_store_unavailable", e.message, mapOf("status" to "unavailable"))
            }
            // Catch up before committing, as every other verb does: a leaf refresh staged on an epoch
            // the group has moved past forks it, and a member that went further on its own branch
            // can drop this one as outside its rollback horizon.
            ctx.syncIncoming()
            val replaced = ctx.replaceStaleKeyPackages()
            // The first pass commits a leaf that carries a lost key at once and schedules the others
            // inside their random window; the second commits those now.
            val refreshed = ctx.marmot.refreshStaleLeaves() + ctx.marmot.refreshStaleLeaves(now = Long.MAX_VALUE / 2)
            Output.emit(
                mapOf(
                    "pq_pubkey_hash" to (identity.status.value as? AccountPqIdentity.Status.Active)?.pqPubKeyHash,
                    "key_packages_replaced" to replaced.published,
                    // Not published: the device group has not taken their announcement yet.
                    "key_packages_held" to replaced.held,
                    "leaves_refreshed" to refreshed,
                ),
            )
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val full = args.bool("full")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val identity = ctx.marmot.pqIdentity ?: return Output.error("no_pq_identity", "this account has no post-quantum identity (read-only, or AMY_MARMOT_PQ=off)")
            try {
                identity.keyPair()
            } catch (e: AccountPqSeedUnavailableException) {
                return Output.error("pq_store_unavailable", e.message, mapOf("status" to "unavailable"))
            }
            val status = identity.status.value as AccountPqIdentity.Status.Active
            // In a post-quantum device group: the linker whose leaf proves this same key (it was shared
            // with this device, kind 478), and until when a new device waits for it.
            val seed = ctx.marmot.deviceGroups?.let { runCatchingCancellable { it.accountPqSeedStatus(TimeUtils.now()) }.getOrNull() }
            Output.emit(
                mapOf(
                    "status" to "active",
                    "pq_pubkey_hash" to status.pqPubKeyHash,
                    "fingerprint" to fingerprint(status.pqPubKeyHash),
                    "generated_now" to status.generatedNow,
                    "scheme" to "ML-DSA-44",
                    "pq_pubkey" to if (full) status.publicKey.toHexKey() else null,
                    "shared_by" to seed?.takeIf { it.sharedByLinker }?.linker,
                    "hold_until" to seed?.holdUntil,
                ).filterValues { it != null },
            )
            return 0
        }
    }

    private fun alertJson(alert: PeerPqKeyPins.Alert): Map<String, Any?> =
        mapOf(
            "pubkey" to alert.account,
            "npub" to alert.account.hexToByteArray().toNpub(),
            "kind" to alert.kind.name.lowercase(),
            "source" to alert.source.name.lowercase(),
            "group_id" to alert.groupId,
            "pinned_hash" to alert.pinnedHash,
            "observed_hash" to alert.observedHash,
            "raised_at" to alert.raisedAt,
        )

    private suspend fun pins(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ctx.syncIncoming()
            val pins = ctx.marmot.peerPqKeyPins ?: return Output.error("unsupported", "post-quantum key pinning is off")
            Output.emit(
                mapOf(
                    "pins" to
                        pins.pins.value.values.sortedBy { it.pinnedAt }.map {
                            mapOf(
                                "pubkey" to it.account,
                                "npub" to it.account.hexToByteArray().toNpub(),
                                "pq_pubkey_hash" to it.pqPubKeyHash,
                                "fingerprint" to fingerprint(it.pqPubKeyHash),
                                // Every key pinned for the account (one per device at first contact, and each confirmed).
                                "pq_pubkey_hashes" to it.pqPubKeyHashes.sorted(),
                                "pinned_at" to it.pinnedAt,
                                "confirmed" to it.confirmed,
                            )
                        },
                    "alerts" to pins.alerts.value.map { alertJson(it) },
                    "held_welcomes" to ctx.marmot.heldWelcomeGroups().toList(),
                ),
            )
            return 0
        }
    }

    private suspend fun alerts(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positionalOrNull(0)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            ctx.syncIncoming()
            val pins = ctx.marmot.peerPqKeyPins ?: return Output.error("unsupported", "post-quantum key pinning is off")
            val gid = raw?.let { ctx.resolveGroupId(it) }
            val list = pins.alerts.value.filter { gid == null || it.groupId == gid }
            Output.emit(mapOf("alerts" to list.map { alertJson(it) }, "held_welcomes" to ctx.marmot.heldWelcomeGroups().toList()))
            return 0
        }
    }

    private suspend fun confirm(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val who = args.positional(0, "npub")
        val clear = args.bool("clear")
        val hash = if (clear) null else args.positional(1, "hash").lowercase()
        args.rejectUnknown()
        if (hash != null && (hash.length != 64 || !hash.all { it in '0'..'9' || it in 'a'..'f' })) {
            return Output.error("bad_args", "HASH is the 64-hex SHA-256 of the new post-quantum key (see `pq-key alerts`)")
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val account = ctx.requireUserHex(who)
            if (account == ctx.signer.pubKey) return Output.error("bad_args", "the own account is never pinned")
            // Held Welcomes of this run are retried by the manager; a Welcome held by an earlier run
            // is still on the relays, so a sync after the confirmation joins it.
            val retried = ctx.marmot.confirmPeerPqKey(account, hash)
            ctx.syncIncoming()
            val joined = retried.filterValues { it is MarmotIngestResult.JoinedGroup }.keys
            Output.emit(
                mapOf(
                    "pubkey" to account,
                    "pq_pubkey_hash" to hash,
                    "pinned" to (hash != null),
                    "joined" to joined.toList(),
                    "still_held" to ctx.marmot.heldWelcomeGroups().toList(),
                    "groups" to ctx.marmot.activeGroupIds().toList(),
                ),
            )
            return 0
        }
    }

    private suspend fun dismiss(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val who = args.positional(0, "npub")
        val rawGid = args.flag("group")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pins = ctx.marmot.peerPqKeyPins ?: return Output.error("unsupported", "post-quantum key pinning is off")
            val account = ctx.requireUserHex(who)
            val gid = rawGid?.let { ctx.resolveGroupId(it) }
            val matching = pins.alerts.value.filter { it.account == account && (gid == null || it.groupId == gid) }
            matching.forEach { pins.dismiss(it) }
            Output.emit(mapOf("pubkey" to account, "dismissed" to matching.size))
            return 0
        }
    }

    /** `marmot group pq-status GID`: what the group requires and each member's post-quantum key. */
    suspend fun groupStatus(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "gid")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(raw)
            ctx.syncIncoming()
            val status = ctx.marmot.pqGroupStatus(gid) ?: return Output.error("not_member", "not a member of group $gid")
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "requires_0x8009" to status.required.v2,
                    "requires_0x8011" to status.required.v3,
                    "push_v1_allowed" to !status.required.v3,
                    "members" to
                        status.members.map { m ->
                            mapOf(
                                "pubkey" to m.account,
                                "leaf_index" to m.leafIndex,
                                "pq_pubkey_hash" to m.pqPubKeyHash,
                                "pinned_hash" to m.pin?.pqPubKeyHash,
                                "pinned_hashes" to m.pin?.pqPubKeyHashes?.sorted(),
                                "matches_pin" to m.matchesPin,
                                "alerts" to m.alerts.map { it.kind.name.lowercase() },
                            )
                        },
                    "activation_blockers" to status.activationBlockers,
                    "activation_blocker" to ctx.marmot.pqActivationBlocker(gid),
                    "is_admin" to status.isAdmin,
                ),
            )
            return 0
        }
    }

    /**
     * `marmot group require-pq GID [--drop-v2] [--force]`: an admin makes the group require `0x8011`.
     * Requiring it stops push v1 in the group (`account-identity-proof-v3.md`, "Push-notification
     * readiness note"), so it is refused while this device holds active push v1 records for the
     * group, unless `--force`.
     */
    suspend fun requirePq(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val raw = args.positional(0, "gid")
        val dropV2 = args.bool("drop-v2")
        val force = args.bool("force")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(raw)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val required = ctx.marmot.pqGroupStatus(gid)?.required
            if (!(required?.v3 == true && dropV2)) {
                ctx.marmot.pqActivationBlocker(gid)?.let {
                    return Output.error("pq_activation_blocked", it, mapOf("blockers" to ctx.marmot.pqGroupStatus(gid)?.activationBlockers))
                }
            }
            val pushV1 = MarmotPushCoordinator(ctx.marmot).activeRecords(gid).size
            if (pushV1 > 0 && !force && required?.v3 != true) {
                return Output.error(
                    "push_v1_in_use",
                    "$pushV1 member device(s) rely on push v1 here, which requiring 0x8011 turns off; pass --force to go ahead",
                    mapOf("push_v1_records" to pushV1),
                )
            }
            val commit =
                try {
                    ctx.marmot.requirePostQuantumIdentity(gid, dropV2)
                } catch (e: AccountPqSeedUnavailableException) {
                    return Output.error("pq_store_unavailable", e.message)
                }
            val after = ctx.marmot.pqGroupStatus(gid)?.required
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "requires_0x8009" to after?.v2,
                    "requires_0x8011" to after?.v3,
                    "epoch" to ctx.marmot.groupEpoch(gid),
                    "commit_event_id" to commit.signedEvent.id,
                ),
            )
            return 0
        }
    }
}
