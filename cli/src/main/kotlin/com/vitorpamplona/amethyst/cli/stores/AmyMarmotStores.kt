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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.commons.account.AccountStoreFactory
import com.vitorpamplona.amethyst.commons.account.AccountStores
import com.vitorpamplona.amethyst.commons.marmot.EncryptedDeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.marmot.EncryptedKeyPackageBundleStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedMarmotMessageStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedMlsGroupStateStore
import com.vitorpamplona.amethyst.commons.marmot.EncryptedPublishObligationStore
import com.vitorpamplona.amethyst.commons.marmot.MarmotPostQuantumSuiteSwitch
import com.vitorpamplona.amethyst.commons.model.marmot.FilePushStateStore
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupSwitch
import com.vitorpamplona.amethyst.commons.model.preferences.SecretEncryption
import com.vitorpamplona.marmot.groups.MlsGroupStateStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.Log
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.vitorpamplona.amethyst.commons.model.marmot.FileIngestDedupStore as AppIngestDedupStore

/**
 * The account's Marmot stores for amy: the apps' own ([EncryptedFileAccountStores][com.vitorpamplona.amethyst.commons.account.EncryptedFileAccountStores]'s
 * set, in the account's directory under `app/`), encrypted with amy's key ([SecretEncryption] over
 * `app/secret.key`), with two of amy's choices:
 *  - the switches stay amy's own files (`marmot/device-groups.enabled`, the post-quantum marker in
 *    `marmot/`), which `amy marmot devices enable|disable` and `amy marmot pq-suite` flip;
 *  - [AccountStores.marmotPublishesOnItsOwn] is false: the account publishes no KeyPackage, device
 *    announcement or refresh of its own; amy's verbs do (`amy key-package publish`, ...).
 *
 * [MarmotStoreMigration] moves the state amy kept in `marmot/` before ([FileStores]) into them.
 */
class AmyMarmotStores(
    private val dataDir: DataDir,
    private val encryption: SecretEncryption,
    private val lock: GroupStateLock,
    private val beforePublish: suspend (Event) -> Unit,
) : AccountStoreFactory {
    override fun open(
        accountDir: Path,
        newAccount: Boolean,
    ): AccountStores =
        AccountStores(
            mlsGroupStateStore = LockedGroupStates(EncryptedMlsGroupStateStore(accountDir, encryption), lock),
            marmotMessageStore = EncryptedMarmotMessageStore(accountDir, encryption),
            marmotKeyPackageStore = EncryptedKeyPackageBundleStore(accountDir, encryption),
            marmotPublishObligationStore = EncryptedPublishObligationStore(accountDir, encryption),
            marmotIngestDedupStore = AppIngestDedupStore(accountDir),
            marmotPushStateStore = FilePushStateStore(accountDir),
            marmotDeviceGroupSwitch = FileSwitch(dataDir.deviceGroupSwitchFile),
            marmotLocalBlobs = EncryptedDeviceGroupBlobs(accountDir, encryption),
            marmotDevicePlatform = PLATFORM,
            marmotPostQuantumSwitch = MarmotPostQuantumSuiteSwitch(dataDir.marmotDir.toOkioPath()),
            marmotPublishesOnItsOwn = false,
            marmotBeforePublish = beforePublish,
        )

    /**
     * The group states, read and written only under [lock]: a restore an arriving event starts takes
     * it as `Context.marmot` does, and a late retry in a run that let go of it takes it again (and
     * fails when another command changed the groups meanwhile, instead of writing over them).
     */
    private class LockedGroupStates(
        private val store: MlsGroupStateStore,
        private val lock: GroupStateLock,
    ) : MlsGroupStateStore by store {
        override suspend fun listGroups(): List<String> {
            lock.acquire()
            return store.listGroups()
        }

        override suspend fun save(
            nostrGroupId: String,
            state: ByteArray,
        ) {
            lock.acquire()
            store.save(nostrGroupId, state)
        }

        override suspend fun saveSenderRatchet(
            nostrGroupId: String,
            state: ByteArray,
        ): Boolean {
            lock.acquire()
            return store.saveSenderRatchet(nostrGroupId, state)
        }

        override suspend fun delete(nostrGroupId: String) {
            lock.acquire()
            store.delete(nostrGroupId)
        }
    }

    /** amy's device-group switch: on while its marker exists (`amy marmot devices enable`). */
    private class FileSwitch(
        private val marker: File,
    ) : DeviceGroupSwitch {
        override fun isEnabled() = marker.exists()

        override fun setEnabled(enabled: Boolean) {
            if (enabled) {
                val dir = marker.parentFile
                if (!dir.exists() && !dir.mkdirs()) Log.w(TAG) { "could not create $dir" }
                if (!marker.exists() && !marker.createNewFile()) Log.w(TAG) { "could not create $marker" }
            } else if (marker.exists() && !marker.delete()) {
                Log.w(TAG) { "could not delete $marker" }
            }
        }
    }

    companion object {
        private const val TAG = "AmyMarmotStores"

        /** The lock over the Marmot state in [accountDir], `<account>/marmot.lock`. */
        fun lockFor(
            dataDir: DataDir,
            accountDir: File,
        ) = GroupStateLock(File(dataDir.root, "marmot.lock")) {
            accountDir.listFiles { f -> f.name == "mls_groups" || f.name.startsWith("marmot_") }?.toList().orEmpty()
        }

        /** What amy writes in its device-group roster entry. */
        const val PLATFORM = "amy"
    }
}

/**
 * Moves the Marmot state amy kept unencrypted in `marmot/` ([FileStores]: MLS groups and their
 * messages, the KeyPackage bundle, publish obligations, ingest markers, the device-group records)
 * into the account's stores ([AmyMarmotStores]), once, through the stores' own interfaces, and
 * keeps the old files in `marmot/backup-<time>/`. The seed (`pq-seed.json`) and the switches stay
 * where they are: amy still reads them there.
 *
 * Runs before the account is built, so nothing reads either side meanwhile; a marker in the
 * account's directory says it ran. A failure leaves the old files in place and the marker unwritten,
 * so the next run tries again (the stores' writes are idempotent).
 */
object MarmotStoreMigration {
    private const val TAG = "MarmotStoreMigration"
    private const val MARKER = "amy-marmot-migrated"

    /** The old layout's files and directories under `marmot/`, moved to the backup afterwards. */
    private fun legacyEntries(dataDir: DataDir): List<File> =
        listOf(
            dataDir.groupsDir,
            dataDir.keyPackageBundleFile,
            dataDir.publishObligationsDir,
            dataDir.ingestDedupFile,
            File(dataDir.ingestDedupFile.parentFile, dataDir.ingestDedupFile.name + ".own-echoes"),
            dataDir.deviceGroupDir,
        )

    private fun hasData(entry: File): Boolean = if (entry.isDirectory) entry.listFiles()?.isNotEmpty() == true else entry.exists()

    /** Migrates into [accountDir] when there is anything to move; returns the backup directory, or null. */
    suspend fun migrateIfNeeded(
        dataDir: DataDir,
        accountDir: File,
        encryption: SecretEncryption,
    ): File? {
        val marker = File(accountDir, MARKER)
        if (marker.exists()) return null
        val entries = legacyEntries(dataDir).filter { hasData(it) }
        if (entries.isEmpty()) return null

        if (!accountDir.exists() && !accountDir.mkdirs()) throw IllegalStateException("could not create $accountDir")
        val dir = accountDir.toOkioPath()
        copy(dataDir, dir, encryption)
        if (!marker.createNewFile() && !marker.exists()) throw IllegalStateException("could not write $marker")

        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val backup = File(dataDir.marmotDir, "backup-$stamp")
        // Owner-only, as the unencrypted secrets it holds were.
        try {
            SecureFileIO.secureMkdirs(backup)
        } catch (e: Exception) {
            Log.w(TAG, "could not create $backup; the old Marmot files stay in place", e)
            return null
        }
        entries.forEach { entry ->
            if (!entry.renameTo(File(backup, entry.name))) Log.w(TAG) { "could not move $entry to $backup" }
        }
        return backup
    }

    private suspend fun copy(
        dataDir: DataDir,
        dir: Path,
        encryption: SecretEncryption,
    ) {
        val groupIds =
            dataDir.groupsDir
                .listFiles()
                ?.map { it.name.substringBefore('.') }
                ?.filter { id -> id.isNotEmpty() && id.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } }
                ?.toSortedSet()
                .orEmpty()

        // MLS group state.
        val oldMls = FileMlsGroupStateStore(dataDir.groupsDir)
        val newMls = EncryptedMlsGroupStateStore(dir, encryption)
        oldMls.listGroups().forEach { id ->
            oldMls.load(id)?.let { newMls.save(id, it) }
            oldMls.loadConvergenceWindow(id)?.let { newMls.saveConvergenceWindow(id, it) }
            oldMls.loadSenderRatchet(id)?.let { newMls.saveSenderRatchet(id, it) }
            oldMls.loadRetainedEpochs(id).takeIf { it.isNotEmpty() }?.let { newMls.saveRetainedEpochs(id, it) }
        }

        // Group messages and their records.
        val oldMessages = FileMarmotMessageStore(dataDir.groupsDir)
        val newMessages = EncryptedMarmotMessageStore(dir, encryption)
        groupIds.forEach { id ->
            oldMessages.loadMessages(id).forEach { newMessages.appendMessage(id, it) }
            oldMessages.loadGroupSnapshot(id)?.let { newMessages.recordGroupSnapshot(id, it) }
            oldMessages.loadExpiries(id).forEach { (event, at) -> newMessages.recordExpiry(id, event, at) }
            oldMessages.loadEpochRetentions(id).forEach { (epoch, secs) -> newMessages.recordEpochRetention(id, epoch, secs) }
            oldMessages.loadMediaSecrets(id).forEach { (epoch, secret) -> newMessages.recordMediaSecret(id, epoch, secret) }
            oldMessages.loadEpochAdmins(id).forEach { (epoch, admins) -> newMessages.recordEpochAdmins(id, epoch, admins) }
            oldMessages.loadModerationVerdicts(id).forEach { (event, ok) -> newMessages.recordModerationVerdict(id, event, ok) }
            oldMessages.loadEpochs(id).forEach { (event, epoch) -> newMessages.recordEpoch(id, event, epoch) }
        }

        // The KeyPackage bundle (its private keys).
        FileKeyPackageBundleStore(dataDir.keyPackageBundleFile).load()?.let { EncryptedKeyPackageBundleStore(dir, encryption).save(it) }

        // Publish obligations and outbound gates, by their ids.
        val newObligations = EncryptedPublishObligationStore(dir, encryption)
        dataDir.publishObligationsDir.listFiles { f -> f.isFile && f.name.endsWith(".obligation") }?.forEach { file ->
            newObligations.save(file.name.removeSuffix(".obligation"), file.readBytes())
        }
        if (dataDir.publishObligationsDir.isDirectory) {
            FilePublishObligationStore(dataDir.publishObligationsDir).loadGates().forEach { (group, gate) -> newObligations.saveGate(group, gate) }
        }

        // Ingest markers.
        val oldDedup = FileIngestDedupStore(dataDir.ingestDedupFile)
        val newDedup = AppIngestDedupStore(dir)
        oldDedup.loadAll().forEach { newDedup.mark(it) }
        oldDedup.loadOwnEchoes().forEach { newDedup.markOwnEcho(it) }

        // Device-group records (trust, private KeyPackages, small state, chat settings, pins).
        val newBlobs = EncryptedDeviceGroupBlobs(dir, encryption)
        dataDir.deviceGroupDir.listFiles { f -> f.isFile && f.name.endsWith(".bin") }?.forEach { file ->
            newBlobs.save(file.name.removeSuffix(".bin"), file.readBytes())
        }
    }
}
