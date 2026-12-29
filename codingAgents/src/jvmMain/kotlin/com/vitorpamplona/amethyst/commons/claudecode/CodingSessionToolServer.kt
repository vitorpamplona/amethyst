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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The assistant hands work over to a coding agent: a new workstream (fresh clones of the
 * repositories on new `agent/` branches, run by Claude Code or Codex on this computer) with the
 * assistant's brief waiting in its composer. The assistant does not drive the session: the user
 * reads the brief, edits it if they like and sends it, and from then on talks to the coding agent
 * themselves. Starting one always asks, whatever the permission mode.
 *
 * Desktop only: no other platform runs a coding agent.
 */
class CodingSessionToolServer(
    /** The repositories the app knows, by label and clone URL. */
    private val known: suspend () -> List<RepoCandidate>,
    /** Who would run it, or null when no agent program is installed. */
    private val agent: () -> AgentName?,
    /** Opens the workstream on [urls], the brief in its composer; returns its chat's key. */
    private val start: suspend (urls: List<String>, title: String?, brief: String) -> String,
    /** Shows the chat [key] names. */
    private val show: (key: String) -> Unit,
) : HostToolServer,
    ApprovalCards {
    /** An agent program, as the card names it. */
    class AgentName(
        val displayName: String,
    )

    override val name = NAME
    override val tools = TOOLS

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    /** A repository the call names, as the app knows it or as a bare URL it doesn't. */
    class Resolved(
        val url: String,
        val label: String,
        val known: Boolean,
    )

    @Volatile
    private var catalog: List<RepoCandidate> = emptyList()

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult =
        try {
            when (tool) {
                LIST -> list(arguments)
                START -> start(arguments)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            HostToolResult("The coding session didn't open: ${e.message}", isError = true)
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }

    override suspend fun prepare(
        tool: String,
        arguments: JsonObject,
    ) {
        // The card is drawn from what the app knows: read it before the card, off the UI thread.
        if (tool == START) catalog = known()
    }

    private suspend fun list(arguments: JsonObject): HostToolResult {
        val query =
            arguments
                .string("query")
                ?.trim()
                ?.lowercase()
                .orEmpty()
        val all = known().also { catalog = it }
        val matches = all.filter { query.isEmpty() || query in it.label.lowercase() || query in it.url.lowercase() || it.description?.lowercase()?.contains(query) == true }
        if (matches.isEmpty()) return HostToolResult(if (all.isEmpty()) "The app knows no repositories yet: ask the user for a clone URL." else "No known repository matches \"$query\".")
        return HostToolResult(
            matches.take(MAX_LISTED).joinToString("\n") { r ->
                "- " + r.label + ": " + r.url + (r.description?.let { " (" + it.take(120) + ")" } ?: "")
            },
        )
    }

    private suspend fun start(arguments: JsonObject): HostToolResult {
        val runner = agent() ?: return HostToolResult("No coding agent (Claude Code or Codex) is installed on this computer: nothing was opened.", isError = true)
        val brief = arguments.string("brief")?.trim()?.ifEmpty { null } ?: return HostToolResult("Give `brief`: what the coding agent should do.", isError = true)
        val names = repositoriesOf(arguments)
        if (names.isEmpty()) return HostToolResult("Give `repositories`: a name from $LIST, or a clone URL.", isError = true)
        if (catalog.isEmpty()) catalog = known()
        val resolved = names.map { resolve(it) ?: return HostToolResult("\"$it\" is neither a repository the app knows nor a clone URL: look it up with $LIST.", isError = true) }
        val key = start(resolved.map { it.url }, arguments.string("title")?.trim()?.ifEmpty { null }, brief)
        show(key)
        return HostToolResult(
            "Opened a coding session on ${resolved.joinToString { it.label }}, run by ${runner.displayName}. It is cloning now; the brief waits in " +
                "its composer for the user to read and send. You don't see or steer that session: the user talks to it there.",
        )
    }

    private fun repositoriesOf(arguments: JsonObject): List<String> = (arguments["repositories"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.ifEmpty { null } }.orEmpty().distinct()

    /** [name] as a known repository's label or URL, else as a clone URL the app hasn't seen. */
    fun resolve(name: String): Resolved? {
        val normalized = NostrWorkspaces.normalize(name)
        catalog.firstOrNull { NostrWorkspaces.normalize(it.url) == normalized }?.let { return Resolved(it.url, it.label, true) }
        catalog.filter { it.label.equals(name, ignoreCase = true) }.takeIf { it.size == 1 }?.let { return Resolved(it[0].url, it[0].label, true) }
        return if (RepoCatalog.gitCanClone(name)) Resolved(name, name, false) else null
    }

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        if (tool != START) return null
        val repos = repositoriesOf(arguments).map { resolve(it) ?: Resolved(it, it, false) }
        val lines = ArrayList<CardText>()
        lines.add(phrase(CardKey.CODING_SESSION_START, itemsOf(repos.map { it.label })))
        repos.filter { !it.known }.forEach { lines.add(phrase(CardKey.CODING_SESSION_UNKNOWN_REPO, verbatim(it.url))) }
        agent()?.let { lines.add(phrase(CardKey.CODING_SESSION_AGENT, verbatim(it.displayName))) }
        // Its start only: the whole brief waits in the composer, and a long one would push the card's buttons out of a small panel.
        arguments
            .string("brief")
            ?.trim()
            ?.ifEmpty { null }
            ?.let { lines.add(phrase(CardKey.CODING_SESSION_BRIEF, quoted(startOf(it)))) }
        lines.add(phrase(CardKey.CODING_SESSION_PUSH))
        return ApprovalCard(lines)
    }

    private fun startOf(brief: String): String {
        val flat = brief.replace(WHITESPACE, " ")
        return if (flat.length > BRIEF_SHOWN) flat.take(BRIEF_SHOWN).trimEnd() + "\u2026" else flat
    }

    companion object {
        /** How much of the brief the card shows. */
        const val BRIEF_SHOWN = 240
        private val WHITESPACE = Regex("\\s+")

        const val NAME = "amethyst-coding"
        const val LIST = "coding_repositories"
        const val START = "start_coding_session"
        private const val TAG = "CodingSessionToolServer"
        private const val MAX_LISTED = 40

        /** Opening one starts a program with write access to new clones: always asks. */
        val ALWAYS_ASK = setOf(START)
        val READ_ONLY_TOOLS = listOf(LIST)

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        val TOOLS =
            listOf(
                HostTool(
                    LIST,
                    "Lists the code repositories the app knows (cloned before, or announced on Nostr), with each clone URL, to pick " +
                        "from for $START. Read-only.",
                    schema("""{"type":"object","properties":{"query":{"type":"string","description":"Part of a name, URL or description; leave out for all"}}}"""),
                ),
                HostTool(
                    START,
                    "Opens a coding session: a new workstream with fresh clones of the repositories on new agent/ branches, run by the " +
                        "coding agent installed on this computer, with your brief waiting in its composer. The user approves it, reads " +
                        "the brief and sends it themselves; you can't see or steer the session after.",
                    schema(
                        """{"type":"object","properties":{"repositories":{"type":"array","items":{"type":"string"},"description":"Names from $LIST, or clone URLs"},""" +
                            """"brief":{"type":"string","description":"The task for the coding agent: what to change and why, what the user said, and how to check it"},""" +
                            """"title":{"type":"string","description":"A short name for the workstream"}},"required":["repositories","brief"]}""",
                    ),
                ),
            )

        const val BRIEF =
            "When the user wants a change to code (a bug fixed or a feature in Amethyst or another repository), you can hand it " +
                "to a coding agent on this computer (amethyst-coding): find the repository with $LIST, then $START with a brief " +
                "a developer could act on, written from what the user said. They approve it and send the brief themselves."
    }
}
