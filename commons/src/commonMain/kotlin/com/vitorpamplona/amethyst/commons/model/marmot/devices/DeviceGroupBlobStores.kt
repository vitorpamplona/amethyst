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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.marmot.features.accountSync.AccountSyncState
import com.vitorpamplona.marmot.features.accountSync.AccountSyncStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupEpochClaims
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupEpochClaimsStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupLifecycle
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupLifecycleStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupMembership
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupMembershipStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupOutbox
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupOutboxStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupTrust
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupTrustStore
import com.vitorpamplona.marmot.features.deviceGroup.DeviceGroupWorkStore
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupConfig
import com.vitorpamplona.marmot.features.deviceGroup.PrivateKeyPackageStore
import com.vitorpamplona.marmot.features.deviceGroup.PrivateKeyPackages

/**
 * Where a front end keeps the device-group records as opaque blobs: the Android/desktop app
 * encrypts each one at rest (`EncryptedDeviceGroupBlobs`), `amy` writes owner-only files. The
 * bytes are marmot-kmp's versioned encodings and they hold secrets (the device tag's signing
 * seed, private KeyPackages), so an implementation must never write them in the clear to shared
 * storage.
 */
interface DeviceGroupBlobs {
    suspend fun load(name: String): ByteArray?

    suspend fun save(
        name: String,
        bytes: ByteArray,
    )

    /** Deletes [name]; one that is not there is no error. Throws when it is still there after. */
    suspend fun delete(name: String)

    /** The names of every record here. */
    suspend fun names(): Set<String>
}

/** marmot-kmp's device-group stores over [blobs], one blob each but for [work]. */
class DeviceGroupBlobStores(
    val blobs: DeviceGroupBlobs,
) {
    val trust: DeviceGroupTrustStore =
        object : DeviceGroupTrustStore {
            override suspend fun load(): DeviceGroupTrust? = blobs.load(TRUST)?.let { DeviceGroupTrust.decode(it) }

            override suspend fun save(trust: DeviceGroupTrust) = blobs.save(TRUST, trust.encode())
        }

    val privateKeyPackages: PrivateKeyPackageStore =
        object : PrivateKeyPackageStore {
            override suspend fun load(): PrivateKeyPackages? = blobs.load(PRIVATE_KEY_PACKAGES)?.let { PrivateKeyPackages.decode(it) }

            override suspend fun save(keyPackages: PrivateKeyPackages) = blobs.save(PRIVATE_KEY_PACKAGES, keyPackages.encode())
        }

    val accountSync: AccountSyncStore =
        object : AccountSyncStore {
            override suspend fun load(): AccountSyncState? = blobs.load(ACCOUNT_SYNC)?.let { AccountSyncState.decode(it) }

            override suspend fun save(state: AccountSyncState) = blobs.save(ACCOUNT_SYNC, state.encode())
        }

    /**
     * Owed histories, deliveries waiting for their chat or blob, roster edits a fork may undo and
     * imported attachment keys, so a restart keeps them (marmot-kmp's versioned `DeviceGroupWork`).
     */
    val work: DeviceGroupWorkStore = DeviceGroupWorkBlobStore(blobs)

    /**
     * Answers and proposals the device group queued that no relay has accepted yet (marmot-kmp's
     * versioned `DeviceGroupOutbox`), so a crash or a failed publish does not lose them:
     * [MarmotDevices] publishes them and acknowledges each one a relay accepts.
     */
    val outbox: DeviceGroupOutboxStore =
        object : DeviceGroupOutboxStore {
            override suspend fun load(): DeviceGroupOutbox? = blobs.load(OUTBOX)?.let { DeviceGroupOutbox.decode(it) }

            override suspend fun save(outbox: DeviceGroupOutbox) = blobs.save(OUTBOX, outbox.encode())
        }

    /**
     * The tag keys of devices the roster no longer lists and the removed devices' slots already
     * deleted (marmot-kmp's versioned `DeviceGroupLifecycle`), so a restart still cleans up after
     * them. [MarmotDevices] hands it to the device group.
     */
    val lifecycle: DeviceGroupLifecycleStore =
        object : DeviceGroupLifecycleStore {
            override suspend fun load(): DeviceGroupLifecycle? = blobs.load(LIFECYCLE)?.let { DeviceGroupLifecycle.decode(it) }

            override suspend fun save(lifecycle: DeviceGroupLifecycle) = blobs.save(LIFECYCLE, lifecycle.encode())
        }

    /**
     * The sender claims of the device group's recent epochs (marmot-kmp's versioned
     * `DeviceGroupEpochClaims`), so a sibling's event of an older epoch still reads its sender
     * after a restart.
     */
    val epochClaims: DeviceGroupEpochClaimsStore =
        object : DeviceGroupEpochClaimsStore {
            override suspend fun load(): DeviceGroupEpochClaims? = blobs.load(EPOCH_CLAIMS)?.let { DeviceGroupEpochClaims.decode(it) }

            override suspend fun save(claims: DeviceGroupEpochClaims?) = if (claims == null) blobs.delete(EPOCH_CLAIMS) else blobs.save(EPOCH_CLAIMS, claims.encode())
        }

    /**
     * What this device keeps about adding its siblings to chats and being added (marmot-kmp's
     * versioned `DeviceGroupMembership`): confirmed link refs, inventories and KeyPackage requests
     * sent, siblings' own departures, and sibling Welcomes held for later.
     */
    val membership: DeviceGroupMembershipStore =
        object : DeviceGroupMembershipStore {
            override suspend fun load(): DeviceGroupMembership? = blobs.load(MEMBERSHIP)?.let { DeviceGroupMembership.decode(it) }

            override suspend fun save(membership: DeviceGroupMembership) = blobs.save(MEMBERSHIP, membership.encode())
        }

    /**
     * The config a `MarmotManager` takes. A device group this device creates lives on
     * [relayProvider]'s relays as they are then (the account's lists load after the account is
     * built), or on [relays] when it names none. [client] and [platform] go in this device's own
     * roster entry, for the user to tell the devices apart.
     */
    fun config(
        relays: List<String>,
        relayProvider: (suspend () -> List<String>)? = null,
        client: String = "",
        platform: String = "",
    ) = MarmotDeviceGroupConfig(
        trustStore = trust,
        privateKeyPackageStore = privateKeyPackages,
        relays = relays,
        accountSyncStore = accountSync,
        relayProvider = relayProvider,
        client = client,
        platform = platform,
        workStore = work,
        outboxStore = outbox,
        epochClaimsStore = epochClaims,
        membershipStore = membership,
    )

    companion object {
        const val TRUST = "device_group_trust"
        const val PRIVATE_KEY_PACKAGES = "private_key_packages"
        const val ACCOUNT_SYNC = "account_sync"
        const val WORK = DeviceGroupWorkBlobStore.RECORD
        const val OUTBOX = "device_group_outbox"
        const val LIFECYCLE = "device_group_lifecycle"
        const val EPOCH_CLAIMS = "device_group_epoch_claims"
        const val MEMBERSHIP = "device_group_membership"
    }
}
