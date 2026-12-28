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

import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.OptionalSignInPolicy
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.RelayInfo
import com.vitorpamplona.geode.RequestLogEntry
import com.vitorpamplona.geode.RequestLogPolicy
import com.vitorpamplona.geode.ServedAddresses
import com.vitorpamplona.geode.SignInPolicy
import com.vitorpamplona.geode.config.RelayIdentity
import com.vitorpamplona.geode.config.RuntimeConfig
import com.vitorpamplona.geode.config.RuntimeConfigData
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.geode.grasp.GitAccess
import com.vitorpamplona.geode.grasp.GraspAnnouncementPolicy
import com.vitorpamplona.geode.grasp.GraspGitHost
import com.vitorpamplona.geode.grasp.GraspRules
import com.vitorpamplona.quartz.buzz.relay.BuzzMembershipPolicy
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.IRelayPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.VerifyPolicy
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.NdjsonImportExport
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.json.JsonPrimitive
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import com.vitorpamplona.geode.StoreFactory as RelayStoreFactory

/** The relay of one `amy serve`, up and answering. Closing it stops the server and forgets what was temporary. */
class ServedRelay private constructor(
    val addresses: ServedAddresses,
    val port: Int,
    val engine: RelayEngine,
    val server: KtorRelay,
    val git: GraspGitHost?,
    val gitRoot: File?,
    /** What `--events` loaded, null without it. */
    val imported: NdjsonImportExport.ImportStats?,
    private val temporary: List<File>,
) : AutoCloseable {
    override fun close() {
        // Each on its own: a server that fails to stop must not leave a database open.
        val _ = runCatching { server.stop(gracePeriodMillis = STOP_GRACE_MS, timeoutMillis = STOP_TIMEOUT_MS) }
        val _ = runCatching { engine.close() }
        temporary.forEach(::discard)
    }

    /** Events that could not be stored, so the relay would run without part of what it was given. */
    class ImportFailed(
        message: String,
    ) : IOException(message)

    companion object {
        private const val TAG = "ServedRelay"
        private const val PORT_TRIES = 5
        private const val STOP_GRACE_MS = 5_000L
        private const val STOP_TIMEOUT_MS = 10_000L
        private const val CRITERIA_ANY = "any repository announcement is accepted"
        private const val CRITERIA_LISTED = "repository announcements that list this server in both their clone and relays tags"

        /**
         * Starts the relay. Everything that can be wrong with [options] fails here, before the port
         * opens, and [onRequest] and [onGit] hear of requests under `--log`.
         */
        suspend fun start(
            options: ServeOptions,
            admins: Set<HexKey>,
            members: Set<HexKey> = emptySet(),
            onRequest: ((RequestLogEntry) -> Unit)? = null,
            onGit: ((GitAccess) -> Unit)? = null,
        ): ServedRelay {
            val events = options.events?.let(EventsFile::open)
            try {
                if (options.port != 0) return startOn(options.port, options, admins, members, events, onRequest, onGit)
                // The relay's address holds its port, so it is chosen before the relay is built. It is
                // free again until the server binds it, and another process may be quicker.
                repeat(PORT_TRIES - 1) {
                    try {
                        return startOn(freePort(options.host), options, admins, members, events, onRequest, onGit)
                    } catch (e: BindException) {
                        Log.d(TAG) { "the picked port was taken: ${e.message}" }
                    }
                }
                return startOn(freePort(options.host), options, admins, members, events, onRequest, onGit)
            } finally {
                events?.close()
            }
        }

        private fun freePort(host: String): Int = ServerSocket(0, 1, InetAddress.getByName(ServedAddresses.bareHost(host))).use { it.localPort }

        private suspend fun startOn(
            port: Int,
            options: ServeOptions,
            admins: Set<HexKey>,
            members: Set<HexKey>,
            events: EventsFile?,
            onRequest: ((RequestLogEntry) -> Unit)?,
            onGit: ((GitAccess) -> Unit)?,
        ): ServedRelay {
            val addresses = ServedAddresses.of(options.host, port, options.path, options.urls)
            val rules = if (options.servesGit && !options.anyRepository) GraspRules(addresses) else null
            val policies = policies(options, addresses, members, rules, onRequest)
            val config = runtimeConfig(options, info(options, addresses))
            val url = addresses.primary
            // Without a SQLite library even the in-memory store is out, so a temporary folder stands in for it.
            val hasSqlite = NativeLibrary.SQLITE.isBundled()
            val scratch = if (hasSqlite || options.db != null) null else Files.createTempDirectory("amy-serve").toFile()
            val temporary = listOfNotNull(scratch).toMutableList()
            val relayKey = RelayIdentity.resolve(StaticConfig.IdentitySection(), needed = options.membership, stateFile = options.stateFile)
            val store =
                if (hasSqlite) {
                    // In memory without --db.
                    RelayStoreFactory.open(StaticConfig(), url, options.search, dbOverride = options.db)
                } else {
                    fileStore(url, options.db?.let(::File) ?: checkNotNull(scratch), options.search)
                }
            val engine =
                RelayEngine(
                    url,
                    store = store,
                    runtimeConfig = config,
                    policyBuilder = policies,
                    adminPubkeys = admins,
                    relayKey = relayKey,
                    membership = options.membership,
                )
            try {
                val imported = events?.importInto(engine.store, options.verifyEvents)
                if (imported != null && imported.failed > 0) {
                    throw ImportFailed("${imported.failed} of the ${imported.read} events could not be stored")
                }
                val temporaryGit = if (options.temporaryGit) Files.createTempDirectory("amy-grasp").toFile().also(temporary::add) else null
                val gitRoot = temporaryGit ?: options.gitRoot?.let { File(it).absoluteFile }
                val git = gitRoot?.let { gitHost(it, engine, addresses, rules, onGit) }
                val server =
                    KtorRelay(
                        relay = engine,
                        host = options.host,
                        port = port,
                        path = options.path,
                        extensions = listOfNotNull(git),
                        alternateUrls = addresses.alternates,
                        nip11Extras =
                            if (git == null) {
                                emptyMap()
                            } else {
                                mapOf("repo_acceptance_criteria" to JsonPrimitive(if (rules == null) CRITERIA_ANY else CRITERIA_LISTED))
                            },
                    ).start()
                return ServedRelay(addresses, port, engine, server, git, gitRoot, imported, temporary)
            } catch (e: Exception) {
                engine.close()
                temporary.forEach(::discard)
                throw e
            }
        }

        /**
         * What each connection goes through. `VerifyPolicy` is always there and before anything that
         * reads who signed in: nothing else checks EVENT or AUTH signatures, so without it the relay
         * stores forged events and takes a forged AUTH.
         */
        private fun policies(
            options: ServeOptions,
            addresses: ServedAddresses,
            members: Set<HexKey>,
            rules: GraspRules?,
            onRequest: ((RequestLogEntry) -> Unit)?,
        ): () -> IRelayPolicy =
            {
                var policy: IRelayPolicy = VerifyPolicy
                policy =
                    when {
                        // One address until quartz's BuzzMembershipPolicy takes a set of them.
                        options.buzz -> policy + BuzzMembershipPolicy(addresses.primary, members)

                        options.auth == ServeAuth.REQUIRED -> policy + SignInPolicy(addresses.all)

                        options.auth == ServeAuth.OPTIONAL -> policy + OptionalSignInPolicy(addresses.all)

                        else -> policy
                    }
                if (rules != null) policy += GraspAnnouncementPolicy(rules)
                // First, or a refusal by another policy would keep the frame out of the log.
                if (onRequest != null) policy = RequestLogPolicy(onRequest) + policy
                policy
            }

        /**
         * What admins changed in earlier runs, from the state file, else [info]. The NIP-11 document kept
         * there is the one of the last run, so what this run decides about it is written over.
         */
        private fun runtimeConfig(
            options: ServeOptions,
            info: Nip11RelayInformation,
        ): RuntimeConfig {
            val config = RuntimeConfig(file = options.stateFile?.let(::File), seed = RuntimeConfigData(info = info))
            val saved = config.load() ?: return config
            val document = saved.info
            val now =
                if (document == null || options.infoFile != null) {
                    info
                } else {
                    val limitation = document.limitation ?: RelayInformationLimitation()
                    document.copy(
                        limitation =
                            limitation.copy(
                                max_message_length = options.maxMessageLength ?: limitation.max_message_length,
                                auth_required = info.limitation?.auth_required,
                            ),
                        supported_nips = info.supported_nips,
                        supported_grasps = info.supported_grasps,
                    )
                }
            if (now != document) config.save(saved.copy(info = now))
            return config
        }

        /** The NIP-11 document: `--info`'s or geode's own, plus what these options change about the relay. */
        private fun info(
            options: ServeOptions,
            addresses: ServedAddresses,
        ): Nip11RelayInformation {
            val base =
                if (options.infoFile != null) {
                    RelayInfo.fromFile(File(options.infoFile)).document
                } else {
                    RelayInfo.default(addresses.primary).document.let { if (options.search) it else it.copy(supported_nips = it.supported_nips?.minus("50")) }
                }
            val requiresAuth = options.auth == ServeAuth.REQUIRED && !options.buzz
            val limitation =
                if (options.maxMessageLength == null && !requiresAuth) {
                    base.limitation
                } else {
                    (base.limitation ?: RelayInformationLimitation()).let {
                        it.copy(
                            max_message_length = options.maxMessageLength ?: it.max_message_length,
                            auth_required = if (requiresAuth) true else it.auth_required,
                        )
                    }
                }
            if (!options.servesGit) return base.copy(limitation = limitation)
            return base.copy(
                limitation = limitation,
                supported_nips = (base.supported_nips.orEmpty() + "34").distinct().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE },
                // Not GRASP-08: its git half is enforced here, but this relay also serves a private
                // repository's events to anyone, and a client that trusted the claim would send them.
                supported_grasps = listOf("GRASP-01"),
            )
        }

        private fun gitHost(
            root: File,
            engine: RelayEngine,
            addresses: ServedAddresses,
            rules: GraspRules?,
            onGit: ((GitAccess) -> Unit)?,
        ): GraspGitHost {
            if (!root.mkdirs() && !root.isDirectory) throw BadArgs("cannot create --git-root $root")
            return GraspGitHost(
                root = root,
                store = engine.store,
                publicBase = { addresses.httpRoots.first() },
                alternateBases = { addresses.httpRoots },
                rules = rules,
                onAccess = onGit,
            )
        }

        /** geode's file store, for a platform with no SQLite library: a relay that works, only slower. */
        private fun fileStore(
            url: NormalizedRelayUrl,
            folder: File,
            fullTextSearch: Boolean,
        ): IEventStore {
            if (folder.isFile) {
                throw UnsupportedPlatform("SQLite has no build for ${NativeLibrary.platform()}, so amy can't open $folder; give --db a folder to keep the events as files")
            }
            System.err.println("[serve] SQLite has no build for ${NativeLibrary.platform()}: keeping events as files in $folder")
            return RelayStoreFactory.open(
                config = StaticConfig(database = StaticConfig.DatabaseSection(backend = "fs")),
                relay = url,
                fullTextSearch = fullTextSearch,
                dbOverride = folder.absolutePath,
            )
        }

        private fun discard(directory: File) {
            if (!FileSystem.SYSTEM.deleteRecursivelyQuietly(directory.toOkioPath())) Log.w(TAG) { "could not delete $directory" }
        }
    }
}
