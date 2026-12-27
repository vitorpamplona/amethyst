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
import com.vitorpamplona.amethyst.commons.actions.BuzzActions
import com.vitorpamplona.amethyst.commons.actions.BuzzReportsReader
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReportAction
import com.vitorpamplona.amethyst.commons.moderation.actions.ReportTemplates
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType

/**
 * `amy buzz report file|list|resolve` — a Buzz workspace's moderation queue, the same reader and the same
 * 9005 + 9044 pair as the app's reports screen. The queue is HTTP (`GET /moderation/reports`, NIP-98,
 * owner/admin); a resolution is a kind-9044 command on the relay socket.
 */
object BuzzReportCommands {
    private val USAGE =
        """
        |amy buzz report file RELAY MSG TYPE [NOTE]        report a message to the workspace's moderators (kind 1984)
        |amy buzz report file RELAY --user PUBKEY TYPE [NOTE] [--channel GID]  …or a person
        |amy buzz report list RELAY [--status open|resolved|dismissed] [--limit N]
        |amy buzz report resolve RELAY REPORT --action delete|dismiss|escalate [--reason TEXT]
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz report",
            tail,
            USAGE,
            mapOf(
                "file" to { rest -> file(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "resolve" to { rest -> resolve(dataDir, rest) },
            ),
        )

    /** The member's side: a NIP-56 report on the workspace relay, whose queue [list] reads. */
    private suspend fun file(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val types = ReportType.entries.joinToString("|") { it.code }
        val usage = "buzz report file RELAY (MSG | --user PUBKEY) $types [NOTE] [--channel GID]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val userFlag = args.flag("user")
        val user = userFlag?.let { input -> decodePublicKeyAsHexOrNull(input.trim())?.takeIf { it.isValid() } ?: return Output.error("bad_args", "invalid public key (npub or 64-char hex): $input") }
        // Without --user the message comes first.
        val at = if (user == null) 2 else 1
        val messageId = if (user == null) args.positionalOrNull(1) ?: return Output.error("bad_args", usage) else null
        val type = args.positionalOrNull(at)?.let(ReportTemplates::parseType) ?: return Output.error("bad_args", usage)
        val note = args.positionalOrNull(at + 1).orEmpty()
        val channelFlag = args.flag("channel")
        args.rejectExtraPositionals(at + 2)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val message = messageId?.let { BuzzMessageCommands.fetchById(ctx, relay, it) ?: return Output.error("not_found", "message $it is not on ${relay.url}") }
            val channel = channelFlag ?: message?.tags?.hTag()
            val report = if (message != null) ReportTemplates.report(message, type, note) else ReportTemplates.reportUser(user!!, type, note)
            val signed = ctx.signer.sign(BuzzActions.reportInChannel(report, channel))
            return BuzzMessageCommands.publishOne(ctx, relay, signed, mapOf("target" to (message?.id ?: user), "type" to type.code, "channel_id" to channel))
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        val status = args.flag("status")
        val limit = args.intFlag("limit", 50)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val reports = fetch(ctx, relay, status, limit) ?: return 1
            Output.emit(mapOf("relay" to relay.url, "count" to reports.size, "reports" to reports.map(::row)))
            return 0
        }
    }

    private suspend fun resolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        val reportRef = args.positionalOrNull(1) ?: return Output.error("bad_args", USAGE)
        val action =
            args.flag("action")?.let(BuzzReportAction::of)
                ?: return Output.error("bad_args", "--action takes ${BuzzReportAction.entries.joinToString("|") { it.code }}")
        val reason = args.flag("reason")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // A report is named by its queue id or by its kind-1984 event id.
            val report =
                fetch(ctx, relay, null, 200)?.firstOrNull { it.id == reportRef || it.reportEventId == reportRef }
                    ?: return Output.error("not_found", "no report $reportRef in the queue at ${relay.url}")
            val deleted =
                BuzzActions.reportedMessage(report)?.takeIf { action == BuzzReportAction.DELETE }?.let { (channel, messageId) ->
                    // Buzz's 9044 records the decision only: the message is removed with a 9005.
                    val signed = ctx.signer.sign(GroupDeleteEventEvent.build(channel, listOf(messageId)))
                    val ack = ctx.publish(signed, setOf(relay))
                    RawEventSupport.publishGuard(ack, signed.id, mapOf("step" to "delete"))?.let { return it }
                    signed.id
                }
            val signed = ctx.signer.sign(BuzzActions.resolveReport(report, action, reason))
            return BuzzMessageCommands.publishOne(
                ctx,
                relay,
                signed,
                mapOf("report" to report.id, "status" to BuzzActions.reportStatus(action), "action" to action.code, "delete_event_id" to deleted),
            )
        }
    }

    private suspend fun fetch(
        ctx: Context,
        relay: NormalizedRelayUrl,
        status: String?,
        limit: Int,
    ): List<BuzzReport>? =
        try {
            BuzzReportsReader.fetch(relay, status, limit, { ctx.okhttp }, Nip98Auth.signerOf(ctx.signer))
        } catch (e: IllegalStateException) {
            Output.error("refused", "the relay refused the report queue: ${e.message}")
            null
        }

    private fun row(report: BuzzReport): Map<String, Any?> =
        mapOf(
            "id" to report.id,
            "report_event_id" to report.reportEventId,
            "reporter" to report.reporter,
            "target_kind" to report.targetKind,
            "target" to report.target,
            "channel_id" to report.channelId,
            "report_type" to report.reportType,
            "note" to report.note,
            "status" to report.status,
            "resolved_by" to report.resolvedBy,
            "created_at" to report.createdAt,
        )
}
