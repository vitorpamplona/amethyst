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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

/** How [PublishToolServer.OPEN] went. */
sealed interface PublishOutcome {
    data class Opened(
        val url: String,
        /** The fork the branch went to, `owner/name`, when the user can't push to the repository. */
        val fork: String? = null,
        /** What the repository's hooks asked to pass on. */
        val notes: List<String> = emptyList(),
        /** New commits pushed to a pull request already open, rather than a new one. */
        val updated: Boolean = false,
        /** How a Nostr proposal went out ([NostrProposalPublisher.ProposalRoute.words]); null for GitHub. */
        val nostr: String? = null,
    ) : PublishOutcome

    data class Blocked(
        /** Which step stopped it: the repository's hooks, its pre-push checks, the push, `gh`. */
        val step: String,
        val reason: String,
        /** The branch reached the remote before the pull request failed. */
        val pushed: Boolean = false,
        /** Nothing the agent can fix (no `gh`, a fork that couldn't be made): the user's to sort out. */
        val forUser: Boolean = false,
    ) : PublishOutcome
}

/** Where a pull request goes: GitHub, through the user's `gh`, or Nostr, as a NIP-34 proposal signed in the app. */
enum class PublishPlace(
    val id: String,
) {
    GITHUB("github"),
    NOSTR("nostr"),
    ;

    companion object {
        fun of(id: String?): PublishPlace? = entries.firstOrNull { it.id == id?.trim()?.lowercase() }

        /** Where a saved pull request is, by its link. */
        fun ofUrl(url: String): PublishPlace = if (NostrProposalPublisher.isNostr(url)) NOSTR else GITHUB

        /**
         * Where [repo]'s pull request goes: [wanted] when it can go there, else its own place. One on
         * both GitHub and Nostr has no default: it must be [wanted]. The reason when it can't go.
         */
        fun choose(
            repo: WorkspaceRepo,
            nostr: NostrRepoRef?,
            wanted: PublishPlace?,
        ): Pair<PublishPlace?, String?> =
            when (wanted) {
                NOSTR -> {
                    if (nostr != null) {
                        NOSTR to null
                    } else {
                        null to "${repo.name} is not a Nostr repository Amethyst knows (no NIP-34 announcement names it), so it can't take a Nostr proposal. Leave via out."
                    }
                }

                GITHUB -> {
                    if (nostr != null && !repo.onGitHub) {
                        null to "${repo.name} is only on Nostr (${repo.url}); its work goes as a Nostr proposal. Leave via out."
                    } else {
                        GITHUB to null
                    }
                }

                null -> {
                    when {
                        nostr == null -> GITHUB to null

                        !repo.onGitHub -> NOSTR to null

                        // Either could be what the user meant: a guess would publish in the wrong place.
                        else -> null to "${repo.name} is on GitHub and also the Nostr repository ${nostr.identifier}. Call again with via \"github\" or via \"nostr\", the one the user asked for; if they didn't say, ask them which."
                    }
                }
            }
    }
}

/**
 * How an agent in a workstream publishes its work, once the user asks it to:
 *
 * - [OPEN] opens the pull request itself: the app runs the repository's own checks (its agents'
 *   push hooks, [RepoAgentHooks], and its pre-push checks, [BuildGate]), then, on GitHub, pushes
 *   the branch with the user's git and opens the pull request with their `gh`; on Nostr, signs
 *   and sends a NIP-34 proposal with the account signed in to Amethyst ([NostrProposalPublisher]).
 *   The agent gets the link. What stops it comes back to the agent to fix.
 * - [REQUEST] records a pull request (title, description, draft or not) for the user to review on
 *   the Pull requests screen and open, or dismiss: for when the user wants to look first.
 *
 * Reads the workstream of [folder] at each call, so a workstream still cloning when the chat
 * started is found once it is made.
 */
class PublishToolServer(
    private val folder: File,
    private val workspaceOf: (File) -> AgentWorkspace?,
    /** Each repository's commits beyond its base and files not committed, now. */
    private val status: suspend (AgentWorkspace) -> List<WorkspaceRepoStatus>,
    /** Saves the request and tells the user. */
    private val request: (AgentWorkspace, WorkspaceRepo, PublishRequest) -> Unit,
    /** Checks, pushes and opens the pull request, and records it with the workstream. */
    private val open: suspend (AgentWorkspace, WorkspaceRepo, PublishRequest, PublishPlace?) -> PublishOutcome,
    /** Checks and pushes new commits to the pull request already open at the URL given. */
    private val update: suspend (AgentWorkspace, WorkspaceRepo, String) -> PublishOutcome,
) : HostToolServer,
    ApprovalCards {
    override val name = NAME

    private val schema =
        Json
            .parseToJsonElement(
                """{"type":"object","properties":{""" +
                    """"repo":{"type":"string","description":"The repository's folder in the workstream; may be left out when there is only one"},""" +
                    """"title":{"type":"string","description":"The pull request's title"},""" +
                    """"body":{"type":"string","description":"What changed and why, and how it was tested, in Markdown"},""" +
                    """"draft":{"type":"boolean","description":"Open it as a draft (GitHub only). Leave it out unless the user asked for a draft"},""" +
                    """"via":{"type":"string","enum":["github","nostr"],"description":"Where to open it. Required for a repository on both GitHub and Nostr: the one the user asked for, or ask them. Leave it out for one that is only on one of them"}},""" +
                    """"required":["title"]}""",
            ).jsonObject

    override val tools =
        listOf(
            HostTool(
                OPEN,
                "Opens a pull request with your work in this workstream: the app runs the repository's own push checks (its agent hooks " +
                    "and pre-push checks), then on GitHub pushes your branch with the user's git and opens the pull request with their gh, " +
                    "and on a Nostr repository (NIP-34) signs and sends a proposal with the user's Amethyst account, as ngit would (a pull " +
                    "request, or patches). It gives you the link. It is the only way to publish here: never gh pr create, ngit send or amy git pr. Commit everything first. Call it when the user asks you to open, create, send or ship a pull request, " +
                    "once per repository; with a pull request already open, it pushes your new commits to it instead. It can take as " +
                    "long as the checks do. If a check blocks it, fix what it says, commit, and call it again; tell the user the link once it is open. Finishing a task is not a request to open a new " +
                    "one (when unsure, ask), but with one already open, call it unasked once the whole task is done: after every build, test, " +
                    "subagent and background command you started has finished, as the last step before you hand the turn back, not after each edit.",
                schema,
            ),
            HostTool(
                REQUEST,
                "Hands the user a ready pull request (title and description) to review and open themselves on the Pull requests " +
                    "screen. Use it instead of $OPEN when the user wants to look before it goes out (\"prepare a PR\", \"let me " +
                    "review it\"). Commit everything first, call it once per repository, then tell the user it is waiting on the Pull " +
                    "requests screen. Calling it again replaces the earlier request.",
                schema,
            ),
        )

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool != REQUEST && tool != OPEN) return HostToolResult("No tool named $tool", isError = true)
        val workspace =
            workspaceOf(folder)
                ?: return HostToolResult("This folder is neither a workstream nor a Nostr repository's checkout on a branch: there is nothing to publish from here.", isError = true)
        if (tool == REQUEST && workspace.id.startsWith(NostrCheckouts.ID_PREFIX)) {
            return HostToolResult(
                "A checkout outside the workstreams has no Pull requests screen to hold a request. If the user asked to publish, call $OPEN; " +
                    "if they want to look first, tell them the branch is ready for the Propose screen.",
                isError = true,
            )
        }
        val title = arguments.string("title")?.trim().orEmpty()
        if (title.isEmpty()) return HostToolResult("Give the pull request a title.", isError = true)
        val wanted =
            arguments
                .string("repo")
                ?.trim()
                ?.removeSuffix("/")
                ?.ifEmpty { null }
        val repo =
            when {
                wanted != null -> workspace.repos.firstOrNull { it.name == wanted }
                workspace.repos.size == 1 -> workspace.repos.single()
                else -> null
            } ?: return HostToolResult("Say which repository: ${workspace.repos.joinToString { it.name }}.", isError = true)
        val now = status(workspace).firstOrNull { it.repo.name == repo.name }
        if (now != null && now.uncommitted > 0) {
            return HostToolResult("${repo.name} has ${now.uncommitted} files not committed. Commit them (or discard them), then ask again.", isError = true)
        }
        if (now == null || now.ahead == 0) {
            return HostToolResult("${repo.branch} has no commits beyond ${repo.baseBranch} in ${repo.name}: there is nothing to publish yet.", isError = true)
        }
        val via = arguments.string("via")?.takeIf { it.isNotBlank() }
        val place = via?.let { PublishPlace.of(it) ?: return HostToolResult("via is github or nostr.", isError = true) }
        // An open pull request takes new commits once the branch is pushed: no second one to open.
        // Pushed by the app, which can reach the user's fork the agent's own push can't. One merged
        // or closed is done: new work needs a new pull request.
        workspace.pullRequests[repo.name]?.takeIf { it.isOpen }?.let { open ->
            if (tool == REQUEST) {
                return HostToolResult(
                    "${repo.name} already has an open pull request from ${repo.branch}: ${open.url}. Don't ask for another; " +
                        "when the user wants your new commits in it, call $OPEN, which pushes them.",
                    isError = true,
                )
            }
            if (place != null && place != PublishPlace.ofUrl(open.url)) {
                return HostToolResult(
                    "${repo.name} already has an open ${if (PublishPlace.ofUrl(open.url) == PublishPlace.NOSTR) "Nostr proposal" else "pull request"} from ${repo.branch}: ${open.url}. " +
                        "One branch carries one; leave via out to send your new commits to it, or ask the user.",
                    isError = true,
                )
            }
            return result(update(workspace, repo, open.url), repo, now.ahead, "pull request")
        }
        val draft = (arguments["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
        val wish = PublishRequest(title, arguments.string("body")?.trim().orEmpty(), draft, System.currentTimeMillis())
        val kind = if (draft) "draft pull request" else "pull request"
        if (tool == REQUEST) {
            request(workspace, repo, wish)
            return HostToolResult(
                "Asked the user to open a $kind from ${repo.branch} into ${repo.baseBranch} for ${repo.name} " +
                    "(${now.ahead} commits). They review it on the Pull requests screen and decide; don't open it yourself. " +
                    "Tell them it is waiting there.",
            )
        }
        return result(open(workspace, repo, wish, place), repo, now.ahead, kind)
    }

    private fun result(
        outcome: PublishOutcome,
        repo: WorkspaceRepo,
        ahead: Int,
        kind: String,
    ): HostToolResult =
        when (outcome) {
            is PublishOutcome.Opened -> {
                HostToolResult(
                    buildString {
                        if (outcome.nostr != null) {
                            append("Signed and sent ${outcome.nostr} of ${repo.branch} for ${repo.name} ($ahead commits beyond ${repo.baseBranch}), as the Nostr proposal ${outcome.url}")
                        } else if (outcome.updated) {
                            append("Pushed ${repo.branch} to its open pull request ${outcome.url} (${repo.name}, $ahead commits beyond ${repo.baseBranch})")
                        } else {
                            append("Opened the $kind ${outcome.url} from ${repo.branch} into ${repo.baseBranch} for ${repo.name} ($ahead commits)")
                        }
                        outcome.fork?.let { append(", from the user's fork $it, since they can't push to the repository") }
                        append(
                            ". Give the user the link. When a later task on ${repo.branch} is done, every process you started finished, " +
                                "commit and call $OPEN again, unasked: it pushes to this pull request.",
                        )
                        if (outcome.notes.isNotEmpty()) {
                            append("\n\nThe repository's checks passed and said:\n")
                            outcome.notes.forEach { append("- ").append(it).append('\n') }
                        }
                    },
                )
            }

            is PublishOutcome.Blocked -> {
                HostToolResult(
                    if (outcome.forUser) {
                        "Did not publish: ${outcome.step} stopped it.\n\n${outcome.reason}\n\n" +
                            "That is for the user to sort out, not something to fix or work around here: tell them what it said."
                    } else if (outcome.pushed) {
                        "Pushed ${repo.branch}, but ${outcome.step} did not open the pull request: ${outcome.reason}\n\n" +
                            "If it says one already exists, give the user its link; otherwise fix what it says and call $OPEN again."
                    } else {
                        "Did not open the pull request: ${outcome.step} stopped it.\n\n${outcome.reason}\n\n" +
                            "Fix what it says (commit any fix; files left changed count as not committed), then call $OPEN again. " +
                            "If it can't be fixed here, tell the user what blocks it."
                    },
                    isError = true,
                )
            }
        }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val title = arguments.string("title") ?: return null
        return when (tool) {
            OPEN -> cardOf(phrase(CardKey.PUBLISH_OPEN_PR, verbatim(title)))
            REQUEST -> cardOf(phrase(CardKey.PUBLISH_REQUEST_PR, verbatim(title)))
            else -> null
        }
    }

    companion object {
        const val NAME = "amethyst-publish"
        const val REQUEST = "request_publish"
        const val OPEN = "open_pull_request"

        /**
         * Added to the workstream's brief when the agent has the tools. Only on the user's word: an
         * agent told to publish "when the work is ready" asked for a pull request after every task.
         * A pull request already open is the exception: the user expects it to carry the work once a
         * task is done, and having to ask for every push was the complaint. Once per task, after every
         * process the agent started has ended, so a push never lands mid-build or with tests still out.
         */
        const val BRIEF =
            "When the user asks you to open a pull request or a Nostr proposal (or to publish, ship or send the work), commit it and call $OPEN: " +
                "it runs the repository's checks, opens it on GitHub or Nostr as the repository is, and gives you the link. If they want to review it before it " +
                "goes out, call $REQUEST instead. Don't open one otherwise. Once a branch's pull request is open, though, push your work to it " +
                "without waiting to be asked, once per task: when everything is done and every build, test, subagent and background " +
                "command you started has finished, commit, call $OPEN (it pushes to the open one) as your last step, and tell the user."
    }
}
