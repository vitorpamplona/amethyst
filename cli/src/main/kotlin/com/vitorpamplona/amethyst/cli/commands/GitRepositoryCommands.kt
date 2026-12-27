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
import com.vitorpamplona.amethyst.commons.gitRepo.dal.repositoryCoordinateSet
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitPublicUrls
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.amethyst.commons.nip34Git.settings.GitRepositorySettings
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryMembership
import com.vitorpamplona.quartz.nip34Git.repository.NostrCloneUrl
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/**
 * `amy git announce|update|list|show` — a repository's announcement (kind 30617): publishing a new
 * one, editing your own in place, and reading one with the people who maintain it.
 */
object GitRepositoryCommands {
    private const val READ_IDLE_MS = 5_000L

    /** How many of a repository's items `show --counts` reads of each kind. */
    private const val MAX_COUNTED = 5_000

    suspend fun announce(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.flag("name") ?: return Output.error("bad_args", "git announce requires --name")
        val private = args.bool("private")
        // `--identifier` is the spelled-out alias of `--d` (the d-tag) — read
        // eagerly so passing both spellings doesn't trip rejectUnknown().
        val identifierAlias = args.flag("identifier")
        val identifier = args.flag("d") ?: identifierAlias ?: name
        val description = args.flag("description").orEmpty()
        val grasps = GitSupport.csv(args, "grasp")
        val clones = GitSupport.csv(args, "clone")
        val webs = GitSupport.csv(args, "web")
        val relays = GitSupport.csv(args, "relay")
        val earliestCommit = args.flag("earliest-commit").orEmpty()
        val hashtags = GitSupport.csv(args, "hashtag")
        val maintainers = GitSupport.csv(args, "maintainer")
        val personalFork = args.bool("personal-fork")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        requireGrasps(grasps)
        requirePublicUrls(clones + webs)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The same announcement the app's "New repository" screen writes ([NewGitRepository]).
            val template =
                NewGitRepository.build(
                    NewGitRepository.Draft(
                        name = name,
                        identifier = identifier,
                        description = description,
                        graspServers = grasps,
                        cloneUrls = clones,
                        webUrls = webs,
                        relays = relays,
                        earliestUniqueCommit = earliestCommit,
                        hashtags = hashtags,
                        maintainers = maintainers.map { ctx.requireUserHex(it) },
                        personalFork = personalFork,
                        isPrivate = private,
                    ),
                    ctx.identity.pubKeyHex,
                )
            val targets = GitSupport.announcementTargets(ctx, template.tags, args)
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "address" to Address.assemble(signed.kind, signed.pubKey, identifier),
                    "private" to private,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** A GRASP server that isn't one would be dropped from the announcement without a word. */
    internal fun requireGrasps(grasps: List<String>) = grasps.forEach { require(NewGitRepository.isValidGraspServer(it)) { "not a GRASP server: $it" } }

    /** Refuses a URL with a login in it: the announcement would give it to everyone. */
    internal fun requirePublicUrls(urls: List<String>) =
        urls.firstOrNull(GitPublicUrls::hasCredentials)?.let {
            throw IllegalArgumentException("a URL to publish carries a user name or password: pass it as ${GitPublicUrls.withoutCredentials(it)}")
        }

    /**
     * `amy git update REPO …` — your announcement with the given fields replaced and everything else
     * kept, over the newest version the relays have: the app's repository settings ([GitRepositorySettings]).
     */
    suspend fun update(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "repository")
        val name = args.flag("name")
        val description = args.flag("description")
        val clones = listFlag(args, "clone")
        val webs = listFlag(args, "web")
        val relays = listFlag(args, "relays")
        val maintainers = listFlag(args, "maintainer")
        val addMaintainers = GitSupport.csv(args, "add-maintainer")
        val removeMaintainers = GitSupport.csv(args, "remove-maintainer")
        val hashtags = listFlag(args, "hashtag")
        val defaultBranch = args.flag("default-branch")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        require(name == null || name.isNotBlank()) { "--name can't be empty" }
        requirePublicUrls(clones.orEmpty() + webs.orEmpty())
        val editsMaintainers = maintainers != null || addMaintainers.isNotEmpty() || removeMaintainers.isNotEmpty()
        val editsAnnouncement = editsMaintainers || listOf(name, description, clones, webs, relays, hashtags).any { it != null }
        if (!editsAnnouncement && defaultBranch == null) {
            return Output.error("bad_args", "git update needs something to change: --name, --description, --clone, --web, --relays, --maintainer, --add-maintainer, --remove-maintainer, --hashtag or --default-branch")
        }
        relays?.let { list -> GitRepositorySettings.problems(list.joinToString("\n"), "").firstOrNull()?.let { return Output.error("bad_args", "not a relay url: ${it.entries.joinToString(", ")}") } }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val ref = GitSupport.repositoryRef(input)
            val address = ref?.address ?: Address(GitRepositoryEvent.KIND, me, input)
            if (address.pubKeyHex != me) return Output.error("forbidden", "${address.toValue()} is announced by someone else; you can only edit your own announcement")
            val filter = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(address.dTag)))
            val stored = ctx.store.query<GitRepositoryEvent>(filter.copy(authors = listOf(me))).maxByOrNull { it.createdAt }
            val previous =
                ActionSupport.newestOwn(ctx, args, filter, stored?.repositoryRelays().orEmpty() + ref?.relays.orEmpty()) as? GitRepositoryEvent
                    ?: return Output.error("not_found", "you have announced no repository $input")

            // The state is read before anything is sent: a branch it doesn't have fails the whole command.
            val stateTemplate =
                defaultBranch?.let { branch ->
                    val repo = GitStateCommands.requireStates(GitSupport.loadRepository(ctx, address, args, READ_IDLE_MS, hints = previous.repositoryRelays()))
                    val state = GitSignedState.latest(repo.states) ?: return Output.error("not_found", "${address.toValue()} has no signed state to point HEAD in")
                    if (state.commitFor(branch) == null) return Output.error("not_found", "the signed state has no branch $branch")
                    if (state.headBranch == branch) null else GitRepositoryRefs.edit(state.event, address.dTag, emptyMap(), branch)
                }

            var announcement: GitRepositoryEvent = previous
            val fields = LinkedHashMap<String, Any?>()
            var changed = false
            if (editsAnnouncement) {
                val current = previous.maintainers().filter { it != me }
                if (editsMaintainers && previous.hasIndexedMaintainerRoles()) {
                    return Output.error("unsupported", "this announcement assigns its maintainers with role tags (M, m), which decide over the list these flags edit; change them with the client that wrote them")
                }
                val base = maintainers?.map { ctx.requireUserHex(it) } ?: current
                val removed = removeMaintainers.map { ctx.requireUserHex(it) }.toSet()
                val others = (base + addMaintainers.map { ctx.requireUserHex(it) }).filter { it !in removed }.distinct()
                val template =
                    GitRepositorySettings.edit(
                        previous = previous,
                        name = name ?: previous.name() ?: previous.dTag(),
                        description = description ?: previous.description().orEmpty(),
                        webUrls = (webs ?: previous.webs()).joinToString("\n"),
                        cloneUrls = (clones ?: previous.clones()).joinToString("\n"),
                        relays = (relays ?: previous.relays()).joinToString("\n"),
                        maintainers = others.joinToString("\n"),
                        topics = hashtags ?: previous.hashtags(),
                    )
                if (!GitRepositorySettings.isUnchanged(previous, template)) {
                    // Where the old version lives too, or a relay just dropped would keep serving it.
                    val targets = GitSupport.announcementTargets(ctx, template.tags, args) + previous.repositoryRelays()
                    val signed = ctx.signer.sign(template)
                    val ack = ctx.publish(signed, targets)
                    RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
                    announcement = signed
                    changed = true
                    fields += RawEventSupport.ackFields(ack)
                }
            }
            if (stateTemplate != null) {
                val signed = ctx.signer.sign(stateTemplate)
                val ack = ctx.publish(signed, GitSupport.announcementTargets(ctx, announcement.tags, args))
                RawEventSupport.publishGuard(ack, signed.id, mapOf("announcement_changed" to changed))?.let { return it }
                changed = true
                fields["state_event_id"] = signed.id
                fields += RawEventSupport.ackFields(ack).mapKeys { "state_${it.key}" }
            }
            Output.emit(repoSummary(announcement) + mapOf("event_id" to announcement.id, "changed" to changed, "default_branch" to defaultBranch) + fields)
            return 0
        }
    }

    /** `--flag a,b` as a list, `--flag ""` as an empty one that clears the field, and null when the flag is absent. */
    private fun listFlag(
        args: Args,
        key: String,
    ): List<String>? {
        val raw = args.flag(key)
        require(raw != null || key !in args.booleans) { "--$key needs a value (\"\" clears it)" }
        return raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    }

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        // Read-only: runs anonymously when there is no account (defaults to
        // the anonymous key, so pass a USER to list someone's repos).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val author = args.positionalOrNull(0)?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val relays = RawEventSupport.queryTargets(ctx, args)
            val received = ctx.drain(relays.associateWith { listOf(Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = listOf(author))) })
            val repos =
                received
                    .map { it.second }
                    .filterIsInstance<GitRepositoryEvent>()
                    .sortedByDescending { it.createdAt }
                    .distinctBy { it.dTag() }
                    .map { repoSummary(it) + mapOf("event_id" to it.id) }
            Output.emit(mapOf("pubkey" to author, "count" to repos.size, "repositories" to repos))
            return 0
        }
    }

    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        val counts = args.bool("counts")
        // `--relay` is read later inside fetchRepo's queryTargets.
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val loaded = GitSupport.loadRepository(ctx, ref.address, args, READ_IDLE_MS, hints = ref.relays)
            val repo = loaded?.lead ?: return Output.error("not_found", "no repository announcement found for ${args.positional(0, "repository")}")
            val state = GitSignedState.latest(loaded.states)
            Output.emit(
                repoSummary(repo) +
                    mapOf("event_id" to repo.id, "content" to repo.content) +
                    membershipFields(loaded.membership) +
                    mapOf(
                        "head" to state?.headBranch,
                        "state" to state?.event?.let { stateFields(it) },
                    ) + if (counts) openCounts(ctx, ref.address, loaded) else emptyMap(),
            )
            return 0
        }
    }

    private suspend fun openCounts(
        ctx: Context,
        address: Address,
        repo: GitSupport.LoadedRepository,
    ): Map<String, Any?> {
        val coordinates = repositoryCoordinateSet(address, repo.authority)
        val kinds = listOf(GitIssueEvent.KIND, GitPatchEvent.KIND, GitPullRequestEvent.KIND)
        val items = kinds.flatMap { GitReadCommands.loadItems(ctx, repo.relays, coordinates, it, MAX_COUNTED) }.filter { it !is GitPatchEvent || GitReadCommands.isListed(it) }
        val related = GitReadCommands.loadRelated(ctx, repo.relays, items.map { it.id })
        val open = items.filter { !GitStatuses.isClosedOrResolved(GitReadCommands.details(it, related[it.id].orEmpty(), repo.authority).status) }

        fun count(kind: Int) = open.count { it.kind == kind }
        return mapOf("open_issues" to count(GitIssueEvent.KIND), "open_patches" to count(GitPatchEvent.KIND), "open_pull_requests" to count(GitPullRequestEvent.KIND))
    }

    /** The people an announcement and its answers make members ([GitRepositoryMembership]). */
    private fun membershipFields(membership: GitRepositoryMembership): Map<String, Any?> =
        mapOf(
            "confirmed_maintainers" to membership.confirmedMaintainers,
            "confirmed_moderators" to membership.confirmedModerators,
            "invited_maintainers" to membership.invitedMaintainers,
            "invited_moderators" to membership.invitedModerators,
            "coordinates" to membership.confirmedCoordinates().map { it.toValue() },
        )

    /** A signed state as `show`, `refs` and `state` all print it: how many refs of each kind, then each ref. */
    internal fun stateFields(state: GitRepositoryStateEvent): Map<String, Any?> =
        mapOf(
            "event_id" to state.id,
            "signer" to state.pubKey,
            "created_at" to state.createdAt,
            "branches" to state.branches().size,
            "tags" to state.tagRefs().size,
            "head" to state.head(),
            "refs" to refFields(state.refs()),
        )

    internal fun refFields(refs: List<RefTag>): List<Map<String, Any?>> = refs.map { mapOf("name" to it.shortName, "kind" to it.kind.name.lowercase(), "ref" to it.name, "commit" to it.commit) }

    internal fun repoSummary(repo: GitRepositoryEvent): Map<String, Any?> =
        mapOf(
            "identifier" to repo.dTag(),
            "name" to repo.name(),
            "description" to repo.description(),
            "clone" to repo.clones(),
            "web" to repo.webs(),
            "relays" to repo.relays(),
            "maintainers" to repo.maintainers(),
            "hashtags" to repo.hashtags(),
            "address" to Address.assemble(repo.kind, repo.pubKey, repo.dTag()),
            "nostr_url" to NostrCloneUrl.build(repo.pubKey.hexToByteArray().toNpub(), repo.dTag(), repo.repositoryRelays().firstOrNull()?.url),
            "author" to repo.pubKey,
            "created_at" to repo.createdAt,
            "earliest_commit" to repo.earliestUniqueCommit(),
            "private" to repo.isPrivate(),
            "personal_fork" to repo.isPersonalFork(),
            "roles" to repo.roleRecords().map { mapOf("role" to it.role.name.lowercase(), "pubkey" to it.subject, "active" to it.isActive) },
        )
}
