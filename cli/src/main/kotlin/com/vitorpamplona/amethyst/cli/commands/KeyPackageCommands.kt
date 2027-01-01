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
import com.vitorpamplona.amethyst.commons.model.LatestKeyPackageOwner
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.marmot.appComponents.AppComponentIds
import com.vitorpamplona.marmot.appComponents.NostrWelcomeWrapKeyV1
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountIdentityProofV3
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountIdentityProofs
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageFetcher
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageUtils
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.mls.components.AppDataDictionary
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object KeyPackageCommands {
    val USAGE: String =
        """
        |amy marmot key-package — MLS KeyPackage publication + discovery (MIP-00)
        |
        |  marmot key-package publish                 publish a fresh KeyPackage
        |  marmot key-package status                  which device gets your invites: this one, another
        |                                              one, or none (nothing published)
        |  marmot key-package check NPUB              fetch NPUB's KeyPackage from relays
        |    [--ciphersuite ID]                        the one an invite to a chat on that suite would use
        |  marmot key-package check NPUB --all        every slot's current KeyPackage, each with its 0x8011 key hash
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "key-package",
            tail,
            "key-package <publish|status|check> …",
            mapOf(
                "publish" to { rest -> publish(dataDir, rest) },
                "status" to { rest -> status(dataDir, rest) },
                "check" to { rest -> check(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** `key-package status`: the app's "invites go to another device" check, as a read; it publishes nothing. */
    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = ctx.keyPackagePublishRelays()
            if (relays.isEmpty()) return Output.error("no_relays", "configure relays first")
            val actions = ctx.account().marmot
            val latest = actions.fetchOwnLatestKeyPackage(relays)
            Output.emit(
                mapOf(
                    "invites_go_to" to
                        when (actions.ownerOf(latest)) {
                            LatestKeyPackageOwner.THIS_DEVICE -> "this_device"
                            LatestKeyPackageOwner.OTHER_DEVICE -> "another_device"
                            LatestKeyPackageOwner.NONE -> "none"
                        },
                    "event_id" to latest?.id,
                    "created_at" to latest?.createdAt,
                    "holds_private_keys" to ctx.marmot.hasActiveKeyPackages(),
                    "relays" to relays.map { it.url },
                ),
            )
            return 0
        }
    }

    private suspend fun publish(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The app's KeyPackage relays (AccountMarmotActions.keyPackageRelayChoice).
            val relays = ctx.keyPackagePublishRelays()
            if (relays.isEmpty()) return Output.error("no_relays", "configure relays first")

            // A fresh KeyPackage, then one per other ciphersuite turned on, each in its derived
            // secondary slot (`foundation/key-packages.md`): the app's steps, shared.
            val publisher = CliKeyPackagePublisher(ctx)
            val minted =
                try {
                    MarmotKeyPackageUpkeep.publishFresh(ctx.marmot, relays, publisher)
                } catch (e: CliKeyPackagePublisher.Refused) {
                    return e.exitCode
                }
            // An unlinked device publishes no KeyPackage (`device-group.md` "On the removed device").
            val primary = minted.firstOrNull() ?: return Output.error("unlinked", "this device was removed from the account's device group; it publishes no KeyPackage")
            // The device group holds a KeyPackage until its announcement is in: nothing went out for it.
            val heldIds = publisher.held.map { it.id }
            val (event, ack) =
                publisher.published.firstOrNull { it.first.id == primary.id }
                    ?: return Output.error(
                        "held",
                        "the device group has not taken this KeyPackage's announcement yet; run `amy marmot devices sync`, then try again",
                        mapOf("held_key_packages" to heldIds),
                    )
            val suiteEvents =
                publisher.published.filter { it.first.id != primary.id }.map { (suiteEvent, _) ->
                    mapOf("ciphersuite" to suiteCode(suiteEvent.content), "event_id" to suiteEvent.id, "slot" to suiteEvent.dTag())
                }
            Output.emit(
                mapOf(
                    "event_id" to event.id,
                    "kind" to event.kind,
                    "ciphersuite_key_packages" to suiteEvents,
                    "held_key_packages" to heldIds,
                    "relays" to relays.map { it.url },
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The `0x…` code of a KeyPackage's own ciphersuite, from its [content]. */
    @OptIn(ExperimentalEncodingApi::class)
    private fun suiteCode(content: String): String? =
        try {
            MlsCiphersuite.fromId(KeyPackageUtils.decodeKeyPackage(Base64.decode(content)).cipherSuite)?.code
        } catch (e: Exception) {
            null
        }

    @OptIn(ExperimentalEncodingApi::class)
    private fun leafCiphersuites(content: String): List<String> =
        try {
            KeyPackageUtils
                .decodeKeyPackage(Base64.decode(content))
                .leafNode.capabilities.ciphersuites
                .map { "0x" + it.toString(16).padStart(4, '0') }
        } catch (e: Exception) {
            emptyList()
        }

    @OptIn(ExperimentalEncodingApi::class)
    private fun welcomeWrapKeyState(content: String): String =
        try {
            when (NostrWelcomeWrapKeyV1.presenceIn(KeyPackageUtils.decodeKeyPackage(Base64.decode(content)))) {
                is NostrWelcomeWrapKeyV1.Presence.Present -> "valid"
                is NostrWelcomeWrapKeyV1.Presence.Absent -> "absent"
                is NostrWelcomeWrapKeyV1.Presence.Invalid -> "invalid"
            }
        } catch (e: Exception) {
            "undecodable"
        }

    /**
     * The KeyPackage's `0x8011` account identity proof v3: `valid` (with the SHA-256 of its
     * post-quantum key), `absent`, `invalid`, or `undecodable`.
     */
    private fun pqProofState(content: String): Pair<String, String?> =
        try {
            val keyPackage = KeyPackageUtils.decodeKeyPackage(Base64.decode(content))
            val leaf = keyPackage.leafNode
            // The proof binds the leaf key under the KeyPackage's own suite (a 0x0020 one included).
            val suite = MlsCiphersuite.fromId(keyPackage.cipherSuite)
            if (AppDataDictionary.fromExtensions(leaf.extensions)?.get(AppComponentIds.ACCOUNT_IDENTITY_PROOF_V3) == null) {
                "absent" to null
            } else if (suite == null) {
                "invalid" to null
            } else {
                AccountIdentityProofs.verifiedPqPubKey(leaf, suite)?.let { "valid" to AccountIdentityProofV3.pqPubKeyHash(it).toHexKey() }
                    ?: ("invalid" to null)
            }
        } catch (e: Exception) {
            "undecodable" to null
        }

    /**
     * Every slot's current kind 30443 of [targetHex] on [relays] (the newest per `d`, signed by it,
     * not deleted): what a device publishes per ciphersuite, each with its `0x8011` key hash, so a
     * test can see that every slot of an account proves one key after a kind 478 transfer.
     */
    private suspend fun checkAll(
        ctx: Context,
        targetHex: String,
        relays: Set<NormalizedRelayUrl>,
    ): Int {
        if (relays.isEmpty()) return Output.error("no_relays", "no relay to look for $targetHex's KeyPackages on")
        val filter = Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(targetHex))
        val served = HashMap<String, MutableSet<String>>()
        val newest = HashMap<String, KeyPackageEvent>()
        ctx.drain(relays.associateWith { listOf(filter) }, idleTimeoutMs = 10_000).forEach { (relay, event) ->
            if (event !is KeyPackageEvent || event.pubKey != targetHex || !event.verify()) return@forEach
            served.getOrPut(event.id) { LinkedHashSet() }.add(relay.url)
            val slot = event.dTag()
            val known = newest[slot]
            if (known == null || event.createdAt > known.createdAt) newest[slot] = event
        }
        val rows =
            newest.values
                .filter { it.content.isNotBlank() }
                .sortedBy { it.dTag() }
                .map { event ->
                    val proof = pqProofState(event.content)
                    mapOf(
                        "event_id" to event.id,
                        "slot" to event.dTag(),
                        "created_at" to event.createdAt,
                        "ciphersuite" to event.mlsCiphersuite(),
                        "account_identity_proof_v3" to proof.first,
                        "pq_pubkey_hash" to proof.second,
                        "found_on" to served[event.id].orEmpty().toList(),
                    )
                }
        if (rows.isEmpty()) return Output.error("not_found", "no KeyPackage for $targetHex on ${relays.size} relay(s)")
        Output.emit(
            mapOf(
                "author" to targetHex,
                "key_packages" to rows,
                // One hash here means every slot proves the same account key.
                "pq_pubkey_hashes" to rows.mapNotNull { it["pq_pubkey_hash"] }.distinct(),
                "asked" to relays.map { it.url },
            ),
        )
        return 0
    }

    private suspend fun check(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "key-package check <npub> [--ciphersuite 0x0020 | --all]")
        // Which ciphersuite's KeyPackage to look for: `0x0001` (the default) or another one.
        val suiteArg = args.flag("ciphersuite", "")!!
        val all = args.bool("all")
        args.rejectUnknown()
        if (all && suiteArg.isNotEmpty()) return Output.error("bad_args", "--all lists every suite; drop --ciphersuite")
        val wanted =
            if (suiteArg.isEmpty()) {
                null
            } else {
                Context.parseCiphersuites(suiteArg)?.singleOrNull() ?: return Output.error("bad_args", "--ciphersuite must be one ciphersuite id, such as 0x0020")
            }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val targetHex = ctx.requireUserHex(given[0])
            // Per MIP-00: a user's KeyPackages live on the relays advertised
            // in their kind:10051 event (fallback: kind:10002 write marker).
            // Look those up first from bootstrap seeds so `check` works even
            // when the target and inviter share no relays.
            val seed = ctx.bootstrapRelays()
            if (seed.isEmpty()) return Output.error("no_relays", "configure relays first")
            // Cache-first via Context.cachedRelayListsOf — replaceable
            // events live in the local store after the first sync.
            val recipient =
                ctx.cachedRelayListsOf(targetHex)
                    ?: RecipientRelayFetcher.fetchRelayLists(ctx.client, targetHex, seed)
            if (all) return checkAll(ctx, targetHex, KeyPackageFetcher.fetchRelaysFor(recipient.nip65Write(), seed, recipient.keyPackage))
            // The ones `group add` would invite with: valid kind:30443 slots
            // only (a legacy kind:443 alone no longer counts).
            val lookup =
                KeyPackageFetcher.fetchForInvite(
                    client = ctx.client,
                    targetPubKey = targetHex,
                    targetOutbox = recipient.nip65Write(),
                    myOutbox = seed,
                    targetKeyPackageRelays = recipient.keyPackage,
                    idleTimeoutMs = 10_000,
                    compatible = { kp -> wanted == null || kp.cipherSuite == wanted },
                )
            val relays = lookup.relays
            val event = lookup.keyPackage
            if (event == null) {
                return Output.error("not_found", "no valid KeyPackage for $targetHex on ${relays.size} relay(s)")
            }
            val pqProof = pqProofState(event.content)
            Output.emit(
                mapOf(
                    "event_id" to event.id,
                    "author" to event.pubKey,
                    "kind" to event.kind,
                    "created_at" to event.createdAt,
                    "has_content" to event.content.isNotBlank(),
                    // The KeyPackage's own ciphersuite (`mls_ciphersuite`), its slot, and the suites
                    // its leaf lists: a 0x0001 primary lists each suite the device publishes elsewhere.
                    "ciphersuite" to event.mlsCiphersuite(),
                    "slot" to (event as? KeyPackageEvent)?.dTag(),
                    "leaf_ciphersuites" to leafCiphersuites(event.content),
                    // The `mls_extensions` tag as published: what an inviter reads capabilities from
                    // (`0xf2e1` = joins from a ratchet tree by reference).
                    "mls_extensions" to event.mlsExtensions()?.map { it.lowercase() },
                    // The `app_components` tag: the components the leaf supports (`0x8009`, `0x8011`, …).
                    "app_components" to event.appComponents()?.map { it.lowercase() },
                    // The `0x8014` X-Wing key a kind 442 post-quantum Welcome is sealed to: `valid`,
                    // `absent` (a kind 444 Welcome) or `invalid` (no inviter may use this KeyPackage).
                    "welcome_wrap_key" to welcomeWrapKeyState(event.content),
                    // The `0x8011` account identity proof v3 (`valid`, `absent`, `invalid`) and its key's hash.
                    "account_identity_proof_v3" to pqProof.first,
                    "pq_pubkey_hash" to pqProof.second,
                    // Where it was found, not every relay asked: those are `asked`.
                    "found_on" to lookup.foundOn(event).map { it.url },
                    "asked" to relays.map { it.url },
                ),
            )
            return 0
        }
    }
}
