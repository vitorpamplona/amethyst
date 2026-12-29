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
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitManagedRemotes
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitMissingException
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitSafety
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitCheckout
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitPublicUrls
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import java.io.File

/**
 * `amy git init` — bootstrap a NIP-34 repository from the local git checkout,
 * the way `ngit init` does: derive the name, clone URL, earliest-unique-commit,
 * and branch/tag state from `git`, then publish the kind:30617 announcement and
 * (unless `--no-state`) the first kind:30618 state in one shot. Every field can be
 * overridden with a flag; when the directory isn't a git repo, the derivation
 * is skipped and you supply `--name` / `--clone` yourself, or `--git-init` makes one.
 *
 * Run again, it changes what the flags name in the published announcement and sends it to every
 * relay it lists; a state the maintainers already signed is never touched, since this checkout may
 * not hold every branch. The checkout remembers the repository (see [LocalGitCheckout]) and gets a
 * remote per GRASP server, unless `--no-local`.
 */
object GitInitCommand {
    suspend fun init(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val dir = GitLocal.dir(args.flag("repo"))
        val nameFlag = args.flag("name")
        val identifierFlag = args.flagOf("d", "identifier")
        val earliestCommitFlag = args.flag("earliest-commit")
        val noState = args.bool("no-state")
        val noLocal = args.bool("no-local")
        val noGrasp = args.bool("no-grasp")
        val defaultGrasp = args.bool("default-grasp")
        val gitInit = args.bool("git-init")
        val allowStale = args.bool("allow-stale")
        val announcer = GitAnnouncer.of(args)
        val clonesGiven = args.given("clone")
        if (noGrasp && args.listFlag("grasp").isNotEmpty()) return Output.error("bad_args", "--grasp and --no-grasp exclude each other")
        if (defaultGrasp && (noGrasp || args.listFlag("grasp").isNotEmpty())) return Output.error("bad_args", "--default-grasp excludes --grasp and --no-grasp")
        RawEventSupport.rejectUnknown(args)

        val git = GitLocal.git
        val checkout = LocalGitCheckout(git)
        val existing =
            try {
                checkout.root(dir)
            } catch (e: GitMissingException) {
                // Announcing a repository by its flags needs no git.
                if (gitInit || nameFlag == null) throw e
                null
            }
        if (existing == null && !gitInit && nameFlag == null) {
            return Output.error("bad_args", "not a git repo and no --name given (run inside a repo, pass --name, or pass --git-init to create one here)")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val root = existing ?: if (gitInit) dir.also { LocalGitRepository.init(git, it, null) } else null
            val local = root?.let { LocalGitRepository(git, it) }
            val named = root?.let { checkout.find(it) }?.name
            val name = nameFlag ?: (root ?: dir).name
            val identifier = identifierFlag ?: named?.identifier ?: GitRepositoryEvent.suggestIdentifier(name)
            val earliestCommit = local?.let { earliestCommitOf(it, warn = earliestCommitFlag == null) }

            val origin = local?.config("remote.origin.url")
            if (!clonesGiven && origin != null && GitPublicUrls.hasCredentials(origin)) Output.warn("[git init] the login in the origin URL is not announced")
            val derived = GitAnnouncer.Derived(name, origin?.let(::publicCloneUrl), earliestCommit, pickServers = !noGrasp, allowDefaultServers = defaultGrasp)
            val announced = announcer.announce(ctx, args, identifier, derived)
            val event = announced.event
            RawEventSupport.publishGuard(announced.ack, event.id)?.let { return it }

            val result =
                linkedMapOf<String, Any?>(
                    "event_id" to event.id,
                    "address" to GitAnnouncer.coordinate(event),
                    "name" to event.name(),
                    "earliest_commit" to event.earliestUniqueCommit(),
                    "from_git_repo" to (root != null),
                )
            result.putAll(announced.fields)
            if (!noState && local != null) result.putAll(publishFirstState(ctx, args, local, announced, announcer.replace, allowStale))
            if (!noLocal && root != null && local != null) result.putAll(rememberIn(checkout, root, local, event))
            Output.emit(result + RawEventSupport.ackFields(announced.ack))
            return 0
        }
    }

    /**
     * The mainline (first-parent) root commit: the cross-fork identity every NIP-34 client must
     * agree on. A shallow clone can't know it (`rev-list --max-parents=0` returns the shallow
     * boundary), and a wrong one would announce the repository as another project.
     */
    private fun earliestCommitOf(
        local: LocalGitRepository,
        warn: Boolean,
    ): String? {
        val shallow = local.isShallow()
        val commit = if (shallow) null else local.rootCommit()
        if (commit == null && warn) {
            Output.warn(
                "[git init] could not derive the earliest-unique-commit" + (if (shallow) " (shallow clone)" else " (no commit yet)") +
                    ". Pass --earliest-commit <root-commit-id> so the repo keeps a stable cross-fork identity.",
            )
        }
        return commit
    }

    /** Signs this checkout's branches and tags as the repository's state, unless its maintainers already signed one, or may have. */
    private suspend fun publishFirstState(
        ctx: Context,
        args: Args,
        local: LocalGitRepository,
        announced: GitAnnouncer.Announced,
        replace: Boolean,
        allowStale: Boolean,
    ): Map<String, Any?> {
        val event = announced.event
        val refs = local.publishableRefs()
        if (refs.isEmpty()) return emptyMap()
        val repo = GitSupport.load(ctx, RepoLocator(event.address(), event.relaysNorm().toSet()), args, withStates = true, stateIdleMs = GitSupport.CURRENT_STATE_IDLE_MS)
        val signed = repo.state.signed
        if (signed != null && !replace) {
            Output.warn("[git init] the maintainers already signed a state (${signed.event.id.take(8)}…): left as it is. Change refs in it with `amy git state`.")
            return mapOf("state_skipped" to "already_signed")
        }
        if (!repo.state.isCurrent && !replace && !allowStale) {
            Output.warn("[git init] not every relay of the repository answered whether a state is already signed, so none was published. Run this again, or pass --allow-stale.")
            return mapOf("state_skipped" to "timeout")
        }
        val latest = signed?.event?.createdAt ?: 0
        val head = local.currentBranch()
        val state = ctx.signer.sign(GitRepositoryRefs.edit(null, event.dTag(), refs.associate { it.name to it.commit }, head, notBefore = latest))
        // Surface the state publish result separately (state_*) rather than
        // dropping it — otherwise a fully-rejected 30618 reads as success.
        val ack = ctx.publish(state, announced.targets)
        if (ack.isNotEmpty() && ack.none { it.value.accepted }) {
            Output.warn("[git init] no relay accepted the repository-state (30618) event — branches/tags/HEAD were not delivered.")
        } else {
            GitAnnouncer.warnRefusals(event, ack, "state")
        }
        return mapOf(
            "state_event_id" to state.id,
            "branches" to refs.count { it.kind == RefTag.Kind.BRANCH },
            "tags" to refs.count { it.kind == RefTag.Kind.TAG },
            "head" to head,
        ) + RawEventSupport.ackFields(ack).mapKeys { "state_${it.key}" }
    }

    /** Makes [root] the checkout of [event]'s repository: what names it, and a remote per GRASP server. */
    private fun rememberIn(
        checkout: LocalGitCheckout,
        root: File,
        local: LocalGitRepository,
        event: GitRepositoryEvent,
    ): Map<String, Any?> {
        val other = checkout.write(root, event)
        if (other != null) {
            Output.warn("[git init] this checkout belongs to ${other.toValue()} and keeps doing so. To change that, run `git config nostr.repo ${GitAnnouncer.coordinate(event)}`.")
            return mapOf("checkout" to other.toValue())
        }
        val servers = GitManagedRemotes.wanted(event, listOf(event)).filterNot { it.name.startsWith(GitManagedRemotes.PLAIN) }
        if (servers.isNotEmpty()) local.reconcileRemotes(servers)
        return mapOf("checkout" to GitAnnouncer.coordinate(event), "remotes" to servers.map { it.name })
    }

    /**
     * What to announce for the checkout's own [origin]: the https form of an ssh remote, without the
     * login or token a URL may carry. Null for one nobody else can fetch (a folder, a nostr:// remote).
     */
    internal fun publicCloneUrl(origin: String): String? {
        val url = GitPublicUrls.withoutCredentials(origin)
        val public =
            when {
                url.startsWith("git@") -> {
                    val rest = url.removePrefix("git@")
                    "https://${rest.substringBefore(':')}/${rest.substringAfter(':').trimStart('/')}"
                }

                url.startsWith("ssh://git@") -> {
                    // The ssh port is no use to https.
                    val rest = url.removePrefix("ssh://git@")
                    val host = rest.substringBefore('/').substringBefore(':')
                    "https://$host/${rest.substringAfter('/', "")}"
                }

                else -> {
                    url
                }
            }
        return public.takeIf { "://" in it && !it.startsWith("file:") && !it.startsWith("nostr:") && GitSafety.isSafeRemoteUrl(it) }
    }
}
