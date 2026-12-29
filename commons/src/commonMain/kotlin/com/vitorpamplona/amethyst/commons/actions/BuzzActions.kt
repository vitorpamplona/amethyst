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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReport
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzReportAction
import com.vitorpamplona.amethyst.commons.model.buzz.WorkflowRunPayload
import com.vitorpamplona.quartz.buzz.jobs.JobRequestEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationResolveReportEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowTriggerEvent
import com.vitorpamplona.quartz.buzz.workflow.workflowChannel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The Buzz events with rules of their own, built once for the app's actions and `amy buzz`. */
object BuzzActions {
    /**
     * An upvote of job [jobId] by [jobAuthor]: a NIP-25 like that `e`-tags the request, `p`-tags its
     * author and `k`-tags its kind, scoped to [channelId] so the board and the scheduler count it.
     */
    fun jobUpvote(
        channelId: String,
        jobId: HexKey,
        jobAuthor: HexKey?,
    ): EventTemplate<ReactionEvent> =
        eventTemplate(ReactionEvent.KIND, ReactionEvent.LIKE) {
            addUnique(ETag.assemble(jobId, null, null))
            jobAuthor?.let { addUnique(PTag.assemble(it, null)) }
            addUnique(arrayOf("k", JobRequestEvent.KIND.toString()))
            addUnique(GroupIdTag.assemble(channelId))
        }

    /** Starts a run of [workflowId] in [channelId] with [task]. Its event id is the run id. */
    fun workflowTrigger(
        workflowId: String,
        channelId: String,
        task: String,
    ): EventTemplate<WorkflowTriggerEvent> = WorkflowTriggerEvent.build(workflowId, Json.encodeToString(WorkflowRunPayload(task = task, workflow = workflowId))) { workflowChannel(channelId) }

    /** The status [action] leaves a report in. */
    fun reportStatus(action: BuzzReportAction): String = if (action == BuzzReportAction.DISMISS) BuzzReport.STATUS_DISMISSED else BuzzReport.STATUS_RESOLVED

    /**
     * Closes [report] in the moderation queue. The 9044 records the decision only: for
     * [BuzzReportAction.DELETE] the caller first removes [reportedMessage] with a 9005.
     */
    fun resolveReport(
        report: BuzzReport,
        action: BuzzReportAction,
        reason: String?,
    ): EventTemplate<ModerationResolveReportEvent> = ModerationResolveReportEvent.build(report.reportEventId, reportStatus(action), action.code, reason)

    /** The channel and id of the message a [BuzzReportAction.DELETE] of [report] removes; null when it names a person. */
    fun reportedMessage(report: BuzzReport): Pair<String, HexKey>? = report.channelId?.takeIf { report.targetKind == BuzzReport.TARGET_EVENT }?.let { it to report.target }

    /** [template], a NIP-56 report, scoped to [channelId] so the workspace's moderators see where it happened. */
    fun reportInChannel(
        template: EventTemplate<ReportEvent>,
        channelId: String?,
    ): EventTemplate<ReportEvent> {
        if (channelId == null) return template
        return EventTemplate(template.createdAt, template.kind, template.tags + arrayOf(GroupIdTag.assemble(channelId)), template.content)
    }

    /** A profile signed this recently is within Buzz's timestamp window and can be relayed as-is. */
    private const val FRESH_PROFILE_SECS = 60L

    /** [profile] as a workspace takes it: itself when recent, else the same profile signed again now. */
    suspend fun freshProfile(
        profile: MetadataEvent,
        signer: NostrSigner,
    ): MetadataEvent =
        if (TimeUtils.now() - profile.createdAt < FRESH_PROFILE_SECS) {
            profile
        } else {
            signer.sign(TimeUtils.now(), MetadataEvent.KIND, profile.tags, profile.content)
        }

    /** A message signed to appear at [at], and the kind-30360 that hands it to the relay. */
    class ScheduledSend(
        val sendId: String,
        val message: Event,
        val instruction: Event,
    )

    /**
     * Signs [message] dated [at] and the NIP-SL instruction that carries it. Only the message names
     * the client: Buzz refuses an instruction with any tag but NIP-SL's own ("malformed instruction").
     */
    suspend fun scheduleSend(
        signer: NostrSigner,
        message: EventTemplate<out Event>,
        at: Long,
    ): ScheduledSend {
        val signed = signer.sign(EventTemplate<Event>(at, message.kind, message.tags, message.content))
        val sendId = ScheduledSendEvent.newSendId()
        return ScheduledSend(sendId, signed, signer.withoutClientTag().sign(ScheduledSendEvent.build(signed, sendId)))
    }

    /**
     * Signs the cancel of send [sendId], with NIP-SL's tags only, as in [scheduleSend]: the generation
     * after [stored], the newest known instruction, dated to win NIP-01 ordering against it even
     * within the same second. Without it, generation 2 is still "the one after the first".
     */
    suspend fun cancelSend(
        signer: NostrSigner,
        sendId: String,
        stored: ScheduledSendEvent?,
    ): ScheduledSendEvent =
        signer.withoutClientTag().sign(
            ScheduledSendEvent.buildCancel(
                sendId = sendId,
                generation = (stored?.generation() ?: 1L) + 1L,
                createdAt = maxOf(TimeUtils.now(), (stored?.createdAt ?: 0L) + 1L),
            ),
        )
}
