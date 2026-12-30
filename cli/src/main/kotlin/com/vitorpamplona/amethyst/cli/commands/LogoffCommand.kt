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
import com.vitorpamplona.amethyst.cli.FlagAlias
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.StoreFactory
import com.vitorpamplona.amethyst.commons.domain.nip46.RemoteSignerLogoutUseCase
import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy logoff [--yes] [--keep-events]` — log off an account and clear its
 * local data.
 *
 * "Logging off" a CLI with no server session means removing everything the
 * account left on this machine:
 *  - the identity file and any backend-held secret (keychain / ncryptsec /
 *    plaintext) — via [DataDir.deleteIdentity],
 *  - the rest of the per-account directory `~/.amy/<account>/` (run-state
 *    cursors, aliases, cashu counters, all MLS/Marmot state),
 *  - the active-account pin at `~/.amy/current`, if it points here,
 *  - and the account's events in the SHARED stores, `~/.amy/shared/events.db`
 *    and the file store `~/.amy/shared/events-store/`, whichever exist.
 *
 * The event store is shared across every account on the machine, so this
 * does NOT wipe it wholesale — it deletes only the events that involve this
 * account: those it authored (`authors`) plus those addressed to it via a
 * `#p` tag (inbound gift wraps, nutzaps, reactions, mentions…). What
 * another account on this machine wrote stays, mentions of this one
 * included, and so does everything when another account is the same user. Pass `--keep-events` to leave the
 * shared cache alone and only remove the identity + per-account state.
 *
 * The account is selected the normal way (the `--account` flag, the
 * `current` pin, or the sole account) — when more than one account exists
 * and none is pinned, [DataDir.resolve] already errors out asking the caller
 * to disambiguate, so logoff never guesses which account to destroy.
 *
 * Reads the public key straight from `identity.json` (never unlocking the
 * private key), so it needs no passphrase and pops no keychain prompt.
 *
 * With Marmot device groups on, a linked device first signs out through the account's other
 * devices (as the apps do); `--offline` skips it.
 *
 * A NIP-46 bunker account first tells its remote signer (`logout`, bounded,
 * best effort) so the signer can drop the session; this is the one step that
 * goes to the network and unlocks the transport key (never the user's key).
 * `--offline` skips it, and a key that can't be unlocked without a prompt only
 * skips it with a warning. The key is deleted either way, as NIP-46 requires.
 *
 * Requires `--yes` to execute, because it is destructive and cannot be
 * undone — the private key is gone with the identity file. Without `--yes`
 * the command reports what it would delete and exits with code 2.
 */
object LogoffCommand {
    val USAGE: String =
        """
        |amy logoff — log off: delete this account's key, per-account state, and its
        |events in the shared store
        |
        |  logoff [--yes] [--keep-events] [--offline]
        |                                    requires --yes; without it, prints a dry run
        |                                    (exit 2). --keep-events skips the cache purge.
        |                                    A bunker account tells its signer first
        |                                    (NIP-46 logout); --offline skips that.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        if (tail.firstOrNull() == "--help" || tail.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(tail, aliases = mapOf("y" to FlagAlias("yes")))
        val confirmed = args.bool("yes")
        val keepEvents = args.bool("keep-events")
        val offline = args.bool("offline")
        // Before anything is deleted: `--kep-events --yes` must not purge the cache it meant to keep.
        args.rejectUnknown()

        // Read the on-disk identity metadata only — no SecretStore round-trip,
        // so we never prompt for a passphrase or trip a keychain dialog just
        // to log off.
        val idFile =
            dataDir.loadIdentityFileOrNull()
                ?: return Output.error(
                    "no_account",
                    "no identity at ${dataDir.identityFile.absolutePath}; nothing to log off",
                )
        val pubkey = idFile.pubKeyHex
        val notifySigner = idFile.bunker != null && !offline

        val marker = File(DataDir.DEFAULT_ROOT, DataDir.CURRENT_MARKER_NAME)
        val isPinned = marker.isFile && marker.readText().trim() == dataDir.accountName

        // Everything the account touched in the shared stores: authored by it,
        // or addressed to it via a #p tag (gift wraps, nutzaps, reactions…).
        // Minus what the other local accounts wrote: these stores may hold the only copy.
        val othersHere = dataDir.siblings().mapNotNullTo(HashSet()) { runCatching { it.loadIdentityFileOrNull()?.pubKeyHex }.getOrNull() }
        val sameUserStays = pubkey in othersHere

        if (!confirmed) {
            val eventCount = if (keepEvents || sameUserStays) 0 else sumOverStores(dataDir) { countInvolved(it, pubkey, othersHere) }
            Output.emit(
                mapOf(
                    "dry_run" to true,
                    "account" to dataDir.accountName,
                    "npub" to idFile.npub,
                    "pubkey" to pubkey,
                    "account_dir" to dataDir.root.absolutePath,
                    "pinned" to isPinned,
                    "events_to_purge" to eventCount,
                    "keep_events" to keepEvents,
                    "notify_signer" to notifySigner,
                    "detail" to "pass --yes to permanently delete this account's key, local state" +
                        (if (keepEvents) "" else ", and cached events"),
                ),
            )
            return 2
        }

        // 0. A linked device signs out through its siblings, as the apps' AccountSessionManager.logOff
        //    does, so they drop it from the account's devices and chats; then a bunker account
        //    tells its signer, while the transport key still exists.
        val deviceGroupSignedOut = if (!offline && dataDir.deviceGroupSwitchFile.exists()) signOutOfDeviceGroup(dataDir) else null
        val signerNotified = if (notifySigner) tellSigner(dataDir) else null

        // 1. Purge the account's events from the shared stores.
        val purged =
            if (keepEvents || sameUserStays) {
                0
            } else {
                sumOverStores(dataDir) { store ->
                    val before = countInvolved(store, pubkey, othersHere)
                    deleteInvolved(store, pubkey, othersHere)
                    (before - countInvolved(store, pubkey, othersHere)).coerceAtLeast(0)
                }
            }

        // 2. Remove the identity file and any backend-held secret.
        dataDir.deleteIdentity()

        // 3. Wipe the rest of the per-account directory (run-state, aliases,
        //    cashu counters, Marmot/MLS state). The shared stores live
        //    outside this directory, so they are not affected.
        val dirFullyRemoved = FileSystem.SYSTEM.deleteRecursivelyQuietly(dataDir.root.toOkioPath())

        // 4. Drop the active-account pin if it pointed at this account.
        val clearedPin = isPinned && marker.delete()

        Output.emit(
            mapOf(
                "logoff" to true,
                "account" to dataDir.accountName,
                "npub" to idFile.npub,
                "events_purged" to purged,
                "removed_dir" to dataDir.root.absolutePath,
                "dir_fully_removed" to dirFullyRemoved,
                "cleared_pin" to clearedPin,
            ) + (if (signerNotified != null) mapOf("signer_notified" to signerNotified) else emptyMap()) +
                (if (deviceGroupSignedOut != null) mapOf("device_group_signed_out" to deviceGroupSignedOut) else emptyMap()),
        )
        return 0
    }

    private fun addressedTo(pubkey: HexKey) = mapOf("p" to listOf(pubkey))

    /** How many events [pubkey] wrote or is `p`-tagged in, not counting what [others] wrote. */
    private suspend fun countInvolved(
        store: IEventStore,
        pubkey: HexKey,
        others: Set<HexKey>,
    ): Int {
        val all = store.count(listOf(Filter(authors = listOf(pubkey)), Filter(tags = addressedTo(pubkey))))
        return if (others.isEmpty()) all else all - store.count(Filter(authors = others.toList(), tags = addressedTo(pubkey)))
    }

    private suspend fun deleteInvolved(
        store: IEventStore,
        pubkey: HexKey,
        others: Set<HexKey>,
    ) {
        store.delete(Filter(authors = listOf(pubkey)))
        if (others.isEmpty() || store.count(Filter(authors = others.toList(), tags = addressedTo(pubkey))) == 0) {
            store.delete(Filter(tags = addressedTo(pubkey)))
            return
        }
        // A filter can't leave authors out, so by id.
        val ids = ArrayList<HexKey>()
        store.query<Event>(Filter(tags = addressedTo(pubkey))) { if (it.pubKey !in others) ids.add(it.id) }
        ids.chunked(DELETE_CHUNK).forEach { store.delete(Filter(ids = it)) }
    }

    private const val DELETE_CHUNK = 500

    /**
     * Marmot device groups (`device-group.md` "Signing out"): with this device linked, asks the
     * account's other devices to remove it, bounded like the apps' sign-out. Null when it is not
     * linked; false when no relay confirmed it or the key could not be unlocked. The account's
     * files go next whatever the relays say.
     */
    private suspend fun signOutOfDeviceGroup(dataDir: DataDir): Boolean? {
        val ctx =
            try {
                Context.open(dataDir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Output.warn("could not unlock the key; this device was not signed out of the device group: ${e.message}")
                return false
            }
        return ctx.use {
            it.prepare()
            val devices = it.marmotDevices ?: return@use null
            if (!devices.state.value.linked) return@use null
            try {
                val report = withTimeout(DEVICE_GROUP_SIGN_OUT_TIMEOUT_MS) { devices.signOut() }
                if (!report.leavingConfirmed) Output.warn("the account's other devices did not hear the sign-out; this device left its chats itself")
                if (report.notLeft.isNotEmpty()) Output.warn("could not leave ${report.notLeft.size} chat(s)")
                if (!report.slotsDeleted) Output.warn("no relay accepted the deletion of this device's KeyPackage slots")
                report.leavingConfirmed
            } catch (e: TimeoutCancellationException) {
                Output.warn("the device-group sign-out timed out")
                false
            }
        }
    }

    private const val DEVICE_GROUP_SIGN_OUT_TIMEOUT_MS = 90_000L

    /**
     * NIP-46 `logout` to the account's remote signer. Whether the signer acknowledged it; false when
     * the transport key could not be unlocked here (a passphrase with no TTY) or the signer was silent.
     */
    private suspend fun tellSigner(dataDir: DataDir): Boolean {
        val ctx =
            try {
                Context.open(dataDir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Output.warn("could not unlock the bunker transport key; the remote signer was not told: ${e.message}")
                return false
            }
        return ctx.use {
            val bunker = it.identity.bunker ?: return@use false
            it.client.connect()
            val relays = bunker.relays.mapNotNull { url -> RelayUrlNormalizer.normalizeOrNull(url) }.toSet()
            RemoteSignerLogoutUseCase
                .execute(NostrConnectURI.buildBunker(bunker.remotePubkey, relays, secret = null), bunker.clientPrivKeyHex, it.client)
                .also { acked -> if (!acked) Output.warn("the remote signer did not acknowledge the logout") }
        }
    }

    /**
     * Runs [body] on every event store on this machine and adds up its results. Both kinds, whatever
     * AMY_STORE says now: one that was in use before still holds the account's events. Logoff needs no
     * identity, signer or relays, so it skips [Context.open].
     */
    private suspend fun sumOverStores(
        dataDir: DataDir,
        body: suspend (IEventStore) -> Int,
    ): Int {
        val stores = StoreFactory.openAllExisting(dataDir)
        try {
            return stores.sumOf { body(it) }
        } finally {
            stores.forEach { it.close() }
        }
    }
}
