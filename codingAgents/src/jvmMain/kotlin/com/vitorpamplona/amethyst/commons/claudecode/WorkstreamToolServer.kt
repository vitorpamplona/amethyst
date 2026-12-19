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
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * What a workstream's agent may ask of the workstream itself: [ADD_REPOSITORY], another
 * repository cloned beside the others with push access to a branch of its own. It always asks the
 * user, in the app itself ([confirm]) whatever the permission mode: what the agent may push to is
 * theirs to grant.
 */
class WorkstreamToolServer(
    private val folder: File,
    private val workspaceOf: (File) -> AgentWorkspace?,
    /** Shows the user the card and waits for their answer; false when they decline or the turn ends. */
    private val confirm: suspend (tool: String, arguments: JsonObject, card: ApprovalCard) -> Boolean,
    /** Clones [url] into the workstream and grants its sessions push access to it. */
    private val add: suspend (AgentWorkspace, String) -> AgentWorkspace,
) : HostToolServer {
    override val name = NAME

    override val tools =
        listOf(
            HostTool(
                ADD_REPOSITORY,
                "Adds a repository to this workstream when your work needs a change there too (a library this one uses, say): " +
                    "the app clones it beside the others on a new agent/ branch of its own and gives you push access to that " +
                    "branch. The user approves each one. You can edit and commit in it right away; your session restarts after " +
                    "this turn so pushes to it are allowed, and its own instructions for agents load then.",
                Json
                    .parseToJsonElement(
                        """{"type":"object","properties":{"url":{"type":"string","description":"The repository's clone URL, as git takes it"}},"required":["url"]}""",
                    ).jsonObject,
            ),
        )

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool != ADD_REPOSITORY) return HostToolResult("No tool named $tool", isError = true)
        val workspace = workspaceOf(folder) ?: return HostToolResult("This folder is not a workstream.", isError = true)
        val url = arguments.url() ?: return HostToolResult("Give the repository's clone URL.", isError = true)
        return try {
            if (!confirm(qualifiedName(ADD_REPOSITORY), arguments, cardOf(phrase(CardKey.WORKSTREAM_ADD_REPOSITORY, verbatim(url))))) {
                return HostToolResult("Not added: the user did not approve it. Don't clone it yourself.", isError = true)
            }
            val updated = add(workspace, url)
            val repo = updated.repos.last()
            HostToolResult(
                "Cloned $url into ${repo.name}/, on branch ${repo.branch} from ${repo.baseBranch}. Work and commit there now. " +
                    "After this turn the app restarts your session: then you may push ${repo.branch}, and the repository's own " +
                    "instructions for agents load. Read them before changing more there.",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HostToolResult("Could not add $url: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    private fun JsonObject.url() =
        (this["url"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?.trim()
            ?.ifEmpty { null }

    companion object {
        const val NAME = "amethyst-workstream"
        const val ADD_REPOSITORY = "add_repository"

        /** Added to the workstream's brief when the agent has the tool. */
        const val BRIEF = "If the work needs a change in a repository that isn't here, ask for it with $ADD_REPOSITORY (the user approves it) rather than cloning it yourself."
    }
}
