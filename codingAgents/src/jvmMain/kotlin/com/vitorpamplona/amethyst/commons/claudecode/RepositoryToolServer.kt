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
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRefNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.cancellation.CancellationException

/** Something the user said yes to could not, or may not, be done: [message] is for the agent to pass on. */
class ActionRefused(
    message: String,
) : Exception(message)

/** What an action would do, looked up before the user is asked: [card] is what they approve, [run] does exactly that. */
class RepositoryAction(
    val card: ApprovalCard,
    /** Does it and says what happened; throws [ActionRefused] when it can't, or what the card said changed since. */
    val run: suspend () -> String,
)

/**
 * What an agent may do to a repository beyond pushing its own branch, each time with the user's
 * yes: close, review or retarget a pull request, run CI, publish a release or tag, delete a branch,
 * create, fork or sync a repository, and publish a Nostr one's announcement or state. The same
 * commands stay refused to the agent ([SessionCommandGuard]); merging is [MergeToolServer]'s.
 *
 * As there, the app looks first, asks the user itself ([confirm]) whatever the permission mode, and
 * acts with the user's `gh` ([GitHubActions]) or Nostr key ([NostrActions]).
 */
class RepositoryToolServer(
    private val gitHub: GitHubActions,
    private val nostr: NostrActions,
    /** Shows the user the card and waits for their answer; false when they decline or the turn ends. */
    private val confirm: suspend (tool: String, arguments: JsonObject, card: ApprovalCard) -> Boolean,
) : HostToolServer {
    override val name = NAME

    override val tools =
        listOf(
            tool(
                CLOSE,
                "Closes a pull request, on GitHub or Nostr, or a Nostr patch or issue, without merging it.",
                """"pull_request":{"type":"string","description":"A GitHub pull request's URL, or a Nostr event's nevent, note or hex id"},""" +
                    """"as":{"type":"string","enum":["closed","resolved"],"description":"resolved is Nostr only: marks a proposal merged elsewhere, or an issue solved. Default closed"},""" +
                    """"comment":{"type":"string","description":"GitHub only: a comment to leave"}""",
                "pull_request",
            ),
            tool(
                REVIEW,
                "Submits the user's review of a pull request, on GitHub or Nostr.",
                """"pull_request":{"type":"string","description":"A GitHub pull request's URL, or a Nostr proposal's nevent, note or hex id"},""" +
                    """"verdict":{"type":"string","enum":["approve","request_changes","comment"],"description":"comment is GitHub only"},""" +
                    """"body":{"type":"string"}""",
                "pull_request",
                "verdict",
            ),
            tool(
                COMMENT,
                "Comments on a pull request or issue as the user: on GitHub with their gh, on Nostr (a pull request, patch or issue) " +
                    "signed with their Amethyst account. The only way to comment here: not amy git comment, which signs with a key of its own.",
                """"pull_request":{"type":"string","description":"A GitHub pull request's or issue's URL, or a Nostr event's nevent, note or hex id"},""" +
                    """"body":{"type":"string","description":"The comment, in Markdown"}""",
                "pull_request",
                "body",
            ),
            tool(
                CHANGE_BASE,
                "Changes the branch a GitHub pull request merges into.",
                """"pull_request":{"type":"string","description":"Its URL"},"base":{"type":"string","description":"The new base branch"}""",
                "pull_request",
                "base",
            ),
            tool(
                RUN_CI,
                "Runs GitHub Actions: rerun or rerun_failed or cancel a run, or start a workflow that can be started by hand.",
                """"action":{"type":"string","enum":["rerun","rerun_failed","cancel","start"]},""" +
                    """"run":{"type":"string","description":"For all but start: the run's URL (https://github.com/owner/name/actions/runs/1)"},""" +
                    """"repository":{"type":"string","description":"For start: owner/name"},""" +
                    """"workflow":{"type":"string","description":"For start: the workflow's file name"},""" +
                    """"ref":{"type":"string","description":"For start: the branch or tag; default the default branch"},""" +
                    """"inputs":{"type":"object","description":"For start: the workflow's inputs","additionalProperties":{"type":"string"}}""",
                "action",
            ),
            tool(
                RELEASE,
                "Creates a GitHub release, and its tag when there is none yet. For a Nostr repository, use $TAG.",
                """"repository":{"type":"string","description":"owner/name"},"tag":{"type":"string"},""" +
                    """"target":{"type":"string","description":"The branch or commit to tag; default the default branch. Leave it out when the tag exists"},""" +
                    """"title":{"type":"string"},"notes":{"type":"string"},"draft":{"type":"boolean"},"prerelease":{"type":"boolean"}""",
                "repository",
                "tag",
            ),
            tool(
                TAG,
                "Creates a tag in a GitHub or Nostr repository, at a commit it already has.",
                """"repository":{"type":"string","description":"$REPOSITORY"},"tag":{"type":"string"},""" +
                    """"target":{"type":"string","description":"The branch or full commit id to tag"}""",
                "repository",
                "tag",
                "target",
            ),
            tool(
                DELETE_BRANCH,
                "Deletes a branch of a GitHub or Nostr repository; never the default one.",
                """"repository":{"type":"string","description":"$REPOSITORY"},"branch":{"type":"string"}""",
                "repository",
                "branch",
            ),
            tool(
                CREATE,
                "Creates an empty GitHub repository. For a Nostr one, use $ANNOUNCE.",
                """"repository":{"type":"string","description":"owner/name"},"public":{"type":"boolean","description":"Default false: private"},"description":{"type":"string"}""",
                "repository",
            ),
            tool(
                FORK,
                "Forks a GitHub repository.",
                """"repository":{"type":"string","description":"owner/name"},"organization":{"type":"string","description":"Where to; default the user's account"}""",
                "repository",
            ),
            tool(
                SYNC_FORK,
                "Brings a branch of a GitHub fork up to date with the repository it was forked from, by fast-forward only.",
                """"repository":{"type":"string","description":"The fork, owner/name"},"branch":{"type":"string","description":"Default the fork's default branch"}""",
                "repository",
            ),
            tool(
                ANNOUNCE,
                "Publishes the announcement (kind 30617) of one of the user's own Nostr repositories: creates it, or changes the " +
                    "fields given and keeps the rest.",
                """"identifier":{"type":"string","description":"The repository's identifier (d tag)"},"name":{"type":"string"},"description":{"type":"string"},""" +
                    strings("grasp_servers", "New repositories only: GRASP server hosts") + "," + strings("clone", "Clone URLs") + "," +
                    strings("web", "Web pages") + "," + strings("relays", "Relay URLs") + "," +
                    strings("maintainers", "The other maintainers, as npubs") + "," + strings("topics", "Hashtags") +
                    ""","earliest_commit":{"type":"string","description":"New repositories only: the root commit's id"}""",
                "identifier",
            ),
            tool(
                SIGN_STATE,
                "Signs which commits a Nostr repository's branches are at (its state, kind 30618). It pushes nothing: the servers then " +
                    "take a git push of exactly that. It can't move the default branch once one is signed: $MERGE does.",
                """"repository":{"type":"string","description":"naddr, nostr:// URL or 30617:pubkey:identifier"},""" +
                    """"branches":{"type":"object","description":"Branch name to full commit id","additionalProperties":{"type":"string"}},""" +
                    """"head":{"type":"string","description":"The default branch, to set or change it"}""",
                "repository",
            ),
        )

    private fun strings(
        key: String,
        about: String,
    ) = """"$key":{"type":"array","items":{"type":"string"},"description":"$about"}"""

    private fun tool(
        name: String,
        about: String,
        properties: String,
        vararg required: String,
    ) = HostTool(
        name,
        "$about The app asks the user first. Only when the user asks for it.",
        Json.parseToJsonElement("""{"type":"object","properties":{$properties},"required":[${required.joinToString(",") { "\"$it\"" }}]}""").jsonObject,
    )

    /** Every tool's name as the agent's program knows it: the app asks, so the program need not. */
    val preApproved get() = tools.map { qualifiedName(it.name) }

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tools.none { it.name == tool }) return HostToolResult("No tool named $tool", isError = true)
        var approved = false
        return try {
            val action = look(tool, arguments)
            if (!confirm(qualifiedName(tool), arguments, action.card)) {
                return HostToolResult("Not done: the user did not approve it. Don't do it another way.", isError = true)
            }
            approved = true
            HostToolResult(RepositoryChanges.run { action.run() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: ActionRefused) {
            HostToolResult("Not done: ${e.message}", isError = true)
        } catch (e: Exception) {
            val said = e.message ?: e::class.simpleName
            HostToolResult(if (approved) "It failed: $said. Check whether it went through before trying again." else "Not done: $said", isError = true)
        }
    }

    private suspend fun look(
        tool: String,
        arguments: JsonObject,
    ): RepositoryAction =
        when (tool) {
            CLOSE -> {
                val reference = arguments.needed("pull_request")
                val resolved = arguments.choice("as", "closed", "closed", "resolved") == "resolved"
                val comment = arguments.text("comment")
                if (gitHub.isPullRequest(reference)) {
                    if (resolved) throw ActionRefused("GitHub has no resolved pull requests: it is merged or closed.")
                    gitHub.close(reference, comment)
                } else {
                    if (comment != null) throw ActionRefused("a comment goes with GitHub's only. Leave it out.")
                    nostr.close(reference, resolved)
                }
            }

            REVIEW -> {
                val reference = arguments.needed("pull_request")
                val verdict = arguments.choice("verdict", null, "approve", "request_changes", "comment")
                val body = arguments.text("body")
                if (gitHub.isPullRequest(reference)) gitHub.review(reference, verdict, body) else nostr.review(reference, verdict, body)
            }

            COMMENT -> {
                val reference = arguments.needed("pull_request")
                val body = arguments.needed("body")
                if (gitHub.isItem(reference)) gitHub.comment(reference, body) else nostr.comment(reference, body)
            }

            CHANGE_BASE -> {
                gitHub.changeBase(arguments.needed("pull_request"), arguments.needed("base"))
            }

            RUN_CI -> {
                when (val action = arguments.choice("action", null, "rerun", "rerun_failed", "cancel", "start")) {
                    "start" -> gitHub.startWorkflow(arguments.needed("repository"), arguments.needed("workflow"), arguments.text("ref"), arguments.texts("inputs"))
                    else -> gitHub.controlRun(arguments.needed("run"), action)
                }
            }

            RELEASE -> {
                gitHub.release(
                    arguments.needed("repository"),
                    arguments.needed("tag"),
                    arguments.text("target"),
                    arguments.text("title"),
                    arguments.text("notes"),
                    arguments.flag("draft"),
                    arguments.flag("prerelease"),
                )
            }

            TAG -> {
                val repository = arguments.needed("repository")
                val tag = arguments.needed("tag")
                val target = arguments.needed("target")
                if (gitHub.isRepository(repository)) gitHub.tag(repository, tag, target) else nostr.tag(repository, tag, target)
            }

            DELETE_BRANCH -> {
                val repository = arguments.needed("repository")
                val branch = arguments.needed("branch")
                if (gitHub.isRepository(repository)) gitHub.deleteBranch(repository, branch) else nostr.deleteBranch(repository, branch)
            }

            CREATE -> {
                gitHub.create(arguments.needed("repository"), arguments.flag("public"), arguments.text("description"))
            }

            FORK -> {
                gitHub.fork(arguments.needed("repository"), arguments.text("organization"))
            }

            SYNC_FORK -> {
                gitHub.syncFork(arguments.needed("repository"), arguments.text("branch"))
            }

            ANNOUNCE -> {
                nostr.announce(
                    NostrActions.Announcement(
                        identifier = arguments.needed("identifier"),
                        name = arguments.text("name"),
                        description = arguments.text("description"),
                        graspServers = arguments.list("grasp_servers"),
                        clones = arguments.list("clone"),
                        webs = arguments.list("web"),
                        relays = arguments.list("relays"),
                        maintainers = arguments.list("maintainers"),
                        topics = arguments.list("topics"),
                        earliestCommit = arguments.text("earliest_commit"),
                    ),
                )
            }

            else -> {
                nostr.signState(arguments.needed("repository"), arguments.texts("branches"), arguments.text("head"))
            }
        }

    private fun JsonObject.text(key: String) = string(key)?.trim()?.ifEmpty { null }

    private fun JsonObject.needed(key: String) = text(key) ?: throw ActionRefused("give $key.")

    /** One of [options]; [default] when absent, and refused when that is null. */
    private fun JsonObject.choice(
        key: String,
        default: String?,
        vararg options: String,
    ): String = (text(key)?.lowercase() ?: default)?.takeIf { it in options } ?: throw ActionRefused("$key is one of ${options.joinToString()}.")

    /** Absent is false; anything but true or false is refused rather than read as either. */
    private fun JsonObject.flag(key: String): Boolean {
        val value = this[key] ?: return false
        return (value as? JsonPrimitive)?.booleanOrNull ?: throw ActionRefused("$key is true or false.")
    }

    private fun JsonObject.list(key: String): List<String>? {
        val value = this[key] ?: return null
        val items = (value as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { text -> text.isString }?.content?.trim() }
        if (items == null || items.any { it == null }) throw ActionRefused("$key is a list of strings.")
        return items.filterNotNull().filter { it.isNotEmpty() }
    }

    private fun JsonObject.texts(key: String): Map<String, String> {
        val value = this[key] ?: return emptyMap()
        val entries = (value as? JsonObject) ?: throw ActionRefused("$key is an object of strings.")
        return entries.mapValues { (name, item) -> (item as? JsonPrimitive)?.content ?: throw ActionRefused("$key.$name is not a string.") }
    }

    companion object {
        const val NAME = "amethyst-repository"
        const val CLOSE = "close_pull_request"
        const val REVIEW = "review_pull_request"
        const val COMMENT = "comment_pull_request"
        const val CHANGE_BASE = "change_pull_request_base"
        const val RUN_CI = "run_ci"
        const val RELEASE = "create_release"
        const val TAG = "create_tag"
        const val DELETE_BRANCH = "delete_branch"
        const val CREATE = "create_repository"
        const val FORK = "fork_repository"
        const val SYNC_FORK = "sync_fork"
        const val ANNOUNCE = "publish_nostr_repository"
        const val SIGN_STATE = "sign_nostr_state"
        private const val MERGE = MergeToolServer.MERGE
        private const val REPOSITORY = "GitHub's owner/name, or a Nostr repository's naddr, nostr:// URL or 30617:pubkey:identifier"

        /** Added to a session's instructions when the agent has the tools. */
        const val BRIEF =
            "When the user asks you to close, review or comment on a pull request or issue, run CI, publish a release or tag, delete a branch, or create a " +
                "repository, call the $NAME tools: the app asks them and does it once they approve. Never unasked, and never with a command."

        /** [name] as a branch or tag that is safe in a URL and on a command line; others are left to the user. */
        internal fun refName(name: String): String = GitRefNames.shortOrNull(name) ?: throw ActionRefused("$name is not a branch or tag name this tool takes.")
    }
}
