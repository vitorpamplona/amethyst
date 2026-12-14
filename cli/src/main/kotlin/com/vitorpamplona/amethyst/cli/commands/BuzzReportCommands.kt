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
import com.vitorpamplona.amethyst.commons.actions.BuzzReportsReader
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReportAction
import com.vitorpamplona.quartz.buzz.moderation.ModerationResolveReportEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/**
 * `amy buzz report list|resolve` — a Buzz workspace's moderation queue, the same reader and the same
 * 9005 + 9044 pair as the app's reports screen. The queue is HTTP (`GET /moderation/reports`, NIP-98,
 * owner/admin); a resolution is a kind-9044 command on the relay socket.
 */
object BuzzReportCommands {
    private val USAGE =
        """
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
                "list" to { rest -> list(dataDir, rest) },
                "resolve" to { rest -> resolve(dataDir, rest) },
            ),
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::normalizeGroupRelay) ?: return Output.error("bad_args", USAGE)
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
        val relay = args.positionalOrNull(0)?.let(::normalizeGroupRelay) ?: return Output.error("bad_args", USAGE)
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
                    ?: return Output.error("not_found", "no report $reportRef in the queue at $relay")
            val channel = report.channelId
            val deleted =
                if (action == BuzzReportAction.DELETE && report.targetKind == BuzzReport.TARGET_EVENT && channel != null) {
                    // Buzz's 9044 records the decision only: the message is removed with a 9005.
                    val signed = ctx.signer.sign(GroupDeleteEventEvent.build(channel, listOf(report.target)))
                    val ack = ctx.publish(signed, setOf(relay))
                    RawEventSupport.publishGuard(ack, signed.id, mapOf("step" to "delete"))?.let { return it }
                    signed.id
                } else {
                    null
                }
            val status = if (action == BuzzReportAction.DISMISS) BuzzReport.STATUS_DISMISSED else BuzzReport.STATUS_RESOLVED
            val signed = ctx.signer.sign(ModerationResolveReportEvent.build(report.reportEventId, status, action.code, reason))
            return BuzzMessageCommands.publishOne(
                ctx,
                relay,
                signed,
                mapOf("report" to report.id, "status" to status, "action" to action.code, "delete_event_id" to deleted),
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
            BuzzReportsReader.fetch(relay, status, limit, { ctx.okhttp }) { url, method, body ->
                ctx.signer.sign(HTTPAuthorizationEvent.build(url, method, body))
            }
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
