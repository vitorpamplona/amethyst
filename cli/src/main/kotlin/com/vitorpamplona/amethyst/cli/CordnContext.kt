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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.stores.GroupStateLock
import com.vitorpamplona.amethyst.commons.cordn.CordnBackupFiles
import com.vitorpamplona.amethyst.commons.cordn.CordnStorageLayout
import com.vitorpamplona.amethyst.commons.cordn.FileBackedCordnScopeFactory
import com.vitorpamplona.amethyst.commons.cordn.FileCordnCoordinatorStore
import com.vitorpamplona.amethyst.commons.cordn.FileCordnHandoffStore
import com.vitorpamplona.amethyst.commons.cordn.coordinatorRelayPool
import com.vitorpamplona.cordn.appGroupRef.CordnGroupRef
import com.vitorpamplona.cordn.client.CoordinatorConfig
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.cordn.client.CordnCoordinatorRegistry
import com.vitorpamplona.cordn.client.CordnHandoffState
import com.vitorpamplona.cordn.client.CordnLinks
import com.vitorpamplona.cordn.client.CordnSession
import com.vitorpamplona.cordn.client.KeyedCordnBlobCipher
import com.vitorpamplona.cordn.client.remove
import com.vitorpamplona.cordn.client.upsert
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * cordn wiring for the CLI, split out of [Context] the way [CashuContext] is
 * and built lazily, so a run that never says `cordn` opens no transport and
 * generates no blob key.
 *
 * Everything below this class is shared: the registry, the manager, the
 * stores, and `CordnLinks` are the same objects the Android app runs. What is
 * here is the three things a CLI has to answer differently.
 *
 * **Where the blob key comes from.** Android hides it in the KeyStore; a CLI
 * has nowhere comparable, so it is a 0600 file beside the blobs. See
 * [DataDir.cordnBlobKeyFile] for what that does and does not protect.
 *
 * **There is no sync loop.** Each invocation is a process: it opens a
 * session, does one thing, and exits. `CordnSyncLoop` is for a front end that
 * stays running, and a CLI that started one would hang. So a `fetch` verb
 * drains explicitly and the cursor on disk is what carries continuity between
 * runs — which is exactly the primitive `spec/02.md` §7 says a cursor is.
 *
 * **A coordinator has to be named.** The app has a screen listing them; here
 * `--coordinator` selects one, and is optional only while exactly one is
 * remembered. Guessing would be worse than asking: a `gid` means nothing
 * outside the coordinator that issued it (`spec/00.md` §4), so the wrong
 * coordinator is not a slower answer, it is an answer about a different
 * group.
 */
class CordnContext(
    private val ctx: Context,
) {
    private val accountPubKey: HexKey get() = ctx.identity.pubKeyHex

    /**
     * Keeps other amy processes out of this account's cordn state, `<account>/cordn.lock`, from the
     * first cordn call of a run until it ends: every cordn verb reads the state, changes it and exits.
     * `cordn watch` makes a run of each of its slices.
     */
    private val lock =
        GroupStateLock(File(ctx.dataDir.root, "cordn.lock")) {
            listOf(CordnStorageLayout.accountDirectoryFor(migrationRoot, accountPubKey).toFile())
        }

    init {
        // Like `Context.marmot`: read as a property, once per run.
        runBlocking(Dispatchers.IO) { lock.acquire() }
    }

    /** Lets the next command at the cordn state; called when the run ends. */
    fun release() = lock.release()

    private val cipher: CordnBlobCipher by lazy { KeyedCordnBlobCipher(blobKey()) }

    /**
     * Whether this home handed its groups to another device: the same flag, in the same file, as
     * the app's. `amy` has no sync loop to stop, but two homes holding one leaf and both
     * committing fork the ratchet tree as surely as two phones do, so after `migrate export` the
     * registry refuses to open a session here until `migrate resume`.
     */
    val handoff: CordnHandoffState by lazy {
        CordnHandoffState(FileCordnHandoffStore(CordnStorageLayout.accountDirectoryFor(migrationRoot, accountPubKey)))
    }

    private var handoffRestored = false

    private val registry: CordnCoordinatorRegistry by lazy {
        CordnCoordinatorRegistry(
            accountPubKey = accountPubKey,
            scopes =
                FileBackedCordnScopeFactory(
                    root = migrationRoot,
                    cipher = cipher,
                    links = CordnLinks.over(ctx.signer) { relays -> coordinatorRelayPool(ctx.client, relays) },
                ),
            handoff = handoff,
            proofSigner = ctx.signer,
        )
    }

    /** Reads the handoff flag off disk once per run, before the first session opens. */
    suspend fun restoreHandoff(): CordnHandoffState {
        if (!handoffRestored) {
            handoff.restore()
            handoffRestored = true
        }
        return handoff
    }

    private val coordinatorStore by lazy {
        FileCordnCoordinatorStore(
            CordnStorageLayout.accountDirectoryFor(migrationRoot, accountPubKey),
            cipher,
        )
    }

    /** Every coordinator this account has been told about, in the order added. */
    suspend fun coordinators(): List<CoordinatorConfig> = coordinatorStore.load()

    /**
     * Adds [config], replacing any entry for the same pubkey.
     *
     * Keyed by pubkey because that IS the coordinator's identity (§8.5) — a
     * second entry for the same key with different relays is a corrected
     * address, not a second coordinator.
     */
    suspend fun remember(config: CoordinatorConfig) = coordinatorStore.upsert(config)

    suspend fun forget(coordinatorPubKey: HexKey): Boolean {
        if (!coordinatorStore.remove(coordinatorPubKey)) return false
        registry.forget(coordinatorPubKey)
        return true
    }

    /** The live session for [config], restored from disk. */
    suspend fun session(config: CoordinatorConfig): CordnSession {
        restoreHandoff()
        return registry.session(config).also {
            it.manager.restore()
            it.keyPackages.restore()
        }
    }

    /** The root the cordn tree is laid out under, for the stores and the migration verbs. */
    val migrationRoot: Path get() = ctx.dataDir.root.toOkioPath()

    /** The at-rest cipher, so a migration can read and write the same blobs. */
    val blobCipher: CordnBlobCipher get() = cipher

    /** Replaces the remembered coordinator list, after adopting a migration. */
    suspend fun replaceCoordinators(configs: List<CoordinatorConfig>) = coordinatorStore.save(configs)

    /**
     * Picks the coordinator a command should act on.
     *
     * `--coordinator` wins. With no flag and exactly one remembered, that one
     * is used; with none or several, the caller is asked rather than guessed
     * at. `--relay` is accepted alongside a pubkey so a first call can name a
     * coordinator that is not remembered yet — that is how `coordinator add`
     * and a one-shot `--coordinator … --relay …` are the same code path.
     */
    suspend fun resolve(args: Args): CoordinatorConfig {
        val requested = coordinatorFlag(args)
        val relays = relayFlag(args)
        val known = coordinators()

        if (requested == null) {
            if (relays.isNotEmpty()) throw CordnArgException("--relay needs --coordinator to belong to")
            return when (known.size) {
                0 -> {
                    throw CordnArgException("no coordinator known yet: amy cordn coordinator add --coordinator PK --relay URL")
                }

                1 -> {
                    known.single()
                }

                else -> {
                    throw CordnArgException(
                        "several coordinators known, name one with --coordinator: " +
                            known.joinToString(", ") { it.pubKey.take(8) },
                    )
                }
            }
        }

        val remembered = known.firstOrNull { it.pubKey == requested }
        if (relays.isEmpty()) {
            return remembered
                ?: throw CordnArgException("coordinator $requested is not known here; add --relay to reach it")
        }
        // A coordinator named with relays is reachable whether or not it was
        // remembered, and the relays given now are the current ones.
        return (remembered ?: CoordinatorConfig(pubKey = requested, relays = relays)).copy(relays = relays)
    }

    /** `--coordinator`, as hex, npub or nprofile; null when it was not given. */
    fun coordinatorFlag(args: Args): HexKey? = args.flag("coordinator")?.let { coordinatorKey(it) }

    /** A coordinator's pubkey in hex, from hex, npub or nprofile. */
    fun coordinatorKey(input: String): HexKey =
        decodePublicKeyAsHexOrNull(input.trim())?.takeIf { it.isValid() }
            ?: throw CordnArgException("not a coordinator public key (hex, npub or nprofile): $input")

    /**
     * The coordinator a `cordn1…` [ref] names, which is the only one its `gid` means anything to.
     *
     * A remembered one keeps its label and its relays, with the ref's added. Null when the ref
     * names no coordinator, which the spec allows: then the caller has to say. A ref that names
     * one this home does not know and gives no relay for it cannot be reached.
     */
    suspend fun fromRef(ref: CordnGroupRef): CoordinatorConfig? {
        val pubKey = ref.coordinatorPubKey ?: return null
        val offered = CoordinatorConfig.from(ref)
        val known = coordinators().firstOrNull { it.pubKey == pubKey }
        return when {
            known != null -> known.copy(relays = (known.relays + offered?.relays.orEmpty()).distinct())
            offered != null -> offered
            else -> throw CordnArgException("the reference names coordinator $pubKey but no relay to reach it; add --coordinator $pubKey --relay URL")
        }
    }

    /**
     * Forgets [coordinatorPubKey] and deletes everything stored for it: the groups, their messages
     * and the KeyPackage private halves. Returns whether it was remembered.
     */
    suspend fun purge(coordinatorPubKey: HexKey): Boolean {
        val known = forget(coordinatorPubKey)
        CordnBackupFiles.purge(migrationRoot, accountPubKey, coordinatorPubKey)
        return known
    }

    /** Whether anything is stored for [coordinatorPubKey]; `forget` keeps it, `purge` does not. */
    fun hasStateFor(coordinatorPubKey: HexKey): Boolean = CordnStorageLayout.directoryFor(migrationRoot, accountPubKey, coordinatorPubKey).toFile().exists()

    /** `--relay URL[,URL…]`; the flag map collapses repeats, so they arrive comma-separated. */
    fun relayFlag(args: Args): List<NormalizedRelayUrl> =
        args
            .valueFlag("relay")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
            .map { url ->
                RelayUrlNormalizer.normalizeOrNull(url) ?: throw CordnArgException("not a relay URL: $url")
            }

    suspend fun close() = registry.close()

    /**
     * Reads the blob key, generating one on first use.
     *
     * Not derived from the account key on purpose. A derivation would mean a
     * bunker-backed identity — which has no local private key at all — could
     * not use cordn, and it would tie every blob to a key the user may rotate.
     */
    private fun blobKey(): ByteArray {
        val file = ctx.dataDir.cordnBlobKeyFile
        if (file.exists()) {
            val bytes = file.readBytes()
            require(bytes.size == KeyedCordnBlobCipher.KEY_LENGTH) {
                "$file is ${bytes.size} bytes, expected ${KeyedCordnBlobCipher.KEY_LENGTH}"
            }
            return bytes
        }
        return KeyedCordnBlobCipher.newKey().also { SecureFileIO.writeBytesAtomic(file, it) }
    }
}

/** A bad-args failure a command turns into `Output.error("bad_args", …)`. */
class CordnArgException(
    message: String,
) : IllegalArgumentException(message)
