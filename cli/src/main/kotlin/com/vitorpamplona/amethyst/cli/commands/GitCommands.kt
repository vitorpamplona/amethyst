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
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates

/**
 * `amy git <verb>` — NIP-34 git collaboration over Nostr: repositories and their signed branches,
 * patches, pull requests, issues, reviews, and the git objects behind them on GRASP servers. Thin
 * assembly only: every event lives in quartz's `nip34Git` package and every action in commons, as
 * the app runs them; the shared glue is in [GitSupport].
 */
object GitCommands {
    val USAGE: String =
        """
        |amy git — git repositories, issues and pull requests over Nostr (NIP-34)
        |
        |REPO is an naddr, a nostr://npub/relay/id clone URL, npub:id, or 30617:pubkey:id.
        |TARGET is an issue's, patch's or PR's note, nevent or 64-hex id. Relays they name are asked too.
        |
        |Repository:
        |  git init [--name N] [--description D]          announce the local git checkout as a repository
        |      [--clone URL[,URL]] [--relay URL[,URL]]     (name, clone, earliest commit, branches and tags
        |      [--grasp HOST[,HOST]] [--private]           from `git`; flags override; 30617 + 30618)
        |      [--no-state] [--repo PATH] [--d ID]
        |  git announce --name N [--description D]        announce a repository (30617). --d/--identifier
        |      [--clone URL[,URL]] [--web URL[,URL]]       defaults to the name; --grasp adds each server's
        |      [--relay URL[,URL]] [--maintainer USER[,]]  clone URL and relay. --private: only its own
        |      [--hashtag T[,T]] [--earliest-commit C]     relays are sent it
        |      [--grasp HOST[,HOST]] [--private]
        |      [--personal-fork] [--d ID | --identifier ID]
        |  git update REPO|IDENTIFIER                      change your announcement; what you don't name stays
        |      [--name N] [--description D]                (--clone, --web, --relays, --maintainer and
        |      [--clone URL,..] [--web URL,..]              --hashtag replace the list; "" empties it)
        |      [--relays URL,..] [--hashtag T,..]
        |      [--maintainer USER,..] [--add-maintainer USER,..] [--remove-maintainer USER,..]
        |      [--default-branch B]
        |  git list [USER]                                a user's repositories (default: yours)
        |  git show REPO [--counts]                       one repository: members, signed branches, open counts
        |  git explore [--following] [--hashtag T,..]     repositories others announce, newest first
        |      [--geohash G,..] [--limit N]
        |  git follow|unfollow REPO                       your followed repositories (kind 10018)
        |  git following [USER]
        |  git grasp list [USER]                          a user's GRASP server list (kind 10317)
        |  git grasp set|add|remove URL[,URL]
        |
        |Branches and tags (kind 30618, signed by the maintainers):
        |  git refs REPO                                  the signed branches, tags and default branch
        |  git state REPO|IDENTIFIER                      sign changes on top of the newest state; no flags: read it
        |      [--branch name=commit[,..]] [--tag name=commit[,..]] [--head BRANCH]
        |      [--delete-branch B,..] [--delete-tag T,..]
        |      [--replace]                                 (--replace drops every ref not given)
        |  git push-ref REPO --branch B --commit C        sign it and move it on the GRASP servers, which
        |  git tag REPO NAME BRANCH|COMMIT                must already hold the commit
        |  git delete-branch REPO BRANCH --yes
        |
        |Read repo content (git smart-HTTP; REPO may also be a clone URL):
        |  git browse REPO [PATH] [--ref R] [--clone URL] list a repo's tree at PATH (default root)
        |  git cat REPO PATH [--ref R] [--out FILE]       print (or write) a file's contents at a ref
        |  git log REPO [--ref R] [--path P] [--depth N]  recent commits (of one file with --path)
        |  git blame REPO PATH [--ref R] [--depth N]      who last changed each line
        |  git show-commit REPO OID [--stat|--name-only]  one commit and what it changed
        |  git grep REPO TEXT [--ref R] [--limit N]       search file contents (any case)
        |  git find REPO NAME [--ref R] [--limit N]       search file names (any case)
        |
        |Issues / patches / pull requests:
        |  git inbox [--needs-you|--unread|--all]         what waits on you in your and followed repositories
        |      [--mark-read] [--limit N]
        |  git issue REPO --subject S [BODY]              open an issue (BODY arg, or piped in)
        |      [--hashtag T[,T]] [--imeta 'URL k=v'|..]
        |  git issues|patches|prs REPO                    list them, with title, labels and status as of now
        |      [--open|--applied|--closed|--draft|--status a,b] [--label L,..]
        |      [--search TEXT] [--author USER] [--limit N]  (patches: --parts also lists a series' later patches)
        |  git thread TARGET                              one item: statuses, reviews, comments, updates, CI
        |  git diff TARGET [--stat|--name-only]           what a PR or patch series changes, with line numbers
        |      [--revision N]
        |  git checks TARGET [--logs] [--all]             its CI runs and jobs
        |  git pr REPO --local [--repo PATH]              PR from a checkout's branch, pushed to the GRASP servers
        |      [--branch B] [--into B] [--subject S] [--label L,..] [DESC]
        |  git pr REPO --source URL --branch NAME         PR from a branch another server holds
        |      [--into B] [--subject S] [--label L,..] [DESC]
        |  git pr REPO --commit TIP --clone URL[,URL]     PR of a commit those URLs serve
        |      [--into B] [--subject S] [--branch-name N] [--merge-base C] [--label L[,L]] [DESC]
        |  git pr-update PR --local | --source URL [--branch B] | --commit TIP --clone URL[,URL]
        |  git edit REPO --path P --message M             a commit changing one file, opened as a PR
        |      (--file F | --text T | --delete) [--branch B] [--subject S] [--description D]
        |  git send REPO [BASE] [--repo PATH]             a checkout's commits as a patch series
        |      [--title T] [--description D] | [--revision-of ID]
        |  git patch REPO [--file PATH]                   one kind:1617 patch (git format-patch output
        |      [--root|--root-revision] [--commit C]       from --file or stdin)
        |      [--parent-commit P] [--in-reply-to ID]
        |  git checkout PR [--repo PATH] [--branch B]     fetch a PR's latest commits onto a local branch
        |      [--print]
        |  git apply PATCH_ID [--series] [--check|--print] apply a patch, or its whole series, to the local
        |      [--repo PATH]                                tree (`git am`; --check dry-runs)
        |  git merge PR_OR_PATCH_ID [--yes]               merge it on the repo's GRASP servers
        |                                                   (without --yes only prints the plan)
        |
        |Comments, labels & status:
        |  git comment TARGET|COMMENT|REPO [BODY]         comment or answer one (BODY arg, or piped in)
        |      [--imeta 'URL k=v'|..]
        |  git comment TARGET [BODY] --path F --line N[-M] an inline comment on a change's lines
        |      [--removed] [--commit C]                    (--removed: line N of the old file)
        |  git resolve TARGET COMMENT_ID                  mark an inline review thread resolved
        |  git unresolve COMMENT_ID                       take your resolution back
        |  git review TARGET ack|nack|concept-ack|concept-nack|changes-required [--summary S]
        |  git label TARGET LABEL[,LABEL] [--namespace N] label an issue, patch or PR
        |  git label remove TARGET LABEL[,LABEL]          take back labels you added
        |  git rename TARGET TITLE                        retitle it
        |  git cover-note TARGET [TEXT]                   the summary shown above its description
        |  git open|applied|close|draft TARGET [MESSAGE]  set its status (1630/1631/1632/1633)
        |      applied: [--merge-commit C] [--commit C[,C]] [--patch ID[,ID]]
        |
        |Every verb takes [--relay URL[,URL]]: writes go there instead of the repo's own relays
        |(else your outbox), reads ask there and the repo's relays.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "git",
            tail,
            "git <init|announce|update|list|show|explore|follow|unfollow|following|grasp|refs|state|push-ref|tag|delete-branch|browse|cat|log|blame|show-commit|grep|find|inbox|issue|issues|patches|prs|thread|diff|checks|pr|pr-update|edit|send|patch|checkout|apply|merge|comment|resolve|unresolve|review|label|rename|cover-note|open|applied|close|draft>",
            mapOf(
                "init" to { rest -> GitInitCommand.init(dataDir, rest) },
                "announce" to { rest -> GitRepositoryCommands.announce(dataDir, rest) },
                "update" to { rest -> GitRepositoryCommands.update(dataDir, rest) },
                "list" to { rest -> GitRepositoryCommands.list(dataDir, rest) },
                "show" to { rest -> GitRepositoryCommands.show(dataDir, rest) },
                "explore" to { rest -> GitFollowCommands.explore(dataDir, rest) },
                "follow" to { rest -> GitFollowCommands.follow(dataDir, rest) },
                "unfollow" to { rest -> GitFollowCommands.unfollow(dataDir, rest) },
                "following" to { rest -> GitFollowCommands.following(dataDir, rest) },
                "grasp" to { rest -> GitGraspCommands.dispatch(dataDir, rest) },
                "refs" to { rest -> GitStateCommands.refs(dataDir, rest) },
                "state" to { rest -> GitStateCommands.state(dataDir, rest) },
                "push-ref" to { rest -> GitStateCommands.pushRef(dataDir, rest) },
                "tag" to { rest -> GitStateCommands.tag(dataDir, rest) },
                "delete-branch" to { rest -> GitStateCommands.deleteBranch(dataDir, rest) },
                "browse" to { rest -> GitBrowseCommands.browse(dataDir, rest) },
                "cat" to { rest -> GitBrowseCommands.cat(dataDir, rest) },
                "log" to { rest -> GitBrowseCommands.log(dataDir, rest) },
                "blame" to { rest -> GitBrowseCommands.blame(dataDir, rest) },
                "show-commit" to { rest -> GitBrowseCommands.showCommit(dataDir, rest) },
                "grep" to { rest -> GitBrowseCommands.grep(dataDir, rest) },
                "find" to { rest -> GitBrowseCommands.find(dataDir, rest) },
                "inbox" to { rest -> GitFollowCommands.inbox(dataDir, rest) },
                "issue" to { rest -> issue(dataDir, rest) },
                "issues" to { rest -> GitReadCommands.issues(dataDir, rest) },
                "patches" to { rest -> GitReadCommands.patches(dataDir, rest) },
                "prs" to { rest -> GitReadCommands.prs(dataDir, rest) },
                "thread" to { rest -> GitReadCommands.thread(dataDir, rest) },
                "diff" to { rest -> GitDiffCommand.diff(dataDir, rest) },
                "checks" to { rest -> GitReadCommands.checks(dataDir, rest) },
                "pr" to { rest -> GitPrCommands.pr(dataDir, rest) },
                "pr-update" to { rest -> GitPrCommands.prUpdate(dataDir, rest) },
                "edit" to { rest -> GitProposeCommands.edit(dataDir, rest) },
                "send" to { rest -> GitLocalCommands.send(dataDir, rest) },
                "patch" to { rest -> GitPatchCommands.patch(dataDir, rest) },
                "checkout" to { rest -> GitLocalCommands.checkout(dataDir, rest) },
                "apply" to { rest -> GitApplyCommand.apply(dataDir, rest) },
                "merge" to { rest -> GitMergeCommand.merge(dataDir, rest) },
                "comment" to { rest -> GitCommentCommand.comment(dataDir, rest) },
                "resolve" to { rest -> GitTriageCommands.resolve(dataDir, rest) },
                "unresolve" to { rest -> GitTriageCommands.unresolve(dataDir, rest) },
                "review" to { rest -> GitTriageCommands.review(dataDir, rest) },
                "label" to { rest -> GitLabelCommand.label(dataDir, rest) },
                "rename" to { rest -> GitTriageCommands.rename(dataDir, rest) },
                "cover-note" to { rest -> GitTriageCommands.coverNote(dataDir, rest) },
                "open" to { rest -> GitStatusCommands.open(dataDir, rest) },
                "applied" to { rest -> GitStatusCommands.applied(dataDir, rest) },
                "close" to { rest -> GitStatusCommands.close(dataDir, rest) },
                "draft" to { rest -> GitStatusCommands.draft(dataDir, rest) },
                "merged" to { rest -> GitStatusCommands.applied(dataDir, rest) },
                "resolved" to { rest -> GitStatusCommands.applied(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun issue(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        val subject = args.flag("subject") ?: return Output.error("bad_args", "git issue requires --subject")
        val topics = GitSupport.csv(args, "hashtag")
        val body = GitSupport.text(args, 1, "issue's body").orEmpty()
        val imetas = GitSupport.imetas(args, body)
        // `--relay` is read later (deliveryTargets + fetchRepo's queryTargets).
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.fetchRepo(ctx, ref.address, args, ref.relays) ?: return Output.error("not_found", "no repository announcement found for ${ref.address.toValue()}")
            // The issue the app's "New issue" screen writes, filed under every confirmed maintainer.
            val authority = GitSupport.authorityFor(ctx, ref.address, repo, args)
            val template = GitTemplates.issue(subject, body, ActionSupport.hinted(ctx, repo), topics.map { it.removePrefix("#") }, authority, imetas)
            return GitSupport.send(ctx, template, GitSupport.deliveryTargets(ctx, repo, args), mapOf("repository" to ref.address.toValue(), "subject" to subject))
        }
    }
}
