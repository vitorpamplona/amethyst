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
import com.vitorpamplona.amethyst.cli.closingOnInterrupt
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.actions.BuzzActions
import com.vitorpamplona.amethyst.commons.buzz.latestWorkflowDefs
import com.vitorpamplona.amethyst.commons.model.buzz.WorkflowRun
import com.vitorpamplona.amethyst.commons.model.buzz.WorkflowRunAggregator
import com.vitorpamplona.amethyst.commons.model.buzz.WorkflowRunPayload
import com.vitorpamplona.amethyst.commons.model.buzz.WorkflowRunState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.quartz.buzz.workflow.ApprovalDenyEvent
import com.vitorpamplona.quartz.buzz.workflow.ApprovalGrantEvent
import com.vitorpamplona.quartz.buzz.workflow.BuzzApprovalToken
import com.vitorpamplona.quartz.buzz.workflow.WorkflowApprovalRequestedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowCancelledEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowCompletedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowDefEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowFailedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowStepCompletedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowStepStartedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowTriggerEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowTriggeredEvent
import com.vitorpamplona.quartz.buzz.workflow.workflowChannel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * `amy buzz workflow …` — Buzz's **source-confirmed** structured-work + human-approval primitive
 * (kinds 30620 def, 46020 trigger, 46010 approval-requested, 46030/46031 grant/deny, 46001-46007
 * lifecycle), replacing the speculative agent-job protocol (43001-43006).
 *
 * On a real Buzz relay the RELAY parses the workflow YAML, runs the steps, and signs the
 * lifecycle + approval events. Self-hosted on geode there is no workflow engine, so **`amy` is
 * the runner** (`workflow run`) and emits the lifecycle events itself — a documented divergence.
 * The approval gate is faithful: the runner does the agent's work, pauses on a 46010 (addressed to
 * an approver), and only pushes/opens the PR after a human publishes a 46030 grant (46031 = deny).
 *
 * Correlation, self-hosted: the **run id is the trigger's event id, and it doubles as the approval
 * token**, so an `ApprovalGrant`'s `d` tag equals the run id. A real Buzz relay instead issues an
 * approval token (a UUID) and looks a grant up by its hash ([BuzzApprovalToken]): `approve --token`.
 * Run/step folding is the shared [WorkflowRunAggregator] in `commons`.
 */
object BuzzWorkflowCommands {
    private val json = Json { ignoreUnknownKeys = true }

    private val USAGE =
        """
        |amy buzz workflow defs RELAY --channel GID [--timeout SECS]      the channel's definitions: id, name, YAML
        |amy buzz workflow def show RELAY WFID [--timeout SECS]          one definition
        |amy buzz workflow def RELAY --channel GID --yaml TEXT [--name N] publish a definition (30620)
        |    [--id WFID [--expected EVENT]]                              …or a new version of WFID, refused
        |                                                                    when its head is no longer EVENT
        |amy buzz workflow trigger RELAY WFID --task TEXT --channel GID   start a run (kind-46020)
        |amy buzz workflow list RELAY --channel GID [--timeout SECS]      list runs + their state
        |amy buzz workflow show RELAY RUNID [--timeout SECS]             one run's lifecycle
        |amy buzz workflow approve RELAY RUNID [--note N]                grant the approval gate (46030)
        |amy buzz workflow approve RELAY --token UUID [--note N]         …on a Buzz relay: d = sha256(token)
        |amy buzz workflow deny RELAY (RUNID | --token UUID) [--note N]  deny the approval gate (46031)
        |amy buzz workflow run RELAY --exec CMD --channel GID            run the workflow runner
        |    --approver NPUB [--on-approve CMD] [--worktree REPODIR]        agent work → 46010 gate →
        |    [--base-ref REF] [--accept-from npub,…]                        on grant: --on-approve → 46005
        |    [--accept-from-channel] [--poll SECS] [--once]                 (--worktree defaults to cwd;
        |    [--exec-timeout SECS]                                           stop --exec or --on-approve after N seconds (default 1800; 0 = none)
        |                                                                    --accept-from-channel = obey members)
        """.trimMargin()

    /** Entry point for `amy buzz agent up` — build the flag list, then reuse the runner below. */
    internal suspend fun runFromArgs(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = run(dataDir, rest)

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz workflow",
            tail,
            USAGE,
            mapOf(
                "def" to { rest -> if (rest.firstOrNull() == "show") defShow(dataDir, rest.drop(1).toTypedArray()) else def(dataDir, rest) },
                "defs" to { rest -> defs(dataDir, rest) },
                "trigger" to { rest -> trigger(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "approve" to { rest -> decide(dataDir, rest, grant = true) },
                "deny" to { rest -> decide(dataDir, rest, grant = false) },
                "run" to { rest -> run(dataDir, rest) },
            ),
        )

    // ---- requester side ------------------------------------------------------

    /** `workflow trigger RELAY WFID --task TEXT --channel GID` → publishes a kind-46020. */
    private suspend fun trigger(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow trigger RELAY WFID --task TEXT --channel GID"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val wfId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val task = args.flag("task")?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", "pass --task TEXT")
        val channel = args.flag("channel") ?: return Output.error("bad_args", MISSING_CHANNEL_MSG)
        args.rejectUnknown("task", "channel")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(BuzzActions.workflowTrigger(wfId, channel, task))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "run_id" to signed.id, // the trigger id IS the run id and the approval token
                    "workflow" to wfId,
                    "channel" to channel,
                    "relay" to relay.url,
                    "published" to ack.values.any { it.accepted },
                ),
            )
            return 0
        }
    }

    /** `workflow approve|deny RELAY RUNID [--note N]` → publishes a kind-46030/46031 with `d` = run id. */
    private suspend fun decide(
        dataDir: DataDir,
        rest: Array<String>,
        grant: Boolean,
    ): Int {
        val args = Args(rest)
        val verb = if (grant) "approve" else "deny"
        val usage = "buzz workflow $verb RELAY (RUNID | --token UUID) [--note N]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val token = args.flag("token")
        val runId = args.positionalOrNull(1)
        if ((token == null) == (runId == null)) return Output.error("bad_args", usage)
        if (token != null && !BuzzApprovalToken.isToken(token)) {
            return Output.error("bad_args", "--token takes the approval token the relay issued (a UUID)")
        }
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val note = args.flag("note") ?: ""
        args.rejectUnknown("note", "token")
        // A Buzz relay looks the approval up by the token's hash; the self-hosted runner by run id.
        val reference = token?.let { BuzzApprovalToken.hash(it) } ?: runId!!

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = if (grant) ApprovalGrantEvent.build(reference, note) else ApprovalDenyEvent.build(reference, note)
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "run_id" to runId,
                    "token_hash" to token?.let { reference },
                    "decision" to verb,
                    "published" to ack.values.any { it.accepted },
                ),
            )
            return 0
        }
    }

    /**
     * `workflow def RELAY --channel GID --yaml TEXT [--name N]` → publishes a kind-30620 workflow
     * definition under a fresh UUID, the shape the app's workflow editor writes. A Buzz relay
     * parses the YAML and owns the workflow for its author (only the owner may trigger it).
     */
    @OptIn(ExperimentalUuidApi::class)
    private suspend fun def(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow def RELAY --channel GID --yaml TEXT [--name N] [--id WFID [--expected EVENT]]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val channel = args.flag("channel") ?: return Output.error("bad_args", MISSING_CHANNEL_MSG)
        val yaml = args.flag("yaml")?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", "pass --yaml TEXT")
        val name = args.flag("name")
        val existingId = args.flag("id")
        val expected = args.flag("expected")
        if (expected != null && existingId == null) return Output.error("bad_args", "--expected goes with --id: a new workflow has no earlier version")
        val workflowId = existingId ?: Uuid.random().toString()
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val signed = ctx.signer.sign(WorkflowDefEvent.build(workflowId, channel, yaml, name?.ifBlank { null }, expectedRevision = expected))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "workflow_id" to workflowId,
                    "channel" to channel,
                    "relay" to relay.url,
                    "published" to ack.values.any { it.accepted },
                ),
            )
            return 0
        }
    }

    /** `workflow defs RELAY --channel GID`: the newest version of each definition, whose id `trigger` takes. */
    private suspend fun defs(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow defs RELAY --channel GID [--timeout SECS]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val channel = args.flag("channel") ?: return Output.error("bad_args", MISSING_CHANNEL_MSG)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val defs = fetchDefs(ctx, relay, mapOf("h" to listOf(channel)), timeoutMs)
            Output.emit(mapOf("relay" to relay.url, "channel" to channel, "count" to defs.size, "workflows" to defs.map(::defRow)))
            return 0
        }
    }

    private suspend fun defShow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow def show RELAY WFID [--timeout SECS]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val workflowId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val def = fetchDefs(ctx, relay, mapOf("d" to listOf(workflowId)), timeoutMs).firstOrNull() ?: return Output.error("not_found", "no workflow $workflowId on ${relay.url}")
            Output.emit(defRow(def) + mapOf("relay" to relay.url))
            return 0
        }
    }

    private suspend fun fetchDefs(
        ctx: Context,
        relay: NormalizedRelayUrl,
        tags: Map<String, List<String>>,
        timeoutMs: Long,
    ): List<WorkflowDefEvent> =
        latestWorkflowDefs(
            ctx.drain(mapOf(relay to listOf(Filter(kinds = listOf(WorkflowDefEvent.KIND), tags = tags))), timeoutMs, pendingOnAuthRequired = true).map { it.second },
        )

    private fun defRow(def: WorkflowDefEvent): Map<String, Any?> =
        mapOf(
            "workflow_id" to def.workflowId(),
            "name" to def.name()?.ifBlank { null },
            "yaml" to def.yaml(),
            "channel" to def.tags.workflowChannel(),
            "author" to def.pubKey,
            "event_id" to def.id,
            "created_at" to def.createdAt,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow list RELAY --channel GID [--timeout SECS]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val channel = args.flag("channel") ?: return Output.error("bad_args", MISSING_CHANNEL_MSG)
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        args.rejectUnknown("channel", "timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val runs = WorkflowRunAggregator.byPriority(fetchRuns(ctx, relay, channel, timeoutSecs))
            Output.emit(mapOf("relay" to relay.url, "count" to runs.size, "runs" to runs.map { it.toRow() }))
            return 0
        }
    }

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz workflow show RELAY RUNID [--timeout SECS]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val runId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        args.rejectUnknown("timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The run id is the trigger's id; the lifecycle events carry the run id only in their JSON
            // `content` (+ an `h` channel tag), so we can't query them by `#e`/`#d`. Resolve the channel
            // from the trigger, then fold the whole channel — the same path `list` takes.
            val trigger =
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = listOf(WorkflowTriggerEvent.KIND), ids = listOf(runId)))), timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<WorkflowTriggerEvent>()
                    .firstOrNull { it.id == runId }
                    ?: return Output.error("not_found", "no workflow trigger $runId on ${relay.url}")
            val channel = trigger.tags.workflowChannel() ?: return Output.error("not_found", "trigger $runId has no channel")
            val run =
                fetchRuns(ctx, relay, channel, timeoutSecs).firstOrNull { it.runId == runId }
                    ?: return Output.error("not_found", "no run $runId on ${relay.url}")
            Output.emit(run.toRow() + mapOf("relay" to relay.url))
            return 0
        }
    }

    /**
     * All workflow events on a channel, folded into runs. Two-phase: the trigger + lifecycle events
     * are scoped by the channel `h` tag, but the approval grant/deny events (46030/46031) reference
     * their run only by a `d` tag (= the token = the run id) — and quartz's shared event store routes
     * every `#d` filter to the addressable `d_tag` column, which is NULL for a regular kind like
     * 46030, so they can't be fetched by `#d`. Instead we fetch them by **author** — every 46010 gate
     * names its approver in a `p` tag, so those are exactly the keys that can sign a decision — and
     * the aggregator matches each decision to its run by the `d`-tag token it reads off the event.
     */
    private suspend fun fetchRuns(
        ctx: Context,
        relay: NormalizedRelayUrl,
        channel: String,
        timeoutSecs: Long,
    ): List<WorkflowRun> {
        val base =
            ctx
                .drain(mapOf(relay to listOf(Filter(kinds = listOf(WorkflowTriggerEvent.KIND) + LIFECYCLE_KINDS, tags = mapOf("h" to listOf(channel))))), timeoutSecs * 1000, pendingOnAuthRequired = true)
                .map { it.second }
        val approvers =
            base
                .filterIsInstance<WorkflowApprovalRequestedEvent>()
                .mapNotNull { it.approver() }
                .distinct()
        val decisions =
            if (approvers.isEmpty()) {
                emptyList()
            } else {
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = DECISION_KINDS, authors = approvers))), timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
            }
        return WorkflowRunAggregator.aggregate(base + decisions)
    }

    private fun WorkflowRun.toRow(): Map<String, Any?> =
        mapOf(
            "run_id" to runId,
            "state" to state.name.lowercase(),
            "workflow" to workflowId,
            "channel" to channel,
            "task" to task,
            "requester" to requester,
            "pending_approver" to pendingApprover,
            "approval_token" to if (state == WorkflowRunState.AWAITING_APPROVAL) approvalToken else null,
            "result" to result,
            "error" to error,
            "last_step" to lastStep,
            "created_at" to createdAt,
            "updated_at" to updatedAt,
        )

    // ---- runner --------------------------------------------------------------

    private class AwaitingRun(
        val channel: String,
        val requester: HexKey?,
        val worktree: String?,
        val branch: String?,
    )

    /** The worktree path/branch for a run are deterministic from its id, so a restarted runner
     *  (or a `--once` resolve pass in a fresh process) can rebuild the [AwaitingRun] it lost. */
    private fun worktreeDirFor(runId: HexKey): File = File(System.getProperty("java.io.tmpdir"), "buzz-runs/${runId.take(12)}")

    private fun branchFor(runId: HexKey): String = "claude/run-${runId.take(12)}"

    /** The runner. A Ctrl-C or `kill` cancels it, which stops the command it is running. */
    private suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = closingOnInterrupt { runUntilStopped(dataDir, rest) }

    private suspend fun runUntilStopped(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", USAGE)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val exec = args.flag("exec") ?: return Output.error("bad_args", "pass --exec CMD (the agent's work step)")
        val channel = args.flag("channel") ?: return Output.error("bad_args", MISSING_CHANNEL_MSG)
        val approverInput = args.flag("approver") ?: return Output.error("bad_args", "pass --approver NPUB (who signs off the gate)")
        val approver = UserInput.requireKey(approverInput, "--approver")
        val onApprove = args.flag("on-approve") // push + open PR; runs in the worktree after grant
        // The worktree defaults to the current directory: the runner isolates each run in its own
        // git worktree off it, and the common case is "run me inside my checkout." Pass --worktree to
        // point elsewhere.
        val worktreeBase = args.flag("worktree") ?: System.getProperty("user.dir")
        val baseRef = args.flag("base-ref") ?: "HEAD"
        val once = args.bool("once")
        val pollSecs = args.longFlag("poll", 5, min = 0)
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        // As `buzz agent serve`: a command that hangs would otherwise stop the runner, approvals included.
        val execTimeoutSecs = args.longFlag("exec-timeout", EXEC_TIMEOUT_SECS, min = 0)
        val fromChannel = args.bool("accept-from-channel")
        val explicitAccept =
            args
                .listFlagOrNull("accept-from")
                ?.map { UserInput.requireKey(it, "--accept-from") }
                ?.toSet()
        args.rejectUnknown("exec", "channel", "approver", "on-approve", "worktree", "base-ref", "once", "poll", "timeout", "exec-timeout", "accept-from", "accept-from-channel")

        if (!File(worktreeBase).isDirectory) return Output.error("bad_args", "--worktree is not a directory: $worktreeBase")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex

            // Intake allowlist: explicit --accept-from ∪ the channel's kind-39002 roster (when
            // --accept-from-channel). Null = obey anyone who can post to the relay. On a shared
            // community you own no relay for, --accept-from-channel scopes the agent to members.
            val acceptFrom: Set<HexKey>? =
                if (fromChannel) {
                    (explicitAccept ?: emptySet()) + channelMembers(ctx, relay, channel, timeoutSecs)
                } else {
                    explicitAccept
                }
            val started = mutableSetOf<HexKey>() // triggers we've begun
            val awaiting = mutableMapOf<HexKey, AwaitingRun>() // runId -> worktree while at the gate
            val decided = mutableSetOf<HexKey>()

            // Seed from existing runs so a restart doesn't re-run finished work. A run the runner has
            // already carried to a terminal outcome (COMPLETED/FAILED/CANCELLED) is done. A run still
            // needing the runner to act — parked at the gate (AWAITING_APPROVAL), granted-but-not-yet
            // -shipped (APPROVED), or denied-but-its-worktree-still-around (DENIED) — is rebuilt into
            // `awaiting` from its run id (the worktree/branch are deterministic) so a decision arriving
            // in a later poll (or a fresh `--once` process) still resolves. The in-memory `awaiting`
            // map is a cache, not the source of truth — the relay is.
            fetchRuns(ctx, relay, channel, timeoutSecs).forEach { runv ->
                if (runv.state != WorkflowRunState.TRIGGERED) started.add(runv.runId)
                val ch = runv.channel
                when (runv.state) {
                    WorkflowRunState.COMPLETED, WorkflowRunState.FAILED, WorkflowRunState.CANCELLED -> {
                        decided.add(runv.runId)
                    }

                    WorkflowRunState.AWAITING_APPROVAL, WorkflowRunState.APPROVED, WorkflowRunState.DENIED -> {
                        if (ch != null) {
                            awaiting[runv.runId] =
                                AwaitingRun(
                                    channel = ch,
                                    requester = runv.requester,
                                    worktree = worktreeBase?.let { worktreeDirFor(runv.runId).absolutePath },
                                    branch = worktreeBase?.let { branchFor(runv.runId) },
                                )
                        }
                    }

                    WorkflowRunState.TRIGGERED, WorkflowRunState.RUNNING -> {}
                }
            }

            if (!once) {
                Output.emit(mapOf("running" to me, "relay" to relay.url, "channel" to channel, "approver" to approver, "seeded" to started.size))
                System.err.println("[workflow] runner up on ${relay.url} #$channel — gate → $approver — Ctrl-C to stop")
            }

            val summary = mutableListOf<Map<String, Any?>>()
            while (true) {
                // 1. Start new triggers (agent work → 46010 gate).
                fetchRuns(ctx, relay, channel, timeoutSecs)
                    .filter { it.state == WorkflowRunState.TRIGGERED && it.runId !in started }
                    .filter { acceptFrom == null || it.requester in acceptFrom }
                    .forEach { runv ->
                        started.add(runv.runId)
                        val a = startRun(ctx, relay, me, runv, exec, approver, worktreeBase, baseRef, execTimeoutSecs)
                        if (a != null) awaiting[runv.runId] = a else decided.add(runv.runId)
                        summary.add(mapOf("run_id" to runv.runId, "stage" to if (a != null) "awaiting_approval" else "failed"))
                    }

                // 2. Resolve gates whose decision has arrived. Grants/denies reference the run only by
                //    a `d`-tag token, which quartz's store can't serve via `#d` on a regular kind, so we
                //    fetch the approver's decisions by author and match the token to a run at the gate.
                val decisions =
                    if (awaiting.isEmpty()) {
                        emptyList()
                    } else {
                        ctx.drain(mapOf(relay to listOf(Filter(kinds = DECISION_KINDS, authors = listOf(approver)))), timeoutSecs * 1000, pendingOnAuthRequired = true).map { it.second }
                    }
                decisions.forEach { d ->
                    val (runId, granted) =
                        when (d) {
                            is ApprovalGrantEvent -> (d.tokenHash() ?: return@forEach) to true
                            is ApprovalDenyEvent -> (d.tokenHash() ?: return@forEach) to false
                            else -> return@forEach
                        }
                    val a = awaiting[runId] ?: return@forEach
                    if (runId in decided) return@forEach
                    decided.add(runId)
                    awaiting.remove(runId)
                    resolve(ctx, relay, runId, a, granted, onApprove, worktreeBase, execTimeoutSecs)
                    summary.add(mapOf("run_id" to runId, "stage" to if (granted) "completed" else "denied"))
                    if (!once) System.err.println("[workflow] ${if (granted) "granted → shipped" else "denied"} run ${runId.take(12)}…")
                }

                if (once) {
                    Output.emit(mapOf("relay" to relay.url, "handled" to summary.size, "runs" to summary))
                    return 0
                }
                delay(pollSecs * 1000)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        return 0
    }

    /** Emit 46001/46002, run --exec in a worktree, emit 46003 + the 46010 gate. Null if the work failed. */
    private suspend fun startRun(
        ctx: Context,
        relay: NormalizedRelayUrl,
        me: HexKey,
        runv: WorkflowRun,
        exec: String,
        approver: HexKey,
        worktreeBase: String?,
        baseRef: String,
        execTimeoutSecs: Long,
    ): AwaitingRun? {
        val channel = runv.channel ?: return null
        val runId = runv.runId
        emit(ctx, relay, WorkflowTriggeredEvent.build(channel, payload(WorkflowRunPayload(run = runId, workflow = runv.workflowId, task = runv.task))))
        emit(ctx, relay, WorkflowStepStartedEvent.build(channel, payload(WorkflowRunPayload(run = runId, step = "build"))))

        val branch = worktreeBase?.let { branchFor(runId) }
        val workdir = worktreeBase?.let { worktreeDirFor(runId).absolutePath }
        val env =
            buildMap {
                put("BUZZ_RUN", runId)
                put("BUZZ_CHANNEL", channel)
                put("BUZZ_RELAY", relay.url)
                put("BUZZ_AGENT", me)
                runv.requester?.let { put("BUZZ_REQUESTER", it) }
                branch?.let { put("BUZZ_BRANCH", it) }
                workdir?.let { put("BUZZ_WORKTREE", it) }
                put("BUZZ_BASE_REF", baseRef)
            }

        var started = false

        // Failed, or stopped halfway: no runner comes back to either. What the agent wrote stays on the branch.
        suspend fun discard() =
            withContext(NonCancellable) {
                if (worktreeBase == null || workdir == null) return@withContext
                if (started && !saveWork(workdir, runId)) {
                    System.err.println("[workflow] could not commit the work of run ${runId.take(12)}…: it is still in $workdir")
                } else {
                    removeWorktree(worktreeBase, workdir)
                }
            }
        val work =
            try {
                if (worktreeBase != null && workdir != null && branch != null) {
                    val wt = File(workdir)
                    wt.parentFile?.mkdirs()
                    git(worktreeBase, "worktree", "prune")
                    FileSystem.SYSTEM.deleteRecursivelyQuietly(wt.toOkioPath())
                    val add = git(worktreeBase, "worktree", "add", "-B", branch, workdir, baseRef)
                    if (add.exit != 0) {
                        emit(ctx, relay, WorkflowFailedEvent.build(channel, payload(WorkflowRunPayload(run = runId, error = "worktree: ${add.err.take(500)}"))))
                        return null
                    }
                }
                started = true
                ShellExec.run(exec, runv.task ?: "", env, execTimeoutSecs, workdir)
            } catch (e: CancellationException) {
                discard()
                throw e
            }
        if (work.exit != 0) {
            discard()
            emit(ctx, relay, WorkflowFailedEvent.build(channel, payload(WorkflowRunPayload(run = runId, error = (work.stderr.ifBlank { work.stdout }).take(MAX)))))
            return null
        }
        // The work is done: a stop that comes now must not keep it from the gate, where the next runner finds it.
        withContext(NonCancellable) {
            emit(ctx, relay, WorkflowStepCompletedEvent.build(channel, payload(WorkflowRunPayload(run = runId, step = "build"))))
            // Pause on the approval gate — a human reviews the work before it ships.
            emit(ctx, relay, WorkflowApprovalRequestedEvent.build(channel, approver, payload(WorkflowRunPayload(run = runId, note = work.stdout.take(1000)))))
        }
        return AwaitingRun(channel, runv.requester, workdir, branch)
    }

    /** On grant: run --on-approve (push + PR) and emit 46005 with its output. On deny: just discard. */
    private suspend fun resolve(
        ctx: Context,
        relay: NormalizedRelayUrl,
        runId: HexKey,
        a: AwaitingRun,
        granted: Boolean,
        onApprove: String?,
        worktreeBase: String?,
        execTimeoutSecs: Long,
    ) {
        var shipped = false
        try {
            // A deny (46031) is itself the terminal signal — the aggregator folds it to DENIED — so the
            // runner only discards the unshipped work (the `finally` removes the worktree); emitting a
            // competing 46007 cancelled would just race the deny for "newest terminal".
            if (!granted) return
            val prUrl =
                if (onApprove != null) {
                    val env =
                        buildMap {
                            put("BUZZ_RUN", runId)
                            a.branch?.let { put("BUZZ_BRANCH", it) }
                            a.worktree?.let { put("BUZZ_WORKTREE", it) }
                        }
                    val r = ShellExec.run(onApprove, "", env, execTimeoutSecs, a.worktree)
                    if (r.exit != 0) {
                        emit(ctx, relay, WorkflowFailedEvent.build(a.channel, payload(WorkflowRunPayload(run = runId, error = "on-approve: ${(r.stderr.ifBlank { r.stdout }).take(MAX)}"))))
                        return
                    }
                    r.stdout.trim().takeIf { it.isNotBlank() }
                } else {
                    null
                }
            shipped = true
            withContext(NonCancellable) { emit(ctx, relay, WorkflowCompletedEvent.build(a.channel, payload(WorkflowRunPayload(run = runId, pr = prUrl)))) }
        } finally {
            // The worktree lives under the runner's tmpdir but *belongs* to the repo at worktreeBase,
            // so `git worktree remove` must run against that repo, not the worktree's own parent path.
            // Stopped before it shipped, the run is still approved: the next runner ships it, from here.
            val stopped = !shipped && !currentCoroutineContext().isActive
            if (a.worktree != null && worktreeBase != null && !stopped) removeWorktree(worktreeBase, a.worktree)
        }
    }

    // ---- helpers -------------------------------------------------------------

    /**
     * Commits what an unfinished run left uncommitted in its [worktree], on the run's own branch: agents
     * commit when they are done. No hook may refuse it, and no signing key may ask for a password.
     * False when git couldn't.
     */
    private suspend fun saveWork(
        worktree: String,
        runId: HexKey,
    ): Boolean {
        val status = git(worktree, "status", "--porcelain")
        if (status.exit == 0 && status.out.isBlank()) return true
        if (git(worktree, "add", "-A").exit != 0) return false
        val identity = arrayOf("-c", "user.name=Buzz Agent", "-c", "user.email=agent@localhost", "-c", "commit.gpgsign=false")
        return git(worktree, *identity, "commit", "-q", "--no-verify", "-m", "wip: unfinished Buzz run ${runId.take(12)}").exit == 0
    }

    /** Also when the runner is being stopped, which cancels everything else. The branch stays. */
    private suspend fun removeWorktree(
        worktreeBase: String,
        worktree: String,
    ) = withContext(NonCancellable) {
        git(worktreeBase, "worktree", "remove", "--force", worktree)
        git(worktreeBase, "worktree", "prune")
    }

    private fun payload(p: WorkflowRunPayload): String = json.encodeToString(p)

    private suspend fun emit(
        ctx: Context,
        relay: NormalizedRelayUrl,
        template: EventTemplate<out Event>,
    ) {
        val signed = ctx.signer.sign(template)
        ctx.publish(signed, setOf(relay))
    }

    private class ExecResult(
        val exit: Int,
        val out: String,
        val err: String,
    )

    private suspend fun git(
        dir: String,
        vararg gitArgs: String,
    ): ExecResult =
        withContext(Dispatchers.IO) {
            val proc = ProcessBuilder(listOf("git", "-C", dir) + gitArgs).withoutKeys().start()
            coroutineScope {
                val out = async { proc.inputStream.readBytes().decodeToString() }
                val err = async { proc.errorStream.readBytes().decodeToString() }
                proc.waitFor()
                ExecResult(proc.exitValue(), out.await(), err.await())
            }
        }

    /** Latest kind-39002 roster for [channel] → its member pubkeys (empty if the relay serves none). */
    private suspend fun channelMembers(
        ctx: Context,
        relay: NormalizedRelayUrl,
        channel: String,
        timeoutSecs: Long,
    ): Set<HexKey> =
        ctx
            .drain(mapOf(relay to listOf(Filter(kinds = listOf(GroupMembersEvent.KIND), tags = mapOf("d" to listOf(channel))))), timeoutSecs * 1000, pendingOnAuthRequired = true)
            .map { it.second }
            .filterIsInstance<GroupMembersEvent>()
            .maxByOrNull { it.createdAt }
            ?.members()
            ?.toSet()
            .orEmpty()

    private const val MAX = 60_000

    private const val EXEC_TIMEOUT_SECS = 1_800L

    /** Message for the `bad_args` error raised when `--channel` is missing. */
    private const val MISSING_CHANNEL_MSG = "pass --channel GID"

    private val LIFECYCLE_KINDS =
        listOf(
            WorkflowTriggeredEvent.KIND,
            WorkflowStepStartedEvent.KIND,
            WorkflowStepCompletedEvent.KIND,
            WorkflowApprovalRequestedEvent.KIND,
            WorkflowCompletedEvent.KIND,
            WorkflowFailedEvent.KIND,
            WorkflowCancelledEvent.KIND,
        )
    private val DECISION_KINDS = listOf(ApprovalGrantEvent.KIND, ApprovalDenyEvent.KIND)
}
