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
        |  marmot key-package check NPUB              fetch NPUB's KeyPackage from relays
        |  marmot key-package check NPUB --all        every slot's current KeyPackage, each with its 0x8011 key hash
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "key-package",
            tail,
            "key-package <publish|check> …",
            mapOf(
                "publish" to { _ -> publish(dataDir) },
                "check" to { rest -> check(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun publish(dataDir: DataDir): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // NIP-65 write set plus any legacy kind:10051, as the rotation path publishes.
            val relays = KeyPackageFetcher.publishRelaysFor(ctx.outboxRelays(), ctx.keyPackageRelays()).ifEmpty { ctx.anyRelays() }
            if (relays.isEmpty()) return Output.error("no_relays", "configure relays first")

            val event = ctx.marmot.generateKeyPackageEvent(relays.toList())
            // A linked device names it in its roster entry first (`device-group.md` "Slot announcements").
            ctx.marmotDevices?.beforeKeyPackagePublish(event)
            val ack = ctx.publish(event, relays)
            RawEventSupport.publishGuard(ack, event.id)?.let { return it }
            // Confirmed by a relay: starts the grace period of any bundle this displaced.
            ctx.marmot.confirmKeyPackagePublished(event)
            // Then one KeyPackage per other ciphersuite turned on, each in its derived secondary
            // slot (`foundation/key-packages.md`): always a fresh one, as the primary is.
            val suiteEvents = ArrayList<Map<String, Any?>>()
            for (id in ctx.marmot.supportedCiphersuites.filter { it != MlsCiphersuite.DEFAULT.id }) {
                val suite = MlsCiphersuite.fromId(id) ?: continue
                val suiteEvent = ctx.marmot.generateKeyPackageEvent(relays.toList(), suite)
                ctx.marmotDevices?.beforeKeyPackagePublish(suiteEvent)
                val suiteAck = ctx.publish(suiteEvent, relays)
                RawEventSupport.publishGuard(suiteAck, suiteEvent.id)?.let { return it }
                ctx.marmot.confirmKeyPackagePublished(suiteEvent)
                suiteEvents.add(mapOf("ciphersuite" to suite.code, "event_id" to suiteEvent.id, "slot" to suiteEvent.dTag()))
            }
            Output.emit(
                mapOf(
                    "event_id" to event.id,
                    "kind" to event.kind,
                    "ciphersuite_key_packages" to suiteEvents,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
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
        if (rest.isEmpty()) return Output.error("bad_args", "key-package check <npub> [--ciphersuite 0x0020 | --all]")
        val args = Args(rest.drop(1).toTypedArray(), booleanFlags = setOf("all"))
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
            val targetHex = ctx.requireUserHex(rest[0])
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
