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
import com.vitorpamplona.amethyst.commons.nip34Git.create.NewGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.health.GitRepositoryHealth
import com.vitorpamplona.amethyst.commons.nip34Git.health.GitRepositoryHealth.isBehind
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitManagedRemotes
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitMissingException
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitCheckout
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.settings.GitRepositorySettings
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip34Git.git.GitSmartHttpTransport
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.grasp.GraspServer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy git status|sync` — whether every GRASP server of a repository has what its maintainers signed
 * ([GitRepositoryHealth]), and sending the signed events again to the ones that don't. Neither signs,
 * except `sync --from-config`, which announces the edits made in nak's `nip34.json`.
 */
object GitHealthCommands {
    private class Judged(
        val repo: GitSupport.LoadedRepository,
        val state: GitRepositoryStateEvent?,
        val servers: List<GitRepositoryHealth.Server>,
    )

    private suspend fun judge(
        ctx: Context,
        repoArg: GitRepoArg,
        args: Args,
    ): Judged {
        val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args, withStates = true)
        repo.requireLead(repoArg.text)
        val state = GitSignedState.latest(repo.states)?.event
        val auth = if (ctx.anonymous) null else repo.httpAuth(ctx)
        val transport = GitSmartHttpTransport(OkHttpGitTransport { ctx.okhttp }, auth)
        val advertised =
            coroutineScope {
                GitRepositoryHealth
                    .serversOf(repo.confirmed)
                    .map { (target, _) -> async { target.cloneUrl to liveRefs(transport, target.cloneUrl) } }
                    .awaitAll()
                    .toMap()
            }
        return Judged(repo, state, GitRepositoryHealth.of(repo.confirmed, state, repo.seen, repo.answered, advertised))
    }

    private suspend fun liveRefs(
        transport: GitSmartHttpTransport,
        cloneUrl: String,
    ): GitRepositoryHealth.Advertised =
        try {
            GitRepositoryHealth.Advertised(transport.lsRefs(cloneUrl, transport.fetchCapabilities(cloneUrl)).associate { it.name to it.oid })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GitRepositoryHealth.Advertised(null, e.message ?: e.toString())
        }

    private fun summary(server: GitRepositoryHealth.Server): Map<String, Any?> =
        mapOf(
            "server" to (GraspServer.normalize(server.target.cloneUrl) ?: server.target.cloneUrl),
            "clone_url" to server.target.cloneUrl,
            "relay" to server.target.relay.url,
            "healthy" to server.isHealthy,
            "announcement" to nameOf(server.announcement),
            "state" to server.state?.let(::nameOf),
            "refs" to
                server.refs?.map {
                    mapOf("name" to it.name, "status" to it.state.name.lowercase(), "signed" to it.signed, "actual" to it.actual)
                },
            "unsigned_refs" to server.unsigned,
            "error" to server.error,
        )

    private fun nameOf(copy: GitRepositoryHealth.Copy) = copy.name.lowercase()

    /** The checkout this runs in when it is one of [repo]'s, else null. */
    private fun checkoutOf(
        args: Args,
        repo: GitSupport.LoadedRepository,
        source: String,
    ): File? {
        val checkout = LocalGitCheckout(GitLocal.git)
        return try {
            val root = checkout.root(GitLocal.dir(args.flag("repo"))) ?: return null
            // Named by a NIP-05 address it has no key to compare; then it is this one only if it is what named the repository.
            val named = checkout.find(root)?.name ?: return null
            root.takeIf { named.address?.let { it == repo.address } ?: (source != "argument" && source != "flag") }
        } catch (_: GitMissingException) {
            null
        }
    }

    /** `amy git status [REPO]`. */
    suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args)
        RawEventSupport.rejectUnknown(args)
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val judged = judge(ctx, repoArg, args)
            val repo = judged.repo
            val lead = repo.requireLead(repoArg.text)
            Output.emit(
                mapOf(
                    "repository" to repo.address.toValue(),
                    "named_by" to repoArg.source,
                    "name" to lead.name(),
                    "announcement_id" to lead.id,
                    "state_event_id" to judged.state?.id,
                    "head" to judged.state?.head(),
                    "healthy" to judged.servers.all { it.isHealthy },
                    "servers" to judged.servers.map(::summary),
                    "checkout" to checkoutOf(args, repo, repoArg.source)?.let { checkoutSummary(it, judged.state, lead) },
                ) + (if (repo.stale || !repo.statesServed) mapOf("stale" to true) else emptyMap()),
            )
            return 0
        }
    }

    /** Where the checked out branch stands against the commit signed for it. */
    private fun checkoutSummary(
        root: File,
        state: GitRepositoryStateEvent?,
        lead: GitRepositoryEvent,
    ): Map<String, Any?> {
        val local = LocalGitRepository(GitLocal.git, root)
        val branch = local.currentBranch()
        val signed = branch?.let { name -> state?.branches()?.firstOrNull { it.shortName == name }?.commit }
        val here = signed?.takeIf(local::hasCommit)
        val counts = here?.let { local.aheadBehind("HEAD", it) }
        return mapOf(
            "dir" to root.path,
            "branch" to branch,
            "commit" to local.commitOf("HEAD"),
            "dirty" to local.isDirty(),
            "signed_commit" to signed,
            // The commit itself may not have been fetched yet, and then neither number is known.
            "fetched" to signed?.let { here != null },
            "ahead" to counts?.first,
            "behind" to counts?.second,
            "config_differs" to configDifferences(root, lead),
        )
    }

    /** The fields of the checkout's `nip34.json` that say something else than the announcement. */
    private fun configDifferences(
        root: File,
        lead: GitRepositoryEvent,
    ): List<String> =
        LocalGitCheckout(GitLocal.git)
            .nakDifferences(root, lead)
            ?.keys
            .orEmpty()
            .sorted()

    /** `amy git sync [REPO] [--from-config] [--dry-run]`. */
    suspend fun sync(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args)
        val fromConfig = args.bool("from-config")
        val dryRun = args.bool("dry-run")
        val timeout = args.longFlagOrNull("timeout", min = 1)
        RawEventSupport.rejectUnknown(args)

        (if (fromConfig) Context.open(dataDir) else Context.openOrAnonymous(dataDir)).use { ctx ->
            ctx.prepare()
            var judged = judge(ctx, repoArg, args)
            val root = checkoutOf(args, judged.repo, repoArg.source)
            var announced: Map<String, Any?> = emptyMap()
            if (fromConfig) {
                val lead = judged.repo.requireLead(repoArg.text)
                val changed = announceConfig(ctx, root, lead, judged.repo, dryRun)
                announced = changed
                // The servers are judged again, now against the new announcement.
                if ("announced_event_id" in changed) judged = judge(ctx, repoArg, args)
            }
            val repo = judged.repo
            val lead = repo.requireLead(repoArg.text)
            if (repo.stale && !dryRun) return Output.error("timeout", "no relay of the repository answered, so which servers lack its events is unknown: try again")

            var asked = 0
            var taken = 0
            val servers =
                judged.servers.map { server ->
                    val lacking =
                        listOfNotNull(
                            (server.announced as Event).takeIf { server.announcement.isBehind }?.let { "announcement" to it },
                            judged.state?.takeIf { server.state?.isBehind == true }?.let { "state" to it },
                        )
                    // The announcement first: a server takes no state for a repository it doesn't know.
                    val results =
                        lacking.map { (what, event) ->
                            asked++
                            val ack = if (dryRun) null else ctx.publish(event, setOf(server.target.relay))[server.target.relay]
                            if (ack?.accepted == true) taken++
                            mapOf("event" to what, "event_id" to event.id, "sent" to !dryRun, "accepted" to ack?.accepted, "reason" to ack?.message?.ifEmpty { null })
                        }
                    summary(server) + mapOf("sent" to results)
                }
            val differing = root?.let { configDifferences(it, lead) }.orEmpty()
            if (differing.isNotEmpty() && !fromConfig) {
                System.err.println("[git] nip34.json differs from the announcement (${differing.joinToString(", ")}): `amy git sync --from-config` announces the file's version")
            }
            val fetched = if (root == null || dryRun) null else fetchHere(ctx, repo, root, timeout, judged.state)
            val result =
                mapOf(
                    "repository" to repo.address.toValue(),
                    "dry_run" to dryRun,
                    "sent" to (if (dryRun) 0 else asked),
                    "accepted" to taken,
                    "servers" to servers,
                    "config_differs" to differing,
                ) + announced + (if (fetched == null) emptyMap() else mapOf("fetched" to fetched)) + (if (repo.stale || !repo.statesServed) mapOf("stale" to true) else emptyMap())
            if (!dryRun && asked > 0 && taken == 0) return Output.error("rejected", "no server took the events it lacks", result)
            Output.emit(result)
            return 0
        }
    }

    private suspend fun fetchHere(
        ctx: Context,
        repo: GitSupport.LoadedRepository,
        root: File,
        timeout: Long?,
        state: GitRepositoryStateEvent?,
    ): Map<String, Any?>? {
        if (GitManagedRemotes.wanted(repo.requireLead(repo.address.toValue()), repo.confirmed).isEmpty()) return null
        return GitCheckoutCommands.fetchInto(ctx, repo, LocalGitRepository(GitLocal.git, root), timeout, force = false).fields(repo, state)
    }

    /** Announces what the checkout's `nip34.json` changes: name, description, earliest commit, and servers it adds. */
    private suspend fun announceConfig(
        ctx: Context,
        root: File?,
        lead: GitRepositoryEvent,
        repo: GitSupport.LoadedRepository,
        dryRun: Boolean,
    ): Map<String, Any?> {
        if (root == null) throw GitFailure("bad_args", "--from-config needs a checkout of the repository: run it there, or name it with --repo PATH")
        if (lead.pubKey != ctx.identity.pubKeyHex) throw GitFailure("not_authorized", "only the owner of ${repo.address.toValue()} can announce it")
        if (repo.stale) throw GitFailure("timeout", "no relay answered with the current announcement, and changing an old one would undo later edits: try again")
        val differing =
            LocalGitCheckout(GitLocal.git).nakDifferences(root, lead)
                ?: throw GitFailure("not_found", "$root has no nip34.json (or git tracks it, and then it is not yours alone)")

        fun text(key: String) = (differing[key] as? JsonPrimitive)?.contentOrNull
        val known = lead.relaysNorm().mapTo(HashSet()) { it.url.substringAfter("://").trimEnd('/') }
        val added =
            (differing["grasp-servers"] as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .filter { it !in known }
        added.firstOrNull { !NewGitRepository.isValidGraspServer(it) }?.let { throw GitFailure("bad_args", "nip34.json: '$it' is not a GRASP server") }
        val changes =
            GitRepositorySettings.Changes(
                name = text("name")?.ifBlank { null },
                description = text("description"),
                addGraspServers = added,
                earliestUniqueCommit = text("earliest-unique-commit")?.ifBlank { null },
            )
        if (GitRepositorySettings.changesNothing(lead, changes)) return mapOf("announced" to false)
        if (dryRun) return mapOf("announced" to false, "would_announce" to differing.keys.sorted())
        val signed = ctx.signer.sign(GitRepositorySettings.edit(lead, changes))
        val ack = ctx.publish(signed, NewGitRepository.relaysToAnnounceOn(signed, ctx.outboxRelays()))
        GitAnnouncer.warnRefusals(signed, ack, "announcement")
        if (ack.none { it.value.accepted }) throw GitFailure("rejected", "no relay took the new announcement", mapOf("event_id" to signed.id) + RawEventSupport.ackFields(ack))
        return mapOf("announced" to true, "announced_event_id" to signed.id)
    }
}
