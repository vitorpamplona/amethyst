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
package com.vitorpamplona.amethyst.commons.buzz.ui

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzAgentRoleGrant
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzArchiveRequest
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzArchivedIdentitiesList
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzCanvas
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzChannelPins
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzChannelSummary
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDiffCard
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDmAddMember
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDmCreated
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDmHide
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDmOpen
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzDmVisibility
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzForumComment
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzForumPost
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzForumVoteCard
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleEnded
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleGuidelines
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleJoined
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleLeft
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleLiveness
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleReaction
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzHuddleStarted
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzIdentityArchived
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzIdentityUnarchived
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobAccepted
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobCancel
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobError
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobProgress
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobRequest
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzJobResult
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzMemberRemoved
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzMessageBookmarked
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzMessageEdit
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzMessagePinned
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzMessageScheduled
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzModerationBan
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzModerationResolveReport
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzModerationTimeout
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzModerationUntimeout
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzPinCommand
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzPresenceSnapshot
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzPresenceUpdate
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzProductFeedback
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzRelayAdminAddMember
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzRelayAdminChangeRole
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzRelayAdminRemoveMember
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzRelayAdminSetGrant
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzReminder
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzScheduledSend
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzScheduledSendStatus
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzSetWorkspaceProfile
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzSystemMessageCard
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzThreadSummary
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzTyping
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderBuzzUnarchiveRequest
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.AgentAttestationScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.AgentConsoleScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.AgentPersonaEditScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.AgentWorkBoardScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzCanvasScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzDmListScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzForumPostScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzForumThreadScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzInviteScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzNewDmScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.BuzzReportsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.JobBoardScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.buzz.WorkflowRunBoardScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.listDetail.ChatListDetailScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.listDetail.isRelayGroupDetailRoute
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.buzz.cwChannelWindow.ThreadSummaryEvent
import com.vitorpamplona.quartz.buzz.dm.DmAddMemberEvent
import com.vitorpamplona.quartz.buzz.dm.DmCreatedEvent
import com.vitorpamplona.quartz.buzz.dm.DmHideEvent
import com.vitorpamplona.quartz.buzz.dm.DmOpenEvent
import com.vitorpamplona.quartz.buzz.dvDmVisibility.DmVisibilityEvent
import com.vitorpamplona.quartz.buzz.forum.ForumCommentEvent
import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import com.vitorpamplona.quartz.buzz.forum.ForumVoteEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleEndedEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleGuidelinesEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleLivenessEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleParticipantJoinedEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleParticipantLeftEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleReactionEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleStartedEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchiveRequestEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchivedIdentitiesListEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchivedIdentityEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.UnarchiveRequestEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.UnarchivedIdentityEvent
import com.vitorpamplona.quartz.buzz.jobs.JobAcceptedEvent
import com.vitorpamplona.quartz.buzz.jobs.JobCancelEvent
import com.vitorpamplona.quartz.buzz.jobs.JobErrorEvent
import com.vitorpamplona.quartz.buzz.jobs.JobProgressEvent
import com.vitorpamplona.quartz.buzz.jobs.JobRequestEvent
import com.vitorpamplona.quartz.buzz.jobs.JobResultEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationBanEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationResolveReportEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationTimeoutEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationUntimeoutEvent
import com.vitorpamplona.quartz.buzz.moderation.ProductFeedbackEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrantEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.ChannelPinsEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.PinMessageEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.UnpinMessageEvent
import com.vitorpamplona.quartz.buzz.presence.PresenceUpdateEvent
import com.vitorpamplona.quartz.buzz.presence.TypingIndicatorEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminAddMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminChangeRoleEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminRemoveMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminSetGrantEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendStatusEvent
import com.vitorpamplona.quartz.buzz.stream.CanvasEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageBookmarkedEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageDiffEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessagePinnedEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageScheduledEvent
import com.vitorpamplona.quartz.buzz.stream.StreamReminderEvent
import com.vitorpamplona.quartz.buzz.stream.SystemMessageEvent
import com.vitorpamplona.quartz.buzz.stream.sidecars.ChannelSummaryEvent
import com.vitorpamplona.quartz.buzz.stream.sidecars.PresenceSnapshotEvent
import com.vitorpamplona.quartz.buzz.wpWorkspaceProfile.SetWorkspaceProfileEvent

/**
 * Buzz workspaces (`block/buzz`: NIP-29 relay groups on a Buzz-dialect relay, with agents, jobs,
 * workflows, forums, canvases, DMs and moderation) in the shared shell: the workspace screens
 * (agent console, personas, attestations, the job / workflow / agent-work boards, canvas, forum,
 * DM inbox and new DM, invite, reports) and the cards of Buzz's own kinds. A workspace's channel
 * list, chat, typing and presence are the relay-group chat stack, which stays in the core.
 */
object BuzzUiFeature : AmethystUiFeature {
    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEndArgs<Route.BuzzDmList>(capWidth = false) { route ->
            ChatListDetailScreen(::isRelayGroupDetailRoute, accountViewModel, nav) { BuzzDmListScreen(route.relayUrl, accountViewModel, it) }
        }
        composerArgs<Route.BuzzNewDm>(ComposerSize.QUICK, NavFamily.END) { BuzzNewDmScreen(it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.AgentConsole> { AgentConsoleScreen(it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzReports> { BuzzReportsScreen(it.relayUrl, accountViewModel, nav) }
        composableFromEnd<Route.AgentAttestation> { AgentAttestationScreen(accountViewModel, nav) }
        composerArgs<Route.AgentPersonaEdit>(ComposerSize.FORM, NavFamily.END) { AgentPersonaEditScreen(it.slug, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzInvite> { BuzzInviteScreen(it.link, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzCanvas> { BuzzCanvasScreen(it.channelId, it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzJobBoard> { JobBoardScreen(it.channelId, it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzWorkflowBoard> { WorkflowRunBoardScreen(it.channelId, it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzAgentWork> { AgentWorkBoardScreen(it.channelId, it.relayUrl, accountViewModel, nav) }
        composerArgs<Route.BuzzForumPost>(ComposerSize.QUICK) { BuzzForumPostScreen(it.channelId, it.relayUrl, accountViewModel, nav) }
        composableFromEndArgs<Route.BuzzForumThread> { BuzzForumThreadScreen(it.channelId, it.relayUrl, it.rootId, accountViewModel, nav) }
    }

    // Exact classes: NoteKindRenderers matches the event's own class, so a pin and an unpin each register.
    override fun NoteKindRenderers.noteCards() {
        noteCard<ArchiveRequestEvent> { RenderBuzzArchiveRequest(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<UnarchiveRequestEvent> { RenderBuzzUnarchiveRequest(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ArchivedIdentityEvent> { RenderBuzzIdentityArchived(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<UnarchivedIdentityEvent> { RenderBuzzIdentityUnarchived(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ArchivedIdentitiesListEvent> { RenderBuzzArchivedIdentitiesList(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<SystemMessageEvent> { RenderBuzzSystemMessageCard(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CanvasEvent> { RenderBuzzCanvas(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamMessageEditEvent> { RenderBuzzMessageEdit(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamMessagePinnedEvent> { RenderBuzzMessagePinned(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<PinMessageEvent> { RenderBuzzPinCommand(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<UnpinMessageEvent> { RenderBuzzPinCommand(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamMessageBookmarkedEvent> { RenderBuzzMessageBookmarked(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamMessageScheduledEvent> { RenderBuzzMessageScheduled(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamReminderEvent> { RenderBuzzReminder(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<StreamMessageDiffEvent> { RenderBuzzDiffCard(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ChannelSummaryEvent> { RenderBuzzChannelSummary(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<PresenceSnapshotEvent> { RenderBuzzPresenceSnapshot(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<ThreadSummaryEvent> { RenderBuzzThreadSummary(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ForumPostEvent> { RenderBuzzForumPost(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ForumCommentEvent> { RenderBuzzForumComment(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ForumVoteEvent> { RenderBuzzForumVoteCard(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<HuddleStartedEvent> { RenderBuzzHuddleStarted(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<HuddleParticipantJoinedEvent> { RenderBuzzHuddleJoined(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<HuddleParticipantLeftEvent> { RenderBuzzHuddleLeft(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<HuddleEndedEvent> { RenderBuzzHuddleEnded(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<HuddleLivenessEvent> { RenderBuzzHuddleLiveness(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<HuddleGuidelinesEvent> { RenderBuzzHuddleGuidelines(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<HuddleReactionEvent> { RenderBuzzHuddleReaction(it.baseNote) }
        noteCard<JobRequestEvent> { RenderBuzzJobRequest(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JobAcceptedEvent> { RenderBuzzJobAccepted(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JobProgressEvent> { RenderBuzzJobProgress(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JobResultEvent> { RenderBuzzJobResult(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JobCancelEvent> { RenderBuzzJobCancel(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<JobErrorEvent> { RenderBuzzJobError(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<DmOpenEvent> { RenderBuzzDmOpen(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DmCreatedEvent> { RenderBuzzDmCreated(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DmAddMemberEvent> { RenderBuzzDmAddMember(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DmHideEvent> { RenderBuzzDmHide(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<DmVisibilityEvent> { RenderBuzzDmVisibility(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<PresenceUpdateEvent> { RenderBuzzPresenceUpdate(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<TypingIndicatorEvent> { RenderBuzzTyping(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<MemberRemovedNotificationEvent> { RenderBuzzMemberRemoved(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<ModerationBanEvent> { RenderBuzzModerationBan(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ModerationTimeoutEvent> { RenderBuzzModerationTimeout(it.baseNote, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ModerationUntimeoutEvent> { RenderBuzzModerationUntimeout(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<ModerationResolveReportEvent> { RenderBuzzModerationResolveReport(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ProductFeedbackEvent> { RenderBuzzProductFeedback(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<RelayAdminAddMemberEvent> { RenderBuzzRelayAdminAddMember(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<RelayAdminRemoveMemberEvent> { RenderBuzzRelayAdminRemoveMember(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<RelayAdminSetGrantEvent> { RenderBuzzRelayAdminSetGrant(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<AgentRoleGrantEvent> { RenderBuzzAgentRoleGrant(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<ScheduledSendEvent> { RenderBuzzScheduledSend(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<ScheduledSendStatusEvent> { RenderBuzzScheduledSendStatus(it.baseNote) }
        noteCard<RelayAdminChangeRoleEvent> { RenderBuzzRelayAdminChangeRole(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<SetWorkspaceProfileEvent> { RenderBuzzSetWorkspaceProfile(it.baseNote, it.accountViewModel) }
        noteCard<ChannelPinsEvent> { RenderBuzzChannelPins(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
    }
}
