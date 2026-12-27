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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.AgentPersonas
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaContent
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.io.File

/**
 * `amy buzz personas` and `amy buzz persona …` — my agent personas (NIP-AP kind 30175), built by the
 * same [AgentPersonas] as the app's form. They are read from and written to `--relays`, else the
 * joined workspaces, else the outbox.
 */
object BuzzPersonaCommands {
    private val USAGE =
        """
        |amy buzz persona set SLUG --name NAME [--prompt TEXT | --prompt-file F] [--model M] [--runtime R]
        |    [--provider P] [--avatar URL] [--description T] [--shared | --private]
        |    [--thread-sessions | --channel-sessions] [--relays R,R]   create it, or change only what is given
        |amy buzz persona show SLUG [--relays R,R]    the full definition, system prompt included
        |amy buzz persona delete SLUG --yes [--relays R,R]  ask the relays to delete it (kind 5)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz persona",
            tail,
            USAGE,
            mapOf(
                "set" to { rest -> set(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "delete" to { rest -> delete(dataDir, rest) },
            ),
        )

    /** `buzz personas [--relays R,R] [--timeout SECS]` → lists my kind-30175 persona definitions. */
    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val timeoutMs = args.timeoutMs(15)
        args.rejectExtraPositionals(0)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = BuzzWorkspaceRelays.of(ctx, relaysFlag)
            val personas =
                fetch(ctx, relays, null, timeoutMs)
                    .sortedBy { (persona, _) -> persona.personaOrNull()?.displayName ?: persona.slug() }
                    .map { (persona, seenOn) -> row(persona) + mapOf("relays" to seenOn) }
            Output.emit(mapOf("count" to personas.size, "personas" to personas, "relays" to relays.map { it.url }))
            return 0
        }
    }

    /**
     * My personas, the newest version of each slug with the relays that hold it. Fails when no relay
     * answered, or with [every] when one did not: what it holds may be newer.
     */
    private suspend fun fetch(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        slug: String?,
        timeoutMs: Long,
        every: Boolean = false,
    ): List<Pair<PersonaEvent, List<String>>> {
        val filter = Filter(kinds = listOf(PersonaEvent.KIND), authors = listOf(ctx.identity.pubKeyHex), tags = slug?.let { mapOf("d" to listOf(it)) })
        val read = ctx.drainResult(relays.associateWith { listOf(filter) }, timeoutMs)
        if (!read.anyRelayServed) throw CliFailure("no_relays", "no relay answered: ${relays.joinToString { it.url }}")
        val silent = relays.filter { read.doneReasons[it] != "eose" }
        if (every && silent.isNotEmpty()) {
            throw CliFailure("incomplete_read", "no answer from ${silent.joinToString { it.url }}, which may hold a newer $slug that this would replace; try again, or name the relays to use with --relays")
        }
        val found = read.events.mapNotNull { (relay, event) -> (event as? PersonaEvent)?.let { relay to it } }
        return found.groupBy { it.second.slug() }.values.map { versions ->
            val newest = versions.map { it.second }.maxBy { it.createdAt }
            newest to versions.filter { it.second.id == newest.id }.map { it.first.url }.distinct()
        }
    }

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        if (!AgentPersonas.isValidSlug(slug)) return Output.error("bad_args", "a persona slug matches a-z, 0-9, '-' or '_' (max 64 chars)")
        val name = args.flag("name")
        val promptText = args.flag("prompt")
        val promptFile = args.flag("prompt-file")
        if (promptText != null && promptFile != null) return Output.error("bad_args", "give --prompt or --prompt-file, not both")
        val prompt = promptText ?: promptFile?.let { path -> File(path).takeIf { it.isFile }?.readText() ?: return Output.error("bad_args", "no file at $path") }
        val model = args.flag("model")
        val runtime = args.flag("runtime")
        val provider = args.flag("provider")
        val avatar = args.flag("avatar")
        val description = args.flag("description")
        if (description != null && description.length > PersonaContent.DESCRIPTION_MAX_CHARS) return Output.error("bad_args", "--description takes at most ${PersonaContent.DESCRIPTION_MAX_CHARS} characters")
        val shared = either(args, "shared", "private")
        val threads = either(args, "thread-sessions", "channel-sessions")
        val relaysFlag = args.flag("relays")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val workspaces = BuzzWorkspaceRelays.of(ctx, relaysFlag)
            // The app's composer also keeps personas on the outbox, which the workspaces need not have.
            val read = if (relaysFlag == null) workspaces + ctx.outboxRelays() else workspaces
            val held = fetch(ctx, read, slug, READ_TIMEOUT_MS, every = true).firstOrNull()
            val existing = held?.first
            // Wherever the version it replaces is, so none of them keeps the old one.
            val relays = workspaces + held?.second.orEmpty().mapNotNull { url -> read.firstOrNull { it.url == url } }
            val now =
                when (existing) {
                    null -> AgentPersonas.Fields(displayName = name?.ifBlank { null } ?: return Output.error("bad_args", "a new persona needs --name"))

                    // Rewriting it would drop whatever this could not read.
                    else -> AgentPersonas.fieldsOf(existing) ?: return Output.error("unreadable", "the current version of $slug can't be parsed; not replacing it")
                }
            val fields =
                now.copy(
                    displayName = name ?: now.displayName,
                    systemPrompt = prompt ?: now.systemPrompt,
                    model = model ?: now.model,
                    runtime = runtime ?: now.runtime,
                    provider = provider ?: now.provider,
                    avatarUrl = avatar ?: now.avatarUrl,
                    description = description ?: now.description,
                    shared = shared ?: now.shared,
                    threadSessions = threads ?: now.threadSessions,
                )
            val signed = ctx.signer.sign(AgentPersonas.template(slug, fields, existing))
            val ack = ctx.publish(signed, relays)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(mapOf("event_id" to signed.id, "kind" to signed.kind, "created" to (existing == null)) + row(signed) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    /** True for `--yes`-style flag [on], false for [off], null when neither is given. */
    private fun either(
        args: Args,
        on: String,
        off: String,
    ): Boolean? {
        val isOn = args.bool(on)
        val isOff = args.bool(off)
        require(!(isOn && isOff)) { "give --$on or --$off, not both" }
        return if (isOn || isOff) isOn else null
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val relaysFlag = args.flag("relays")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = BuzzWorkspaceRelays.of(ctx, relaysFlag)
            val (persona, seenOn) = fetch(ctx, relays, slug, READ_TIMEOUT_MS).firstOrNull() ?: return Output.error("not_found", "no persona $slug on ${relays.joinToString { it.url }}")
            Output.emit(row(persona) + mapOf("relays" to seenOn))
            return 0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slug = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val yes = args.bool("yes")
        val relaysFlag = args.flag("relays")
        args.rejectExtraPositionals(1)
        args.rejectUnknown()
        if (!yes) return Output.error("bad_args", "this deletes the persona $slug: pass --yes")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val relays = BuzzWorkspaceRelays.of(ctx, relaysFlag)
            val persona = fetch(ctx, relays, slug, READ_TIMEOUT_MS).firstOrNull()?.first ?: return Output.error("not_found", "no persona $slug on ${relays.joinToString { it.url }}")
            val deletion = DeletionActions.delete(listOf(persona), ctx.signer).single()
            val ack = ctx.publish(deletion, relays)
            RawEventSupport.publishGuard(ack, deletion.id)?.let { return it }
            Output.emit(mapOf("event_id" to deletion.id, "kind" to deletion.kind, "slug" to slug, "deleted" to persona.id) + RawEventSupport.ackFields(ack))
            return 0
        }
    }

    private fun row(persona: PersonaEvent): Map<String, Any?> {
        val content = persona.personaOrNull()
        return mapOf(
            "slug" to persona.slug(),
            "display_name" to content?.displayName,
            "model" to content?.model,
            "runtime" to content?.runtime,
            "provider" to content?.provider,
            "system_prompt" to content?.systemPrompt,
            "avatar_url" to content?.avatarUrl,
            "description" to content?.description,
            "shared" to persona.isShared(),
            "session_policy" to content?.sessionPolicy,
            "created_at" to persona.createdAt,
        )
    }

    private const val READ_TIMEOUT_MS = 8_000L
}
