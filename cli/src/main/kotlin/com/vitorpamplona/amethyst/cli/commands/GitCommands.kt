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
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_SERVERS
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitCommandException
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitMissingException
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitCurrentState
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.state.PEELED_SUFFIX
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/**
 * `amy git <verb>` — NIP-34 Nostr-native git collaboration: repository
 * announcements + state, patches, pull requests, issues, threaded comments
 * (NIP-22), status updates, reading and merging code on the repository's GRASP
 * servers, and keeping a local checkout in step with what its maintainers signed.
 * Thin assembly only — every event lives in quartz's `nip34Git` package and the
 * rest in commons' `nip34Git`; the shared glue is in [GitSupport].
 *
 * Verbs on a checkout ([GitCheckoutCommands], `init`, `apply`) run the user's own `git`
 * ([GitLocal]); the others need none. Pushing a branch to its servers is still up to the
 * user's `git push` after `git state` (see `cli/ROADMAP.md`).
 */
object GitCommands {
    val USAGE: String =
        """
        |amy git — NIP-34 Nostr-native git collaboration
        |
        |REPO is an naddr, a nostr:// clone URL, <npub|name@domain>/<id> or kind:pubkey:id. Inside a
        |checkout (one `git init` or `git clone` made, or nak's or ngit's) leave it out, or name another
        |with --repo-addr REPO; --repo PATH runs a verb in another checkout.
        |ID is a note, nevent or 64-hex id, or its first 4 or more characters: matched against the items
        |of the repository --repo-addr or the checkout names, else those stored here.
        |
        |Repository:
        |  git init [--name N] [--description D]          bootstrap a repo from the local git checkout
        |      [--clone URL[,URL]] [--grasp HOST[,HOST]]    (derives name/clone/earliest-commit/state via
        |      [--default-grasp|--no-grasp] [--no-state]    `git`; publishes 30617 + the first 30618). With
        |      [--no-local] [--git-init] [--repo PATH]      neither a remote nor --clone it takes your GRASP
        |      [--web …] [--relay …] [--maintainer …]       servers (kind 10317); without a list, name one or
        |      [--hashtag …] [--earliest-commit C]          pass --default-grasp for the public servers
        |      [--d ID] [--private] [--personal-fork]       @DEFAULTS@.
        |      [--replace] [--allow-stale]                  --no-local leaves the checkout's git config,
        |                                                   remotes and nip34.json alone
        |  git announce --name N [--description D]        publish a kind:30617 repo announcement
        |      [--clone URL[,URL]] [--web URL[,URL]]       (--d / --identifier sets the identifier;
        |      [--relay URL[,URL]] [--maintainer HEX[,]]    defaults to name)
        |      [--hashtag T[,T]] [--earliest-commit C]      (--grasp adds each GRASP server's clone
        |      [--grasp HOST[,HOST]] [--private]            URL and relay, as the app's New repository)
        |      [--personal-fork] [--d ID | --identifier ID] [--replace]
        |    init and announce change a published announcement: --relay and --grasp add to it, --clone,
        |    --web, --maintainer and --hashtag replace that list (its GRASP clone URLs stay), and what
        |    you don't name is kept. --replace writes it anew from the flags.
        |  git state REPO|IDENTIFIER                       change refs in the signed state (kind 30618);
        |      [--head BRANCH] [--branch name=commit[,…]]   the ones you don't name are kept
        |      [--tag name=commit[,…]]
        |      [--remove REF[,REF]] | [--replace]           (--replace: only the refs you name). Refused with
        |      [--allow-stale]                              `timeout` unless every relay of the repo answers:
        |                                                   --allow-stale builds on the newest state known
        |  git list [USER]                                list a user's repo announcements (default self)
        |  git show [REPO]                                print one repo announcement
        |  git status [REPO]                              per GRASP server: is the announcement, the state
        |                                                   and each signed branch there and current
        |  git sync [REPO] [--dry-run] [--from-config]    re-send the signed announcement and state to the
        |                                                   servers that lack them, then fetch in a checkout
        |  git grasp list [USER] | set URL[,URL]          a user's GRASP hosting-server list (kind 10317)
        |
        |A local checkout (runs your `git`, 2.32 or newer):
        |  git clone REPO|URL [DIR]                       clone from the repo's servers and check out the
        |      [--unverified] [--timeout SECONDS]           commit its maintainers signed (--unverified:
        |                                                   what the servers have, when none is signed)
        |  git fetch [REPO] [--force] [--timeout SECONDS] fetch every GRASP server; the signed branch tips
        |                                                   become nostr-state/<branch>, signed tags tags
        |  git pull [REMOTE[:LOCAL]] [--rebase]           fetch, then merge or rebase onto the commit the
        |      [--ff-only|--ff|--no-ff] [--timeout S]       maintainers signed (default: your pull.* config)
        |
        |Read repo content (git smart-HTTP, read-only; REPO may be an http(s) clone URL too):
        |  git browse REPO [PATH] [--ref R] [--clone URL] list a repo's tree at PATH (default root)
        |  git cat REPO PATH [--ref R] [--out FILE|-]     print (or write) a file's contents at a ref
        |      [--raw]                                      (--raw or --out -: its exact bytes on stdout)
        |  git download REPO PATH [--out FILE|-]          save a file under its own name
        |  git log REPO [--ref R] [--depth N | --all]     recent commit history (most recent first)
        |      Without --ref: the branch the maintainers signed as HEAD.
        |
        |Issues / patches / pull requests:
        |  git issue REPO --subject S [BODY]              publish a kind:1621 issue (BODY arg, --file PATH
        |                                                  or stdin; "" for none)
        |      [--hashtag T[,T]]
        |  git patch REPO [--file PATH]                   publish a kind:1617 patch (git format-patch
        |      [--root|--root-revision] [--commit C]        from --file or stdin)
        |      [--parent-commit P] [--in-reply-to ID]
        |  git apply PATCH_ID [--check|--print]           commit a kind:1617 patch to the checkout with
        |      [--series] [--keep] [--mark-applied]         `git am --3way`; --check only tries it on HEAD,
        |      [--repo PATH]                                --series takes the patches after it too, --keep
        |                                                   leaves a conflict to resolve, --mark-applied
        |                                                   publishes the applied status
        |  git merge PR_OR_PATCH_ID [--yes]               merge it on the repo's GRASP servers (merge
        |      [--allow-stale]                              commit; without --yes only prints the plan)
        |  git pr REPO --commit TIP --clone URL[,URL]     publish a kind:1618 pull request [DESC|-]
        |      [--file PATH: the description]
        |      [--subject S] [--branch-name N] [--merge-base C] [--label L[,L]]
        |  git pr-update PR --commit TIP --clone URL[,URL] publish a kind:1619 pull-request update
        |  git pr REPO --source URL --branch NAME          push the branch to the GRASP servers, then
        |        [--into BRANCH] [--subject S]           publish the PR naming those that hold it
        |  git pr-update PR --source URL [--branch NAME]  push the branch's new tip, then a kind:1619
        |  git edit REPO --path P (--file F | --text T)   a commit setting one file on the branch's
        |        --message M [--branch B]                signed tip, pushed and opened as a PR
        |  git issues|patches|prs REPO                    list a repo's issues/patches/PRs + status
        |      [--open|--applied|--closed|--draft|--status a,b] [--limit N]
        |  git thread ID                                  print one item + its status timeline + comments
        |
        |Comments, labels & status:
        |  git comment TARGET [BODY]                      NIP-22 kind:1111 comment (BODY arg or stdin)
        |  git label TARGET LABEL[,LABEL] [--namespace N] NIP-32 kind:1985 labels on an issue/patch/PR
        |                                                   (default: one hashtag label each, as the app)
        |  git rename TARGET TITLE                        retitle an issue/patch/PR (subject label)
        |  git review TARGET ack|nack|concept-ack|…       a review verdict [--summary S]
        |  git resolve TARGET COMMENT_ID                  mark an inline review thread resolved
        |  git open|applied|close|draft TARGET [MESSAGE]  publish a kind:1630/1631/1632/1633 status
        |      [--force]                                    (refused when you are neither its author nor a
        |                                                   confirmed member, since readers ignore it)
        |      applied: [--merge-commit C] [--commit C[,C]] [--patch ID[,ID]]
        |
        |Every write verb takes [--relay URL[,URL]] to publish there instead of the repo's advertised
        |relays (else your outbox). A GRASP server that took commits from `pr`, `edit` or `merge` still
        |gets the event on its own relay, or it would drop them; init and announce always reach every
        |relay the announcement lists.
        """.trimMargin().replace("@DEFAULTS@", DEFAULT_GRASP_SERVERS.joinToString(" and "))

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        try {
            route("git", tail, "git <${verbs(dataDir).keys.joinToString("|")}>", verbs(dataDir), help = USAGE)
        } catch (e: GitFailure) {
            Output.error(e.code, e.message, e.extra)
        } catch (e: GitMissingException) {
            Output.error("git_missing", e.message)
        } catch (e: GitCommandException) {
            Output.error("git_failed", e.message, mapOf("git_output" to (e.output.stdout + e.output.stderr).trim()))
        }

    private fun verbs(dataDir: DataDir): Map<String, suspend (Array<String>) -> Int> =
        mapOf(
            "init" to { rest -> GitInitCommand.init(dataDir, rest) },
            "announce" to { rest -> announce(dataDir, rest) },
            "state" to { rest -> state(dataDir, rest) },
            "list" to { rest -> list(dataDir, rest) },
            "show" to { rest -> show(dataDir, rest) },
            "status" to { rest -> GitHealthCommands.status(dataDir, rest) },
            "sync" to { rest -> GitHealthCommands.sync(dataDir, rest) },
            "grasp" to { rest -> GitGraspCommands.dispatch(dataDir, rest) },
            "clone" to { rest -> GitCheckoutCommands.clone(dataDir, rest) },
            "fetch" to { rest -> GitCheckoutCommands.fetch(dataDir, rest) },
            "pull" to { rest -> GitCheckoutCommands.pull(dataDir, rest) },
            "browse" to { rest -> GitBrowseCommands.browse(dataDir, rest) },
            "cat" to { rest -> GitBrowseCommands.cat(dataDir, rest) },
            "download" to { rest -> GitBrowseCommands.download(dataDir, rest) },
            "log" to { rest -> GitBrowseCommands.log(dataDir, rest) },
            "issue" to { rest -> issue(dataDir, rest) },
            "issues" to { rest -> GitReadCommands.issues(dataDir, rest) },
            "patch" to { rest -> GitPatchCommands.patch(dataDir, rest) },
            "patches" to { rest -> GitReadCommands.patches(dataDir, rest) },
            "pr" to { rest -> GitPrCommands.pr(dataDir, rest) },
            "pr-update" to { rest -> GitPrCommands.prUpdate(dataDir, rest) },
            "edit" to { rest -> GitProposeCommands.edit(dataDir, rest) },
            "prs" to { rest -> GitReadCommands.prs(dataDir, rest) },
            "thread" to { rest -> GitReadCommands.thread(dataDir, rest) },
            "comment" to { rest -> GitCommentCommand.comment(dataDir, rest) },
            "label" to { rest -> GitLabelCommand.label(dataDir, rest) },
            "rename" to { rest -> GitTriageCommands.rename(dataDir, rest) },
            "review" to { rest -> GitTriageCommands.review(dataDir, rest) },
            "resolve" to { rest -> GitTriageCommands.resolve(dataDir, rest) },
            "apply" to { rest -> GitApplyCommand.apply(dataDir, rest) },
            "open" to { rest -> GitStatusCommands.open(dataDir, rest) },
            "merge" to { rest -> GitMergeCommand.merge(dataDir, rest) },
            "applied" to { rest -> GitStatusCommands.applied(dataDir, rest) },
            "merged" to { rest -> GitStatusCommands.applied(dataDir, rest) },
            "resolved" to { rest -> GitStatusCommands.applied(dataDir, rest) },
            "close" to { rest -> GitStatusCommands.close(dataDir, rest) },
            "draft" to { rest -> GitStatusCommands.draft(dataDir, rest) },
        )

    private suspend fun announce(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val name = args.flag("name")
        val identifier =
            args.flagOf("d", "identifier") ?: name
                ?: return Output.error("bad_args", "git announce requires --name (or --d to change a repository you announced)")
        // The same announcement the app's "New repository" screen writes, or its settings screen's edit of the published one.
        val announcer = GitAnnouncer.of(args)
        RawEventSupport.rejectUnknown(args)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val announced = announcer.announce(ctx, args, identifier, GitAnnouncer.Derived(name = name ?: identifier))
            RawEventSupport.publishGuard(announced.ack, announced.event.id)?.let { return it }
            Output.emit(
                mapOf("event_id" to announced.event.id, "address" to GitAnnouncer.coordinate(announced.event)) +
                    announced.fields + RawEventSupport.ackFields(announced.ack),
            )
            return 0
        }
    }

    /**
     * `amy git state REPO|IDENTIFIER` — changes the refs it names in the maintainers' signed state and
     * keeps the rest. The base is the newest state known, and only when every relay of the repository
     * says there is none newer ([GitSupport.requireCurrent]).
     */
    private suspend fun state(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val word = args.positionalOrNull(0)
        // A plain word is one of the caller's own identifiers.
        val ownIdentifier = word?.takeIf { GitRepositoryName.parse(it) == null && !GitRepositoryName.looksLikeOne(it) }
        val repoArg = if (ownIdentifier == null) GitRepoArg.of(args) else null
        val newHead = args.flag("head")
        val branches = GitSupport.keyValueCsv(args, "branch")
        val tags = GitSupport.keyValueCsv(args, "tag")
        val removed = args.listFlag("remove")
        val replace = args.bool("replace")
        val allowStale = args.bool("allow-stale")
        RawEventSupport.rejectUnknown(args)
        if (branches.isEmpty() && tags.isEmpty() && newHead == null && removed.isEmpty()) {
            return Output.error("bad_args", "git state needs at least one --branch, --tag, --remove or --head")
        }
        if (replace && removed.isNotEmpty()) return Output.error("bad_args", "--replace already drops every ref you don't name: leave out --remove")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val locator = repoArg?.resolve(ctx) ?: RepoLocator(Address(GitRepositoryEvent.KIND, me, ownIdentifier.orEmpty()))
            val dTag = locator.address.dTag
            val mine = Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = listOf(me), tags = mapOf("d" to listOf(dTag)))
            val repo = GitSupport.load(ctx, locator, args, withStates = true, extraFilters = listOf(mine), stateIdleMs = GitSupport.CURRENT_STATE_IDLE_MS)
            val myStates = ctx.store.query<GitRepositoryStateEvent>(mine)
            // Without an announcement nobody else is known to maintain it: the caller's own state is the one.
            val current = if (repo.lead == null) GitCurrentState.of(GitSupport.statesIn(repo.seen, mine), myStates, emptySet(), repo.statesAnswered) else repo.state
            GitSupport.requireCurrent(current, allowStale || replace)
            if (repo.membership?.isMaintainer(me) == false) {
                Output.warn("[git] you are not a confirmed maintainer of ${repo.address.toValue()}: its readers and servers ignore a state you sign")
            }
            val previous = current.signed?.event
            val latest = (myStates + listOfNotNull(previous)).maxOfOrNull { it.createdAt } ?: 0
            val before = previous?.refs().orEmpty().associate { it.name to it.commit }

            val unknown = ArrayList<String>()
            val removals = removed.mapNotNull { ref -> refNamed(ref, before.keys).also { if (it == null) unknown += ref } }
            if (unknown.isNotEmpty()) return Output.error("not_found", "the signed state has no ${unknown.joinToString(", ")}", mapOf("refs" to before.keys.sorted()))
            val changes =
                removals.associateWith { null } + branches.associate { (name, commit) -> RefTag.PREFIX_HEADS + name to commit } +
                    tags.associate { (name, commit) -> RefTag.PREFIX_TAGS + name to commit }
            val head = newHead ?: previous?.head()?.takeUnless { replace }
            if (newHead == null && head != null && RefTag.PREFIX_HEADS + head in removals) {
                return Output.error("bad_args", "$head is the default branch: name another with --head to remove it")
            }

            val signed = ctx.signer.sign(GitRepositoryRefs.edit(previous.takeUnless { replace }, dTag, changes, head, notBefore = latest))
            // Deliver to the announcement's advertised relays (the announcement may
            // be someone else's when we're a maintainer publishing state for it).
            val ack = ctx.publish(signed, GitSupport.deliveryTargets(ctx, repo.lead, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val after = signed.refs().associate { it.name to it.commit }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "address" to Address.assemble(GitRepositoryStateEvent.KIND, signed.pubKey, dTag),
                    "branches" to branches.size,
                    "tags" to tags.size,
                    "head" to signed.head(),
                    "previous_event_id" to previous?.id,
                    "changed" to after.keys.filter { before[it] != after[it] },
                    "removed" to before.keys.filter { it !in after },
                    "refs" to after.keys.count { !it.endsWith(PEELED_SUFFIX) },
                ) + (if (repo.stale || !current.isCurrent) mapOf("stale" to true) else emptyMap()) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The full name of [ref], given as it is or as a branch or tag, among [known]; null when it isn't there. */
    private fun refNamed(
        ref: String,
        known: Set<String>,
    ): String? = listOf(ref, RefTag.PREFIX_HEADS + ref, RefTag.PREFIX_TAGS + ref).firstOrNull { it in known }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val user = args.positionalOrNull(0)
        RawEventSupport.rejectUnknown(args)
        // Read-only: runs anonymously when there is no account (defaults to
        // the anonymous key, so pass a USER to list someone's repos).
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val author = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val relays = GitSupport.relaysToAsk(ctx, args, author = author)
            val received = ctx.drain(relays.associateWith { listOf(Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = listOf(author))) })
            val repos =
                received
                    .asSequence()
                    .map { it.second }
                    .filterIsInstance<GitRepositoryEvent>()
                    // Relays may hold different versions: the newest is the repository.
                    .sortedByDescending { it.createdAt }
                    .distinctBy { it.dTag() }
                    .map { repoSummary(it) }
                    .toList()
            Output.emit(mapOf("pubkey" to author, "count" to repos.size, "repositories" to repos))
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args)
        // `--relay` is read later, when the repository is looked up.
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args)
            val lead = repo.requireLead(repoArg.text)
            Output.emit(repoSummary(lead) + mapOf("event_id" to lead.id, "content" to lead.content) + repo.staleField)
            return 0
        }
    }

    private suspend fun issue(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args, rest = 1, strict = true)
        val subject = args.flag("subject") ?: return Output.error("bad_args", "git issue requires --subject")
        val word = repoArg.textOrNull(0)
        val text = TextArg.of(word, args.flag("file"), "file")
        val topics = args.listFlag("hashtag")
        RawEventSupport.rejectUnknown(args)
        // An empty pipe is a command that failed, so no body has to be asked for, with `""`.
        val body = text.orStdin("issue body (\"\" for none)")
        if (body.isBlank() && word?.isEmpty() != true) {
            return Output.error("bad_args", "the issue body is empty; pass \"\" as BODY to file it without one")
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args)
            val lead = repo.requireLead(repoArg.text)
            // The issue the app's "New issue" screen writes, filed under every confirmed maintainer.
            val template = GitTemplates.issue(subject, body, ActionSupport.hinted(ctx, lead), topics.map { it.removePrefix("#") }, repo.authority)
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, GitSupport.deliveryTargets(ctx, lead, args))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "repository" to repo.address.toValue(),
                    "subject" to subject,
                ) + repo.staleField + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private fun repoSummary(repo: GitRepositoryEvent): Map<String, Any?> =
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
        )
}
