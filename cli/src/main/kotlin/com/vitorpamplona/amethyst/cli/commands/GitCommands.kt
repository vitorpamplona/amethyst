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

/**
 * `amy git <verb>` — NIP-34 Nostr-native git collaboration: repository
 * announcements + state, patches, pull requests, issues, threaded comments
 * (NIP-22), status updates, reading and merging code on the repository's GRASP
 * servers, and keeping a local checkout in step with what its maintainers signed.
 * Thin assembly only — every event lives in quartz's `nip34Git` package and the
 * rest in commons' `nip34Git`; the shared glue is in [GitSupport].
 *
 * Verbs on a checkout ([GitCheckoutCommands], `checkout`, `init`, `apply`) run the user's own `git`
 * ([GitLocal]), and so do `send` and `pr --local` ([GitLocalCommands]); the others need none. Pushing
 * new commits to a branch is still up to the user's `git push` after `git state` (see `cli/ROADMAP.md`).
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
        |  git update REPO|IDENTIFIER                      change your announcement; what you don't name stays
        |      [--name N] [--description D]                (--clone, --web, --relays, --maintainer and
        |      [--clone URL,..] [--web URL,..]              --hashtag replace the whole list; "" empties it)
        |      [--relays URL,..] [--hashtag T,..]
        |      [--maintainer USER,..] [--add-maintainer USER,..] [--remove-maintainer USER,..]
        |      [--default-branch B] [--allow-stale]
        |  git list [USER]                                list a user's repo announcements (default self)
        |  git show [REPO] [--counts]                     one repository: its members, signed branches and,
        |                                                   with --counts, how many items are open
        |  git explore [--following] [--hashtag T,..]     repositories others announce, newest first
        |      [--geohash G,..] [--limit N]
        |  git follow|unfollow REPO                       your followed repositories (kind 10018)
        |  git following [USER]
        |  git status [REPO]                              per GRASP server: is the announcement, the state
        |                                                   and each signed branch there and current
        |  git sync [REPO] [--dry-run] [--from-config]    re-send the signed announcement and state to the
        |                                                   servers that lack them, then fetch in a checkout
        |  git grasp list [USER]                          a user's GRASP hosting-server list (kind 10317)
        |  git grasp set|add|remove URL[,URL]
        |
        |Branches and tags (kind 30618, signed by the maintainers):
        |  git refs REPO|IDENTIFIER                       the signed branches, tags and default branch
        |  git state REPO|IDENTIFIER                      change refs in the signed state; the ones you don't
        |      [--head BRANCH] [--branch name=commit[,…]]   name are kept. No flags: read it, as `refs`
        |      [--tag name=commit[,…]]
        |      [--remove REF[,REF]] [--delete-branch B[,B]] [--delete-tag T[,T]]
        |      [--replace] [--allow-stale]                  (--replace: only the refs you name)
        |  git push-ref REPO --branch B --commit C        sign it and move it on the GRASP servers, which
        |  git tag REPO NAME BRANCH|COMMIT                must already hold the commit
        |  git delete-branch REPO BRANCH --yes            (each takes [--allow-stale])
        |    A change is refused with `timeout` unless every relay of the repo answers: --allow-stale
        |    builds on the newest state known.
        |
        |A local checkout (runs your `git`, 2.32 or newer):
        |  git clone REPO|URL [DIR]                       clone from the repo's servers and check out the
        |      [--unverified] [--timeout SECONDS]           commit its maintainers signed (--unverified:
        |                                                   what the servers have, when none is signed)
        |  git fetch [REPO] [--force] [--timeout SECONDS] fetch every GRASP server; the signed branch tips
        |                                                   become nostr-state/<branch>, signed tags tags
        |  git pull [REMOTE[:LOCAL]] [--rebase]           fetch, then merge or rebase onto the commit the
        |      [--ff-only|--ff|--no-ff] [--timeout S]       maintainers signed (default: your pull.* config)
        |  git checkout PR [--repo PATH] [--branch B]     fetch a PR's latest commits onto a local branch
        |      [--print]                                    (--print: only the git commands for it)
        |
        |Read repo content (git smart-HTTP, read-only; REPO may be an http(s) clone URL too):
        |  git browse REPO [PATH] [--ref R] [--clone URL] list a repo's tree at PATH (default root)
        |  git cat REPO PATH [--ref R] [--out FILE|-]     print (or write) a file's contents at a ref
        |      [--raw]                                      (--raw or --out -: its exact bytes on stdout)
        |  git download REPO PATH [--out FILE|-]          save a file under its own name
        |  git log REPO [--ref R] [--depth N | --all]     recent commit history (most recent first)
        |      [--path P]                                   (of one file with --path)
        |  git blame REPO PATH [--ref R] [--depth N]      who last changed each line
        |  git show-commit REPO OID [--stat|--name-only]  one commit and what it changed
        |  git grep REPO TEXT [--ref R] [--limit N]       search file contents (any case)
        |  git find REPO NAME [--ref R] [--limit N]       search file names (any case)
        |      Without --ref: the branch the maintainers signed as HEAD.
        |
        |Issues / patches / pull requests:
        |  git inbox [--needs-you|--unread|--all]         what waits on you in your and followed repositories
        |      [--mark-read] [--limit N]
        |  git issue REPO --subject S [BODY]              publish a kind:1621 issue (BODY arg, --file PATH
        |                                                  or stdin; "" for none)
        |      [--hashtag T[,T]] [--imeta 'URL k=v'|..]
        |  git send REPO [BASE] [--repo PATH]             a checkout's commits as a patch series
        |      [--title T] [--description D] | [--revision-of ID]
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
        |      [--into B] [--subject S] [--branch-name N] [--merge-base C] [--label L[,L]]
        |  git pr-update PR --commit TIP --clone URL[,URL] publish a kind:1619 pull-request update
        |  git pr REPO --source URL --branch NAME          push the branch to the GRASP servers, then
        |        [--into BRANCH] [--subject S]           publish the PR naming those that hold it
        |  git pr-update PR --source URL [--branch NAME]  push the branch's new tip, then a kind:1619
        |  git pr REPO --local [--repo PATH] [--branch B] the same for a branch only this checkout has
        |        [--into BRANCH] [--subject S] [--label L[,L]] [DESC]
        |  git pr-update PR --local [--repo PATH] [--branch B]
        |  git edit REPO --path P --message M             a commit changing one file on the branch's
        |        (--file F | --text T | --delete)        signed tip, pushed and opened as a PR
        |        [--branch B] [--subject S] [--description D]
        |  git issues|patches|prs REPO                    list a repo's issues/patches/PRs with title, labels
        |      [--open|--applied|--closed|--draft|--status a,b]  and status as of now
        |      [--label L[,L]] [--search TEXT] [--author USER] [--limit N]
        |                                                   (patches: --parts also lists a series' later ones)
        |  git thread ID                                  one item: statuses, reviews, comments, updates, CI
        |  git diff ID [--stat|--name-only]               what a PR or patch series changes, with line numbers
        |      [--revision N]
        |  git checks ID [--logs] [--all]                 its CI runs and jobs
        |
        |Comments, labels & status:
        |  git comment TARGET|REPO [BODY]                 NIP-22 kind:1111 comment (BODY arg, --file PATH or
        |      [--imeta 'URL k=v'|..]                       stdin); TARGET may be a comment to answer
        |  git comment TARGET [BODY] --path F --line N[-M] an inline comment on a change's lines
        |      [--removed] [--commit C]                     (--removed: line N of the old file)
        |  git label TARGET LABEL[,LABEL] [--namespace N] NIP-32 kind:1985 labels on an issue/patch/PR
        |                                                   (default: one hashtag label each, as the app)
        |  git label remove TARGET LABEL[,LABEL]          take back labels you added
        |  git rename TARGET TITLE                        retitle an issue/patch/PR (subject label)
        |  git review TARGET VERDICT [--summary S]        ack, nack, concept-ack, concept-nack or changes-required
        |  git resolve TARGET COMMENT_ID                  mark an inline review thread resolved
        |  git unresolve COMMENT_ID                       take your resolution back
        |  git cover-note TARGET [TEXT]                   the summary shown above its description (TEXT arg,
        |                                                   --file PATH or stdin)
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
            "update" to { rest -> GitRepositoryCommands.update(dataDir, rest) },
            "list" to { rest -> GitRepositoryCommands.list(dataDir, rest) },
            "show" to { rest -> GitRepositoryCommands.show(dataDir, rest) },
            "explore" to { rest -> GitFollowCommands.explore(dataDir, rest) },
            "follow" to { rest -> GitFollowCommands.follow(dataDir, rest) },
            "unfollow" to { rest -> GitFollowCommands.unfollow(dataDir, rest) },
            "following" to { rest -> GitFollowCommands.following(dataDir, rest) },
            "refs" to { rest -> GitStateCommands.refs(dataDir, rest) },
            "state" to { rest -> GitStateCommands.state(dataDir, rest) },
            "push-ref" to { rest -> GitStateCommands.pushRef(dataDir, rest) },
            "tag" to { rest -> GitStateCommands.tag(dataDir, rest) },
            "delete-branch" to { rest -> GitStateCommands.deleteBranch(dataDir, rest) },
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
            "blame" to { rest -> GitBrowseCommands.blame(dataDir, rest) },
            "show-commit" to { rest -> GitBrowseCommands.showCommit(dataDir, rest) },
            "grep" to { rest -> GitBrowseCommands.grep(dataDir, rest) },
            "find" to { rest -> GitBrowseCommands.find(dataDir, rest) },
            "inbox" to { rest -> GitFollowCommands.inbox(dataDir, rest) },
            "issue" to { rest -> issue(dataDir, rest) },
            "issues" to { rest -> GitReadCommands.issues(dataDir, rest) },
            "patch" to { rest -> GitPatchCommands.patch(dataDir, rest) },
            "patches" to { rest -> GitReadCommands.patches(dataDir, rest) },
            "pr" to { rest -> GitPrCommands.pr(dataDir, rest) },
            "pr-update" to { rest -> GitPrCommands.prUpdate(dataDir, rest) },
            "edit" to { rest -> GitProposeCommands.edit(dataDir, rest) },
            "translate" to { rest -> GitTranslateCommands.translate(dataDir, rest) },
            "translate-find" to { rest -> GitTranslateCommands.find(dataDir, rest) },
            "send" to { rest -> GitLocalCommands.send(dataDir, rest) },
            "checkout" to { rest -> GitLocalCommands.checkout(dataDir, rest) },
            "prs" to { rest -> GitReadCommands.prs(dataDir, rest) },
            "thread" to { rest -> GitReadCommands.thread(dataDir, rest) },
            "diff" to { rest -> GitDiffCommand.diff(dataDir, rest) },
            "checks" to { rest -> GitReadCommands.checks(dataDir, rest) },
            "comment" to { rest -> GitCommentCommand.comment(dataDir, rest) },
            "label" to { rest -> GitLabelCommand.label(dataDir, rest) },
            "rename" to { rest -> GitTriageCommands.rename(dataDir, rest) },
            "review" to { rest -> GitTriageCommands.review(dataDir, rest) },
            "resolve" to { rest -> GitTriageCommands.resolve(dataDir, rest) },
            "unresolve" to { rest -> GitTriageCommands.unresolve(dataDir, rest) },
            "cover-note" to { rest -> GitTriageCommands.coverNote(dataDir, rest) },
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
        val imetas = GitSupport.imetas(args)
        RawEventSupport.rejectUnknown(args)
        // An empty pipe is a command that failed, so no body has to be asked for, with `""`.
        val body = text.orStdin("issue body (\"\" for none)")
        if (body.isBlank() && word?.isEmpty() != true) {
            return Output.error("bad_args", "the issue body is empty; pass \"\" as BODY to file it without one")
        }
        GitSupport.requireLinked(imetas, body)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args)
            val lead = repo.requireLead(repoArg.text)
            // The issue the app's "New issue" screen writes, filed under every confirmed maintainer.
            val template = GitTemplates.issue(subject, body, ActionSupport.hinted(ctx, lead), topics.map { it.removePrefix("#") }, repo.authority, imetas)
            return GitSupport.send(ctx, template, GitSupport.deliveryTargets(ctx, repo, args), mapOf("repository" to repo.address.toValue(), "subject" to subject) + repo.staleField)
        }
    }
}
