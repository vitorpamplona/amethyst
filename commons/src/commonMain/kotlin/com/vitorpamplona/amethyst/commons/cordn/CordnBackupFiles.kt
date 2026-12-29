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
package com.vitorpamplona.amethyst.commons.cordn

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnBackup
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.cordn.client.CordnLocalState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * The passphrase-sealed backup of the cordn stores on disk, and deleting them.
 *
 * The sibling of [CordnMigrationStores]: a backup stays with its owner and does not stand the
 * device down, a migration goes through a server and does. Shared by the app and `amy`, so a file
 * one writes is one the other restores.
 */
object CordnBackupFiles {
    /**
     * Seals everything a replacement device would need for [configs].
     *
     * Reads the stores rather than open sessions, so a coordinator that could not be reached today
     * is still in it. [guard] runs around each group's reads ([CordnLocalState.read]): a process
     * with sessions open passes its registry's `whileIdle`, so no save lands between a group's
     * state and its cursor.
     */
    suspend fun export(
        root: Path,
        accountPubKey: HexKey,
        cipher: CordnBlobCipher,
        configs: List<CoordinatorConfig>,
        passphrase: String,
        fileSystem: FileSystem = platformFileSystem,
        guard: suspend (coordinatorPubKey: HexKey, gid: String, read: suspend () -> Unit) -> Unit = { _, _, read -> read() },
    ): ByteArray {
        val state = CordnLocalState.read(configs.map { it.pubKey }, guard) { CordnMigrationStores.storesFor(root, accountPubKey, cipher, fileSystem, it) }
        return CordnBackup.seal(CordnBackup.Archive.of(accountPubKey, configs, state), passphrase)
    }

    /**
     * Opens [sealed], refusing another account's: its MLS state names somebody else in every
     * credential, so each Commit made from it would be rejected by the rest of the group. Throws
     * on a wrong passphrase or a damaged file. Changes nothing on disk.
     */
    fun open(
        sealed: ByteArray,
        passphrase: String,
        accountPubKey: HexKey,
    ): CordnBackup.Archive {
        val archive = CordnBackup.open(sealed, passphrase)
        require(archive.accountPubKey == accountPubKey) { "this backup belongs to a different account" }
        return archive
    }

    /**
     * Replaces this device's cordn tree with [archive]'s, returning the coordinator list to start.
     *
     * **Replaces, and is not a merge.** A `gid` present in both that ended up half from each would
     * fork the group. The handoff marker goes with the old tree. The new one is written beside it
     * and then takes its place, so a full disk or a crash on the way leaves one of them whole;
     * throws, with the old one in place, when it can't be done.
     */
    suspend fun restore(
        root: Path,
        accountPubKey: HexKey,
        cipher: CordnBlobCipher,
        archive: CordnBackup.Archive,
        fileSystem: FileSystem = platformFileSystem,
    ): List<CoordinatorConfig> {
        require(archive.accountPubKey == accountPubKey) { "this backup belongs to a different account" }

        val live = CordnStorageLayout.accountDirectoryFor(root, accountPubKey)
        val parent = checkNotNull(live.parent)
        val staging = parent / "restore-$accountPubKey"
        val replaced = parent / "replaced-$accountPubKey"
        // A swap that stopped half way left the old tree here, and it is the only one.
        if (!fileSystem.exists(live) && fileSystem.exists(replaced)) fileSystem.atomicMove(replaced, live)
        clear(fileSystem, staging)
        clear(fileSystem, replaced)

        fileSystem.createDirectories(staging)
        val built = CordnStorageLayout.accountDirectoryFor(staging, accountPubKey)
        try {
            fileSystem.createDirectories(built)
            CordnLocalState.write(archive.toLocalState()) { CordnMigrationStores.storesFor(staging, accountPubKey, cipher, fileSystem, it) }
        } catch (e: Exception) {
            fileSystem.deleteRecursivelyQuietly(staging)
            throw e
        }
        if (fileSystem.exists(live)) fileSystem.atomicMove(live, replaced)
        try {
            fileSystem.atomicMove(built, live)
        } catch (e: IOException) {
            if (fileSystem.exists(replaced)) fileSystem.atomicMove(replaced, live)
            throw e
        }
        fileSystem.deleteRecursivelyQuietly(staging)
        if (!fileSystem.deleteRecursivelyQuietly(replaced) && fileSystem.exists(replaced)) Log.w("CordnBackupFiles") { "could not delete the replaced cordn state in $replaced" }
        return archive.coordinators
    }

    private fun clear(
        fileSystem: FileSystem,
        path: Path,
    ) {
        if (!fileSystem.deleteRecursivelyQuietly(path) && fileSystem.exists(path)) throw IOException("could not delete $path")
    }

    /**
     * Deletes everything stored for one coordinator: ratchet trees, cursors, messages and the
     * KeyPackage private halves. Its groups can only be entered again by a fresh invitation.
     */
    fun purge(
        root: Path,
        accountPubKey: HexKey,
        coordinatorPubKey: HexKey,
        fileSystem: FileSystem = platformFileSystem,
    ) = fileSystem.deleteRecursivelyQuietly(CordnStorageLayout.directoryFor(root, accountPubKey, coordinatorPubKey))
}
