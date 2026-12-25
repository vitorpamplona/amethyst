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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.defaults.DefaultDMRelayList
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.PeerPqKeyUnconfirmedException
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageFetcher
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * `group add <group_id> <npub> [<npub> ...]` — fetch each invitee's
 * KeyPackage from the union of (their advertised KeyPackage relays +
 * their NIP-65 outbox + our bootstrap relays) and run the full add-member
 * flow for each one: build commit, publish commit to the group's relays,
 * then wrap + publish the Welcome gift wrap to the invitee's DM inbox
 * (kind:10050) with their NIP-65 read relays as a fallback.
 *
 * Two different users could have completely disjoint relay configurations
 * and still successfully marmot each other — we discover where each
 * invitee is actually listening before routing anything to them.
 */
object GroupAddMemberCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size < 2) return Output.error("bad_args", "group add <group_id> <npub> [<npub> ...]")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            // Accept any identifier the UI would: npub1…, nprofile1…, 64-hex,
            // NIP-05 (name@domain). Resolution fires NIP-05 HTTP fetches in parallel
            // where applicable; bech32/hex stays fully offline.
            val invitees = rest.drop(1).map { ctx.requireUserHex(it) }

            val groupRelays = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            // Computed once: the seed relays we query for any stranger's
            // published relay-routing events. Union of our own configured
            // relays and Amethyst's hard-coded defaults so we stay useful
            // when an invitee shares nothing with us but used Amethyst to
            // bootstrap.
            val seed = ctx.bootstrapRelays()
            val report = mutableListOf<Map<String, Any?>>()

            for (pub in invitees) {
                // Discover where *this* invitee actually reads from. Without
                // this the inviter can only broadcast to their own relays,
                // which silently fails the moment the two users have
                // disjoint relay configs.
                //
                // Cache-first via Context.cachedRelayListsOf — every
                // relay list seen previously is in the local store
                // already.
                val recipient =
                    ctx.cachedRelayListsOf(pub)
                        ?: RecipientRelayFetcher.fetchRelayLists(
                            client = ctx.client,
                            pubKey = pub,
                            seedRelays = seed,
                        )

                // KeyPackage discovery: the invitee's kind:10002 write set is
                // the rule now; their kind:10051 is a legacy hint and our
                // bootstrap pool a last-resort fallback. Every device: each
                // fresh valid kind:30443 slot (at most 20, none withdrawn by a
                // kind-5 slot deletion, none the group could not take). A
                // legacy kind:443 alone no longer counts: that member has to
                // republish first.
                val lookup =
                    KeyPackageFetcher.fetchForInvite(
                        client = ctx.client,
                        targetPubKey = pub,
                        targetOutbox = recipient.nip65Write(),
                        myOutbox = seed,
                        targetKeyPackageRelays = recipient.keyPackage,
                        idleTimeoutMs = 10_000,
                        compatible = ctx.marmot.inviteCompatibility(gid),
                    )
                val kpRelays = lookup.relays
                val kpEvents = lookup.keyPackages
                if (kpEvents.isEmpty()) {
                    // A post-quantum chat takes only KeyPackages of its suite: say so when the invitee
                    // has others, as the app does (`MarmotInviteeLacksChatSuiteException`).
                    val suite =
                        ctx.marmot.groupManager
                            .getGroup(gid)
                            ?.cipherSuite
                            ?.id
                            ?.let { MlsCiphersuite.fromId(it) }
                    // A chat that requires the post-quantum account proof 0x8011 takes only
                    // KeyPackages carrying it (`MarmotInviteeLacksPqIdentityException`).
                    val pqIdentity =
                        ctx.marmot
                            .pqGroupStatus(gid)
                            ?.required
                            ?.v3 == true
                    if ((suite != null && suite.isPostQuantum) || pqIdentity) {
                        val any =
                            KeyPackageFetcher.fetchForInvite(
                                client = ctx.client,
                                targetPubKey = pub,
                                targetOutbox = recipient.nip65Write(),
                                myOutbox = seed,
                                targetKeyPackageRelays = recipient.keyPackage,
                                idleTimeoutMs = 10_000,
                                compatible = { true },
                            )
                        if (any.keyPackages.isNotEmpty()) {
                            report.add(
                                if (suite != null && suite.isPostQuantum) {
                                    mapOf(
                                        "pubkey" to pub,
                                        "status" to "lacks_chat_suite",
                                        "ciphersuite" to suite.code,
                                        "explanation" to "this chat uses post-quantum protection (${suite.code}) and their app does not support it yet: ask them to update, or invite them to a chat on 0x0001",
                                    )
                                } else {
                                    mapOf(
                                        "pubkey" to pub,
                                        "status" to "lacks_pq_identity",
                                        "explanation" to "this chat requires the post-quantum account proof 0x8011 and their app does not support it yet: ask them to update",
                                    )
                                },
                            )
                            continue
                        }
                    }
                    report.add(mapOf("pubkey" to pub, "status" to "no_key_package"))
                    continue
                }

                // One commit adds every device; each gets its own Welcome.
                // A KeyPackage whose post-quantum key differs from the one this device pinned for the
                // account is held until the user confirms it (`marmot pq-key confirm`), MDK's
                // `peer_pq_key_unconfirmed`.
                val (commitEvent, welcomeDeliveries) =
                    try {
                        ctx.marmot.addMembers(
                            nostrGroupId = gid,
                            keyPackageEvents = kpEvents,
                            relays = groupRelays.toList(),
                        )
                    } catch (e: PeerPqKeyUnconfirmedException) {
                        report.add(
                            mapOf(
                                "pubkey" to pub,
                                "status" to "peer_pq_key_unconfirmed",
                                "pinned_hash" to e.alerts.firstOrNull()?.pinnedHash,
                                "observed_hash" to e.alerts.firstOrNull()?.observedHash,
                                "alert" to
                                    e.alerts
                                        .firstOrNull()
                                        ?.kind
                                        ?.name
                                        ?.lowercase(),
                            ),
                        )
                        continue
                    }

                // Order matters: commit first (so invitee doesn't join at a future
                // epoch), then welcome.
                //
                // A FOUNDING add returns no commit at all: the creator was the
                // group's only member, so the Add is merged locally under the
                // empty publication obligation and the invitee learns epoch 1
                // from the Welcome's own GroupInfo. There is nothing to send
                // first, and nothing whose acknowledgement to wait for.
                val commitAck =
                    if (commitEvent != null) {
                        ctx.publish(commitEvent.signedEvent, groupRelays)
                    } else {
                        emptyMap()
                    }
                val welcomeTargets: Set<NormalizedRelayUrl> =
                    if (welcomeDeliveries.isNotEmpty()) {
                        // Welcome gift wrap (kind:1059 wrapping kind:444) must
                        // land on a relay the invitee actually polls for their
                        // NIP-59 inbox. Priority:
                        //   1. kind:10050 (their explicit DM inbox)
                        //   2. kind:10002 read markers (NIP-65 fallback,
                        //      matches User.dmInboxRelays())
                        //   3. Amethyst's DefaultDMRelayList (best-effort if
                        //      the invitee has published nothing — freshly-
                        //      bootstrapped Amethyst accounts listen on these)
                        // Our own outbox is added as belt-and-braces so we
                        // can re-ingest the welcome ourselves too.
                        //
                        // The default set is a bootstrap for someone who has
                        // advertised NOTHING, not a fallback for someone whose
                        // advertised inbox we declined to use. When they named
                        // a local-network relay we refuse to reach, sending
                        // their invite to a public default set instead is a
                        // different action than they asked for — so we keep it
                        // on the group's own relays and say so.
                        buildSet {
                            addAll(recipient.dmInboxOrFallback())
                            if (isEmpty() && !recipient.dmInboxWithheld) {
                                addAll(Context.fallbackRelays(DefaultDMRelayList.toSet()))
                            }
                            addAll(ctx.outboxRelays())
                        }
                    } else {
                        emptySet()
                    }
                val welcomeAcks =
                    if (welcomeTargets.isNotEmpty()) {
                        welcomeDeliveries.map { ctx.publish(it.giftWrapEvent, welcomeTargets) }
                    } else {
                        emptyList()
                    }

                report.add(
                    mapOf(
                        "pubkey" to pub,
                        "status" to "invited",
                        "key_package_event_id" to kpEvents.first().id,
                        "key_package_event_ids" to kpEvents.map { it.id },
                        "commit_event_id" to commitEvent?.signedEvent?.id,
                        // Null commit_event_id is not a failure — it is the
                        // founding add, which publishes no group message.
                        "founding_local_merge" to (commitEvent == null),
                        "welcome_event_id" to welcomeDeliveries.firstOrNull()?.giftWrapEvent?.id,
                        "welcome_event_ids" to welcomeDeliveries.map { it.giftWrapEvent.id },
                        // 442 for a post-quantum Welcome (the KeyPackage carried a 0x8014 wrap key), else 444.
                        "welcome_kinds" to welcomeDeliveries.map { it.welcomeKind },
                        "commit_accepted_by" to commitAck.filterValues { it.accepted }.keys.map { it.url },
                        "welcome_accepted_by" to welcomeAcks.flatMap { ack -> ack.filterValues { it.accepted }.keys.map { it.url } }.distinct(),
                        "welcome_targets" to welcomeTargets.map { it.url },
                        "welcome_inbox_withheld" to recipient.dmInboxWithheld,
                        "key_package_relays" to kpRelays.map { it.url },
                    ),
                )
            }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "epoch" to ctx.marmot.groupEpoch(gid),
                    // A founding Add whose invitees all carry 0x8011 makes the group require it.
                    "requires_0x8011" to (
                        ctx.marmot
                            .pqGroupStatus(gid)
                            ?.required
                            ?.v3 == true
                    ),
                    "results" to report,
                ),
            )
            return 0
        }
    }
}
