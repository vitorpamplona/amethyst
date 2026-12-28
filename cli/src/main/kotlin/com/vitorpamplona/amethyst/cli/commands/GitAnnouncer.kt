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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_SERVERS
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitPublicUrls
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.amethyst.commons.nip34Git.settings.GitRepositorySettings
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip34Git.grasp.GraspServer
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.nip34Git.merge.GraspTarget
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/**
 * What `amy git init` and `amy git announce` share: the flags that describe a repository, merging them
 * into the announcement already published, and getting it to every relay it names.
 */
class GitAnnouncer private constructor(
    private val name: String?,
    private val description: String?,
    private val cloneUrls: List<String>?,
    private val webUrls: List<String>?,
    private val relays: List<String>,
    private val graspServers: List<String>,
    private val maintainers: List<String>?,
    private val hashtags: List<String>?,
    private val earliestCommit: String?,
    private val personalFork: Boolean,
    private val private: Boolean,
    val replace: Boolean,
) {
    /** What a checkout says of a repository that has no announcement yet; the flags win. */
    class Derived(
        val name: String,
        val cloneUrl: String? = null,
        val earliestCommit: String? = null,
        /** Whether a repository with no server of its own gets the user's, as `git init` promises. */
        val pickServers: Boolean = false,
        /** Whether a user without a GRASP list gets the public servers amy knows. Only on their word: it hands the repository to strangers. */
        val allowDefaultServers: Boolean = false,
    )

    class Announced(
        val event: GitRepositoryEvent,
        val ack: Map<NormalizedRelayUrl, PublishResult>,
        val targets: Set<NormalizedRelayUrl>,
        /** The announcement was already as asked: the signed one was sent again. */
        val unchanged: Boolean,
        val graspSource: String?,
        val stale: Boolean,
    ) {
        val fields: Map<String, Any?> get() =
            mapOf(
                "clone" to event.clones(),
                "relays" to event.relays(),
                "grasp" to GraspTarget.of(event).mapNotNull { GraspServer.normalize(it.cloneUrl) },
                "private" to event.isPrivate(),
                "unchanged" to unchanged,
            ) + (if (graspSource == null) emptyMap() else mapOf("grasp_source" to graspSource)) + (if (stale) mapOf("stale" to true) else emptyMap())
    }

    /** Signs (or finds) the announcement of [identifier] and publishes it. */
    suspend fun announce(
        ctx: Context,
        args: Args,
        identifier: String,
        derived: Derived,
    ): Announced {
        val me = ctx.identity.pubKeyHex
        val outbox = RawEventSupport.publishTargets(ctx, args)
        val filter = Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = listOf(me), tags = mapOf("d" to listOf(identifier)))

        suspend fun stored() = ctx.store.query<GitRepositoryEvent>(filter).maxByOrNull { it.createdAt }
        val before = stored()
        val asked = outbox + before?.repositoryRelays().orEmpty() + graspServers.mapNotNull { GraspServer.relayUrl(it)?.let(RelayUrlNormalizer::normalizeOrNull) }
        val served = ctx.drainResult(asked.associateWith { listOf(filter) }, GitSupport.RELAY_IDLE_MS).anyRelayServed
        val previous = stored()
        if (!served && !replace) {
            if (previous == null) {
                throw GitFailure("timeout", "no relay answered whether '$identifier' is already announced, and announcing it blind could replace what is published: try again, or pass --replace")
            }
            Output.warn("[git] no relay answered: building on the announcement stored here, which may be old")
        }

        if (previous != null && !replace) {
            val changes =
                GitRepositorySettings.Changes(
                    name = name,
                    description = description,
                    webUrls = webUrls,
                    cloneUrls = cloneUrls,
                    addGraspServers = graspServers,
                    addRelays = relays,
                    maintainers = maintainers?.map { ctx.requireUserHex(it) },
                    topics = hashtags,
                    earliestUniqueCommit = earliestCommit,
                    personalFork = true.takeIf { personalFork },
                    makePrivate = private,
                )
            val unchanged = GitRepositorySettings.changesNothing(previous, changes)
            // Nothing new to sign is no reason not to send it: a server it names may never have got it.
            val event = if (unchanged) previous else ctx.signer.sign(GitRepositorySettings.edit(previous, changes))
            return send(ctx, event, outbox, unchanged, "flag".takeIf { graspServers.isNotEmpty() }, stale = !served)
        }

        val clones = cloneUrls ?: listOfNotNull(derived.cloneUrl)
        val (servers, source) =
            when {
                graspServers.isNotEmpty() -> graspServers to "flag"
                derived.pickServers && clones.isEmpty() && previous == null -> serversFor(ctx, outbox, derived.allowDefaultServers)
                else -> emptyList<String>() to null
            }
        val template =
            NewGitRepository.build(
                NewGitRepository.Draft(
                    name = name ?: derived.name,
                    identifier = identifier,
                    description = description.orEmpty(),
                    graspServers = servers,
                    cloneUrls = clones,
                    webUrls = webUrls.orEmpty(),
                    relays = relays,
                    earliestUniqueCommit = (earliestCommit ?: derived.earliestCommit).orEmpty(),
                    hashtags = hashtags.orEmpty(),
                    maintainers = maintainers.orEmpty().map { ctx.requireUserHex(it) },
                    personalFork = personalFork,
                    isPrivate = private,
                ),
                me,
            )
        // Dated after the one it replaces, or relays would keep that one.
        val createdAt = maxOf(template.createdAt, (previous?.createdAt ?: 0) + 1)
        val event = ctx.signer.sign(EventTemplate<GitRepositoryEvent>(createdAt, template.kind, template.tags, template.content))
        return send(ctx, event, outbox, unchanged = false, source, stale = false)
    }

    private suspend fun send(
        ctx: Context,
        event: GitRepositoryEvent,
        outbox: Set<NormalizedRelayUrl>,
        unchanged: Boolean,
        graspSource: String?,
        stale: Boolean,
    ): Announced {
        val targets = NewGitRepository.relaysToAnnounceOn(event, outbox)
        if (targets.isEmpty()) throw GitFailure("bad_args", "a private repository is announced only on its own relays: name one with --grasp or --relay")
        val ack = ctx.publish(event, targets)
        warnRefusals(event, ack, "announcement")
        return Announced(event, ack, targets, unchanged, graspSource, stale)
    }

    /** Where to put a repository that has no server: the user's own list, else the public ones when [allowDefaults]. */
    private suspend fun serversFor(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        allowDefaults: Boolean,
    ): Pair<List<String>, String> {
        ownServers(ctx, relays)?.let { return it to "list" }
        if (allowDefaults) return DEFAULT_GRASP_SERVERS to "default"
        throw GitFailure(
            "no_servers",
            "this repository has no git server yet, and no GRASP list of yours (kind 10317) was found. Name a server with --grasp HOST or --clone URL, " +
                "take the public ones (${DEFAULT_GRASP_SERVERS.joinToString(", ")}) with --default-grasp, or announce it without one with --no-grasp",
        )
    }

    /** The user's own GRASP list (kind 10317), or null when they have none. */
    private suspend fun ownServers(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
    ): List<String>? {
        val filter = Filter(kinds = listOf(UserGraspListEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), limit = 1)
        ctx.drain(relays.associateWith { listOf(filter) }, GitSupport.RELAY_IDLE_MS)
        val list = ctx.store.query<Event>(filter).firstOrNull() as? UserGraspListEvent
        return list?.grasps()?.filter(NewGitRepository::isValidGraspServer)?.ifEmpty { null }
    }

    companion object {
        /** Reads the shared flags; the caller reads its own and runs the strict check. */
        fun of(args: Args): GitAnnouncer {
            val servers = args.listFlag("grasp")
            servers.firstOrNull { !NewGitRepository.isValidGraspServer(it) }?.let { throw BadArgs("--grasp: not a server address: '$it'") }
            val clones = args.listFlagOrNull("clone")
            val webs = args.urlListFlag("web").ifEmpty { null }
            requirePublicUrls(clones.orEmpty() + webs.orEmpty())
            return GitAnnouncer(
                name = args.flag("name")?.takeIf { it.isNotBlank() },
                description = args.flag("description"),
                cloneUrls = clones,
                webUrls = webs,
                relays = args.listFlag("relay"),
                graspServers = servers,
                maintainers = args.listFlagOrNull("maintainer"),
                hashtags = args.listFlagOrNull("hashtag"),
                earliestCommit = args.flag("earliest-commit"),
                personalFork = args.bool("personal-fork"),
                private = args.bool("private"),
                replace = args.bool("replace"),
            )
        }

        /** Refuses a URL with a login in it: the announcement would give it to everyone. */
        fun requirePublicUrls(urls: List<String>) =
            urls.firstOrNull(GitPublicUrls::hasCredentials)?.let {
                throw BadArgs("a URL to publish carries a user name or password: pass it as ${GitPublicUrls.withoutCredentials(it)}")
            }

        /** Names each GRASP server whose relay didn't take [event]: it will refuse the pushes that need it. */
        fun warnRefusals(
            event: GitRepositoryEvent,
            ack: Map<NormalizedRelayUrl, PublishResult>,
            what: String,
        ) {
            GraspTarget.of(event).map { it.relay }.distinct().forEach { relay ->
                val result = ack[relay]
                if (result?.accepted != true) {
                    Output.warn("[git] GRASP server ${relay.url} did not take the $what (${result?.message ?: "not reached"}): it will refuse pushes until it does. Run this again to retry.")
                }
            }
        }

        fun coordinate(event: GitRepositoryEvent): String = Address.assemble(event.kind, event.pubKey, event.dTag())
    }
}
