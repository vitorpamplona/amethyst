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
package com.vitorpamplona.amethyst.commons.model

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.actions.EmojiPackActions
import com.vitorpamplona.amethyst.commons.audio.VisualizerStyle
import com.vitorpamplona.amethyst.commons.badges.actions.BadgeTemplates
import com.vitorpamplona.amethyst.commons.badges.actions.ProfileBadges
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.fetchMessageInboxes
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletion
import com.vitorpamplona.amethyst.commons.communities.actions.CommunityTemplates
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.InMemoryNip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.InMemoryNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionLedger
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.amethyst.commons.defaults.DEFAULT_TRUST_OBSERVER
import com.vitorpamplona.amethyst.commons.defaults.DefaultTrustObserverRelays
import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.dvms.actions.DvmTemplates
import com.vitorpamplona.amethyst.commons.dvms.dvmRequestRelays
import com.vitorpamplona.amethyst.commons.edits.actions.EditTemplates
import com.vitorpamplona.amethyst.commons.lists.actions.BookmarkMigration
import com.vitorpamplona.amethyst.commons.media.actions.MediaPostTemplates
import com.vitorpamplona.amethyst.commons.media.actions.ProfileGalleryTemplates
import com.vitorpamplona.amethyst.commons.media.actions.VoiceMessageTemplates
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.EventProcessor
import com.vitorpamplona.amethyst.commons.model.IAccount
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.VideoPostKind
import com.vitorpamplona.amethyst.commons.model.algoFeeds.FavoriteAlgoFeedsOrchestrator
import com.vitorpamplona.amethyst.commons.model.backups.BackupRestore
import com.vitorpamplona.amethyst.commons.model.backups.ReplaceableBackupConflict
import com.vitorpamplona.amethyst.commons.model.bolt12Offers.Bolt12OfferListState
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzChannelStars
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzHeldAttestations
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzWorkspaces
import com.vitorpamplona.amethyst.commons.model.buzz.ChannelInvitesState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filter
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedToggles
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.concord.ConcordChannel
import com.vitorpamplona.amethyst.commons.model.concord.ConcordChannelListState
import com.vitorpamplona.amethyst.commons.model.concord.ConcordInboxStates
import com.vitorpamplona.amethyst.commons.model.concord.ConcordModerationHideSweep
import com.vitorpamplona.amethyst.commons.model.concord.ConcordSessionManager
import com.vitorpamplona.amethyst.commons.model.cordn.CordnRuntime
import com.vitorpamplona.amethyst.commons.model.drss.DrssState
import com.vitorpamplona.amethyst.commons.model.edits.PrivateStorageRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.edits.PrivateStorageRelayListState
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatListState
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelayListState
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync
import com.vitorpamplona.amethyst.commons.model.localRelays.cachedUserInfo
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.KeyPackageRelayListState
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotInvitationBlobStore
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPqIdentity
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotReInitBlobStore
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotReceiveFlusher
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotTreeBlobLedgerStore
import com.vitorpamplona.amethyst.commons.model.marmot.PostQuantumSuiteSwitch
import com.vitorpamplona.amethyst.commons.model.marmot.devices.AccountMarmotDevicesTransport
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobStores
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupSwitch
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceLinkPrompt
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevices
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotImportedHistoryReads
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSettings
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupChatroom
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupList
import com.vitorpamplona.amethyst.commons.model.marmotGroups.marmotRooms
import com.vitorpamplona.amethyst.commons.model.marmotGroups.syncMetadataTo
import com.vitorpamplona.amethyst.commons.model.navigation.BottomBarEntry
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.AccountHomeRelayState
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.AccountMineRelayState
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.AccountOutboxRelayState
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.NotificationInboxRelayState
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.UserMetadataState
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.DeclaredFollowsPerOutboxRelay
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.FollowListOutboxOrProxyRelays
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.FollowListReusedOutboxOrProxyRelays
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.FollowsPerOutboxRelay
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.Kind3FollowListState
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.OtsState
import com.vitorpamplona.amethyst.commons.model.nip17Dms.DmInboxRelayState
import com.vitorpamplona.amethyst.commons.model.nip17Dms.DmRelayListState
import com.vitorpamplona.amethyst.commons.model.nip17Dms.PrivateWraps
import com.vitorpamplona.amethyst.commons.model.nip18Reposts.RepostAction
import com.vitorpamplona.amethyst.commons.model.nip25Reactions.ReactionAction
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatListState
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupListState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.OwnedEmojiPacksState
import com.vitorpamplona.amethyst.commons.model.nip34Git.GraspRelayListState
import com.vitorpamplona.amethyst.commons.model.nip38UserStatuses.UserStatusAction
import com.vitorpamplona.amethyst.commons.model.nip38UserStatuses.nowPlaying.NowPlaying
import com.vitorpamplona.amethyst.commons.model.nip38UserStatuses.nowPlaying.NowPlayingSettingsState
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.amethyst.commons.model.nip46Signer.acceptsSignerTraffic
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.LastWalletBalances
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcBackupState
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcInfoCache
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcSignerState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.BookmarkListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.GitRepositoryListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.amethyst.commons.model.nip51Lists.OldBookmarkListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.PinListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.SpamFlagsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.blockPeopleList.BlockPeopleListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.blockedRelays.BlockedRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.blockedRelays.BlockedRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.bookmarkSets.BookmarkSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.broadcastRelays.BroadcastRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.broadcastRelays.BroadcastRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteAlgoFeedsLists.FavoriteAlgoFeedsListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteAlgoFeedsLists.FavoriteAlgoFeedsListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteFollowSetsLists.FavoriteFollowSetsListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteFollowSetsLists.FavoriteFollowSetsListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteRelays.FavoriteRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteRelays.FavoriteRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.FollowSetDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.FollowSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.StarterPacksState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.geohashLists.GeohashListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.geohashLists.GeohashListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.indexerRelays.IndexerRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.indexerRelays.IndexerRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.interestLists.InterestListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.interestLists.InterestListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.interestSets.InterestSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList.MuteListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList.MuteListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetCreation
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetsLog
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.proxyRelays.ProxyRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.proxyRelays.ProxyRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.searchRelays.SearchRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.searchRelays.SearchRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListFinder
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.trustedRelays.TrustedRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.trustedRelays.TrustedRelayListState
import com.vitorpamplona.amethyst.commons.model.nip53NestsServers.NestsServerListState
import com.vitorpamplona.amethyst.commons.model.nip56Reports.ReportAction
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.CashuMintDirectoryState
import com.vitorpamplona.amethyst.commons.model.nip60Cashu.CashuWalletState
import com.vitorpamplona.amethyst.commons.model.nip62Vanish.VanishActions
import com.vitorpamplona.amethyst.commons.model.nip62Vanish.VanishRequestsState
import com.vitorpamplona.amethyst.commons.model.nip65RelayList.Nip65RelayListState
import com.vitorpamplona.amethyst.commons.model.nip72Communities.CommunityListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip72Communities.CommunityListState
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.AppSpecificState
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.RelaySettingsState
import com.vitorpamplona.amethyst.commons.model.nip82SoftwareApps.AppCatalogRelayListState
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.TrustProviderListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.UserAssertionDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.UserAssertionsState
import com.vitorpamplona.amethyst.commons.model.nip89AppHandlers.AppRecommendationsState
import com.vitorpamplona.amethyst.commons.model.nipA3PaymentTargets.NipA3PaymentTargetsState
import com.vitorpamplona.amethyst.commons.model.nipB7Blossom.BlossomServerListState
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainWalletState
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.InstalledSlashCommandsState
import com.vitorpamplona.amethyst.commons.model.nipFAAgentKeys.AgentKeyEditKind
import com.vitorpamplona.amethyst.commons.model.nipFAAgentKeys.AgentKeyEditor
import com.vitorpamplona.amethyst.commons.model.nipFAAgentKeys.AgentKeyState
import com.vitorpamplona.amethyst.commons.model.nipFAAgentKeys.fetchOwnRelayList
import com.vitorpamplona.amethyst.commons.model.nipFAAgentKeys.readAgentKeysForRewrite
import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.ObserverScheduleState
import com.vitorpamplona.amethyst.commons.model.privateChatLastReadRoute
import com.vitorpamplona.amethyst.commons.model.privateChats.Chatroom
import com.vitorpamplona.amethyst.commons.model.privateChats.hasEncryptedContent
import com.vitorpamplona.amethyst.commons.model.rooms.MessageRoom
import com.vitorpamplona.amethyst.commons.model.rooms.isInRoom
import com.vitorpamplona.amethyst.commons.model.serverList.AssumedRelayListsState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowListsState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowPlusMineRelayListsState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowPlusMineWithIndexRelayListsState
import com.vitorpamplona.amethyst.commons.model.serverList.MergedFollowPlusMineWithSearchRelayListsState
import com.vitorpamplona.amethyst.commons.model.serverList.TrustedRelayListsState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.FeedDecryptionCaches
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.FeedTopNavFilterState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.OutboxLoaderState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.SelectedListAuthorsState
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.TrustProviderListState
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.TrustProviderRow
import com.vitorpamplona.amethyst.commons.model.trustedAssertions.publicRows
import com.vitorpamplona.amethyst.commons.moderation.TooFastReplies
import com.vitorpamplona.amethyst.commons.moderation.actions.ReportTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.AccountOrderWallet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallState
import com.vitorpamplona.amethyst.commons.polls.actions.PollVoteTemplates
import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relayClient.auth.InMemoryRelayAuthPermissionStore
import com.vitorpamplona.amethyst.commons.relayClient.auth.RelayAuthPermissionCache
import com.vitorpamplona.amethyst.commons.relayClient.auth.RelayAuthPermissionLedger
import com.vitorpamplona.amethyst.commons.relayClient.auth.RelayAuthSessionGrants
import com.vitorpamplona.amethyst.commons.relayClient.auth.RelayAuthVenues
import com.vitorpamplona.amethyst.commons.relayClient.auth.authenticateSideClient
import com.vitorpamplona.amethyst.commons.relayClient.chatDelivery.ChatDeliveryTracker
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.CursorHoldersByKey
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.HeldNotes
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursorHolder
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.RelayCursors
import com.vitorpamplona.amethyst.commons.relayClient.forgiveDials
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.notify.NotifyRequestsCache
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderAccount
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthCustomToggles
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPermissionStore
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.service.AppForeground
import com.vitorpamplona.amethyst.commons.service.InvoicePayments
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.pow.PersistedPoWJob
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.pow.PoWReplay
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.logTime
import com.vitorpamplona.amethyst.commons.util.sampleOnChange
import com.vitorpamplona.amethyst.commons.viewmodels.FeedsKeptCurrent.Companion.onlyHidesMoreThan
import com.vitorpamplona.amethyst.commons.viewmodels.ReplyMode
import com.vitorpamplona.amethyst.commons.webBookmarks.actions.WebBookmarkTemplates
import com.vitorpamplona.amethyst.commons.wot.network.RelayTrustNetworkSource
import com.vitorpamplona.amethyst.commons.wot.network.TrustNetworkState
import com.vitorpamplona.amethyst.commons.wot.network.TrustNetworkStore
import com.vitorpamplona.amethyst.commons.wot.network.TrustVerdicts
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.aes.AES_GCM_NAME
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.marmot.appComponents.accountIdentityProof.AccountPqSeedStore
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.client.MarmotPushCoordinator
import com.vitorpamplona.marmot.features.ratchetTreeReference.RatchetTreeBlobLedger
import com.vitorpamplona.marmot.features.ratchetTreeReference.RatchetTreeBlobs
import com.vitorpamplona.marmot.groups.MlsGroupStateStore
import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.threading.buzzThread
import com.vitorpamplona.quartz.buzz.threading.buzzThreadRootForReplyTo
import com.vitorpamplona.quartz.buzz.workspace.isBuzzDm
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord03Channels.ChannelChat
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelId
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatEditEvent
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordDisappearing
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordTimerNoticeEvent
import com.vitorpamplona.quartz.experimental.bounties.BountyAddValueEvent
import com.vitorpamplona.quartz.experimental.ephemChat.list.EphemeralChatListEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryBaseEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryPrologueEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryReadingStateEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStorySceneEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.image
import com.vitorpamplona.quartz.experimental.interactiveStories.summary
import com.vitorpamplona.quartz.experimental.interactiveStories.tags.StoryOptionTag
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.paging.RelayLoadingCursors
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hasMoreHashtagsThan
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import com.vitorpamplona.quartz.nip04Dm.PrivateDMCache
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip13Pow.signer.PoWNostrSigner
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip17Dm.base.NIP17Group
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.entities.NRelay
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.notify
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.previous
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip37Drafts.DraftEventCache
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.carryPrivateTags
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapCache
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.definition.tags.ThumbTag
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapTemplateConversion
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.ModeratorTag
import com.vitorpamplona.quartz.nip72ModCommunities.definition.tags.RelayTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.KindRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.PubkeyRuleTag
import com.vitorpamplona.quartz.nip72ModCommunities.rules.tags.WotTag
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.AudioMeta
import com.vitorpamplona.quartz.nipA0VoiceMessages.BaseVoiceEvent
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTarget
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path
import kotlin.coroutines.cancellation.CancellationException

/** How long past a disappearing message's deadline the sweep waits, to purge nearby deadlines in one pass (CORD-08). */
private const val CONCORD_EXPIRY_COALESCE_MS = 2_000L

/** Delay before the first stock-relay Direct Invite sweep, so it doesn't compete with the start-up fetches. */
private const val DIRECT_INVITE_SWEEP_START_MS = 20_000L

/** How often the Marmot device-group duties (heartbeats, private KeyPackages, gap fills, pairing expiry) run. */
private const val MARMOT_DEVICE_GROUP_TICK_MS = 60_000L

/** How often a device link this device approved is followed while the new device has not decided it. */
private const val MARMOT_LINK_FOLLOW_MS = 5_000L

/** How often the ratchet tree blobs this device uploaded are checked, re-uploaded or deleted. */
private const val MARMOT_TREE_BLOB_MAINTENANCE_MS = 6 * 60 * 60 * 1000L

/** How often to sweep the stock relays for Direct Invites while the account is loaded. */
private const val DIRECT_INVITE_SWEEP_EVERY_MS = 15 * 60_000L

/** The log tag of `Account.lookUpOwnReplaceable`, whichever kind it looks up. */
private const val OWN_EVENT_LOOKUP_TAG = "OwnEventLookup"

/** How long an order message waits for a relay to say it has it. */
private const val ORDER_ANSWER_TIMEOUT_MS = 15_000L

@OptIn(DelicateCoroutinesApi::class)
@Stable
class Account(
    val settings: AccountSettings = AccountSettings(KeyPair()),
    override val signer: NostrSigner,
    val geolocationFlow: () -> StateFlow<LocationResult>,
    val nwcFilterAssembler: () -> NWCPaymentFilterAssembler,
    val cashuMintDirectoryFilterAssembler: () -> com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler,
    /** How Cashu mint requests go out (the app's money-role HTTP: Tor or proxy per URL). */
    val cashuMintTransport: MintHttpTransport,
    val otsResolverBuilder: () -> OtsResolver,
    val cache: LocalCache,
    val client: INostrClient,
    val scope: CoroutineScope,
    /**
     * The running app's version name. The zap-the-devs prompt is dismissed per version, so a
     * donation in one release doesn't hide it in the next. Passed in rather than read from the
     * app's `BuildConfig`, which a shared module can't see.
     */
    val appVersion: String,
    /**
     * The app-wide store of media decryption keys. Encrypted attachments (Concord images, NIP-17
     * files) register their key here by URL, and the HTTP layer decrypts the blob on fetch.
     */
    val encryptionKeyCache: EncryptionKeyCache,
    /** Persists this account's settings. Called on the IO dispatcher, debounced, after changes. */
    val saveSettings: suspend (AccountSettings) -> Unit,
    /**
     * Where Marmot Welcomes and group messages are announced to the user (system notifications).
     * A provider, read when a message arrives, because the app builds its notifier after its accounts.
     */
    val marmotNotifier: () -> MarmotGroupNotifier,
    /** Asks the user to approve NIP-46 client connections and operations (the app's signer dialogs). */
    val nip46Consent: Nip46ConsentPrompter,
    /** Where this account's geohash-chat seed and nickname are kept (the app's encrypted storage). */
    val geohashIdentityStore: GeohashIdentityStore,
    /**
     * Where cordn keeps its encrypted group state, or null to run without it.
     *
     * A directory rather than a built runtime, because `CordnRuntime` needs
     * this account's [scope] and that only exists once the account does.
     * Nothing about it is shared with Marmot's stores above — cordn has its
     * own, by the §3.1 rule in `amethyst/plans/2026-09-19-cordn-ui.md`.
     */
    val cordnFilesDir: Path? = null,
    /**
     * Encrypts cordn's state at rest (the Android Keystore in the app). Called once, when
     * [cordnFilesDir] is set; without both, the account runs without cordn.
     */
    val cordnBlobCipher: (() -> CordnBlobCipher)? = null,
    /** Whether the app is in front, from the platform's shim: cordn says online and typing only then. */
    val appForeground: AppForeground = AppForeground.ALWAYS,
    val mlsGroupStateStore: MlsGroupStateStore? = null,
    val marmotMessageStore: com.vitorpamplona.marmot.groups.MarmotMessageStore? = null,
    val marmotKeyPackageStore: com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageBundleStore? = null,
    /**
     * Durable publish obligations. Null means publish-before-apply does not
     * survive a restart, so a commit interrupted mid-publish is replaced by a
     * fresh one for the same epoch — a fork against the peers that took the
     * first.
     */
    val marmotPublishObligationStore: com.vitorpamplona.marmot.protocolCore.MarmotPublishObligationStore? = null,
    /**
     * Durable "already decided" markers for inbound events. Null means every
     * backdated gift wrap is re-unwrapped on every sync.
     */
    val marmotIngestDedupStore: com.vitorpamplona.marmot.MarmotIngestDedupStore? = null,
    /**
     * Durable push token records, stamps and tombstones. Null means a restart
     * forgets every tombstone, so a relayed but revoked token record can win
     * once and start waking a device its owner asked to be forgotten.
     */
    val marmotPushStateStore: com.vitorpamplona.marmot.mip05PushNotifications.MarmotPushStateStore? = null,
    /**
     * Marmot device groups (one account's devices linked into a hidden device group), or null
     * while the account's switch is off (the default; `MarmotDeviceGroupSwitch`). The blobs hold
     * secrets, so the app passes stores that encrypt them at rest.
     */
    val marmotDeviceGroupStores: DeviceGroupBlobStores? = null,
    /**
     * The device-group switch the settings screen flips, or null on a front end that offers no
     * switch. It is read before this account is built ([marmotDeviceGroupStores] follows it), so a
     * change applies on the next launch.
     */
    val marmotDeviceGroupSwitch: DeviceGroupSwitch? = null,
    /**
     * This account's own Marmot records that are not protocol state, kept with or without device
     * groups: the chats' pin, mute and archive ([marmotChatSettings]) and the sign-ins the user said
     * were theirs. Encrypted at rest by the app; null keeps them in memory only.
     */
    val marmotLocalBlobs: DeviceGroupBlobs? = null,
    /**
     * Where this account's post-quantum (ML-DSA-44) seed lives: the platform's secure key storage
     * (`SecureAccountPqSeedStore`; in a browser `PasswordPqSeedStore`, which keeps one only where the
     * user keeps a key). Set, the post-quantum identity is on: every KeyPackage and leaf
     * carries a `0x8011` proof, and peers' keys are pinned in [marmotLocalBlobs]. Null turns it off.
     */
    val marmotPqSeedStore: AccountPqSeedStore? = null,
    /**
     * The MLS ciphersuites Marmot runs (`MarmotManager.supportedCiphersuites`), set before the first
     * KeyPackage: `0x0001` and the post-quantum `0x0020` by default ([MarmotCiphersuites]), which
     * publishes a `0x0020` KeyPackage too, founds the device group (and chats started with linked
     * devices) on it, and turns on the account key transfer (kind 478).
     * [MarmotCiphersuites.CLASSICAL_ONLY] opts out. This is what the account starts on; the user's
     * setting ([marmotPostQuantumSwitch]) can change what the manager runs later.
     */
    val marmotCiphersuites: List<Int> = MarmotCiphersuites.DEFAULT,
    /**
     * The account's post-quantum suite setting, or null where there is none to change (a test's
     * override). `AccountMarmotActions.setMarmotPostQuantumSuite` changes it and the running manager.
     */
    val marmotPostQuantumSwitch: PostQuantumSuiteSwitch? = null,
    /** This device's platform for its device-group roster entry (`Android`, `Linux`, …); empty when unknown. */
    val marmotDevicePlatform: String = "",
    /**
     * Whether Marmot publishes on its own: KeyPackages (kept on the relays, following the relay
     * lists), this device's announcement and the device-group timers, leaf refreshes and tree-blob
     * upkeep. False restores and receives only; a front end whose commands publish (amy) says so.
     */
    val marmotPublishesOnItsOwn: Boolean = true,
    /** Runs before Marmot publishes each event: a front end's test hook (amy's commit barrier); null in the apps. */
    val marmotBeforePublish: (suspend (Event) -> Unit)? = null,
    /**
     * Blossom for device-group history bundles too long to travel inline, over the app's HTTP
     * routes; null on a front end without one. Built with the account, not with a screen.
     */
    marmotHistoryBlobs: ((Account) -> MarmotHistoryBlobs?)? = null,
    val powQueue: () -> PoWPublishQueue? = { null },
    /**
     * Where the Web of Trust network index lives (the account's own directory), or null to
     * run without one. See [TrustNetworkState].
     */
    trustNetworkDir: Path? = null,
    /**
     * Builds a throwaway relay client for the bulk syncs (the trust network, the local relay
     * sync), apart from [client]: the shared client files everything it receives into [cache],
     * and a sync receives hundreds of thousands of events. Null disables both syncs (the trust
     * network index on disk is still used).
     */
    sideClientBuilder: (() -> INostrClient)? = null,
    /** False on a metered network: background trust network downloads then wait. */
    canDownloadLargeFiles: () -> Boolean = { true },
    /** True where nothing tells whether the network is metered: the trust network's download then asks. */
    asksBeforeLargeDownloads: () -> Boolean = { false },
    relayAuthPermissionStore: RelayAuthPermissionStore = InMemoryRelayAuthPermissionStore(),
    signerPermissionStore: NostrSignerPermissionStore = InMemoryNostrSignerPermissionStore(),
    /** Puts the relays a payment talks to under the money-operations Tor preference. */
    val moneyOpRelays: MoneyOpRelayRouting = MoneyOpRelayRouting.None,
    /**
     * Whether the account starts its background work as it is built: the Marmot restore, the
     * cordn restore, the NWC backup watcher and the Concord Direct Invite sweep. True in the apps.
     * A one-shot front end (amy) passes false: Marmot then restores on first use
     * ([awaitMarmotRestored], or the first Marmot event the account takes in), and the rest do not
     * run; the front end does what it needs itself.
     */
    val eagerBackgroundWork: Boolean = true,
    /** What holds [client] back from relays that keep failing; null when nothing does. */
    private val dialParking: RelayDialParking? = null,
    nip46ClientStore: Nip46ClientStore = InMemoryNip46ClientStore(),
) : IAccount,
    UserFinderAccount,
    RelayCursorHolder {
    private var userProfileCache: User? = null

    override fun userProfile(): User = userProfileCache ?: cache.getOrCreateUser(signer.pubKey).also { userProfileCache = it }

    // IAccount interface properties
    override val pubKey: String get() = signer.pubKey
    override val showSensitiveContent: Boolean? get() = hiddenUsers.flow.value.showSensitiveContent
    override val hiddenWordsMatcher: HiddenWordsMatcher get() = hiddenUsers.flow.value.hiddenWordsMatcher
    override val hiddenUsersHashCodes: Set<Int> get() = hiddenUsers.flow.value.hiddenUsersHashCodes
    override val spammersHashCodes: Set<Int> get() = hiddenUsers.flow.value.spammersHashCodes

    // UserFinderAccount — narrow, read-only relay-hint view used by the shared
    // per-user metadata + per-note event finders (moved to commons). Snapshot
    // getters read `.value` fresh on every filter rebuild. userFinderPubkeyHex
    // doubles as the attribution pubkey for ExplainedFilter.accountPubKeys.
    override val userFinderPubkeyHex: HexKey get() = userProfile().pubkeyHex

    // No ifEmpty here on purpose: an empty kind:10086 is the user asking for no indexers, and
    // IndexerRelayListState already substitutes the defaults for the only case we may override —
    // never having seen the event. Re-substituting here would undo that choice.
    override fun indexRelays(): Set<NormalizedRelayUrl> = indexerRelayList.flow.value

    override fun outboxHomeRelays(): Set<NormalizedRelayUrl> = nip65RelayList.allFlowNoDefaults.value + privateStorageRelayList.flow.value + localRelayList.flow.value

    // searchRelayList.flow applies DefaultSearchRelayList internally when no kind:10007 has ever
    // been seen (SearchRelayListState.normalizeSearchRelayListWithBackup); an empty published list
    // stays empty. No ifEmpty here either way.
    override fun searchRelays(): Set<NormalizedRelayUrl> = (trustedRelayList.flow.value + searchRelayList.flow.value).toSet()

    override fun searchOnlyRelays(): Set<NormalizedRelayUrl> = searchRelayList.flow.value

    override fun followPlusAllMineWithSearchRelays(): Set<NormalizedRelayUrl> = followPlusAllMineWithSearch.flow.value

    override fun commonRelays(): Set<NormalizedRelayUrl> = followSharedOutboxesOrProxy.flow.value.ifEmpty { Constants.eventFinderRelays }

    override fun privatelyFollowedRepositoryRelays(repository: Address): Set<NormalizedRelayUrl>? = gitRepositoryListState.privatelyFollowedRelays(repository)

    override fun cardHomeRelays(): Set<NormalizedRelayUrl> = homeRelays.flow.value

    // Profiles on screen ask the providers for their cards even when the trust network holds
    // them: a card newer than the last sync updates the network until the next one
    // (TrustNetworkState.offer).
    override fun trustProvider(): ServiceProviderTag? = trustProviderList.liveUserRankProvider.value

    override fun followerCountProvider(): ServiceProviderTag? = trustProviderList.liveUserFollowerCount.value

    override fun declaredFollowsByOutboxRelay(): Map<NormalizedRelayUrl, Set<HexKey>> = declaredFollowsPerOutboxRelay.value

    val userMetadata = UserMetadataState(signer, cache, scope, settings)

    // Per-account NIP-42 ALLOW/DENY overrides, warm-cached in memory so a relay AUTH challenge is
    // answered without a disk read. Backed by a per-account file (see AccountCacheState).
    val relayAuthPermissions = RelayAuthPermissionCache(relayAuthPermissionStore, scope)

    // The `block/buzz` workspaces THIS account joined. Per account, not per device: the invite was
    // redeemed by this key and the relay grants membership to it alone — and this set makes the
    // relay first-party for NIP-42 (see AuthCoordinator.isFirstParty), so a device-global set would
    // hand every other logged-in account an automatic login on a workspace it never joined.
    // Restored/persisted per account by BuzzWorkspaceStore (see AccountCacheState).
    val buzzWorkspaces = BuzzWorkspaces()

    // The Buzz channels THIS account pinned. A star says which channels this user wants at the top
    // of the community view, so a shared set let one account reorder and badge every other one's
    // channel list. Restored/persisted per account by BuzzChannelStarStore.
    val buzzChannelStars = BuzzChannelStars()

    // Whether THIS account shares what the user listens to as its NIP-38 music status, and from
    // which apps. Per account because the status is signed and published by this key. Restored/
    // persisted per account by NowPlayingSettingsStore on Android.
    val nowPlayingSettings = NowPlayingSettingsState()

    // The NIP-OA attestation an owner issued to THIS account's key, attached to its Buzz-relay
    // AUTH so the relay grants virtual membership. Restored/persisted per account by
    // BuzzAttestationStore.
    val buzzAttestation = BuzzHeldAttestations(pubKey)

    // The relays this account approved by answering the NIP-42 prompt *without* the "remember"
    // switch. Deliberately in-memory only: it dies with this Account (i.e. with the process, or at
    // logout), which is what makes it a session grant rather than a stored ALLOW.
    val relayAuthSessionGrants = RelayAuthSessionGrants()

    // Per-account NIP-42 policy evaluator (blocked → per-relay override → global policy → prompt),
    // reading THIS account's own toggles, relay lists and follow graph. Cached here so every AUTH
    // path (foreground screen + background notification consumer) shares one instance, and so an
    // AUTH challenge is decided per account instead of folding every logged-in account together.
    val relayAuthLedger =
        RelayAuthPermissionLedger(
            store = relayAuthPermissions,
            globalPolicy = { settings.defaultRelayAuthPolicy.value },
            sessionGrants = relayAuthSessionGrants,
            customToggles = {
                RelayAuthCustomToggles(
                    myRelaysAndVenues = settings.relayAuthTrustMyRelaysAndVenues.value,
                    readFollows = settings.relayAuthTrustReadFollows.value,
                    messageFollows = settings.relayAuthTrustMessageFollows.value,
                    messageStrangers = settings.relayAuthTrustMessageStrangers.value,
                )
            },
            isInMyRelayList = { relayUrl -> relayUrl.normalizeRelayUrlOrNull()?.let { it in trustedRelays.flow.value } ?: false },
            isBlocked = { relayUrl -> relayUrl.normalizeRelayUrlOrNull()?.let { it in blockedRelayList.flow.value } ?: false },
            isFollowed = { pubkey -> pubkey in allFollows.flow.value.authors },
            isTrustedVenue = { relayUrl, venueId ->
                venueId in publicChatList.flowSet.value ||
                    venueId in communityList.flowSet.value ||
                    isJoinedRoomId(relayUrl, venueId) ||
                    Address.parse(venueId)?.pubKeyHex?.let { it in allFollows.flow.value.authors } == true
            },
            isVenueHostRelay = { relayUrl -> relayUrl.normalizeRelayUrlOrNull()?.let { it in venueHostRelays() } ?: false },
        )

    /**
     * Sets the global NIP-42 policy, dropping every session grant when it becomes
     * [RelayAuthPolicy.NEVER].
     *
     * The two halves belong together, which is why they live here instead of in the settings screen
     * that used to pair them: a session grant outranks the policy (see
     * [com.vitorpamplona.amethyst.commons.relayauth.RelayAuthResolver]), so "never log in" only
     * means what it says if the casual one-tap answers go with it. As a composable's `onClick` that
     * was a property of one screen rather than of the account, and any other caller of
     * [AccountSettings.changeDefaultRelayAuthPolicy] silently reintroduced grants that outlive the
     * switch-it-all-off answer.
     *
     * Stored Always/Never exceptions are deliberately left alone: those outrank the policy by
     * design, and the settings screen lists them, so they are a standing answer rather than a
     * casual one.
     */
    fun changeDefaultRelayAuthPolicy(policy: RelayAuthPolicy) {
        settings.changeDefaultRelayAuthPolicy(policy)
        if (policy == RelayAuthPolicy.NEVER) relayAuthSessionGrants.clear()
    }

    /**
     * Relays that exist here because *this account* joined a room on them: the host of every NIP-29
     * relay group on its kind-10009 list, plus the relays of every Concord community on its
     * kind-13302 list.
     *
     * Both are venues in the [RelayAuthCustomToggles.myRelaysAndVenues] sense but neither shows up in
     * a NIP-65/DM/search list, so nothing else in the auth path can see them: a NIP-29 group's content
     * is `#h`-scoped and never names the user, and a Concord plane is addressed to a derived stream
     * key rather than to anyone's pubkey.
     */
    fun venueHostRelays(): Set<NormalizedRelayUrl> =
        RelayAuthVenues.hostRelays(
            joinedGroups = relayGroupList.liveRelayGroupIds.value,
            joinedCommunities = concordChannelList.liveCommunities.value,
        )

    /**
     * True when [venueId], served by [relayUrl], is a room this account joined that the venue *lists*
     * above don't cover: a NIP-29 group id (from the kind-10009 list) or a Concord community id (from
     * the kind-13302 list). Those are the ids the subscription assemblers declare on their filters, so
     * this is what turns a `READ_VENUE`/`POST_VENUE` on a joined group or community into a trusted
     * venue.
     */
    private fun isJoinedRoomId(
        relayUrl: String,
        venueId: String,
    ): Boolean =
        RelayAuthVenues.isJoinedRoom(
            venueId = venueId,
            relayUrl = relayUrl.normalizeRelayUrlOrNull(),
            joinedGroups = relayGroupList.liveRelayGroupIds.value,
            joinedCommunities = concordChannelList.liveCommunities.value,
        )

    // Per-account relay NOTIFY (payment-prompt) cache. NotifyCoordinator attributes each incoming
    // NOTIFY to the account whose AUTH the relay rejected and drops it here, so a prompt for one
    // account never surfaces under another (the old cache was a process-wide singleton).
    val relayNotifications = NotifyRequestsCache()

    // Shared cache of connected wallets' kind 13194 info events (capabilities +
    // encryption + notification support). Backs NIP-44 negotiation in
    // NwcSignerState and notification gating in NwcPaymentNotificationWatcher.
    val nwcInfoCache =
        NwcInfoCache(
            fetch = { uri ->
                client.fetchFirst(
                    uri.relayUri,
                    ExplainedFilter(kinds = listOf(NwcInfoEvent.KIND), authors = listOf(uri.pubKeyHex), limit = 1, purpose = SubPurpose.NWC),
                ) as? NwcInfoEvent
            },
            scope = scope,
        )

    override val nip47SignerState = NwcSignerState(signer, nwcFilterAssembler, cache, scope, settings, nwcInfoCache)

    val nip65RelayList = Nip65RelayListState(signer, cache, scope, settings)
    val localRelayList = LocalRelayListState(signer, cache, scope, settings)

    /** Connected-Apps signer permission ledger, shared by napplets and the NIP-46 bunker. */
    val signerPermissionLedger = NostrSignerPermissionLedger(signerPermissionStore)

    /**
     * Runs this account as a NIP-46 remote signer for other apps when
     * [AccountSettings.nip46SignerEnabled] is on, listening on the inbox relays
     * and dispatching to [signer] (see [Nip46SignerState]).
     */
    val nip46Signer =
        Nip46SignerState(
            // Acting as someone else's bunker: the templates arriving here were composed by the
            // connected client, so they are signed exactly as received — our client tag would both
            // misattribute the event and change the id the client expects back.
            signer = signer.withoutClientTag(),
            client = client,
            ledger = signerPermissionLedger,
            clientStore = nip46ClientStore,
            inboxRelays = nip65RelayList.inboxFlow,
            scope = scope,
            settings = settings,
            consent = nip46Consent,
            relayAcceptsSignerTraffic = { cache.appHost.nip11Cache.acceptsSignerTraffic(it) },
        )

    val dmRelayList = DmRelayListState(signer, cache, scope, settings)

    val keyPackageRelayList = KeyPackageRelayListState(signer, cache, scope, settings)

    val privateStorageDecryptionCache = PrivateStorageRelayListDecryptionCache(signer)
    val privateStorageRelayList = PrivateStorageRelayListState(signer, cache, privateStorageDecryptionCache, scope, settings)

    val searchRelayListDecryptionCache = SearchRelayListDecryptionCache(signer)
    val searchRelayList = SearchRelayListState(signer, cache, searchRelayListDecryptionCache, scope, settings)

    /** NIP-34 kind 10317: where the user's repositories are hosted, and where announcements are asked. */
    val graspRelayList = GraspRelayListState(signer, cache, scope, settings)

    /** NIP-82 kind 10067: the relays the Apps screens ask for software. */
    val appCatalogRelayList = AppCatalogRelayListState(signer, cache, scope, settings)

    val trustedRelayListDecryptionCache = TrustedRelayListDecryptionCache(signer)
    val trustedRelayList = TrustedRelayListState(signer, cache, trustedRelayListDecryptionCache, scope, settings)

    val proxyRelayListDecryptionCache = ProxyRelayListDecryptionCache(signer)
    val proxyRelayList = ProxyRelayListState(signer, cache, proxyRelayListDecryptionCache, scope, settings)

    val broadcastRelayListDecryptionCache = BroadcastRelayListDecryptionCache(signer)
    val broadcastRelayList = BroadcastRelayListState(signer, cache, broadcastRelayListDecryptionCache, scope, settings)

    val indexerRelayListDecryptionCache = IndexerRelayListDecryptionCache(signer)
    val indexerRelayList = IndexerRelayListState(signer, cache, indexerRelayListDecryptionCache, scope, settings)

    val favoriteRelayListDecryptionCache = FavoriteRelayListDecryptionCache(signer)
    val favoriteRelayList = FavoriteRelayListState(signer, cache, favoriteRelayListDecryptionCache, scope, settings)

    val blockedRelayListDecryptionCache = BlockedRelayListDecryptionCache(signer)
    val blockedRelayList = BlockedRelayListState(signer, cache, blockedRelayListDecryptionCache, scope, settings)

    val kind3FollowList = Kind3FollowListState(signer, cache, scope, settings)

    val ephemeralChatListDecryptionCache = EphemeralChatListDecryptionCache(signer)
    val ephemeralChatList = EphemeralChatListState(signer, cache, ephemeralChatListDecryptionCache, scope, settings)

    val relayGroupListDecryptionCache = RelayGroupListDecryptionCache(signer)
    val relayGroupList = RelayGroupListState(signer, cache, relayGroupListDecryptionCache, scope, settings)

    /**
     * Buzz channels somebody else added me to that I haven't answered yet, projected from the cached
     * kind-44100/44101 verdicts. Account state rather than screen state because the notifications DAL
     * reads it to decide whether a cached 44100 is still a live question.
     */
    val channelInvites =
        ChannelInvitesState(
            me = signer.pubKey,
            cache = cache,
            buzzWorkspaces = buzzWorkspaces,
            relayGroupList = relayGroupList,
            dismissed = settings.dismissedChannelInvites,
            scope = scope,
        )

    val concordChannelList = ConcordChannelListState(signer, cache, scope, settings)

    /**
     * The live read-path for joined Concord Channels: one folding session per
     * community, fed by inbound kind-1059 plane wraps. Kept in step with
     * [concordChannelList] and consulted by the giftwrap decrypt path so a Concord
     * plane wrap routes here instead of being dropped as an undecryptable DM.
     */
    val concordSessions = ConcordSessionManager(concordChannelList.liveCommunities, signer.pubKey, scope, ::consumeConcordRumorGated)

    /**
     * Sink for decrypted Concord rumors: drops a message whose author is banned in
     * the community's current fold before it ever becomes a Note, then delegates to
     * the cache. Bans that arrive *after* a message are handled by removing the
     * author's existing notes on re-fold (see `refreshConcordChannelIndex`); this
     * gate stops *new* posts from a banned author from appearing at all.
     */
    private fun consumeConcordRumorGated(
        communityId: String,
        channelIdHex: String,
        rumor: Event,
        seenOnRelays: Set<NormalizedRelayUrl>,
    ) {
        val session = concordSessions.sessionFor(communityId)
        val state = session?.state?.value
        if (state?.authority?.isBanned(rumor.pubKey) == true) return
        // CORD-08 §3: an already-expired rumor is never stored. The session refuses it first; this
        // backs it up for any other caller of the sink.
        if (ConcordDisappearing.isExpired(rumor)) return
        registerConcordEncryptedImages(rumor)
        cache.consumeConcordRumor(communityId, channelIdHex, rumor, seenOnRelays)
        // A moderation hide (CORD-03 §3): the session holds every kind 5 of the channel and judges it
        // against the fold; apply what it covers now to this channel's notes only. A target that
        // arrives later, or a Grant that folds later, is handled by the session's gate and the sweep
        // in refreshConcordChannelIndex.
        if (rumor is DeletionRequestEvent && session != null) ConcordModerationHideSweep.sweep(cache, session, channelIdHex, rumor.deleteEventIds())
    }

    /**
     * The CORD-08 §3 purge: drops every Concord rumor whose `expiration` has passed — its note, the
     * note of the wrap that carried it, and the wrap in its session's buffer (so no re-projection can
     * resurrect it). The rumor's own children (a reply, a reaction) are independent events and stay,
     * as on a delete; they carry their own expiration when the timer was on. Scheduled on
     * [ConcordSessionManager.nextExpiry], so it only ever runs when something is due.
     */
    fun sweepExpiredConcordMessages(now: Long = TimeUtils.now()) {
        val expired = concordSessions.sweepExpired(now)
        for (rumors in expired.values) {
            for (gone in rumors) {
                // Its attachments' decryption keys go with it: a cached key would keep the blob readable.
                gone.attachmentUrls.forEach { encryptionKeyCache.remove(it) }
                cache.getNoteIfExists(gone.rumorId)?.let { note ->
                    note.detachFromChildren()
                    cache.pruner.unlinkAndRemove(note)
                }
                cache.getNoteIfExists(gone.wrapId)?.let { cache.pruner.unlinkAndRemove(it) }
            }
        }
    }

    /** True for a Concord rumor whose own `expiration` has passed: never displayed (CORD-08 §3). */
    private fun isConcordExpired(note: Note): Boolean {
        val event = note.event ?: return false
        if (note.roomGatherers().none { it is ConcordChannel }) return false
        return ConcordDisappearing.isExpired(event)
    }

    /**
     * True for a Concord timer notice (CORD-08 §4) that must not be shown: malformed, or authored by
     * someone who does not hold MANAGE_METADATA in the community's current fold — anyone can spell
     * the tag, only staff are believed about policy.
     */
    private fun isUnbelievedConcordTimerNotice(note: Note): Boolean {
        val event = note.event as? ConcordTimerNoticeEvent ?: return false
        val channel = note.roomGatherers().firstNotNullOfOrNull { it as? ConcordChannel } ?: return true
        val authority =
            concordSessions
                .sessionFor(channel.channelId.communityId)
                ?.state
                ?.value
                ?.authority ?: return true
        return !ConcordDisappearing.isBelievedNotice(event, authority)
    }

    /**
     * Register any encrypted image attachments on a Concord message ([ChannelChat.encryptedImagesOf])
     * so the shared media pipeline can display them: the ciphertext blob's AES-256-GCM key/nonce go
     * into [encryptionKeyCache], and the OkHttp EncryptedBlobInterceptor
     * decrypts the blob transparently on fetch (keyed by URL) — the same path NIP-17 encrypted media
     * uses. Runs for both inbound wraps and our own local echo, so a sent image renders immediately.
     */
    internal fun registerConcordEncryptedImages(rumor: Event) {
        val images = ChannelChat.encryptedImagesOf(rumor)
        if (images.isEmpty()) return
        images.forEach { img ->
            if (img.algo == AES_GCM_NAME) {
                encryptionKeyCache.add(img.url, AESGCM(img.key, img.nonce), img.mimeType)
            }
        }
    }

    /**
     * Copies each folded community's metadata (name/icon, channel flags, this account's
     * membership) onto its [ConcordChannel] objects in the cache, and drops messages from
     * authors banned since they loaded. Runs account-wide on every
     * [com.vitorpamplona.amethyst.commons.model.concord.ConcordSessionManager] revision —
     * NOT gated behind the Concord hub screen — so every surface (the Messages-tab
     * community chip, the chat screen title) reflects the current fold, and bans apply,
     * even when the hub was never opened.
     */
    fun refreshConcordChannelIndex() {
        val myPubKey = signer.pubKey
        val relaysByCommunity =
            concordChannelList.liveCommunities.value.associate { entry ->
                entry.id to entry.relays.mapNotNullTo(mutableSetOf()) { RelayUrlNormalizer.normalizeOrNull(it) }
            }
        for (session in concordSessions.sessions()) {
            val state = session.state.value ?: continue
            val communityId = session.entry.id
            val relays = relaysByCommunity[communityId] ?: emptySet()
            for (channelIdHex in state.channels.keys) {
                val channel = cache.getOrCreateConcordChannel(ConcordChannelId(communityId, channelIdHex))
                // Invalidate the channel's metadata flow only on a real change so the Messages-row
                // name + community chip recompose when the fold first resolves them (they observe
                // metadata.stateFlow via observeChannel), without churning every row every tick.
                // A Private Channel is readable/postable only with its held key (CORD-03 §1).
                val keyHeld = ConcordActions.canAccessChannel(session.entry, state, channelIdHex)
                if (channel.updateFrom(state, relays, myPubKey, keyHeld)) channel.updateChannelInfo()
            }
            // Dropping a banned author's loaded notes walks every note of every channel, so it runs
            // when the community's banlist moves, not on every fold tick. New notes from a banned
            // author are already refused at ingest.
            val banned = state.authority.bannedMembers()
            if (banned.isNotEmpty() && concordBannedSwept[communityId] != banned) {
                for (channelIdHex in state.channels.keys) {
                    val channel = cache.getOrCreateConcordChannel(ConcordChannelId(communityId, channelIdHex))
                    channel.notes
                        .filter { _, note -> note.event?.pubKey?.let { state.authority.isBanned(it) } == true }
                        .forEach { channel.removeNote(it) }
                }
            }
            concordBannedSwept[communityId] = banned
            // Moderation hides are judged against the fold, so a hide that arrived before its
            // hider's Grant applies once the Grant folds. Re-swept only when the fold or the held
            // hides moved.
            val hideRevision = session.moderationHideRevision.value
            val lastSwept = concordHidesSwept[communityId]
            if (lastSwept == null || lastSwept.first !== state || lastSwept.second != hideRevision) {
                ConcordModerationHideSweep.sweep(cache, session)
                concordHidesSwept[communityId] = state to hideRevision
            }
        }
    }

    /** The fold and hide revision each community's moderation hides were last swept against. */
    private val concordHidesSwept = HashMap<String, Pair<ConcordCommunityState, Long>>()

    /** The banlist each community's loaded notes were last swept against ([refreshConcordChannelIndex]). */
    private val concordBannedSwept = HashMap<String, Set<HexKey>>()

    val publicChatListDecryptionCache = PublicChatListDecryptionCache(signer)
    val publicChatList = PublicChatListState(signer, cache, publicChatListDecryptionCache, scope, settings)

    val communityListDecryptionCache = CommunityListDecryptionCache(signer)
    val communityList = CommunityListState(signer, cache, communityListDecryptionCache, scope, settings)

    val interestListDecryptionCache = InterestListDecryptionCache(signer)
    val interestList = InterestListState(signer, cache, interestListDecryptionCache, scope, settings)

    val favoriteAlgoFeedsListDecryptionCache = FavoriteAlgoFeedsListDecryptionCache(signer)
    val favoriteAlgoFeedsList = FavoriteAlgoFeedsListState(signer, cache, favoriteAlgoFeedsListDecryptionCache, scope, settings)
    val favoriteAlgoFeedsOrchestrator = FavoriteAlgoFeedsOrchestrator(this, scope)

    val favoriteFollowSetsListDecryptionCache = FavoriteFollowSetsListDecryptionCache(signer)
    val favoriteFollowSetsList = FavoriteFollowSetsListState(signer, cache, favoriteFollowSetsListDecryptionCache, scope)

    /** NIP-CD kind 10992: the slash commands the composers offer and the chips draw. */
    val installedSlashCommands = InstalledSlashCommandsState(signer, cache, scope, settings)

    val geohashListDecryptionCache = GeohashListDecryptionCache(signer)
    val geohashList = GeohashListState(signer, cache, geohashListDecryptionCache, scope, settings)

    // Anonymous, per-geohash throwaway identities for Bitchat-interoperable location chats.
    val geohashIdentity = GeohashChatIdentityState(signer, scope, geohashIdentityStore)

    val muteListDecryptionCache = MuteListDecryptionCache(signer)
    val muteList = MuteListState(signer, cache, muteListDecryptionCache, scope, settings)

    val trustProviderListDecryptionCache = TrustProviderListDecryptionCache(signer)
    val trustProviderList = TrustProviderListState(signer, cache, trustProviderListDecryptionCache, scope, settings)

    /** The NIP-85 rank provider's network: who counts as known beyond follows. */
    val trustNetwork =
        TrustNetworkState(
            rankProvider = trustProviderList.resolvedRankProvider,
            minTrustScore = settings.syncedSettings.security.minTrustScore,
            store = trustNetworkDir?.let { TrustNetworkStore(it) },
            // Answers the provider relay's AUTH as this account, so a relay that ranks by the
            // signed-in key (search.brainstorm.world) serves this account's network.
            source = sideClientBuilder?.let { RelayTrustNetworkSource(it) { client, authScope -> authenticateSideClient(client, authScope) } },
            scope = scope,
            canDownloadLarge = canDownloadLargeFiles,
            asksBeforeDownload = asksBeforeLargeDownloads,
        )

    /**
     * Copies this account's history from its outbox, inbox and DM relays to its local relays.
     * New events reach the local relays as they arrive (LocalRelayCopyClient); this catches up
     * on everything published before, or while the local relay was away.
     */
    val localRelaySync =
        LocalRelaySync(
            pubKey = signer.pubKey,
            localRelays = { localRelayList.flow.value },
            outboxRelays = { nip65RelayList.outboxFlowNoDefaults.value + privateStorageRelayList.flow.value },
            inboxRelays = { nip65RelayList.inboxFlowNoDefaults.value },
            dmRelays = { dmRelayList.flow.value },
            blockedRelays = { blockedRelayList.flow.value },
            clientBuilder = sideClientBuilder,
            authenticate = { client, authScope -> authenticateSideClient(client, authScope) },
            scope = scope,
        )

    /**
     * The Web of Trust decisions, published whenever an answer can change (network, minimum
     * score, follows, a card seen between syncs). Key feeds and screens on it; see [TrustVerdicts].
     */
    val trustVerdicts: StateFlow<TrustVerdicts> =
        trustNetwork.verdicts(
            me = signer.pubKey,
            follows = kind3FollowList.flow.map { it.authors }.stateIn(scope, SharingStarted.Eagerly, kind3FollowList.flow.value.authors),
            scope = scope,
        )

    /**
     * The Web of Trust decisions as of this instant. For one-off checks (a push, a room) that
     * cannot wait for [trustVerdicts] to publish, e.g. right after [TrustNetworkState.awaitLoaded].
     */
    fun currentTrustVerdicts(): TrustVerdicts = trustNetwork.snapshot(signer.pubKey, followingKeySet())

    override fun trustRankOf(pubkey: HexKey): Int? = trustNetwork.rankOf(pubkey)

    val followSetDecryptionCache = FollowSetDecryptionCache(signer)
    val blockPeopleList = BlockPeopleListState(signer, cache, followSetDecryptionCache, scope)
    val followSets = FollowSetsState(signer, cache, followSetDecryptionCache, scope)
    val starterPacks = StarterPacksState(signer, cache, scope)

    val bookmarkSets = BookmarkSetsState(signer, cache, scope)
    val drss = DrssState(signer, cache, scope)
    val interestSets = InterestSetsState(signer, cache, scope)
    val ownedMuteSets = OwnedMuteSetsState(signer, cache, scope, OwnedMuteSetsSavedCopy(settings, cache))
    val subscribedMuteSetsListDecryptionCache = SubscribedMuteSetsListDecryptionCache(signer)
    val subscribedMuteSetsSavedCopy = SubscribedMuteSetsSavedCopy(settings, cache)
    val subscribedMuteSetsList = SubscribedMuteSetsListState(signer, cache, subscribedMuteSetsListDecryptionCache, scope, subscribedMuteSetsSavedCopy, SubscribedMuteSetsListFinder { findSubscribedMuteSetsListIntoCache() })
    val subscribedMuteSets = SubscribedMuteSetsState(cache, subscribedMuteSetsList.flow, scope, subscribedMuteSetsSavedCopy)

    val hiddenUsers = HiddenUsersState(muteList.flow, blockPeopleList.flow, subscribedMuteSets.flow, scope, settings)

    val appRecommendations = AppRecommendationsState(signer, cache, scope)
    val oldBookmarkState = OldBookmarkListState(signer, cache, scope)
    val bookmarkState = BookmarkListState(signer, cache, scope)
    val gitRepositoryListState = GitRepositoryListState(signer, cache, scope)
    val pinState = PinListState(signer, cache, scope)

    // One decryption of each own pack's private emojis, for the picker and the pack editor.
    val emojiPackDecryptionCache = EmojiPackDecryptionCache(signer)
    val emoji = EmojiPackState(signer, cache, scope, settings.syncedSettings.reactions.reactionChoices, emojiPackDecryptionCache)
    val ownedEmojiPacks = OwnedEmojiPacksState(signer, cache, scope, emojiPackDecryptionCache)

    // needs `emoji` above: nickname edits resolve :shortcodes: against the account's packs
    val userAssertionDecryptionCache = UserAssertionDecryptionCache(signer)
    val userAssertions = UserAssertionsState(signer, cache, userAssertionDecryptionCache, emoji)

    private val spamFlags = SpamFlagsState(signer.pubKey, cache, hiddenUsers, userAssertions, kind3FollowList.flow.map { it.authors }, ::followingKeySet, scope)

    val vanish = VanishRequestsState(signer, cache, client, scope)

    val appSpecific = AppSpecificState(signer, cache, scope, settings)

    /** Per-relay choices ("only this relay" for posts from its feed), in their own NIP-78 event. */
    val relaySettings = RelaySettingsState(signer, cache, scope) { sendMyPublicAndPrivateOutbox(it) }

    val blossomServers = BlossomServerListState(signer, cache, scope, settings)

    val nestsServers =
        NestsServerListState(signer, cache, scope)

    // Relay settings
    val homeRelays = AccountHomeRelayState(nip65RelayList, privateStorageRelayList, localRelayList, scope)
    val outboxRelays = AccountOutboxRelayState(nip65RelayList, privateStorageRelayList, localRelayList, broadcastRelayList, scope)
    val mineRelays = AccountMineRelayState(nip65RelayList, privateStorageRelayList, localRelayList, proxyRelayList, scope)
    val dmRelays = DmInboxRelayState(dmRelayList, nip65RelayList, privateStorageRelayList, localRelayList, scope)
    val notificationRelays = NotificationInboxRelayState(nip65RelayList, localRelayList, scope)

    val nwcBackup = NwcBackupState(signer, client, scope, settings, outboxRelays.flow, nip65RelayList.inboxFlowNoDefaults)

    /**
     * How far each relay has been asked for what this account keeps for as long as it is loaded: its
     * own profile, follows, mutes and lists (`AccountMetadataEoseManager`), its wallets, drafts,
     * memberships, joined groups and communities, and the chats it follows (which their channels
     * hold). Each manager has its own entries. A new `Account` for the same key (a log out and back
     * in) asks from scratch.
     */
    override val relayCursors = RelayCursors()

    /**
     * How far each relay has been asked for this account's own messages in each channel: the
     * channel holds them (strongly, as it does every message), but each account asks for its own,
     * so they cannot share the channel's cursors.
     */
    override val myChannelMessagesCursors = CursorHoldersByKey<Channel>()

    /**
     * This account's drafts, held for as long as it is loaded: `LocalCache` keeps them weakly, and a
     * draft no screen happens to show would otherwise go while the drafts subscription's cursors
     * (kept here too) said it was loaded. Made when that subscription first runs.
     */
    val draftNotes by lazy {
        val me = signer.pubKey
        HeldNotes(cache, scope) { note -> (note.event as? DraftWrapEvent)?.pubKey == me }
    }

    // Per-relay backward-paging cursors for the NIP-60 spending history (kind:7376): how far back each
    // outbox relay has been paged by until+limit. Held here so paging progress survives leaving and
    // re-entering the wallet screen; the history loader
    // ([CashuWalletHistoryEoseManager]) binds its orchestrator to these.
    val cashuHistory = RelayLoadingCursors()

    /**
     * NIP-BC on-chain wallet balance for this account's Taproot address. Cached
     * (one Esplora round trip per minute at most) so the zap picker can ask
     * synchronously whether an amount is payable on-chain before offering it.
     */
    val onchainWalletState =
        OnchainWalletState(
            pubKey = signer.pubKey,
            scope = scope,
            backend = { cache.onchainBackend },
        )

    /** The user's AI agent keys (kind 12000), first one preferred. */
    val agentKeys = AgentKeyState(signer, cache, scope)

    /** The morning front page's schedule (NIP-FB kind 34817, `d` = `observer`), shared by every device. */
    val observerSchedule = ObserverScheduleState(signer, cache, scope, client, nip65RelayList.outboxFlowNoDefaults)

    val cashuWalletState =
        CashuWalletState(
            pubKey = signer.pubKey,
            signer = signer,
            cache = cache,
            client = client,
            scope = scope,
            outboxRelaysFlow = outboxRelays.flow,
            inboxRelaysFlow = notificationRelays.flow,
            dmRelaysFlow = dmRelays.flow,
            settings = settings,
            mintTransport = cashuMintTransport,
        )

    /**
     * NIP-87 cashu mint directory — populated on-demand while the mint
     * picker is on screen. ViewModels call open()/close() ref-counted, the
     * relay subscription only runs while at least one opener is active.
     */
    val cashuMintDirectoryState =
        CashuMintDirectoryState(
            cache = cache,
            scope = scope,
            assembler = cashuMintDirectoryFilterAssembler(),
            followsFlow =
                kotlinx.coroutines.flow.MutableStateFlow(kind3FollowList.flow.value.authors).also { authorSet ->
                    scope.launch {
                        kind3FollowList.flow.collect { authorSet.value = it.authors }
                    }
                },
        )

    val trustedRelays = TrustedRelayListsState(nip65RelayList, privateStorageRelayList, localRelayList, dmRelayList, searchRelayList, indexerRelayList, proxyRelayList, trustedRelayList, broadcastRelayList, favoriteRelayList, graspRelayList, appCatalogRelayList, trustProviderList.liveRelays, scope)

    /** Relays guessed on the user's behalf until their own lists arrive. Read only by Tor routing. */
    val assumedRelays = AssumedRelayListsState(nip65RelayList, searchRelayList, indexerRelayList, graspRelayList, scope)

    // Follows Relays
    val followOutboxesOrProxy = FollowListOutboxOrProxyRelays(kind3FollowList, blockedRelayList, proxyRelayList, cache, scope)

    // only follow relays that are declared in more than one user.
    val followSharedOutboxesOrProxy = FollowListReusedOutboxOrProxyRelays(kind3FollowList, blockedRelayList, proxyRelayList, cache, scope)

    val followPlusAllMineWithIndex = MergedFollowPlusMineWithIndexRelayListsState(followOutboxesOrProxy, nip65RelayList, privateStorageRelayList, localRelayList, indexerRelayList, scope)
    val followPlusAllMineWithSearch = MergedFollowPlusMineWithSearchRelayListsState(followOutboxesOrProxy, nip65RelayList, privateStorageRelayList, localRelayList, searchRelayList, scope)
    val defaultGlobalRelays = MergedFollowPlusMineRelayListsState(followOutboxesOrProxy, nip65RelayList, privateStorageRelayList, localRelayList, scope)

    // keeps a cache of the declared outbox relays for each author
    val declaredFollowsPerOutboxRelay = DeclaredFollowsPerOutboxRelay(kind3FollowList, cache, scope).flow

    // keeps a cache of the outbox relays for each author
    val followsPerRelay = FollowsPerOutboxRelay(kind3FollowList, blockedRelayList, proxyRelayList, cache, scope).flow

    // Merges all follow lists to create a single All Follows feed.
    val allFollows = MergedFollowListsState(kind3FollowList, followSets, starterPacks, interestList, geohashList, communityList, scope)

    val privateDMDecryptionCache = PrivateDMCache(signer)
    override val privateZapsDecryptionCache = PrivateZapCache(signer)
    val draftsDecryptionCache = DraftEventCache(signer)

    /** What each NWC wallet last reported, so wallet screens open on a balance. */
    val lastWalletBalances = LastWalletBalances()

    override val chatroomList = cache.getOrCreateChatroomList(signer.pubKey)

    /** Every order this account is part of, as a buyer or a merchant. */
    val orderBook: OrderBook = cache.getOrCreateOrderBook(signer.pubKey)
    override val marmotGroupList =
        MarmotGroupList(signer.pubKey)

    val newNotesPreProcessor = EventProcessor(this, cache)

    /**
     * The Settings › Messages load toggles, applied in one order (gate, rooms, then [ChatFeedToggles.applied]).
     * Everything that loads, shows or notifies a chat type asks here rather than the raw setting.
     */
    val chatFeedToggles: ChatFeedToggles =
        ChatFeedToggles(
            settings = settings,
            chatroomList = chatroomList,
            draftRumor = { draftsDecryptionCache.preCachedDraft(it) },
            decryptDraft = { draftsDecryptionCache.cachedDraft(it) },
            findCachedNotes = { predicate -> cache.notes.filter { _, note -> predicate(note) } },
            reindexDraft = { newNotesPreProcessor.consume(it) },
            onDmProtocolOff = { type ->
                // Calls signal over NIP-17's inbox: once it closes the peer's renegotiation and hangup
                // can't reach us, so end any call in progress rather than leave it hanging.
                if (type == ChatFeedType.NIP17) {
                    if (callManager.state.value is CallState.IncomingCall) callManager.rejectCall() else callManager.hangup()
                }
            },
            forgetGiftWraps = { cache.pruner.forgetGiftWraps(it) },
        )

    /**
     * Owns the WebRTC call state machine.
     *
     * Account-scoped on purpose: a call outlives the main UI. It runs in its own
     * [com.vitorpamplona.amethyst.ui.call.CallActivity] (a separate task, since MainActivity is
     * `singleInstance`) backed by a foreground service, so Android is free to destroy the
     * backgrounded MainActivity while the call is up — which it does routinely, e.g. a few hundred
     * milliseconds after CallActivity enters picture-in-picture on HOME. While this lived on
     * `AccountViewModel` (and ran on `viewModelScope`), that destruction cleared the ViewModel and
     * reset the call to Idle, hanging up mid-conversation.
     *
     * Torn down with the account: [scope] is cancelled by
     * `AccountCacheState.removeAccount`, which also calls [CallManager.dispose] for the
     * independent watchdog scope.
     */
    val callManager =
        CallManager(
            signer = signer,
            scope = scope,
            isFollowing = { isFollowing(it) },
            publishEvent = { wrap -> scope.launch { publishCallSignaling(wrap) } },
            isCallsEnabled = { chatFeedToggles.isCallingActive() },
        )

    // Per-message publish acceptance (relay OKs), feeding the delivery ticks on
    // own chat bubbles.
    val chatDeliveryTracker = ChatDeliveryTracker(client)

    /** Concord community orchestration (join/create/messages/moderation). */
    val concord = AccountConcordActions(this)

    // The Concord communities THIS account hid from Messages, muted, or blocked invites from. All
    // three are personal inbox choices with no Nostr event behind them. Restored/persisted per
    // account by ConcordInboxStateStore.
    val concordInboxStates = ConcordInboxStates()

    /** Marmot/MLS group orchestration (create/members/admins/messages/key packages). */
    val marmot = AccountMarmotActions(this)

    /** NIP-29 relay-group + Buzz workspace orchestration. */
    val relayGroups = AccountRelayGroupActions(this)

    /** Zap/payment orchestration (NIP-57, NWC, BOLT12, onchain). */
    val zaps = AccountZapActions(this)

    /** Pays a Lightning invoice through the user's payment order; every invoice screen uses it. */
    val invoicePayments by lazy { InvoicePayments(this) }

    /** Delivery details and order payments kept on this device. A change is on disk when it returns. */
    val marketStore =
        MarketDeviceStore(settings.marketState, outlivesSession = !settings.transientAccount, account = signer.pubKey) {
            saveSettings(settings)
            check(!settings.secretsNotSaved) { "The marketplace state could not be written" }
        }

    /** Pays orders and sends their receipts; [lnurl] is the app's HTTP for Lightning addresses. */
    fun orderPayments(lnurl: LnurlHttpTransport) = OrderPayments(orderBook, orderActions, marketStore, AccountOrderWallet(this, lnurl))

    /**
     * Relay routing + sign-and-publish choke point: computes which relays an event
     * should go to (outbox model, hints, channels, broadcast lists) and owns every
     * publish path. All Account send helpers delegate here.
     */
    val broadcaster = EventBroadcaster(this)

    val otsState = OtsState(signer, cache, otsResolverBuilder, scope, settings)

    /**
     * cordn, for this account, or null when no directory was supplied.
     *
     * Built here for the same reason [marmotManager] is: it needs [scope].
     * Opening coordinators and starting their sync loops is a separate,
     * suspending step ([CordnRuntime.start]) — constructing this touches no
     * network and no coordinator learns anything from it.
     */
    val cordnRuntime: CordnRuntime? =
        cordnFilesDir?.let { dir ->
            // Loud rather than silently cordn-less: a caller that sets the directory and forgets
            // the cipher would otherwise just lose the user's cordn groups with no error.
            val cipher = requireNotNull(cordnBlobCipher) { "cordnFilesDir is set but cordnBlobCipher is not" }
            CordnRuntime(
                accountSigner = signer,
                client = client,
                filesDir = dir,
                scope = scope,
                cipher = cipher(),
                appForeground = appForeground,
            )
        }

    /** The Blossom side of Marmot: long device-group histories and ratchet trees sent by reference. */
    private val marmotBlobs: MarmotHistoryBlobs? = marmotHistoryBlobs?.invoke(this)

    val marmotManager: MarmotManager? =
        mlsGroupStateStore?.let {
            MarmotManager(
                signer,
                it,
                marmotMessageStore,
                marmotKeyPackageStore,
                // Publish-before-apply: a group-state change becomes canonical
                // only once a relay in the group's own scope returns OK true.
                // `publishAndConfirm` is exactly that "at least one
                // acknowledged accept" rule; a plain `publish` would report
                // success for bytes nobody took.
                MarmotPublisher { event, relays ->
                    marmotBeforePublish?.invoke(event)
                    client.publishAndConfirm(event, relays, untilFirstAccept = true)
                },
                marmotPublishObligationStore,
                marmotIngestDedupStore,
                scope = scope,
                deviceGroupConfig =
                    marmotDeviceGroupStores?.config(
                        relays =
                            outboxRelays.flow.value
                                .ifEmpty {
                                    // allWriteRelaysNorm() would add local relays to this fallback: a behaviour change.
                                    @Suppress("DEPRECATION")
                                    settings.backupNIP65RelayList
                                        ?.writeRelaysNorm()
                                        ?.toSet()
                                        .orEmpty()
                                }.map { it.url },
                        // Read when the device group is founded, by then the account's lists have
                        // usually loaded: the relays its other devices read, not the app's defaults.
                        relayProvider = { (marmot.deviceGroupRelays() ?: outboxRelays.flow.value).map { it.url } },
                        client = AMETHYST_CLIENT_TAG_NAME,
                        platform = marmotDevicePlatform,
                    ),
            ).also { manager ->
                // Before anything mints a KeyPackage: a suite the engine cannot run is refused (logged).
                try {
                    manager.supportedCiphersuites = marmotCiphersuites
                } catch (e: IllegalArgumentException) {
                    Log.w("Account", "Marmot ciphersuites $marmotCiphersuites refused; running 0x0001 only", e)
                }
                // Joins Welcomes whose tree is a blob (and advertises that it can), and sends a large
                // group's tree that way; null where there is no Blossom client.
                manager.ratchetTreeBlobs = marmotBlobs as? RatchetTreeBlobs
                // The trees it uploads are kept available and then deleted with their own keys.
                marmotLocalBlobs?.let { manager.ratchetTreeBlobLedger = RatchetTreeBlobLedger(MarmotTreeBlobLedgerStore(it)) }
                // Group upgrades (ReInit): this device's offers, the upgrades it runs and the lineage
                // outlive a restart, encrypted at rest. Without blobs they live in memory.
                marmotLocalBlobs?.let { manager.reInit.store = MarmotReInitBlobStore(it) }
                // Who invited this account to which chat, and whether its user answered: every account,
                // with or without device groups, as White Noise asks (`account-sync.md` "Invitation decisions").
                manager.invitationStore = marmotLocalBlobs?.let { MarmotInvitationBlobStore(it) }
                // A blocked or muted inviter's chat keeps asking here even when another device accepted it.
                manager.invitationHeldPending = { inviter -> isHiddenByAccount(inviter) }
                // The account's post-quantum identity (`account-identity-proof-v3.md`), on for every
                // account that can sign and whose seed this device keeps.
                MarmotPqIdentity.start(this, manager)
            }
        }

    /**
     * Completes once the Marmot state is restored (groups, chat settings, device groups and the
     * stored messages); at once without Marmot. For a front end that must not use [marmotManager]
     * before (amy, whose commands start right away).
     */
    val marmotRestored = CompletableDeferred<Unit>()

    /** Starts the Marmot restore once, at login in the apps or on first use without [eagerBackgroundWork]. */
    private val marmotRestore: Lazy<Unit> =
        lazy {
            val manager = marmotManager
            if (manager == null) {
                marmotRestored.complete(Unit)
            } else {
                // invokeOnCompletion, not a finally: a launch into a scope that is already
                // cancelled never runs its body, and the waiters would hang forever.
                scope
                    .launch(Dispatchers.IO) { restoreMarmot(manager) }
                    .invokeOnCompletion { marmotRestored.complete(Unit) }
            }
        }

    /** Whether the Marmot restore has started (or finished): for tests of when it starts. */
    internal val marmotRestoreStarted: Boolean get() = marmotRestore.isInitialized()

    /** Waits until the Marmot state is restored, starting the restore if nothing has yet ([eagerBackgroundWork]). */
    suspend fun awaitMarmotRestored() {
        marmotRestore.value
        marmotRestored.await()
    }

    /**
     * Called before the account takes in a Marmot event. In the apps it returns at once (the
     * restore started at login and events were always taken in alongside it); without
     * [eagerBackgroundWork] the event waits for the restore, so it never meets an empty manager.
     */
    internal suspend fun marmotReadyForIngest() {
        if (!eagerBackgroundWork) awaitMarmotRestored()
    }

    /**
     * Writes Marmot receive state after each burst of live events, which marmot-kmp otherwise writes
     * only every 32 opened messages; [flushMarmotReceivedState] writes it at once.
     */
    val marmotReceiveFlusher: MarmotReceiveFlusher? =
        marmotManager?.let { manager -> MarmotReceiveFlusher(scope, flush = { manager.flushReceivedState() }) }

    /**
     * Writes the receive state of every Marmot group whose ratchets moved since it was last written:
     * call when the app goes to the background, before an account switch and on exit, so a restart
     * neither opens those messages again nor finds their keys on disk.
     */
    suspend fun flushMarmotReceivedState() {
        // Nothing restored, nothing received: no ratchet has moved.
        if (!marmotRestore.isInitialized()) return
        marmotReceiveFlusher?.flushNow()
    }

    /** Pin, mute and archive of this account's Marmot chats, shared with its linked devices when device groups are on. */
    val marmotChatSettings = MarmotChatSettings(marmotLocalBlobs)

    /** How far each chat's imported device-group history counts as read; applied on every start. */
    val marmotImportedHistoryReads = MarmotImportedHistoryReads(marmotLocalBlobs)

    /**
     * Device groups for this account (linking its devices, the hidden device group, adding
     * siblings to chats), or null while the switch is off. See [MarmotDevices]. Also null for a
     * login without its key (an npub): it can't link, accept or refuse a device, so it is never
     * asked to.
     */
    val marmotDevices: MarmotDevices? =
        marmotManager?.takeIf { it.deviceGroups != null && signer.isWriteable() }?.let { manager ->
            MarmotDevices(
                manager = manager,
                signer = signer,
                transport = AccountMarmotDevicesTransport(this),
                keyPackageRelays = { marmot.keyPackagePublishRelays() },
                signInAnswers = marmotLocalBlobs,
                onSmallState = { state -> marmot.applyMarmotSmallState(state) },
                onHistoryImported = { imports -> marmot.indexImportedMarmotHistory(imports) },
                onChatsJoined = { chats -> marmot.onMarmotChatsJoinedBySibling(chats) },
                importedReads = marmotImportedHistoryReads,
                historyBlobs = marmotBlobs,
                backupLedger = marmotLocalBlobs,
                deviceGroupFetched = { marmotDevices?.deviceGroupFetchedFromRelays() ?: false },
                chatListOrder = { marmotRooms(manager.activeGroupIds()).map { it.nostrGroupId } },
            )
        }

    /**
     * Push token gossip (`features/push-notifications.md`) for the groups this
     * account is in.
     *
     * Present whenever Marmot itself is, because CONSUMING gossip costs nothing
     * and is what lets this client answer a peer's kind:447 later. Producing a
     * record of our own is a separate decision: it needs a device token and a
     * notification server public key, neither of which the protocol discovers.
     */
    val marmotPushCoordinator: MarmotPushCoordinator? =
        marmotManager?.let {
            marmotPushStateStore?.let { store -> MarmotPushCoordinator(it, store) } ?: MarmotPushCoordinator(it)
        }

    val paymentTargetsState = NipA3PaymentTargetsState(signer, cache, scope, settings)

    val bolt12OfferList = Bolt12OfferListState(signer, cache, scope, settings)

    val feedDecryptionCaches =
        FeedDecryptionCaches(
            peopleListCache = followSetDecryptionCache,
            muteListCache = muteListDecryptionCache,
            communityListCache = communityListDecryptionCache,
            hashtagCache = interestListDecryptionCache,
            geohashCache = geohashListDecryptionCache,
        )

    // The members of every list picked in a top bar, on any screen: see [SelectedListAuthorsState].
    // It must stay declared above the `live*FollowLists` below: Kotlin initializes properties in
    // declaration order, and each of them registers here while the account is being constructed.
    private val selectedLists = SelectedListAuthorsState(scope)

    /** The members of every list the user picked in a top bar, watched as feed authors while the app is in the foreground. */
    val selectedListAuthors: StateFlow<Set<HexKey>> = selectedLists.flow

    /** Builds a screen's top-nav flow and registers it in [selectedListAuthors]. */
    private fun selectedTopNavFilterFlow(listName: MutableStateFlow<TopFilter>): StateFlow<IFeedTopNavFilter> = topNavFilterFlow(listName).also(selectedLists::register)

    fun topNavFilterFlow(listName: MutableStateFlow<TopFilter>) = topNavFilterState(listName).flow

    /**
     * The feed selection behind [listName], running on [scope]. A one-off read (the assistant's
     * feed tools) passes a scope it cancels when done, so nothing keeps collecting on the account.
     */
    fun topNavFilterState(
        listName: MutableStateFlow<TopFilter>,
        scope: CoroutineScope = this.scope,
    ) = FeedTopNavFilterState(
        feedFilterListName = listName,
        kind3Follows = kind3FollowList.flow,
        allFollows = allFollows.flow,
        locationFlow = geolocationFlow,
        followsRelays = defaultGlobalRelays.flow,
        blockedRelays = blockedRelayList.flow,
        proxyRelays = proxyRelayList.flow,
        mineRelays = mineRelays.flow,
        relayFeeds = favoriteRelayList.flow,
        caches = feedDecryptionCaches,
        signer = signer,
        scope = scope,
        favoriteAlgoFeedsOrchestrator = favoriteAlgoFeedsOrchestrator,
        favoriteAlgoFeedAddresses = favoriteAlgoFeedsList.flow,
        interestSetHashtags = interestSets.hashtagsByIdentifier,
        customFeeds = settings.customFeeds,
    )

    // App-ready Feeds
    val liveHomeFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultHomeFollowList)
    val liveHomeFollowListsPerRelay = OutboxLoaderState(liveHomeFollowLists, cache, scope).flow

    val liveStoriesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultStoriesFollowList)
    val liveStoriesFollowListsPerRelay = OutboxLoaderState(liveStoriesFollowLists, cache, scope).flow

    val liveDiscoveryFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultDiscoveryFollowList)
    val liveDiscoveryFollowListsPerRelay = OutboxLoaderState(liveDiscoveryFollowLists, cache, scope).flow

    val liveNotificationFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultNotificationFollowList)
    val liveNotificationFollowListsPerRelay = OutboxLoaderState(liveNotificationFollowLists, cache, scope).flow

    // The split Notifications tabs pin a list each. Built once per account: the filters that read
    // them are rebuilt with every AccountViewModel, and each build would add another collector
    // that runs on [scope] until the account is removed.
    private val pinnedAllFollowsNotificationLists by lazy { topNavFilterFlow(MutableStateFlow(TopFilter.AllFollows)) }
    private val pinnedGlobalNotificationLists by lazy { topNavFilterFlow(MutableStateFlow(TopFilter.Global)) }

    /** The follow lists of a Notifications tab pinned to [filter], shared by every filter that pins the same one. */
    fun pinnedNotificationFollowLists(filter: TopFilter): StateFlow<IFeedTopNavFilter> =
        when (filter) {
            TopFilter.AllFollows -> pinnedAllFollowsNotificationLists
            TopFilter.Global -> pinnedGlobalNotificationLists
            else -> topNavFilterFlow(MutableStateFlow(filter))
        }

    val livePollsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultPollsFollowList)
    val livePollsFollowListsPerRelay = OutboxLoaderState(livePollsFollowLists, cache, scope).flow

    val livePicturesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultPicturesFollowList)
    val livePicturesFollowListsPerRelay = OutboxLoaderState(livePicturesFollowLists, cache, scope).flow

    val liveRelayGroupsDiscoveryFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultRelayGroupsDiscoveryFollowList)
    val liveRelayGroupsDiscoveryFollowListsPerRelay = OutboxLoaderState(liveRelayGroupsDiscoveryFollowLists, cache, scope).flow

    val liveNappletsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultNappletsFollowList)
    val liveNappletsFollowListsPerRelay = OutboxLoaderState(liveNappletsFollowLists, cache, scope).flow

    val liveNsitesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultNsitesFollowList)
    val liveNsitesFollowListsPerRelay = OutboxLoaderState(liveNsitesFollowLists, cache, scope).flow

    val liveWorkoutsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultWorkoutsFollowList)
    val liveWorkoutsFollowListsPerRelay = OutboxLoaderState(liveWorkoutsFollowLists, cache, scope).flow

    // My Fitness reads the user's own workouts whatever the Workouts feed has selected, so it keys
    // the same workouts data source to a fixed "Mine" instead of defaultWorkoutsFollowList.
    val mineWorkoutsListName = MutableStateFlow<TopFilter>(TopFilter.Mine)
    val liveMineWorkoutsPerRelay = OutboxLoaderState(selectedTopNavFilterFlow(mineWorkoutsListName), cache, scope).flow

    val liveGitRepositoriesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultGitRepositoriesFollowList)
    val liveGitRepositoriesFollowListsPerRelay = OutboxLoaderState(liveGitRepositoriesFollowLists, cache, scope).flow

    val liveHighlightsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultHighlightsFollowList)
    val liveHighlightsFollowListsPerRelay = OutboxLoaderState(liveHighlightsFollowLists, cache, scope).flow

    val liveCalendarsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultCalendarsFollowList)
    val liveCalendarsFollowListsPerRelay = OutboxLoaderState(liveCalendarsFollowLists, cache, scope).flow

    val liveProductsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultProductsFollowList)
    val liveProductsFollowListsPerRelay = OutboxLoaderState(liveProductsFollowLists, cache, scope).flow

    val liveGeocachesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultGeocachesFollowList)
    val liveGeocachesFollowListsPerRelay = OutboxLoaderState(liveGeocachesFollowLists, cache, scope).flow

    val liveBountiesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultBountiesFollowList)
    val liveBountiesFollowListsPerRelay = OutboxLoaderState(liveBountiesFollowLists, cache, scope).flow

    val liveShortsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultShortsFollowList)
    val liveShortsFollowListsPerRelay = OutboxLoaderState(liveShortsFollowLists, cache, scope).flow

    val livePublicChatsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultPublicChatsFollowList)
    val livePublicChatsFollowListsPerRelay = OutboxLoaderState(livePublicChatsFollowLists, cache, scope).flow

    val liveLiveStreamsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultLiveStreamsFollowList)
    val liveLiveStreamsFollowListsPerRelay = OutboxLoaderState(liveLiveStreamsFollowLists, cache, scope).flow

    val liveNestsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultNestsFollowList)
    val liveNestsFollowListsPerRelay = OutboxLoaderState(liveNestsFollowLists, cache, scope).flow

    val liveLongsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultLongsFollowList)
    val liveLongsFollowListsPerRelay = OutboxLoaderState(liveLongsFollowLists, cache, scope).flow

    val liveArticlesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultArticlesFollowList)
    val liveArticlesFollowListsPerRelay = OutboxLoaderState(liveArticlesFollowLists, cache, scope).flow

    /**
     * The drss river, the folder [drss] reads ([DrssState.readList]), as a feed: the listening
     * queue loads its episodes through it. Built on first use; until a river is picked it points
     * at nothing the queue asks for.
     */
    val drssRiverList: MutableStateFlow<TopFilter> by lazy {
        MutableStateFlow<TopFilter>(drss.readList.value?.let { TopFilter.PeopleList(it) } ?: TopFilter.Mine).also { list ->
            scope.launch { drss.readList.collect { river -> if (river != null) list.value = TopFilter.PeopleList(river) } }
        }
    }
    val liveDrssRiverPerRelay by lazy { OutboxLoaderState(topNavFilterFlow(drssRiverList), cache, scope).flow }

    val liveMusicTracksFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultMusicTracksFollowList)
    val liveMusicTracksFollowListsPerRelay = OutboxLoaderState(liveMusicTracksFollowLists, cache, scope).flow

    val liveMusicPlaylistsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultMusicPlaylistsFollowList)
    val liveMusicPlaylistsFollowListsPerRelay = OutboxLoaderState(liveMusicPlaylistsFollowLists, cache, scope).flow

    val livePodcastEpisodesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultPodcastEpisodesFollowList)
    val livePodcastEpisodesFollowListsPerRelay = OutboxLoaderState(livePodcastEpisodesFollowLists, cache, scope).flow

    val livePodcastsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultPodcastsFollowList)
    val livePodcastsFollowListsPerRelay = OutboxLoaderState(livePodcastsFollowLists, cache, scope).flow

    val liveSoftwareAppsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultSoftwareAppsFollowList)
    val liveSoftwareAppsFollowListsPerRelay = OutboxLoaderState(liveSoftwareAppsFollowLists, cache, scope).flow

    val liveBadgesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultBadgesFollowList)
    val liveBadgesFollowListsPerRelay = OutboxLoaderState(liveBadgesFollowLists, cache, scope).flow

    val liveBrowseEmojiSetsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultBrowseEmojiSetsFollowList)
    val liveBrowseEmojiSetsFollowListsPerRelay = OutboxLoaderState(liveBrowseEmojiSetsFollowLists, cache, scope).flow

    val liveCommunitiesFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultCommunitiesFollowList)
    val liveCommunitiesFollowListsPerRelay = OutboxLoaderState(liveCommunitiesFollowLists, cache, scope).flow

    val liveFollowPacksFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultFollowPacksFollowList)
    val liveFollowPacksFollowListsPerRelay = OutboxLoaderState(liveFollowPacksFollowLists, cache, scope).flow

    // App recommendations are read straight from LocalCache (no relay feed of its
    // own), so only the in-memory author/tag matcher is needed here, not a
    // per-relay outbox loader.
    val liveAppRecommendationsFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultAppRecommendationsFollowList)

    val liveChessFollowLists: StateFlow<IFeedTopNavFilter> = selectedTopNavFilterFlow(settings.defaultChessFollowList)
    val liveChessFollowListsPerRelay = OutboxLoaderState(liveChessFollowLists, cache, scope).flow

    override fun isWriteable(): Boolean = settings.isWriteable()

    suspend fun updateWarnReports(warnReports: Boolean): Boolean {
        if (settings.updateWarnReports(warnReports)) {
            sendNewAppSpecificData()
            return true
        }
        return false
    }

    suspend fun updateReportWarningThreshold(threshold: Int): Boolean {
        if (settings.updateReportWarningThreshold(threshold.coerceAtLeast(1))) {
            sendNewAppSpecificData()
            return true
        }
        return false
    }

    suspend fun updateAddClientTag(add: Boolean): Boolean {
        if (settings.updateAddClientTag(add)) {
            sendNewAppSpecificData()
            return true
        }
        return false
    }

    suspend fun updatePowDifficulty(difficulty: Int) {
        if (settings.updatePowDifficulty(difficulty)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun updatePowCategory(
        category: PoWCategory,
        enabled: Boolean,
    ) {
        if (settings.updatePowCategory(category, enabled)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun updateFilterSpam(filterSpam: Boolean): Boolean {
        if (settings.updateFilterSpam(filterSpam)) {
            if (!settings.syncedSettings.security.filterSpamFromStrangers.value) {
                hiddenUsers.resetTransientUsers()
            }

            sendNewAppSpecificData()
            return true
        }
        return false
    }

    suspend fun updateShowSensitiveContent(show: Boolean?) {
        if (settings.updateShowSensitiveContent(show)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun updateMaxHashtagLimit(limit: Int) {
        if (settings.updateMaxHashtagLimit(limit)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun updateHideRepliesFasterThan(seconds: Int) {
        if (settings.updateHideRepliesFasterThan(seconds)) {
            sendNewAppSpecificData()
        }
    }

    /**
     * Points the account's kind 10040 user-score entries (`30382:rank`, `30382:followers`) at
     * [providerKey] on [relay], replacing any previous provider and keeping every other entry.
     * The trust network then downloads that provider's cards.
     */
    suspend fun setTrustScoreProvider(
        providerKey: HexKey,
        relay: NormalizedRelayUrl,
        isPrivate: Boolean,
    ) {
        // The user is waiting for it: its first download may start on mobile data.
        trustNetwork.expectNewProvider()
        loadOwnTrustProviderListIfMissing()
        editList(trustProviderList) { trustProviderList.withScoreProvider(providerKey, relay, isPrivate) }
    }

    /**
     * Publishes the kind 10040 rows a provider set up for the user (see [TrustProviderRow]),
     * replacing the previous score provider. [rows] must include a `30382:rank` row.
     */
    suspend fun setTrustProviderRows(
        rows: List<TrustProviderRow>,
        isPrivate: Boolean,
    ) {
        trustNetwork.expectNewProvider()
        loadOwnTrustProviderListIfMissing()
        editList(trustProviderList) { trustProviderList.withProviderRows(rows, isPrivate) }
    }

    /**
     * Sends the events a trust provider computes the user's scores from (profile, follow list,
     * mute list, relay list) to [relays], and waits for the relays to answer so a sign-up that
     * follows starts from the current graph. Best effort: returns how many of the events at
     * least one relay accepted, and an event this device does not have is skipped.
     */
    suspend fun shareTrustGraph(relays: Set<NormalizedRelayUrl>): Int {
        if (relays.isEmpty()) return 0
        val events =
            listOfNotNull(
                userMetadata.getUserMetadataEvent(),
                kind3FollowList.getFollowListEvent(),
                muteList.getMuteList(),
                nip65RelayList.getNIP65RelayList(),
            )
        return coroutineScope {
            events.map { async { client.publishAndConfirm(it, relays) } }.awaitAll().count { it }
        }
    }

    /**
     * Adopts a trust provider's network [relay]: adds it to the trusted, search, indexer and
     * favorite relay lists (each only when missing, keeping what the list had) and moves every
     * feed set to Global onto it.
     */
    suspend fun adoptTrustProviderRelay(relay: NormalizedRelayUrl) {
        trustRelay(relay)
        searchRelayList.withRelay(relay)?.let { saveSearchRelayList(it) }
        indexerRelayList.withRelay(relay)?.let { saveIndexerRelayList(it) }
        if (relay !in favoriteRelayList.flowNoDefaults.value) followRelayFeed(relay)
        settings.moveGlobalFeedsTo(TopFilter.Relay(relay.url))
    }

    /**
     * Before a rewrite of the kind 10040: on a device that has not received the user's list yet
     * (a fresh login), building on nothing would publish a list with only the new rows and drop
     * every row other clients keep there (other providers, Trusted Lists).
     */
    private suspend fun loadOwnTrustProviderListIfMissing() {
        if (trustProviderList.getTrustProviderList() != null || settings.backupTrustProviderList != null) return
        newestTrustProviderList(signer.pubKey)?.let { cache.justConsumeMyOwnEvent(it) }
    }

    /**
     * The public kind 10040 rows of [pubkey]'s list, from the newest version found on their
     * outbox, the index relays and [hints]; null when no list was found. Copying them into the
     * user's own list ([setTrustProviderRows]) shows the network as [pubkey] sees it.
     */
    suspend fun fetchTrustProviderRowsOf(
        pubkey: HexKey,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): List<TrustProviderRow>? = newestTrustProviderList(pubkey, hints)?.publicRows()

    /** [pubkey]'s newest kind 10040 in the cache or on their outbox, the index relays and [hints]. */
    private suspend fun newestTrustProviderList(
        pubkey: HexKey,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): TrustProviderListEvent? {
        val cached = cache.getAddressableNoteIfExists(TrustProviderListEvent.createAddress(pubkey))?.event as? TrustProviderListEvent
        val relays = cache.getUserIfExists(pubkey)?.outboxRelays().orEmpty() + indexRelays() + hints
        val filter = Filter(kinds = listOf(TrustProviderListEvent.KIND), authors = listOf(pubkey), limit = 1)
        // fetchAll neither verifies nor stores: any relay asked could forge a newer list and pick
        // the provider the user is about to publish. Newest first, the first that verifies.
        val fetched =
            client
                .fetchAll(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = 8_000)
                .filter { it.kind == TrustProviderListEvent.KIND && it.pubKey == pubkey }
                .sortedByDescending { it.createdAt }
                .firstOrNull { it.verify() }
        return listOfNotNull(cached, fetched as? TrustProviderListEvent).maxByOrNull { it.createdAt }
    }

    /**
     * Keeps the house observer's kind 10040 ([DEFAULT_TRUST_OBSERVER]) in the cache while the user
     * has no list of their own, where [TrustProviderListState] reads it as theirs. The user's own
     * list is looked for first, so a device that has not received it yet does not show the house
     * view, and connect to its relays, until it does. Looked at again every few hours: the
     * services the house list names, and their keys, change.
     */
    private suspend fun followHouseTrustProviderList(): Nothing {
        while (true) {
            runCatchingCancellable {
                if (readOwnTrustProviderList() == OwnTrustList.ABSENT) {
                    newestTrustProviderList(trustProviderList.houseObserver, DefaultTrustObserverRelays)?.let { cache.justConsume(it, null, wasVerified = true) }
                }
            }.onFailure { Log.w("Account", "could not load the house Web of Trust list", it) }
            delay(HOUSE_TRUST_LIST_REFRESH_MS)
        }
    }

    private enum class OwnTrustList { PRESENT, ABSENT, UNKNOWN }

    /**
     * Whether the user has a kind 10040, reading it from their outbox and the index relays into
     * the cache when this device has none. [OwnTrustList.UNKNOWN] when no relay answered.
     */
    private suspend fun readOwnTrustProviderList(): OwnTrustList {
        if (trustProviderList.hasOwnList()) return OwnTrustList.PRESENT
        val fetch = fetchNewestOwn(TrustProviderListEvent.KIND, nip65RelayList.outboxFlow.value + indexRelays())
        val event = fetch.newest?.second
        if (event != null) {
            cache.justConsumeMyOwnEvent(event)
            return OwnTrustList.PRESENT
        }
        return if (fetch.anyRelayAnswered) OwnTrustList.ABSENT else OwnTrustList.UNKNOWN
    }

    /**
     * Removes the user-score provider from the kind 10040, which turns Web of Trust filtering off.
     * On the house view that means publishing an empty list, which only happens once a relay
     * confirms the user has none: over a list that did not arrive it would wipe every row.
     */
    suspend fun removeTrustScoreProvider() {
        if (readOwnTrustProviderList() == OwnTrustList.UNKNOWN) {
            Log.w("Account", "no relay answered for the kind 10040; not replacing a list that cannot be read")
            return
        }
        editList(trustProviderList) { trustProviderList.withoutScoreProvider() }
    }

    suspend fun updateMinTrustScore(score: Int) {
        if (settings.updateMinTrustScore(score)) {
            sendNewAppSpecificData()
        }
    }

    /** The reaction choices counterpart of [applyBottomBarItems] — same synchronous-apply, publish-after contract. */
    fun applyReactionTypes(reactionSet: List<String>): Boolean = settings.changeReactionTypes(reactionSet)

    suspend fun changeReactionRowItems(items: List<ReactionRowItem>) {
        if (settings.changeReactionRowItems(items)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun changeCaptionsEnabled(enabled: Boolean) {
        if (settings.changeCaptionsEnabled(enabled)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun changeVideoPlayerButtonItems(items: List<VideoPlayerButtonItem>) {
        if (settings.changeVideoPlayerButtonItems(items)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun changeAudioVisualizer(style: VisualizerStyle) {
        if (settings.changeAudioVisualizer(style)) {
            sendNewAppSpecificData()
        }
    }

    /**
     * Applies the new bottom-bar list to the reactive synced-settings flow and returns whether it
     * changed. Non-suspending and only touches in-memory state, so callers invoke it synchronously on
     * the UI thread — rapid edits then stay strictly ordered instead of racing on the multi-threaded
     * signer dispatcher (an out-of-order write would revert the newer edit, which the settings screen
     * re-seeds from this flow). Pair a `true` result with [sendNewAppSpecificData] to publish.
     */
    fun applyBottomBarItems(items: List<BottomBarEntry>): Boolean = settings.changeBottomBarItems(items)

    /** The drawer counterpart of [applyBottomBarItems] — same synchronous-apply, publish-after contract. */
    fun applyHiddenDrawerItems(items: Set<NavBarItem>): Boolean = settings.changeHiddenDrawerItems(items)

    suspend fun toggleChatroomPin(room: ChatroomKey) {
        settings.toggleChatroomPin(room)
        sendNewAppSpecificData()
    }

    /**
     * Local state first, then publish. The local write is what every suppression point
     * reads, so it must not wait on the signer — publishing is best-effort sync.
     */
    suspend fun toggleMutedPublicChat(channelId: String) {
        settings.toggleMutedPublicChat(channelId)
        sendNewAppSpecificData()
    }

    suspend fun updateZapAmounts(
        amountSet: List<Long>,
        selectedZapType: ZapReceiptEvent.ZapType,
        nip47Update: Nip47WalletConnect.Nip47URINorm?,
    ) {
        var changed = false

        if (settings.changeZapAmounts(amountSet)) changed = true
        if (settings.changeDefaultZapType(selectedZapType)) changed = true
        if (settings.changeZapPaymentRequest(nip47Update)) changed = true

        if (changed) {
            sendNewAppSpecificData()
        }
    }

    suspend fun toggleDontTranslateFrom(languageCode: String) {
        settings.toggleDontTranslateFrom(languageCode)
        sendNewAppSpecificData()
    }

    suspend fun addDontTranslateFrom(languageCode: String) {
        settings.addDontTranslateFrom(languageCode)
        sendNewAppSpecificData()
    }

    suspend fun removeDontTranslateFrom(languageCode: String) {
        settings.removeDontTranslateFrom(languageCode)
        sendNewAppSpecificData()
    }

    suspend fun updateTranslateTo(languageCode: String) {
        if (settings.updateTranslateTo(languageCode)) {
            sendNewAppSpecificData()
        }
    }

    suspend fun prefer(
        source: String,
        target: String,
        preference: String,
    ) {
        settings.prefer(source, target, preference)
        sendNewAppSpecificData()
    }

    suspend fun sendNewAppSpecificData() = sendMyPublicAndPrivateOutbox(appSpecific.saveNewAppSpecificData())

    /** Reverts the toggle when no relay accepted, so the setting never claims a missing backup. */
    suspend fun enableNwcBackup(): Boolean {
        settings.changeBackupNwcWallets(true)
        val published = nwcBackup.publishNow()
        if (!published) {
            settings.changeBackupNwcWallets(false)
        }
        return published
    }

    suspend fun disableNwcBackup() {
        settings.changeBackupNwcWallets(false)
    }

    suspend fun deleteNwcBackup(): NwcBackupState.DeleteOutcome {
        settings.changeBackupNwcWallets(false)
        return nwcBackup.deleteBackup()
    }

    // ---
    // NIP-13 proof-of-work publishing
    // ---

    /**
     * Difficulty to mine [kind] at per this account's NIP-13 settings, or null
     * when the kind publishes immediately: master difficulty off, category
     * disabled, or one of [PoWPolicy]'s hard-excluded kinds (auth, zap
     * requests, NWC/bunker RPC, drafts, lists…).
     */
    fun powDifficultyFor(kind: Int): Int? =
        PoWPolicy.shouldMine(
            kind = kind,
            difficulty = settings.syncedSettings.proofOfWork.difficulty.value,
            enabledCategories = settings.syncedSettings.proofOfWork.enabledCategories.value,
        )

    /**
     * [powDifficultyFor] with a per-post override from the composer chip:
     * null defers to the account settings, 0 disables mining for this post,
     * a positive value forces that difficulty (hard-excluded kinds still win).
     */
    fun powDifficultyFor(
        kind: Int,
        overrideDifficulty: Int?,
    ): Int? = PoWPolicy.difficultyFor(kind, overrideDifficulty) { powDifficultyFor(kind) }

    /**
     * Parallel workers a single nonce search should use — the mining queue's
     * per-job budget (half the device's cores). 1 when no queue is wired.
     * Callers that run [PoWMiner] inside a queued job must pass this so the
     * job stays inside the queue's CPU budget.
     */
    fun powMinerWorkers(): Int = powQueue()?.minerThreads ?: 1

    /**
     * Enqueues [work] into the fire-and-forget mining queue. Returns false when
     * no queue is wired (headless/test accounts): callers must then run their
     * direct, un-mined send path instead.
     */
    fun mineInBackground(
        kind: Int,
        difficulty: Int,
        work: suspend (isActive: () -> Boolean) -> Unit,
    ): Boolean {
        val queue = powQueue() ?: return false
        queue.enqueueWork(kind, difficulty, owner = signer.pubKey, work = work)
        return true
    }

    /**
     * Enqueues [template] to be mined at [difficulty] and then handed to
     * [onMined], which should run the exact sign+send path the caller would
     * have used without PoW. Returns false when no queue is wired.
     *
     * When [replay] is given the job is checkpointed to disk so it survives
     * process death: on the next login the restorer re-mines the persisted
     * template and finishes it with the (headless) replay path instead of
     * [onMined]. Pass null for content that must not touch disk.
     *
     * The template is normalized to the final tag shape the signer will submit
     * (client tag included) before mining — a tag appended after mining would
     * invalidate the nonce.
     */
    fun <T : Event> mineTemplateInBackground(
        template: EventTemplate<T>,
        difficulty: Int,
        replay: PoWReplay? = null,
        onMined: suspend (EventTemplate<T>) -> Unit,
    ): Boolean {
        val queue = powQueue() ?: return false
        val finalTemplate = withFinalSignerTags(template)
        val record = replay?.toRecord(RandomInstance.randomChars(16), signer.pubKey, finalTemplate, difficulty)
        queue.enqueue(
            template = finalTemplate,
            pubKey = signer.pubKey,
            difficulty = difficulty,
            persistAs = record,
            // NIP-13 recommends refreshing created_at while mining; scheduled
            // posts keep their intentional future timestamp.
            refreshCreatedAt = replay !is PoWReplay.Schedule,
            onMined = onMined,
        )
        return true
    }

    /**
     * The one-liner for template send paths: when [template]'s kind should be
     * mined (per settings and the optional composer [overrideDifficulty]),
     * enqueue it and run [send] with the mined template once the nonce is
     * found; otherwise run [send] with [template] right now.
     */
    suspend fun <T : Event> sendMined(
        template: EventTemplate<T>,
        replay: PoWReplay?,
        overrideDifficulty: Int? = null,
        send: suspend (EventTemplate<T>) -> Unit,
    ) {
        // Before it is mined, which writes it to disk and fails too late for the composer.
        signer.refuseSecretKey(template)
        val difficulty = powDifficultyFor(template.kind, overrideDifficulty)
        if (difficulty == null || !mineTemplateInBackground(template, difficulty, replay, send)) {
            send(template)
        }
    }

    /**
     * Queues wrap mining for pre-signed [seals] (see NIP17Factory.createSeals):
     * each seal gets its ephemeral-key envelope mined at [difficulty] on the
     * worker pool, then the wraps broadcast. Checkpointed under
     * [PersistedPoWJob.REPLAY_WRAPS] (the seals are already-signed ciphertext,
     * safe to persist) unless an [existingRecord] from the restorer is passed.
     * Returns false when no queue is wired.
     */
    fun mineWrapsInBackground(
        seals: List<NIP17Factory.AddressedSeal>,
        expirationDelta: Long?,
        difficulty: Int,
        existingRecord: PersistedPoWJob? = null,
        // The inner rumor's id (the note the chat feed displays), so the mined
        // wraps still register with the delivery-ticks tracker at publish time.
        // Null for restart-restored jobs, whose rumor id wasn't persisted.
        displayedNoteId: HexKey? = null,
        // Runs once the mined wraps are handed to the relays (e.g. to drop the
        // composer's draft). Not persisted: a restart-restored job skips it.
        onPublished: suspend () -> Unit = {},
    ): Boolean {
        val queue = powQueue() ?: return false
        if (seals.isEmpty()) return true

        // Kept by the queued job until it publishes: mining can take minutes, and the wraps are
        // routed by the recipients' relay lists only after it.
        val recipients = cache.load(seals.mapTo(mutableSetOf()) { it.recipient })

        val record =
            existingRecord
                ?: PersistedPoWJob(
                    id = RandomInstance.randomChars(16),
                    accountPubkey = signer.pubKey,
                    kind = GiftWrapEvent.KIND,
                    difficulty = difficulty,
                    templateJson = "",
                    replayType = PersistedPoWJob.REPLAY_WRAPS,
                    extraEventsJson = seals.map { it.seal.toJson() },
                    recipientPubkeys = seals.map { it.recipient },
                    wrapExpirationDelta = expirationDelta,
                    createdAtSec = TimeUtils.now(),
                )

        queue.enqueueStaged(
            kind = GiftWrapEvent.KIND,
            difficulty = difficulty,
            persistAs = record,
            mine = { isActive ->
                // the wrap's ephemeral key is generated inside the wrap build;
                // the conversion hook hands its pubkey back so the nonce can
                // commit to it. Single-threaded on purpose: the conversion is
                // a non-suspend hook deep inside the synchronous NIP-59 wrap
                // build, so it can't race PoWMiner.mine workers.
                val mineWrap: GiftWrapTemplateConversion = { template, ephemeralPubKey ->
                    PoWMiner.run(template, ephemeralPubKey, difficulty, isActive)
                }
                seals.map { NIP17Factory().wrapSeal(it, expirationDelta, templateConversion = mineWrap) }
            },
            publish = { wraps ->
                cache.holding(recipients) { broadcastPrivately(wraps, displayedNoteId, onPublished) }
                onPublished()
            },
        )
        return true
    }

    /** Joins [predecessor]'s room to the [successor] a ReInit moved it to ([MarmotGroupList.linkSuccessor]). */
    private suspend fun followMarmotSuccessor(
        manager: MarmotManager,
        predecessor: HexKey,
        successor: HexKey,
    ) {
        if (marmotGroupList.successorOf(predecessor) == successor) return
        manager.syncMetadataTo(successor, marmotGroupList.getOrCreateGroup(successor))
        // Pin, mute and archive first: once linked, the successor stands for the chat in every list.
        if (!marmotGroupList.isHidden(predecessor) && !marmotGroupList.isHidden(successor)) {
            runCatchingCancellable { marmot.carryMarmotChatSettings(predecessor, successor) }
                .onFailure { Log.w("Account", "the chat settings of ${predecessor.take(8)}… did not carry to its successor", it) }
        }
        if (!marmotGroupList.linkSuccessor(predecessor, successor)) return
        // What was read in the old group is read in the new one.
        val read = loadLastRead(marmotGroupLastReadRoute(predecessor))
        if (read > loadLastRead(marmotGroupLastReadRoute(successor))) markAsRead(marmotGroupLastReadRoute(successor), read)
        Log.d("Account") { "Marmot chat ${predecessor.take(8)}… continues in ${successor.take(8)}…" }
    }

    private fun <T : Event> withFinalSignerTags(template: EventTemplate<T>): EventTemplate<T> {
        val finalTags = signer.finalTags(template.tags)
        if (finalTags === template.tags) return template

        return EventTemplate(template.createdAt, template.kind, finalTags, template.content)
    }

    /**
     * Restores Marmot at start: groups, chat settings, device groups, the stored messages, and,
     * when it publishes on its own ([marmotPublishesOnItsOwn]), its KeyPackage, timers and loops.
     */
    private suspend fun restoreMarmot(marmotManager: MarmotManager) {
        marmotChatSettings.load()
        marmotManager.restoreAll()

        // A chat a ReInit moved to a successor stays one conversation: whichever path adopted the
        // successor (this device's upgrade, a Welcome, one that waited for its commit), its room
        // takes the predecessor's place and messages.
        runCatchingCancellable { marmotManager.reInit.restore() }.onFailure { Log.w("Account", "Marmot group upgrades failed to restore", it) }
        scope.launch(Dispatchers.IO) {
            marmotManager.reInit.lineageState.collect { lineage ->
                lineage.forEach { (predecessor, successor) -> followMarmotSuccessor(marmotManager, predecessor, successor) }
            }
        }
        // As an admin, this device upgrades its classical chats to the post-quantum suite when
        // every member can follow (MDK's auto-upgrade tiers), and delivers the successor Welcomes.
        if (marmotPublishesOnItsOwn) {
            scope.launch(Dispatchers.IO) {
                while (isActive) {
                    delay(MARMOT_DEVICE_GROUP_TICK_MS)
                    runCatchingCancellable { marmot.advanceGroupUpgrades() }.onFailure { Log.w("Account", "Marmot group upgrades failed to advance", it) }
                }
            }
        }

        // Device groups (behind their switch): load trust, announce this device, run the timers.
        marmotDevices?.let { devices ->
            runCatchingCancellable { devices.start(announce = marmotPublishesOnItsOwn) }.onFailure { Log.w("Account", "Marmot device groups failed to start", it) }
            if (marmotPublishesOnItsOwn) {
                // Each time this device comes to trust a device group (at start, or once a link
                // joins), its own pins, mutes and archives go to the siblings that hold none.
                scope.launch(Dispatchers.IO) {
                    devices.state
                        .map { it.linked }
                        .distinctUntilChanged()
                        .filter { it }
                        .collect { runCatchingCancellable { marmot.seedMarmotSmallState() }.onFailure { e -> Log.w("Account", "seeding the Marmot small state failed", e) } }
                }
                // A relay that dropped must answer the device group's subscription again before this
                // device counts as caught up with it (the inactivity clocks).
                scope.launch(Dispatchers.IO) { client.connectedRelaysFlow().collect { devices.onRelaysConnected(it) } }
                // A link this device approved is followed every few seconds until the new device
                // decides it: its Add retried, its Welcome published again (MDK, every 5 s).
                scope.launch(Dispatchers.IO) {
                    while (isActive) {
                        delay(MARMOT_LINK_FOLLOW_MS)
                        if (devices.state.value.prompts
                                .any { it.state == DeviceLinkPrompt.State.Linking }
                        ) {
                            runCatchingCancellable { devices.followLinks() }.onFailure { Log.w("Account", "following a Marmot device link failed", it) }
                        }
                    }
                }
                scope.launch(Dispatchers.IO) {
                    while (isActive) {
                        // Sooner when the first sign-in check (5-45 s after start) or a paced chat Add is due.
                        delay(devices.nextTickDelayMs(MARMOT_DEVICE_GROUP_TICK_MS))
                        // One failed tick (a store read, the trust record) must not stop the timers.
                        runCatchingCancellable { devices.tick() }.onFailure { Log.w("Account", "Marmot device-group tick failed", it) }
                    }
                }
            }
        }

        // The ratchet tree blobs this device uploaded: stored again where a host lost them,
        // and deleted with their own keys once their 30 days are over.
        if (marmotPublishesOnItsOwn && marmotManager.ratchetTreeBlobLedger != null) {
            scope.launch(Dispatchers.IO) {
                while (isActive) {
                    runCatchingCancellable { marmotManager.maintainRatchetTreeBlobs() }
                        .onFailure { Log.w("Account", "Marmot tree blob maintenance failed", it) }
                    delay(MARMOT_TREE_BLOB_MAINTENANCE_MS)
                }
            }
        }

        // Ensure the local user has a KeyPackage published to relays
        // so other users can invite them to groups. Without this,
        // freshly installed accounts (and accounts that never opened
        // the Marmot Group screen) would never have an active
        // KeyPackage on the relays, and any inviter trying to add
        // them would fail with "No KeyPackage found".
        //
        // The KeyPackage bundle (private keys included) is persisted
        // by KeyPackageRotationManager via marmotKeyPackageStore, so
        // restoreAll() above has already restored any previously
        // generated bundles. Only generate-and-publish if no active
        // bundle exists in memory after restore. Launched, not awaited: it
        // waits on relay confirmations, and the group history below must
        // not wait on the network.
        //
        // Without a KeyPackage store (iOS until its stores persist) the private keys would
        // be gone at the next launch, leaving a KeyPackage whose invites nobody can open, and
        // each launch would publish another. Such an account advertises none.
        if (!marmotPublishesOnItsOwn) {
            Log.d("Account") { "Marmot publishes on command only: no KeyPackage of its own" }
        } else if (marmotKeyPackageStore != null) {
            scope.launch(Dispatchers.IO) { marmot.ensureMarmotKeyPackagePublished() }

            // Each KeyPackage is refreshed 6 to 7 days after it was made (`foundation/key-packages.md`,
            // "Refreshing a slot"): the upkeep runs again each time the next one falls due.
            scope.launch(Dispatchers.IO) { marmot.runMarmotKeyPackageRefresher() }

            // A first login publishes before the account's relay lists have loaded; once they
            // do (and whenever they change), the KeyPackages follow them to the chosen relays.
            scope.launch(Dispatchers.IO) { marmot.runMarmotKeyPackageRelayWatcher() }
        } else {
            Log.i("Account") { "No KeyPackage store: not publishing Marmot KeyPackages" }
        }

        // The device group follows the account's relay list the same way.
        if (marmotPublishesOnItsOwn && marmotDevices != null) scope.launch(Dispatchers.IO) { marmot.runMarmotDeviceGroupRelayWatcher() }

        // Refresh our leaf in groups where it predates support for a
        // component, after the randomized delay the spec asks for.
        if (marmotPublishesOnItsOwn) scope.launch(Dispatchers.IO) { marmot.runMarmotLeafRefreshLoop() }

        // Imported device-group history is read, even when the app died before showing it:
        // its chats' last-read times move past it before any of it is indexed.
        marmotImportedHistoryReads.load().forEach { (groupId, upTo) -> marmot.markMarmotChatReadUpTo(groupId, upTo) }

        // Sync MIP-01 metadata from restored groups to chatrooms and
        // re-hydrate decrypted messages from persistent storage.
        // Note: Marmot MLS application messages cannot be re-decrypted
        // after the ratchet advances, so persisted plaintext is the
        // only way to restore group history across restarts.
        marmotManager.activeGroupIds().forEach { groupId ->
            if (marmotDevices?.isDeviceGroup(groupId) == true) {
                // Still subscribed (its kind 445s run the device group), never a chatroom.
                marmotGroupList.notifyGroupChanged(groupId)
                return@forEach
            }
            val chatroom = marmotGroupList.getOrCreateGroup(groupId)
            marmotManager.syncMetadataTo(groupId, chatroom)
            // Force the kind:445 EOSE manager to re-poll its filter
            // set so the restored group's per-`h`-tag subscription
            // is actually sent to relays. Without this, restored
            // groups would never receive new messages until the user
            // explicitly created/joined another group.
            marmotGroupList.notifyGroupChanged(groupId)

            val storedMessages = marmotManager.loadStoredMessages(groupId)
            if (storedMessages.isNotEmpty()) {
                Log.d("Account") {
                    "Restoring ${storedMessages.size} Marmot message(s) for group $groupId"
                }
                storedMessages.forEach { json ->
                    try {
                        val innerEvent =
                            com.vitorpamplona.quartz.nip01Core.core.Event
                                .fromJson(json)
                        // wasVerified=true: MIP-03 inner events are
                        // unsigned rumors (empty sig), authenticated
                        // via the MLS credential-identity check in
                        // GroupEventHandler when first decrypted.
                        // Running Nostr sig verify here (justVerify
                        // via wasVerified=false) would silently drop
                        // kind:7 reactions / kind:5 deletions since
                        // they never carry a Schnorr signature.
                        // Same indexing as live decryption, so a restored
                        // kind:1009 edit is re-linked to its message too.
                        val innerNote = marmot.indexMarmotGroupInnerEvent(groupId, innerEvent).note
                        marmotGroupList.addMessage(groupId, innerNote)
                        marmot.applyMarmotModeration(groupId, innerEvent)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w(
                            "Account",
                            "Failed to restore persisted Marmot message for $groupId",
                            e,
                        )
                    }
                }
            }
        }
    }

    /**
     * A signer that mines [kindsToMine] at [difficulty] right before signing.
     * When the account signer stamps a client tag, the miner is layered inside
     * it so mining runs over the final tag set.
     */
    private fun miningSigner(
        difficulty: Int,
        kindsToMine: Set<Int>,
        isActive: () -> Boolean,
    ): NostrSigner {
        val currentSigner = signer
        val workers = powMinerWorkers()
        return if (currentSigner is NostrSignerWithClientTag) {
            NostrSignerWithClientTag(
                inner = PoWNostrSigner(currentSigner.inner, difficulty, kindsToMine, isActive, workers, TimeUtils::now),
                clientTag = currentSigner.clientTag,
                disabled = currentSigner.disabled,
            )
        } else {
            PoWNostrSigner(currentSigner, difficulty, kindsToMine, isActive, workers, TimeUtils::now)
        }
    }

    /**
     * True, after logging it, when [note] belongs to a [MessageRoom]. Everything about a room's
     * messages is the room's to send: the public paths here would name the message in a signed
     * event on relays. Refusing makes an action that forgot to ask the room fail instead of leak.
     */
    private fun refusesRoomNote(
        note: Note,
        action: String,
    ): Boolean {
        if (!note.isInRoom()) return false
        Log.e("Account") { "Refused to $action ${note.idHex} on a public path: it belongs to a room" }
        return true
    }

    /**
     * True, after logging it, when [note] must not be named by a public event: a room's message
     * ([refusesRoomNote]) or a private note, a rumor or a note only rumors cite
     * ([Note.isKnownOnlyPrivately]). Every public action about a note asks this first, so one
     * whose button a new screen forgot to hide fails instead of leaking.
     */
    fun refusesPrivateNote(
        note: Note,
        action: String,
    ): Boolean {
        if (refusesRoomNote(note, action)) return true
        if (!note.isKnownOnlyPrivately()) return false
        Log.e("Account") { "Refused to $action ${note.idHex} on a public path: it is a private note" }
        return true
    }

    suspend fun reactTo(
        note: Note,
        reaction: String,
    ) {
        if (refusesRoomNote(note, "react to")) return

        // Reactions to NIP-17 groups and unsealed rumors are gift-wrapped: the
        // inner kind-7 only ever travels as ciphertext, so mining it is pure
        // waste — those targets skip the queue and sign with the plain signer.
        val isPrivateTarget = note.event is NIP17Group || note.isPrivateRumor()

        val powDifficulty = if (isPrivateTarget) null else powDifficultyFor(ReactionEvent.KIND)
        if (powDifficulty != null) {
            val queue = powQueue()
            if (queue != null) {
                // toggle semantics while mining: a second tap on the same
                // reaction un-likes by cancelling the pending job instead of
                // publishing a duplicate (the mined event doesn't exist yet,
                // so hasReacted can't dedupe).
                val dedupeKey = "reaction:${note.idHex}:$reaction"
                if (queue.cancelByKey(dedupeKey)) return

                queue.enqueueWork(ReactionEvent.KIND, powDifficulty, dedupeKey, owner = signer.pubKey) { isActive ->
                    ReactionAction.reactTo(
                        note = note,
                        reaction = reaction,
                        by = userProfile(),
                        signer = miningSigner(powDifficulty, setOf(ReactionEvent.KIND), isActive),
                        onPublic = ::sendAutomatic,
                        onPrivate = ::broadcastPrivately,
                    )
                }
                return
            }
        }

        ReactionAction.reactTo(
            note = note,
            reaction = reaction,
            by = userProfile(),
            signer = signer,
            onPublic = ::sendAutomatic,
            onPrivate = ::broadcastPrivately,
        )
    }

    /**
     * Creates a reaction event without sending it.
     * Returns the event and target relays for tracked broadcasting.
     * Returns null if note has already been reacted to or note has no event.
     */
    suspend fun createReactionEvent(
        note: Note,
        reaction: String,
    ): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!signer.isWriteable()) return null
        if (note.hasReacted(userProfile(), reaction)) return null

        val eventHint = note.toEventHint<Event>() ?: return null

        // For NIP-17 private groups, we don't support tracked mode (too complex).
        // Unsealed rumors (empty sig) must never get a public reaction —
        // the e-tag would leak the private rumor id to public relays.
        if (eventHint.event is NIP17Group || eventHint.event.sig.isEmpty()) return null

        val event = ReactionAction.reactTo(eventHint, reaction, signer)
        val relays = computeRelayListToBroadcast(event)
        broadcaster.refuseIfUnroutableGroupEvent(relays, event, listOf(note))

        return event to relays
    }

    /**
     * Consumes a reaction event into local cache.
     * Called when tracked broadcasting succeeds.
     */
    fun consumeReactionEvent(event: Event) {
        cache.justConsumeMyOwnEvent(event)
    }

    /**
     * NIP-32: tags [note] with [hashtag] by publishing a kind 1985 label event using the
     * `#t` tag-association namespace. Fire-and-forget; signs and broadcasts immediately.
     */
    suspend fun labelHashtag(
        note: Note,
        hashtag: String,
    ) {
        if (refusesPrivateNote(note, "label")) return
        createLabelHashtagEvent(note, hashtag)?.let { (event, relays) ->
            cache.justConsumeMyOwnEvent(event)
            client.publish(event, relays)
        }
    }

    /**
     * Builds and signs a NIP-32 hashtag label event for [note] without sending it.
     * Returns the signed event and target relays for tracked broadcasting, or null if
     * the account can't write or the note has no underlying event.
     */
    suspend fun createLabelHashtagEvent(
        note: Note,
        hashtag: String,
    ): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!signer.isWriteable()) return null

        val eventHint = note.toEventHint<Event>() ?: return null

        val template = ReportTemplates.hashtagLabel(eventHint, hashtag) ?: return null

        val event = signer.sign(template)
        val relays = computeRelayListToBroadcast(event)

        return event to relays
    }

    /**
     * Consumes a label event into local cache. Called when tracked broadcasting succeeds.
     */
    fun consumeLabelEvent(event: Event) {
        cache.justConsumeMyOwnEvent(event)
    }

    suspend fun report(
        note: Note,
        type: ReportType,
        content: String = "",
    ) {
        if (refusesRoomNote(note, "report")) return
        if (note.isPrivateRumor()) {
            // A kind-1984 e-tagging the rumor would leak the private id onto
            // public relays. Report the author instead (p-tag only).
            note.author?.let { report(it, type, content) }
            return
        }

        // Here and not only at signing: a mined report is signed in the background.
        signer.refuseSecretKey(content)
        val powDifficulty = powDifficultyFor(ReportEvent.KIND)
        if (powDifficulty != null &&
            mineInBackground(ReportEvent.KIND, powDifficulty) { isActive ->
                sendMyPublicAndPrivateOutbox(
                    ReportAction.report(note, type, content, userProfile(), miningSigner(powDifficulty, setOf(ReportEvent.KIND), isActive)),
                )
            }
        ) {
            return
        }

        sendMyPublicAndPrivateOutbox(ReportAction.report(note, type, content, userProfile(), signer))
    }

    suspend fun report(
        user: User,
        type: ReportType,
        content: String = "",
    ) {
        // Here and not only at signing: a mined report is signed in the background.
        signer.refuseSecretKey(content)
        val powDifficulty = powDifficultyFor(ReportEvent.KIND)
        if (powDifficulty != null &&
            mineInBackground(ReportEvent.KIND, powDifficulty) { isActive ->
                sendMyPublicAndPrivateOutbox(
                    ReportAction.report(user, type, content, userProfile(), miningSigner(powDifficulty, setOf(ReportEvent.KIND), isActive)),
                )
            }
        ) {
            return
        }

        sendMyPublicAndPrivateOutbox(ReportAction.report(user, type, content, userProfile(), signer))
    }

    suspend fun delete(note: Note) = delete(listOf(note))

    /** Deletes the user's own [notes]. False when it signed nothing for them. */
    suspend fun delete(notes: List<Note>): Boolean {
        if (!isWriteable()) return false

        val (myRumors, myNotes) =
            notes
                .filterNot { refusesRoomNote(it, "delete") }
                .filter { it.author == userProfile() && it.event != null }
                .partition { it.isPrivateRumor() }

        // Private rumors (NIP-17 DMs, private reactions) are retracted inside their own
        // conversation for the same reason, whichever caller asked for a plain delete.
        var signed = false
        myRumors.forEach { if (deletePrivately(listOf(it), it)) signed = true }

        if (myNotes.isNotEmpty()) {
            // One kind:5 per batch (200 targets at most, to stay under the 65KB event limit, and
            // one per NIP-29 group, whose deletion carries its h and goes only to its host).
            // Relays before the consume: it removes the deleted notes, and with them the relays they
            // were seen on. And before any signing: a group whose host is unknown refuses the whole
            // delete instead of removing the notes here while telling no relay.
            val routed =
                DeletionActions
                    .batches(myNotes) { it.event!! }
                    .map { chunkedList -> chunkedList to broadcaster.planner.computeDeletionRelays(chunkedList) }
            routed.forEach { (chunkedList, relays) -> broadcaster.refuseIfUnroutableGroupEvent(relays, null, chunkedList) }
            routed.forEach { (chunkedList, relays) ->
                val template = DeletionActions.template(chunkedList.mapNotNull { it.event })
                val deletionEvent = signer.sign(template)
                // Then the cache, so they leave the screen without waiting on the publish.
                cache.justConsumeMyOwnEvent(deletionEvent)
                client.publish(deletionEvent, relays)
            }
            signed = true
        }
        return signed
    }

    /**
     * Retracts rumor-only events (private reactions/replies) with a
     * gift-wrapped NIP-09 deletion delivered to the same participants as
     * the [target] rumor they referenced. A public deletion would e-tag
     * the private rumor ids onto public relays.
     */
    suspend fun deletePrivately(
        notes: List<Note>,
        target: Note,
    ): Boolean {
        if (!isWriteable()) return false
        val targetEvent = target.event ?: return false
        // A room's deletion goes to the room, not to the target's author as a DM.
        if (refusesRoomNote(target, "delete privately around")) return false

        val myRumors = notes.filter { it.author == userProfile() }.mapNotNull { it.event }
        if (myRumors.isEmpty()) return false

        broadcastPrivately(privateDeletion(myRumors, targetEvent, signer))
        return true
    }

    /**
     * Deletes received private messages from the relays that hold them, with a kind 5 of the gift
     * wraps that delivered [notes]: a wrap belongs to its recipient (NIP-59), so this account may
     * delete the ones addressed to it, whoever sent them. The kind 5 names only the wrap ids, never
     * the messages inside, and goes to the DM inbox relays and those the wraps were seen on. NIP-04
     * messages and wraps that never decrypted have no wrap here to name, and stay.
     *
     * Returns how many wraps it asked to delete.
     */
    suspend fun deleteReceivedPrivateMessages(notes: Collection<Note>): Int {
        if (!isWriteable()) return 0
        val wraps =
            notes
                .mapNotNull { note -> note.rumorHost?.takeIf { it.kind == GiftWrapEvent.KIND && it.owner == signer.pubKey } }
                .distinctBy { it.id }
        if (wraps.isEmpty()) return 0

        // Before the consume, which removes the wrap notes and the relays they were seen on.
        val relays = dmRelays.flow.value + wraps.flatMap { cache.getNoteIfExists(it.id)?.relays.orEmpty() }
        wraps.chunked(DeletionActions.MAX_TARGETS_PER_EVENT).forEach { chunk ->
            val deletion = signer.sign(DeletionRequestEvent.buildForReceivedGiftWraps(chunk.map { it.id }))
            cache.justConsumeMyOwnEvent(deletion)
            client.publish(deletion, relays)
        }
        return wraps.size
    }

    /**
     * The private rooms this account may delete wholesale: in New Requests ([isKnownChatroom] is
     * false) while a complete trust network decides who is outside it. Empty with no network, so a
     * missing or half-loaded network never sweeps a friend's messages away.
     */
    fun deletableStrangerChatrooms(): List<ChatroomKey> {
        if (!currentTrustVerdicts().isActive) return emptyList()
        val follows = followingKeySet()
        val keys = ArrayList<ChatroomKey>()
        chatroomList.rooms.forEach { key, room ->
            if (room.messages.isNotEmpty() && !isKnownChatroom(key, room, follows)) keys.add(key)
        }
        return keys
    }

    /** Deletes the received messages of [key], when it is one of [deletableStrangerChatrooms]. */
    suspend fun deleteStrangerChatroom(key: ChatroomKey): Int {
        if (key !in deletableStrangerChatrooms()) return 0
        return deleteReceivedPrivateMessages(
            chatroomList.rooms
                .get(key)
                ?.messages
                .orEmpty(),
        )
    }

    /** Deletes the received messages of every room in [deletableStrangerChatrooms]. */
    suspend fun deleteAllStrangerChatrooms(): Int {
        val notes =
            deletableStrangerChatrooms().flatMap {
                chatroomList.rooms
                    .get(it)
                    ?.messages
                    .orEmpty()
            }
        return deleteReceivedPrivateMessages(notes)
    }

    suspend fun delete(
        event: Event,
        additionalRelays: Set<NormalizedRelayUrl>,
    ) {
        if (!isWriteable()) return
        if (event.pubKey != signer.pubKey) return

        val deletionEvent = signer.sign(DeletionRequestEvent.build(listOf(event)))
        cache.justConsumeMyOwnEvent(deletionEvent)
        client.publish(deletionEvent, outboxRelays.flow.value + additionalRelays)
    }

    suspend fun createHTTPAuthorization(
        url: String,
        method: String,
        body: ByteArray? = null,
    ): HTTPAuthorizationEvent = Nip98Auth.sign(signer, url, method, body)

    suspend fun createBlossomUploadAuth(
        hash: HexKey,
        size: Long,
        alt: String,
        servers: List<String> = emptyList(),
    ) = blossomServers.createBlossomUploadAuth(hash, size, alt, servers)

    suspend fun createBlossomMediaAuth(
        hash: HexKey,
        size: Long,
        alt: String,
        servers: List<String> = emptyList(),
    ) = blossomServers.createBlossomMediaAuth(hash, size, alt, servers)

    suspend fun createBlossomDeleteAuth(
        hash: HexKey,
        alt: String,
        servers: List<String> = emptyList(),
    ) = blossomServers.createBlossomDeleteAuth(hash, alt, servers)

    suspend fun createBlossomListAuth(
        alt: String,
        servers: List<String> = emptyList(),
    ) = blossomServers.createBlossomListAuth(alt, servers)

    suspend fun boost(note: Note) {
        val powDifficulty = powDifficultyFor(RepostEvent.KIND)
        if (powDifficulty != null &&
            mineInBackground(RepostEvent.KIND, powDifficulty) { isActive ->
                repostNow(note, miningSigner(powDifficulty, setOf(RepostEvent.KIND, GenericRepostEvent.KIND), isActive))
            }
        ) {
            return
        }

        repostNow(note, signer)
    }

    private suspend fun repostNow(
        note: Note,
        repostSigner: NostrSigner,
    ) {
        RepostAction.repost(note, repostSigner)?.let { event ->
            val relays = computeMyReactionToNote(note, event)
            broadcaster.refuseIfUnroutableGroupEvent(relays, event, listOf(note))
            cache.justConsumeMyOwnEvent(event)
            client.publish(event, relays)
        }
    }

    /**
     * Creates a boost event without sending it.
     * Returns the event and target relays for tracked broadcasting.
     */
    suspend fun createBoostEvent(note: Note): Pair<Event, Set<NormalizedRelayUrl>>? =
        RepostAction.repost(note, signer)?.let { event ->
            val relays = computeMyReactionToNote(note, event)
            broadcaster.refuseIfUnroutableGroupEvent(relays, event, listOf(note))
            event to relays
        }

    /**
     * Sends a boost event and updates the local cache.
     * Used after tracked broadcasting completes.
     */
    fun sendBoostEvent(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
    ) {
        cache.justConsumeMyOwnEvent(event)
        client.publish(event, relays)
    }

    /**
     * Updates the local cache with a boost event.
     * Called when tracked broadcasting succeeds.
     */
    fun consumeBoostEvent(event: Event) {
        cache.justConsumeMyOwnEvent(event)
    }

    fun computeMyReactionToNote(
        note: Note,
        reaction: Event,
    ): Set<NormalizedRelayUrl> = broadcaster.planner.computeMyReactionToNote(note, reaction)

    // ------------------------------------------------------------------
    // Broadcast / relay-routing delegates (logic lives in EventBroadcaster).
    // ------------------------------------------------------------------

    fun computeRelayListToBroadcast(event: Event): Set<NormalizedRelayUrl> = broadcaster.computeRelayListToBroadcast(event)

    fun computeRelayListToBroadcast(note: Note): Set<NormalizedRelayUrl> = broadcaster.computeRelayListToBroadcast(note)

    suspend fun broadcast(note: Note) = broadcaster.broadcast(note)

    suspend fun broadcastTarget(note: Note) = broadcaster.broadcastTarget(note)

    fun sendAutomatic(events: List<Event>) = broadcaster.sendAutomatic(events)

    fun sendAutomatic(event: Event?) = broadcaster.sendAutomatic(event)

    fun sendMyPublicAndPrivateOutbox(event: Event?) = broadcaster.sendMyPublicAndPrivateOutbox(event)

    fun sendMyPublicAndPrivateOutbox(events: List<Event>) = broadcaster.sendMyPublicAndPrivateOutbox(events)

    /** See [ListEditLocks]: one edit at a time per list, and never two in the same second. */
    private val listEdits = ListEditLocks()

    /**
     * Builds the next version of the list kept by [list] with [build] and sends it, under that
     * list's lock: an edit started while another is with the signer builds on its result.
     */
    private suspend fun editList(
        list: Any,
        build: suspend () -> Event?,
    ) {
        listEdits.edit(list, build, ::cachedVersionCreatedAt, ::restamp) { sendMyPublicAndPrivateOutbox(it) }
    }

    /**
     * [event] signed again at [createdAt], for [ListEditLocks]: same kind, tags and content, so an
     * encrypted private part stays as it is. The client tag is already among the tags.
     */
    private suspend fun <T : Event> restamp(
        event: T,
        createdAt: Long,
    ): T = signer.sign(EventTemplate<T>(createdAt, event.kind, event.tags, event.content)).also { carryPrivateTags(event, it) }

    /** A list signed again keeps its ciphertext: the plaintext held for [earlier] holds for [restamped]. */
    private fun carryPrivateTags(
        earlier: Event,
        restamped: Event,
    ) {
        when {
            earlier is MuteListEvent && restamped is MuteListEvent -> muteListDecryptionCache.cachedPrivateLists.carryPrivateTags(earlier, restamped)
            earlier is FollowSetEvent && restamped is FollowSetEvent -> followSetDecryptionCache.cachedPrivateLists.carryPrivateTags(earlier, restamped)
            earlier is EphemeralChatListEvent && restamped is EphemeralChatListEvent -> ephemeralChatListDecryptionCache.cachedPrivateLists.carryPrivateTags(earlier, restamped)
            earlier is BookmarkListEvent && restamped is BookmarkListEvent -> bookmarkState.privateLists.carryPrivateTags(earlier, restamped)
        }
    }

    /** `created_at` of the version of [event]'s list in the cache, which [event] is to replace. */
    private fun cachedVersionCreatedAt(event: Event): Long? = (event as? AddressableEvent)?.let { cache.getAddressableNoteIfExists(it.address())?.event?.createdAt }

    /**
     * Builds the next version of [list] for a tracked broadcast, which publishes it itself. It goes
     * into the cache under the lock, so the next edit builds on it; consuming it again is a no-op.
     * Also how a one-shot front end edits a list: it publishes the version this returns.
     */
    suspend fun <T : Event> editListTracked(
        list: Any,
        build: suspend () -> T?,
    ): T? = listEdits.edit(list, build, ::cachedVersionCreatedAt, ::restamp) { cache.justConsumeMyOwnEvent(it) }

    fun sendLiterallyEverywhere(event: Event) = broadcaster.sendLiterallyEverywhere(event)

    fun pushToShareRelay(note: Note) = broadcaster.pushToShareRelay(note)

    fun pushToShareRelay(user: User) = broadcaster.pushToShareRelay(user)

    /**
     * Resolves a [ReplaceableBackupConflict] in favor of this device: re-signs the saved
     * version (same kind, tags and content, so NIP-44 private items stay readable, minus the
     * old client, proof-of-work and past expiration tags; see [BackupRestore.tagsToResign])
     * with a timestamp newer than the current one, and publishes it so it replaces that version.
     *
     * Does nothing if the conflict is stale (already resolved, replaced by a newer one, or
     * dropped because the event was deleted), which also makes a double tap harmless.
     */
    suspend fun restoreBackupOver(conflict: ReplaceableBackupConflict) {
        val token = settings.backupGuard.startRestoring(conflict) ?: return
        var restored = false
        try {
            val saved = conflict.saved
            val now = TimeUtils.now()
            // Newer than the version it replaces, but never far in the future: relays reject
            // those, and later edits signed at "now" would lose to it. A far-future external
            // version can't be outranked safely, and a restore signed at "now" would lose to it
            // everywhere, so it isn't sent: the conflict reopens and only keeping it works.
            val createdAt = (conflict.incoming.createdAt + 1).coerceAtLeast(now)
            if (createdAt > now + maxRestoreFutureSeconds) return
            val resigned = signer.sign<Event>(createdAt, saved.kind, BackupRestore.tagsToResign(saved, now), saved.content)
            broadcaster.sendRestoredVersion(resigned)
            restored = true
        } finally {
            settings.backupGuard.finishRestoring(conflict, token, restored)
        }
    }

    private val maxRestoreFutureSeconds = 15 * 60L

    /** Resolves a [ReplaceableBackupConflict] in favor of the current version. No-op when stale. */
    fun acceptExternalVersion(conflict: ReplaceableBackupConflict) = settings.backupGuard.keepIncoming(conflict)

    suspend fun <T : Event> signAndSendPrivately(
        template: EventTemplate<T>,
        relayList: Set<NormalizedRelayUrl>,
    ) = broadcaster.signAndSendPrivately(template, relayList)

    suspend fun <T : Event> signWithAndSendPrivately(
        template: EventTemplate<T>,
        signer: NostrSigner,
        relayList: Set<NormalizedRelayUrl>,
    ): T = broadcaster.signWithAndSendPrivately(template, signer, relayList)

    suspend fun <T : Event> signAndSendPrivatelyOrBroadcast(
        template: EventTemplate<T>,
        relayList: (T) -> List<NormalizedRelayUrl>?,
    ): T = broadcaster.signAndSendPrivatelyOrBroadcast(template, relayList)

    suspend fun <T : Event> signAndComputeBroadcast(
        template: EventTemplate<T>,
        broadcast: List<Event> = emptyList(),
        target: PostRelayTarget? = null,
    ): T = broadcaster.signAndComputeBroadcast(template, broadcast, target)

    /** [template] as [signAnonymouslyAndBroadcast] will sign it: mine this one, or the work is lost. */
    fun <T : Event> anonymousTemplate(template: EventTemplate<T>): EventTemplate<T> = broadcaster.planner.anonymous(template)

    suspend fun <T : Event> signAnonymouslyAndBroadcast(
        template: EventTemplate<T>,
        broadcast: List<Event> = emptyList(),
        anonymousSigner: NostrSigner = NostrSignerInternal(KeyPair()),
        target: PostRelayTarget? = null,
    ): T = broadcaster.signAnonymouslyAndBroadcast(template, broadcast, anonymousSigner, target)

    fun republishEventsTo(
        events: List<Event>,
        relays: Set<NormalizedRelayUrl>,
    ) = broadcaster.republishEventsTo(events, relays)

    fun upgradeAttestations() = otsState.upgradeAttestationsIfNeeded(::sendAutomatic)

    suspend fun follow(users: List<User>) = editList(kind3FollowList) { kind3FollowList.follow(users) }

    suspend fun follow(user: User) = editList(kind3FollowList) { kind3FollowList.follow(user) }

    suspend fun unfollow(user: User) = editList(kind3FollowList) { kind3FollowList.unfollow(user) }

    suspend fun unfollow(users: Collection<User>) = editList(kind3FollowList) { kind3FollowList.unfollow(users) }

    /** Follows [contacts] again with their original relay hints and petnames. */
    suspend fun followContacts(contacts: List<ContactTag>) = editList(kind3FollowList) { kind3FollowList.followContacts(contacts) }

    /**
     * Adds [users] to the people list [dTag] in one edit and returns the ones it added; those
     * already in it are skipped.
     */
    suspend fun addUsersToPeopleList(
        users: Collection<User>,
        dTag: String,
        isPrivate: Boolean,
    ): List<User> {
        var added = emptyList<User>()
        editList(followSets.listKey(dTag)) { followSets.buildAddUsers(users, dTag, isPrivate) { added = it } }
        return added
    }

    /** Removes [users] from the people list [dTag], public and private, in one edit. */
    suspend fun removeUsersFromPeopleList(
        users: Collection<User>,
        dTag: String,
    ) = editList(followSets.listKey(dTag)) { followSets.buildRemoveUsers(users, dTag) }

    /** Creates a people list called [title] holding [users] and returns its d-tag. */
    suspend fun createPeopleListWith(
        title: String,
        users: Collection<User>,
        isPrivate: Boolean,
    ): String {
        val (dTag, event) = followSets.buildNewListWith(title, users, isPrivate)
        editList(followSets.listKey(dTag)) { event }
        return dTag
    }

    suspend fun follow(channel: PublicChatChannel) = editList(publicChatList) { publicChatList.follow(channel) }

    suspend fun unfollow(channel: PublicChatChannel) = editList(publicChatList) { publicChatList.unfollow(channel) }

    suspend fun follow(channel: EphemeralChatChannel) = editList(ephemeralChatList) { ephemeralChatList.follow(channel) }

    suspend fun unfollow(channel: EphemeralChatChannel) = editList(ephemeralChatList) { ephemeralChatList.unfollow(channel) }

    suspend fun follow(channel: RelayGroupChannel) = editList(relayGroupList) { relayGroupList.follow(channel) }

    suspend fun unfollow(channel: RelayGroupChannel) = editList(relayGroupList) { relayGroupList.unfollow(channel) }

    /**
     * Post [text] into [rootNote]'s minichat — a kind-1111 thread reply rooted at that
     * message. Resolves the chat context from the note's gatherer; today it drives the
     * Concord channel path (NIP-28/NIP-29 public-chat minichats are a follow-up). Returns
     * false if the message isn't in a chat we can post a thread reply to.
     */
    suspend fun sendMinichatReply(
        rootNote: Note,
        text: String,
        imetas: List<IMetaTag> = emptyList(),
    ): Boolean {
        if (!isWriteable()) return false
        val gatherers = rootNote.inGatherers

        gatherers?.firstNotNullOfOrNull { it as? ConcordChannel }?.let { concord ->
            return this.concord.sendConcordChannelMessage(
                concord.channelId.communityId,
                concord.channelId.channelId,
                text,
                rootNote,
                ReplyMode.MINICHAT,
                imetas,
            )
        }

        // Public chats: a plain public kind-1111 comment rooted at the message. NIP-29 groups
        // additionally carry the `h` tag and go only to the host relay. Attached media rides as
        // NIP-92 `imeta` tags, with each URL appended to the content so any client renders it.
        val rootEvent = rootNote.event ?: return false

        // Resolve @/nostr: mentions the same way the full composer does, so a member cited in a
        // quick reply is notified (`p`) and their reference resolves. The reply-parent author is
        // already tagged by each builder below, so drop it from the body mentions to avoid a
        // duplicate `p`.
        val tagger = NewMessageTagger(text, dao = LocalCache)
        tagger.run()
        val mentions = tagger.pTags?.mapNotNull { it.pubkeyHex.takeIf { pk -> pk != rootEvent.pubKey } }.orEmpty()
        val finalText = appendMediaUrls(tagger.message, imetas)
        // Both replies below are public: neither may cite a private note.
        if (refusesPrivateNote(rootNote, "reply to") || broadcaster.citesPrivateNote(emptyArray(), finalText)) return false

        gatherers?.firstNotNullOfOrNull { it as? PublicChatChannel }?.let { chat ->
            val relays = chat.relays()
            val signed =
                signer.sign(
                    CommentEvent.replyBuilder(finalText, EventHintBundle(rootEvent, relays.firstOrNull())) {
                        notify(mentions.map { PTag(it) })
                        imetas(imetas)
                    },
                )
            cache.justConsumeMyOwnEvent(signed)
            client.publish(signed, relays.ifEmpty { outboxRelays.flow.value })
            return true
        }

        gatherers?.firstNotNullOfOrNull { it as? RelayGroupChannel }?.let { group ->
            val hostRelay = group.groupId.relayUrl
            val signed =
                if (BuzzRelayDialect.isBuzz(hostRelay)) {
                    // Buzz rejects kind-1111, so its minichat threads with a NIP-10 `reply`-marked `e`
                    // on a plain kind-9 chat — byte-identical to `_buildReplyTags` in Buzz's own client
                    // (direct reply -> one `reply` marker; nested -> `root` + `reply`), which is what
                    // [buzzThread] emits.
                    //
                    // This used to write kind-40002. Nothing in Buzz writes 40002 any more — every send
                    // path in their mobile, desktop and CLI clients emits kind 9, and their NOSTR.md
                    // grades 40002 "Buzz-only — no standard NIP-29 client renders these" against kind 9's
                    // blessed status. 40002 survives only as a read-compat tail from the
                    // 10002 -> 40001 -> 40002 migration, so we were the last active writer of a kind
                    // their clients no longer thread on. Reading 40002 stays supported (see
                    // [com.vitorpamplona.amethyst.commons.model.chats.isMinichatReply]).
                    //
                    // Attached media rides as URLs appended to the content, plus Buzz-shaped `imeta`.
                    val root = rootEvent.tags.buzzThreadRootForReplyTo(rootEvent.id)
                    signer.sign(
                        // Buzz draws an attachment only where the body links it as `![image](url)`.
                        ChatEvent.build(BuzzImeta.markdownMediaBody(finalText, imetas)) {
                            hTag(group.groupId.id)
                            buzzThread(root, rootEvent.id)
                            rootNote.author?.pubkeyHex?.let { pTag(PTag(it)) }
                            pTags(mentions.map { PTag(it) })
                            previous(group.previousEventRefs(pubKey))
                            // Buzz refuses the whole event over any imeta key it doesn't allow.
                            imetas(BuzzImeta.sanitize(imetas))
                        },
                    )
                } else {
                    signer.sign(
                        CommentEvent.replyBuilder(finalText, EventHintBundle(rootEvent, hostRelay)) {
                            hTag(group.groupId.id)
                            previous(group.previousEventRefs(pubKey))
                            notify(mentions.map { PTag(it) })
                            imetas(imetas)
                        },
                    )
                }
            cache.justConsumeMyOwnEvent(signed)
            client.publish(signed, setOf(hostRelay))
            return true
        }

        return false
    }

    /**
     * Appends each attachment URL not already present in [text] to the message content (newline
     * separated), so a plaintext media link renders inline in any client — mirroring
     * [com.vitorpamplona.quartz.concord.cord03Channels.ChannelChat.imageMessage]. Returns [text]
     * unchanged when there are no attachments.
     */
    private fun appendMediaUrls(
        text: String,
        imetas: List<IMetaTag>,
    ): String {
        if (imetas.isEmpty()) return text
        val extraUrls = imetas.map { it.url }.filter { it.isNotBlank() && !text.contains(it) }
        return (listOf(text) + extraUrls).filter { it.isNotBlank() }.joinToString("\n")
    }

    suspend fun follow(community: AddressableNote) = editList(communityList) { communityList.follow(community) }

    suspend fun unfollow(community: AddressableNote) = editList(communityList) { communityList.unfollow(community) }

    suspend fun followHashtag(tag: String) = editList(interestList) { interestList.follow(tag) }

    suspend fun unfollowHashtag(tag: String) = editList(interestList) { interestList.unfollow(tag) }

    suspend fun followFavoriteAlgoFeed(dvm: AddressBookmark) = editList(favoriteAlgoFeedsList) { favoriteAlgoFeedsList.follow(dvm) }

    suspend fun unfollowFavoriteAlgoFeed(dvm: Address) = editList(favoriteAlgoFeedsList) { favoriteAlgoFeedsList.unfollow(dvm) }

    fun isFavoriteAlgoFeed(dvm: Address): Boolean = favoriteAlgoFeedsList.flow.value.contains(dvm)

    suspend fun followFavoriteFollowSet(followSet: AddressBookmark) = editList(favoriteFollowSetsList) { favoriteFollowSetsList.follow(followSet) }

    suspend fun unfollowFavoriteFollowSet(followSet: Address) = editList(favoriteFollowSetsList) { favoriteFollowSetsList.unfollow(followSet) }

    suspend fun installSlashCommand(command: AddressBookmark) = editList(installedSlashCommands) { installedSlashCommands.install(command) }

    suspend fun uninstallSlashCommand(command: Address) = editList(installedSlashCommands) { installedSlashCommands.uninstall(command) }

    suspend fun followGeohash(geohash: String) = editList(geohashList) { geohashList.follow(geohash) }

    suspend fun unfollowGeohash(geohash: String) = editList(geohashList) { geohashList.unfollow(geohash) }

    suspend fun approveCommunityPost(
        post: Note,
        community: AddressableNote,
    ) {
        // The approval carries the whole post as its content.
        if (refusesPrivateNote(post, "approve")) return
        val commEvent = community.event as? CommunityDefinitionEvent ?: return
        val postHint = post.toEventHint<Event>() ?: return
        val communityHint = community.toEventHint<CommunityDefinitionEvent>() ?: return

        val template = CommunityTemplates.approval(postHint, communityHint)

        val signedEvent = signer.sign(template)

        val relays = CommunityTemplates.approvalRelays(outboxRelays.flow.value, commEvent, community.relays, post.author?.inboxRelays() ?: emptyList())

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, relays)
    }

    suspend fun sendWebBookmark(
        url: String,
        title: String?,
        description: String,
        hashtags: List<String> = emptyList(),
        editing: WebBookmarkEvent? = null,
    ) {
        if (!isWriteable()) return

        val signedEvent = signer.sign(WebBookmarkTemplates.bookmark(url, title, description, hashtags, editing))

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))

        // A different d tag is a different address, so the edit would otherwise leave the old
        // bookmark behind. That happens when the URL was changed, and when re-saving a bookmark
        // stored under the pre-2026 NIP-B0 rule, which also dropped `http://` (the d tag then
        // reads as https, and saving the real http URL now keeps the scheme).
        if (editing != null && WebBookmarkTemplates.leavesOldBehind(editing, signedEvent.dTag())) {
            deleteWebBookmark(editing)
        }
    }

    suspend fun deleteWebBookmark(event: WebBookmarkEvent) {
        if (!isWriteable()) return

        val template = DeletionRequestEvent.build(listOf(event))
        val signedEvent = signer.sign(template)

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))
    }

    suspend fun sendBadgeDefinition(
        badgeId: String,
        name: String?,
        imageUrl: String?,
        imageDim: DimensionTag?,
        description: String?,
        thumbs: List<ThumbTag> = emptyList(),
    ) {
        if (!isWriteable()) return

        val template = BadgeTemplates.definition(badgeId, name, imageUrl, imageDim, description, thumbs)
        val signedEvent = signer.sign(template)

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, outboxRelays.flow.value)
    }

    suspend fun deleteBadgeDefinition(event: BadgeDefinitionEvent) {
        if (!isWriteable()) return
        if (event.pubKey != signer.pubKey) return

        val template = DeletionRequestEvent.build(listOf(event))
        val signedEvent = signer.sign(template)

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))
    }

    suspend fun sendBadgeAward(
        definition: BadgeDefinitionEvent,
        awardees: List<PTag>,
    ) {
        if (!isWriteable()) return

        val template = BadgeTemplates.award(definition, awardees) ?: return
        val signedEvent = signer.sign(template)

        val relays = BadgeTemplates.awardRelays(outboxRelays.flow.value, awardees.flatMap { cache.getOrCreateUser(it.pubKey).inboxRelays() ?: emptyList() })

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, relays)
    }

    suspend fun sendCommunityDefinition(
        name: String,
        description: String,
        moderators: List<ModeratorTag>,
        image: String? = null,
        rules: String? = null,
        relays: List<RelayTag>? = null,
        dTag: String,
    ): CommunityDefinitionEvent? {
        if (!isWriteable()) return null

        val template = CommunityTemplates.definition(name, description, moderators, image, rules, relays, dTag)
        val signedEvent = signer.sign(template)

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))
        return signedEvent
    }

    /**
     * Publishes a sibling NIP-9B `kind:34551` rules document for a community we just
     * (or previously) defined with [sendCommunityDefinition]. The event is signed by
     * the community owner and addresses the definition through its `a` tag, sharing
     * the same `dTag` so it replaces in place when re-edited.
     */
    suspend fun sendCommunityRules(
        communityDTag: String,
        kindRules: List<KindRuleTag>,
        pubkeyRules: List<PubkeyRuleTag> = emptyList(),
        wotGates: List<WotTag> = emptyList(),
        maxEventSize: Int? = null,
        minRulesCreatedAt: Long? = null,
    ): CommunityRulesEvent? {
        if (!isWriteable()) return null

        val previous = cache.getAddressableNoteIfExists(Address(CommunityRulesEvent.KIND, signer.pubKey, communityDTag))?.event as? CommunityRulesEvent
        val template =
            CommunityTemplates.rules(
                owner = signer.pubKey,
                communityDTag = communityDTag,
                kindRules = kindRules,
                pubkeyRules = pubkeyRules,
                wotGates = wotGates,
                maxEventSize = maxEventSize,
                minRulesCreatedAt = minRulesCreatedAt,
                previous = previous,
                createdAt = TimeUtils.nextCreatedAt(previous?.createdAt),
            )
        val signedEvent = signer.sign(template)

        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))
        return signedEvent
    }

    private fun loadCurrentAcceptedBadges(): TagArray =
        ProfileBadges.acceptedTags(
            cache.getAddressableNoteIfExists(ProfileBadgesEvent.createAddress(signer.pubKey))?.event as? ProfileBadgesEvent,
            cache.getAddressableNoteIfExists(AcceptedBadgeSetEvent.createAddress(signer.pubKey))?.event as? AcceptedBadgeSetEvent,
        )

    /**
     * Serializes read-modify-write of the accepted-badges replaceable event so two
     * rapid toggles can't race each other into losing updates.
     */
    private val profileBadgesMutex = Mutex()

    /**
     * Draft saves and draft deletions, one at a time. A delivered DM deletes the draft version it
     * saved, but the user may reopen and edit that draft meanwhile: an edit signed while the
     * deletion waits on a remote signer could otherwise be dated no later than the deletion's
     * `a` tag covers, and vanish with it.
     */
    private val draftWriteMutex = Mutex()

    // When this session last deleted each draft address (by d-tag). A deletion's `a` tag covers
    // every version up to its date, so a later save of the same draft, the user reopening it, is
    // dated after it. Guarded by [draftWriteMutex].
    private val draftDeletedAt = HashMap<String, Long>()

    /**
     * Returns a createdAt strictly greater than whatever ProfileBadgesEvent (or
     * the legacy AcceptedBadgeSetEvent) currently sits in cache. Needed because
     * LocalCache.consumeBaseReplaceable drops updates whose createdAt isn't
     * strictly greater, and TimeUtils.now() has only second resolution.
     */
    private fun nextProfileBadgesCreatedAt(): Long {
        val latest =
            maxOf(
                (cache.getAddressableNoteIfExists(ProfileBadgesEvent.createAddress(signer.pubKey))?.event?.createdAt) ?: 0L,
                (cache.getAddressableNoteIfExists(AcceptedBadgeSetEvent.createAddress(signer.pubKey))?.event?.createdAt) ?: 0L,
            )
        return maxOf(TimeUtils.now(), latest + 1)
    }

    suspend fun addAcceptedBadge(
        award: BadgeAwardEvent,
        definition: BadgeDefinitionEvent,
    ) {
        if (!isWriteable()) return

        val signedEvent =
            profileBadgesMutex.withLock {
                val template = BadgeTemplates.accept(loadCurrentAcceptedBadges(), award, definition, nextProfileBadgesCreatedAt() - 1) ?: return
                val signed = signer.sign(template)
                cache.justConsumeMyOwnEvent(signed)
                signed
            }

        client.publish(signedEvent, outboxRelays.flow.value)
    }

    suspend fun removeAcceptedBadge(award: BadgeAwardEvent) {
        if (!isWriteable()) return

        val signedEvent =
            profileBadgesMutex.withLock {
                val template = BadgeTemplates.unaccept(loadCurrentAcceptedBadges(), award.id, nextProfileBadgesCreatedAt() - 1) ?: return
                val signed = signer.sign(template)
                cache.justConsumeMyOwnEvent(signed)
                signed
            }

        client.publish(signedEvent, outboxRelays.flow.value)
    }

    suspend fun pollRespond(
        event: PollEvent,
        responses: Set<String>,
    ) {
        val pollNote = cache.getOrCreateNote(event.id)
        // A vote is a public kind 1018 that e-tags the poll.
        if (refusesPrivateNote(pollNote, "vote on")) return
        val poll = pollNote.toEventHint<PollEvent>()

        if (poll != null) {
            val template = PollVoteTemplates.vote(poll, responses) ?: return

            val signedEvent = signer.sign(template)

            cache.justConsumeMyOwnEvent(signedEvent)

            client.publish(signedEvent, computeRelayListToBroadcast(signedEvent))
        }
    }

    fun sendHeader(
        signedEvent: Event,
        relayList: Set<NormalizedRelayUrl>,
        onReady: (Note) -> Unit,
    ) {
        client.publish(signedEvent, relayList = relayList)
        cache.justConsumeMyOwnEvent(signedEvent)

        cache.getNoteIfExists(signedEvent.id)?.let { onReady(it) }
    }

    suspend fun sendVoiceMessage(
        url: String,
        mimeType: String?,
        hash: String,
        duration: Int,
        waveform: List<Float>,
    ) {
        signAndComputeBroadcast(VoiceMessageTemplates.message(AudioMeta(url, mimeType, hash, duration, waveform)))
    }

    suspend fun sendVoiceReplyMessage(
        url: String,
        mimeType: String?,
        hash: String,
        duration: Int,
        waveform: List<Float>,
        replyTo: EventHintBundle<BaseVoiceEvent>,
    ) {
        signAndComputeBroadcast(VoiceMessageTemplates.reply(AudioMeta(url, mimeType, hash, duration, waveform), replyTo))
    }

    /**
     * One picture post (NIP-68) with every image in [urlHeaderInfo]. Each image's `alt` is its own
     * from [altByUrl] (the media studio's alt text), or the [caption] when it has none.
     */
    suspend fun sendAllAsOnePictureEvent(
        urlHeaderInfo: Map<String, FileHeader>,
        caption: String?,
        contentWarningReason: String?,
        altByUrl: Map<String, String> = emptyMap(),
    ) {
        signAndComputeBroadcast(MediaPostTemplates.pictures(urlHeaderInfo, caption, contentWarningReason, altByUrl))
    }

    /**
     * One post for one uploaded file: a picture, a video (short or normal by [videoKind]) or a file
     * metadata event. [alt] describes the file in its `imeta`; [content] is the post's text (the
     * composer's caption), which defaults to the [alt] as it always did.
     */
    suspend fun sendHeader(
        url: String,
        magnetUri: String?,
        headerInfo: FileHeader,
        alt: String?,
        contentWarningReason: String?,
        originalHash: String? = null,
        videoKind: VideoPostKind = VideoPostKind.AUTO,
        content: String? = alt,
    ) {
        if (!isWriteable()) return

        signAndComputeBroadcast(MediaPostTemplates.file(url, headerInfo, alt, contentWarningReason, originalHash, magnetUri, videoKind, content))
    }

    /**
     * Creates a post event without sending it.
     * Returns the event, target relays, and extra events to broadcast.
     * For use with tracked broadcasting.
     */
    suspend fun <T : Event> createPostEvent(
        template: EventTemplate<T>,
        extraNotesToBroadcast: List<Event> = emptyList(),
        target: PostRelayTarget? = null,
    ): Triple<T, Set<NormalizedRelayUrl>, List<Event>> {
        broadcaster.refuseIfCitesPrivateNote(template.tags, template.content)
        val event = signer.sign(template)

        // Use event-based relay computation (not note-based, since note is empty)
        val planned = computeRelayListToBroadcast(event)
        val relayList = target?.routes(planned) ?: planned

        return Triple(event, relayList, extraNotesToBroadcast)
    }

    /**
     * Consumes a post event into local cache and sends extra events.
     * Called when tracked broadcasting succeeds.
     */
    fun consumePostEvent(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        extraNotesToBroadcast: List<Event>,
    ) {
        cache.justConsumeMyOwnEvent(event)
        extraNotesToBroadcast.forEach { client.publish(it, relays) }
    }

    /**
     * The live [AddressableNote] backing a draft tag for this account. It is the same cached
     * note that draft events are consumed into, so its `event` tracks the draft over time. The
     * composer holds onto it (via DraftTagState) so [LocalCache]'s weak reference can't collect
     * it before a deletion needs it, which would otherwise orphan the draft on the relays.
     */
    fun getOrCreateDraftNote(draftTag: String): AddressableNote = cache.getOrCreateAddressableNote(DraftWrapEvent.createAddress(signer.pubKey, draftTag))

    suspend fun createAndSendDraftIgnoreErrors(
        draftTag: String,
        template: EventTemplate<out Event>,
    ) {
        try {
            createAndSendDraftInner(draftTag, template)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
    }

    suspend fun createAndSendDraftInner(
        draftTag: String,
        template: EventTemplate<out Event>,
    ) {
        // One at a time with the deletion of a delivered message's draft (see [draftWriteMutex]).
        draftWriteMutex.withLock {
            if (!isWriteable()) return

            val previous = cache.getAddressableNoteIfExists(DraftWrapEvent.createAddressTag(signer.pubKey, draftTag))
            val extraRelays = previous?.relays ?: emptyList()

            // Dated after the version it replaces: of two saved in the same second, the older could win.
            // And after a deletion of this draft, which would otherwise cover a save of that second.
            val after = listOfNotNull(previous?.event?.createdAt, draftDeletedAt[draftTag]).maxOrNull()
            val wrapped = DraftTemplates.wrap(draftTag, template, signer, after = after)
            val draftEvent = wrapped.wrap
            draftsDecryptionCache.preload(draftEvent, wrapped.rumor)

            cache.justConsumeMyOwnEvent(draftEvent)

            val relayList = DraftTemplates.relays(privateStorageRelayList.flow.value, localRelayList.flow.value, extraRelays)
            if (relayList.isNotEmpty()) {
                client.publish(draftEvent, relayList)
            }
        }
    }

    suspend fun deleteDraftIgnoreErrors(
        draftNote: AddressableNote?,
        expectedDraftId: HexKey? = null,
    ) {
        try {
            deleteDraftInner(draftNote, expectedDraftId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
    }

    /**
     * Deletes the draft of a post that was just sent, on the account's scope. Deleting means signing
     * and publishing a deletion request and an emptied draft: with a remote signer that is two
     * more round trips the composer must not wait for, and it must outlive the composer's scope.
     * Call it only once the post is signed and sent, so the draft still holds the text until then.
     */
    fun deleteDraftInBackground(draftNote: AddressableNote?) {
        if (draftNote == null) return
        scope.launch(Dispatchers.IO) { deleteDraftIgnoreErrors(draftNote) }
    }

    suspend fun deleteDraftInner(
        draftNote: AddressableNote?,
        expectedDraftId: HexKey? = null,
    ) {
        // Inside the lock, so a save of a newer edit either lands first (and the check below keeps
        // it) or runs after the deletion, dated after it, and survives it.
        draftWriteMutex.withLock {
            if (!isWriteable()) return

            // Only a real, still-present draft needs a deletion signed. The note's event is null when
            // no draft was ever saved (e.g. auto-drafts disabled) and already empty once it has been
            // deleted — in both cases there is nothing to delete, so we avoid prompting the signer.
            val draftEvent = draftNote?.event as? DraftWrapEvent
            if (draftEvent == null || draftEvent.isDeleted() || (expectedDraftId != null && draftEvent.id != expectedDraftId)) return

            val draftTag = draftNote.dTag()
            val extraRelays = draftNote.relays

            val deleted = DraftTemplates.delete(draftTag, signer, after = draftEvent.createdAt)
            val deletedDraft = deleted.emptied
            val deletionEvent = deleted.request

            // Both signatures can suspend for user interaction on a remote signer. The user may have
            // edited this draft in the meantime; an old send must not replace or deletion-publish it.
            if (expectedDraftId != null && draftNote.event?.id != expectedDraftId) return

            val relayList = DraftTemplates.relays(privateStorageRelayList.flow.value, localRelayList.flow.value, extraRelays)

            draftDeletedAt[draftTag] = deletionEvent.createdAt
            cache.justConsumeMyOwnEvent(deletedDraft)
            cache.justConsumeMyOwnEvent(deletionEvent)

            if (relayList.isNotEmpty()) {
                client.publish(deletedDraft, relayList)
                client.publish(deletionEvent, relayList)
            }
        }
    }

    suspend fun createInteractiveStoryReadingState(
        root: EventHintBundle<InteractiveStoryBaseEvent>,
        readingScene: EventHintBundle<InteractiveStoryBaseEvent>,
    ) {
        if (!isWriteable()) return

        val template =
            InteractiveStoryReadingStateEvent.build(
                root = root,
                currentScene = readingScene,
            )

        val event = signer.sign(template)

        // updates relays that already have this replaceable.
        val noteRelays = cache.getAddressableNoteIfExists(event.address())?.relays ?: emptyList()

        val relayList = privateStorageRelayList.flow.value + localRelayList.flow.value
        if (relayList.isNotEmpty()) {
            client.publish(event, relayList + noteRelays)
        } else {
            client.publish(event, outboxRelays.flow.value + noteRelays)
        }
        cache.justConsumeMyOwnEvent(event)
    }

    suspend fun updateInteractiveStoryReadingState(
        readingState: InteractiveStoryReadingStateEvent,
        readingScene: EventHintBundle<InteractiveStoryBaseEvent>,
    ) {
        if (!isWriteable()) return

        val template =
            InteractiveStoryReadingStateEvent.update(
                base = readingState,
                currentScene = readingScene,
            )

        val event = signer.sign(template)

        // updates relays that already have this replaceable.
        val noteRelays = cache.getAddressableNoteIfExists(event.address())?.relays ?: emptyList()

        val relayList = privateStorageRelayList.flow.value + localRelayList.flow.value
        if (relayList.isNotEmpty()) {
            client.publish(event, relayList + noteRelays)
        } else {
            client.publish(event, outboxRelays.flow.value + noteRelays)
        }
        cache.justConsumeMyOwnEvent(event)
    }

    fun mapEntitiesToNotes(entities: List<Entity>): List<Note> =
        entities.mapNotNull {
            when (it) {
                is NPub -> null
                is NProfile -> null
                is NNote -> cache.getOrCreateNote(it.hex)
                is NEvent -> cache.getOrCreateNote(it.hex)
                is NEmbed -> cache.getOrCreateNote(it.event.id)
                is NAddress -> cache.checkGetOrCreateAddressableNote(it.aTag())
                is NSec -> null
                is NRelay -> null
                else -> null
            }
        }

    suspend fun sendInteractiveStoryPrologue(
        baseId: String,
        title: String,
        content: String,
        options: List<StoryOptionTag>,
        summary: String? = null,
        image: String? = null,
        zapReceiver: List<ZapSplitSetup>? = null,
        contentWarningReason: String? = null,
        zapRaiserAmount: Long? = null,
        imetas: List<IMetaTag>? = null,
        draftTag: String? = null,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        if (!isWriteable()) return

        val quotes = findNostrUris(content)

        val template =
            InteractiveStoryPrologueEvent.build(
                baseId = baseId,
                title = title,
                content = content,
                options = options,
            ) {
                summary?.let { summary(it) }
                image?.let { image(it) }
                hashtags(findHashtags(content))
                references(findURLs(content))
                quotes(quotes)
                zapRaiserAmount?.let { zapraiser(it) }
                zapReceiver?.let { zapSplits(it) }
                imetas?.let { imetas(it) }
                contentWarningReason?.let { contentWarning(contentWarningReason) }
            }

        if (draftTag != null) {
            createAndSendDraftIgnoreErrors(draftTag, template)
        } else {
            val it = signer.sign(template)
            cache.justConsumeMyOwnEvent(it)
            client.publish(it, relayList = relayList)

            mapEntitiesToNotes(quotes).forEach { it.event?.let { client.publish(it, relayList = relayList) } }
        }
    }

    suspend fun sendInteractiveStoryScene(
        baseId: String,
        title: String,
        content: String,
        options: List<StoryOptionTag>,
        zapReceiver: List<ZapSplitSetup>? = null,
        contentWarningReason: String? = null,
        zapRaiserAmount: Long? = null,
        imetas: List<IMetaTag>? = null,
        draftTag: String? = null,
        relayList: Set<NormalizedRelayUrl>,
    ) {
        if (!isWriteable()) return

        val quotes = findNostrUris(content)

        val template =
            InteractiveStorySceneEvent.build(
                baseId = baseId,
                title = title,
                content = content,
                options = options,
            ) {
                hashtags(findHashtags(content))
                references(findURLs(content))
                quotes(quotes)
                zapRaiserAmount?.let { zapraiser(it) }
                zapReceiver?.let { zapSplits(it) }
                imetas?.let { imetas(it) }
                contentWarningReason?.let { contentWarning(contentWarningReason) }
            }

        val broadcastNotes = mapEntitiesToNotes(quotes).toSet()

        if (draftTag != null) {
            createAndSendDraftIgnoreErrors(draftTag, template)
        } else {
            val it = signer.sign(template)
            cache.justConsumeMyOwnEvent(it)
            client.publish(it, relayList = relayList)

            broadcastNotes.forEach { it.event?.let { client.publish(it, relayList = relayList) } }
        }
    }

    suspend fun sendAddBounty(
        value: BigDecimal,
        bounty: Note,
    ) {
        if (!isWriteable()) return
        // The add-value event e-tags the bounty, and the bounty itself is republished below.
        if (refusesPrivateNote(bounty, "add a bounty to")) return

        val bountyEvent = bounty.event as? TextNoteEvent ?: return
        val bountyAuthor = bounty.author ?: return

        val template =
            BountyAddValueEvent.build(
                amount = value,
                bountyRoot = EventHintBundle(bountyEvent, bounty.relayHintUrl()),
                bountyRootAuthor = bountyAuthor.toPTag(),
            )

        val relays = (bounty.relays + outboxRelays.flow.value).toSet()

        val newEvent = signer.sign(template)
        cache.justConsumeMyOwnEvent(newEvent)

        client.publish(newEvent, relayList = relays)
        // Only a signed event is republished: an unsigned one is a rumor, and its JSON is the
        // private note itself.
        if (bountyEvent.sig.isNotEmpty()) client.publish(bountyEvent, relayList = relays)
    }

    suspend fun sendEdit(
        message: String,
        originalNote: Note,
        notify: HexKey?,
        summary: String? = null,
    ) {
        if (!isWriteable()) return
        // An edit (kind 1010) e-tags the original and carries its new text in public.
        if (refusesPrivateNote(originalNote, "edit")) return

        val original = originalNote.event ?: return
        val template = EditTemplates.edit(original, message, notify, summary) ?: return
        val event = signer.sign(template)

        cache.justConsumeMyOwnEvent(event)
        val note = cache.getOrCreateNote(event.id)
        val relayList = computeRelayListToBroadcast(note)

        client.publish(event, relayList = relayList)
    }

    override suspend fun sendNip04PrivateMessage(eventTemplate: EventTemplate<EncryptedDmEvent>) {
        if (!isWriteable()) return
        // Held while the signer works: the message is routed by the recipient's relay lists after it.
        cache.holding(cache.load(eventTemplate.tags.taggedUserIds().toSet())) { sendHeldNip04PrivateMessage(eventTemplate) }
    }

    private suspend fun sendHeldNip04PrivateMessage(eventTemplate: EventTemplate<EncryptedDmEvent>) {
        val newEvent = signer.sign(eventTemplate)
        val recipient = newEvent.verifiedRecipientPubKey()
        val destinationRelays = recipient?.let { cache.getOrCreateUser(it).dmInboxRelays() } ?: emptyList()

        cache.justConsumeMyOwnEvent(newEvent)
        client.publish(newEvent, outboxRelays.flow.value + destinationRelays)

        // Index into the chatroom immediately (same rationale as
        // broadcastPrivately) instead of waiting for the newEventBundles
        // batcher; the later batched re-delivery is deduped by the chatroom.
        cache.getNoteIfExists(newEvent.id)?.let { newNotesPreProcessor.consume(it) }

        markDmRoomAsRead(newEvent)
    }

    /**
     * This account as the port of the shared NIP-17 sender ([Nip17DmSender]), the one `amy dm`
     * runs too: the Messages switch, the gift-wrap proof-of-work setting, the mining queue, the
     * chat bubble and the delivery ticks.
     */
    private val nip17Port =
        object : Nip17SendPort {
            override val signer get() = this@Account.signer

            override fun nip17Enabled(): Boolean {
                // With NIP-17 off in Messages settings the message would be dropped on arrival (our own copy
                // included), so it never goes out. The composer already hides itself; this covers every other
                // way in: a room's subject dialog, an inline reply from a notification posted before the
                // switch, the desktop chat.
                val enabled = chatFeedToggles.isEnabled(ChatFeedType.NIP17)
                if (!enabled) Log.w("Account") { "Not sending a NIP-17 message: NIP-17 is turned off in Messages settings" }
                return enabled
            }

            override fun wrapPowDifficulty() = powDifficultyFor(GiftWrapEvent.KIND)

            override suspend fun <T> holding(
                people: Set<HexKey>,
                block: suspend () -> T,
            ): T = cache.holding(cache.load(people), block)

            override fun showLocally(
                rumor: BaseDMGroupEvent,
                retry: suspend () -> Unit,
            ) = showOwnNip17Locally(rumor, retry)

            override fun queueWrapMining(
                seals: NIP17Factory.SealsForWrapping,
                difficulty: Int,
                message: NIP17Factory.Result,
                onSent: suspend () -> Unit,
            ): Boolean {
                if (!mineWrapsInBackground(seals.seals, seals.expirationDelta, difficulty, displayedNoteId = message.msg.id, onPublished = onSent)) return false
                // The wraps publish only after mining, but the user has already replied — advance the
                // read marker now.
                markDmRoomAsRead(message.msg)
                return true
            }

            override suspend fun findInboxes(people: Set<HexKey>) {
                val unknown = people.filterTo(HashSet()) { it != signer.pubKey && cache.getUserIfExists(it)?.dmInboxRelayList() == null }
                if (unknown.isEmpty()) return
                val relays = indexRelays() + outboxHomeRelays()
                client.forgiveDials(relays, dialParking)
                client.fetchMessageInboxes(unknown, relays) { event, relay -> cache.justConsume(event, relay, wasVerified = false) }
            }

            override fun forgiveDials(result: NIP17Factory.Result) = client.forgiveDials(result.wraps.flatMapTo(HashSet(), ::computeRelayListToBroadcast), dialParking)

            override suspend fun deliver(result: NIP17Factory.Result) = broadcastPrivately(result)

            override suspend fun deliver(
                result: NIP17Factory.Result,
                onSent: suspend () -> Unit,
            ) = broadcastPrivately(result, onSent)

            override suspend fun isAccepted(result: NIP17Factory.Result): Boolean =
                withTimeoutOrNull(ORDER_ANSWER_TIMEOUT_MS) {
                    chatDeliveryTracker.deliveryFlow(result.msg.id).mapNotNull { it?.isTakenByOthers }.first()
                } == true

            override fun acceptance(message: HexKey): Flow<Boolean> = chatDeliveryTracker.deliveryFlow(message).map { it?.isTakenByOthers == true }

            // The bubble stays, marked failed, with the retry registered by showLocally.
            override fun markFailed(rumor: BaseDMGroupEvent) = chatDeliveryTracker.markFailed(rumor.id)
        }

    private val nip17Sender = Nip17DmSender(nip17Port)

    /** Places, answers and follows Open Markets orders; [orderBook] has their state. */
    val orderActions = OrderActions(signer.pubKey, orderBook, nip17Sender, marketStore::keepVersion, marketStore::keepUnconfirmed)

    init {
        orderBook.settle(marketStore.versions())
        marketStore.unconfirmed().forEach { order ->
            orderBook.add(order)
            orderBook.setConfirmed(order, false)
        }
        if (eagerBackgroundWork) scope.launch { orderActions.watchUnconfirmed() }
        orderBook.isKnown = { it in followingKeySet() || chatroomList.hasSentMessagesTo(ChatroomKey(setOf(it))) }
    }

    override suspend fun sendNip17EncryptedFile(template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>) {
        if (!isWriteable()) return
        nip17Sender.sendFile(template)
    }

    override suspend fun sendNip17PrivateMessage(template: EventTemplate<ChatMessageEvent>) {
        sendNip17PrivateMessage(template) {}
    }

    /**
     * [onSent] runs once the wraps are handed to the relays — right away when
     * the message is not mined, after the nonce search when it is — so the
     * composer can keep its draft for as long as the message only exists in
     * the mining queue. Returns the rumor and its wraps once handed to the relays; null when
     * nothing went out (NIP-17 off) or the wraps are still mining.
     */
    suspend fun sendNip17PrivateMessage(
        template: EventTemplate<ChatMessageEvent>,
        onSent: suspend () -> Unit,
    ): NIP17Factory.Result? = nip17Sender.sendMessage(template, onSent)

    /**
     * Puts the user's own NIP-17 message in its room now, in its sending state, before anything is
     * signed. The copy the self-wrap delivers later is this same rumor, so it lands on this note;
     * with a remote signer, the seals and wraps take seconds. [retry] re-runs the whole send from
     * the failed bubble.
     */
    private fun showOwnNip17Locally(
        rumor: BaseDMGroupEvent,
        retry: suspend () -> Unit,
    ) {
        // Before the note is indexed, so the bubble never renders a frame without its state.
        chatDeliveryTracker.markSending(rumor.id, retry)
        cache.justConsume(rumor, null, true)
        if (rumor is OrderMessageEvent) orderBook.add(rumor)
        val note = cache.getOrCreateNote(rumor.id)
        chatFeedToggles.admit(rumor) { chatroomList.add(rumor, note) }
    }

    /**
     * Publishes a kind-1 note privately: signs the template, then gift-wraps
     * the rumor to every p-tagged user plus a self-copy and sends each wrap
     * to the recipient's DM relays. Used for private replies (the parent's
     * author and participants are already p-tagged) and for private posts
     * (the Notify list is the audience). Nothing reaches public relays.
     *
     * [powOverrideDifficulty] is the composer chip's per-post override:
     * null follows the account's gift-wrap setting, 0 disables mining.
     * [onSent] runs once the wraps are handed to the relays (after mining,
     * when mined).
     */
    suspend fun sendPrivateNote(
        template: EventTemplate<TextNoteEvent>,
        powOverrideDifficulty: Int? = null,
        onSent: suspend () -> Unit = {},
    ) {
        if (!isWriteable()) return
        // Held while the signer works: the wraps are routed by these people's relay lists after it.
        cache.holding(cache.load(template.tags.taggedUserIds().toSet())) { sendHeldPrivateNote(template, powOverrideDifficulty, onSent) }
    }

    private suspend fun sendHeldPrivateNote(
        template: EventTemplate<TextNoteEvent>,
        powOverrideDifficulty: Int?,
        onSent: suspend () -> Unit,
    ) {
        val powDifficulty = powDifficultyFor(GiftWrapEvent.KIND, powOverrideDifficulty)
        if (powDifficulty != null) {
            // See sendNip17EncryptedFile: sign inline, queue only wrap mining.
            val senderNote = signer.sign(template)
            val recipients =
                senderNote
                    .mentions()
                    .map { it.pubKey }
                    .plus(signer.pubKey)
                    .toSet()
            val seals = PrivateWraps.seal(senderNote, recipients, signer)
            if (mineWrapsInBackground(seals.seals, seals.expirationDelta, powDifficulty, displayedNoteId = senderNote.id, onPublished = onSent)) return
        }

        broadcastPrivately(PrivateWraps.signAndWrap(template, template.tags.taggedUserIds(), signer))
        onSent()
    }

    override suspend fun sendGiftWraps(wraps: List<GiftWrapEvent>) {
        wraps.forEach { wrap ->
            val relayList = computeRelayListToBroadcast(wrap)
            client.publish(wrap, relayList)
        }
    }

    suspend fun broadcastPrivately(
        signedEvents: NIP17Factory.Result,
        onSent: suspend () -> Unit = {},
    ) {
        broadcastPrivately(signedEvents.wraps, signedEvents.msg.id, onSent)
        markDmRoomAsRead(signedEvents.msg)
    }

    /**
     * [displayedNoteId] is the inner rumor's id (the note the chat feed shows).
     * When present, each wrap registers with the delivery-ticks tracker — this is
     * the only place the recipient -> wrap -> target-relays mapping exists, before
     * the wraps are aliased onto a single note.
     */
    suspend fun broadcastPrivately(
        wraps: List<GiftWrapEvent>,
        displayedNoteId: HexKey? = null,
        onSent: suspend () -> Unit = {},
    ) {
        if (displayedNoteId != null) {
            // Before the note is indexed below, so the bubble never renders a
            // frame without its state. Republishing the wraps we already hold
            // is the whole retry: they are signed and sealed, so nothing has
            // to be rebuilt and the recipients' copies keep the ids they were
            // given.
            chatDeliveryTracker.markSending(displayedNoteId) {
                broadcastPrivately(wraps, displayedNoteId, onSent)
                onSent()
            }
        }

        val mine = wraps.filter { (it.recipientPubKey() == signer.pubKey) }

        mine.forEach { giftWrap ->
            cache.justConsumeMyOwnEvent(giftWrap)
        }

        val id = mine.firstOrNull()?.id
        val mineNote = if (id == null) null else cache.getNoteIfExists(id)

        // Unwrap and index the self-copy BEFORE the publish loop, not after it
        // and not via the newEventBundles batcher (up to ~1s): the bubble is
        // then on screen while the wraps are still going out, and acceptances
        // land directly on the rumor note the chat renders instead of parking
        // on the wrap. The batcher re-delivers this note later; the
        // processor's replay path and the chatroom add are both idempotent.
        mineNote?.let { newNotesPreProcessor.consume(it) }

        var published = false

        wraps.forEach { wrap ->
            // Creates an alias
            if (mineNote != null && wrap.recipientPubKey() != signer.pubKey) {
                cache.getOrAddAliasNote(wrap.id, mineNote)
            }

            val relayList = computeRelayListToBroadcast(wrap)

            if (displayedNoteId != null) {
                wrap.recipientPubKey()?.let { recipient ->
                    chatDeliveryTracker.trackWrap(
                        displayedNoteId = displayedNoteId,
                        recipient = recipient,
                        wrapId = wrap.id,
                        targetRelays = relayList,
                        isSelf = recipient == signer.pubKey,
                    )
                }
            }

            if (relayList.isNotEmpty()) published = true
            client.publish(wrap, relayList)
        }

        if (displayedNoteId != null) {
            // Every wrap resolved to an empty relay set, so nothing was sent
            // anywhere and no OK will ever arrive. That used to be invisible —
            // the bubble simply sat on a clock forever. Say so, and let the
            // retry re-publish the same wraps once the user has DM relays.
            if (published) {
                chatDeliveryTracker.markSent(displayedNoteId)
            } else {
                chatDeliveryTracker.markFailed(displayedNoteId)
            }
        }
    }

    /**
     * Sending a message into a DM room means the user has caught up with what the room
     * showed when they replied: advance the local read marker to the newest known message —
     * not just the sent one, whose local clock may lag behind a skew-ahead peer's — so the
     * unread indicators clear without requiring the conversation to be reopened
     * (#1286, #1287). No-op for private events that don't belong to a room (private notes,
     * reactions, deletions).
     */
    private fun markDmRoomAsRead(event: Event) {
        if (event is ChatroomKeyable) {
            val room = event.chatroomKey(signer.pubKey)
            val newestInRoom =
                chatroomList.rooms
                    .get(room)
                    ?.newestMessage
                    ?.createdAt() ?: 0L
            markAsRead(privateChatLastReadRoute(room), maxOf(event.createdAt, newestInRoom))
        }
    }

    // --- Marmot Group Messaging ---

    /**
     * The lock of the user's general status: like a list, each edit builds on the last one and is
     * stamped after it, so two quick edits can't land in the same second and the older one win.
     */
    private val statusEdits = Any()

    suspend fun createStatus(newStatus: String) {
        editList(statusEdits) { UserStatusAction.create(newStatus, signer) }
    }

    suspend fun publishCallSignaling(wrap: EphemeralGiftWrapEvent) {
        val relayList = computeRelayListToBroadcast(wrap)
        client.publish(wrap, relayList)
    }

    suspend fun updateStatus(
        oldStatus: AddressableNote,
        newStatus: String,
    ) {
        editList(statusEdits) { UserStatusAction.update(oldStatus, newStatus, signer) }
    }

    suspend fun deleteStatus(oldStatus: AddressableNote) {
        listEdits.edit(statusEdits, { UserStatusAction.clear(oldStatus, signer) }, ::cachedVersionCreatedAt, ::restamp) { cleared ->
            sendMyPublicAndPrivateOutbox(listOf(cleared, UserStatusAction.deletionOf(cleared, signer)))
        }
    }

    suspend fun publishNowPlaying(
        track: NowPlaying,
        expiration: Long,
    ) = sendMyPublicAndPrivateOutbox(UserStatusAction.createMusic(track, expiration, signer))

    suspend fun clearNowPlaying() = sendMyPublicAndPrivateOutbox(UserStatusAction.clearMusic(signer))

    suspend fun removeEmojiPack(emojiPack: Note) = editList(emoji) { emoji.removeEmojiPack(emojiPack) }

    /** Publishes the emoji list with its packs in [orderedPackIds] order (`kind:pubkey:d` ids). */
    suspend fun reorderEmojiPacks(orderedPackIds: List<String>) = editList(emoji) { emoji.reorderEmojiPacks(orderedPackIds) }

    /**
     * Adds [emojiPack] to the kind 10030 emoji list. Returns false, publishing nothing, when the
     * list is not on this device yet and no relay could say whether one exists: building on
     * nothing would publish a list holding only this pack, replacing the user's real one.
     */
    suspend fun addEmojiPack(emojiPack: Note): Boolean {
        if (!loadOwnEmojiListIfMissing()) return false
        editList(emoji) { emoji.addEmojiPack(emojiPack) }
        return true
    }

    /**
     * Before the first write of the kind 10030 on a device that has not received it (a fresh
     * login, or relays still connecting), fetches the newest version from the outbox. True when
     * the list is now in the cache, or when a relay answered and has none; false when nobody
     * answered, so a missing list cannot be told from a list that has not arrived.
     */
    private suspend fun loadOwnEmojiListIfMissing(): Boolean {
        if (emoji.getEmojiList() != null) return true
        return lookUpOwnReplaceable(EmojiListEvent.KIND, consume = { _, newest -> cache.justConsumeMyOwnEvent(newest) }) { emoji.getEmojiList() != null }
    }

    /**
     * The subscription list's [SubscribedMuteSetsListFinder]: the newest version on the outbox goes
     * into the cache as any relay's would, so the backup guard still sees it as another client's.
     */
    private suspend fun findSubscribedMuteSetsListIntoCache(): Boolean =
        lookUpOwnReplaceable(SubscribedMuteSetsListEvent.KIND, consume = { relay, newest -> cache.justConsume(newest, relay, wasVerified = true) }) {
            subscribedMuteSetsList.getSubscribedMuteSetsList() != null
        }

    /**
     * Asks the outbox for the account's own replaceable event of [kind], before a first write on
     * a device that has not received it (a fresh login, or relays still connecting): building on
     * nothing would replace the user's real one. The newest version that verifies goes to
     * [consume]; then true when [isLoaded]. With none, true only when a relay of the account's
     * own outbox answered, so a missing event can be told from one that has not arrived.
     */
    private suspend fun lookUpOwnReplaceable(
        kind: Int,
        consume: (NormalizedRelayUrl, Event) -> Unit,
        isLoaded: () -> Boolean,
    ): Boolean {
        val outbox = knownOutbox(kind) ?: return false
        val found = fetchNewestOwn(kind, outbox)
        val (relay, newest) =
            found.newest ?: run {
                if (!found.anyRelayAnswered) logNotLookedUp(kind) { "no outbox relay answered (asked=${outbox.size})" }
                return found.anyRelayAnswered
            }
        consume(relay, newest)
        return isLoaded()
    }

    /**
     * The relays the account writes to, for a lookup that may conclude it has no event of a kind.
     * While its relay list (kind 10002) is unknown, the outbox is the app's defaults standing in
     * for it, and a default relay answering "none" says nothing about the relays the account
     * writes to: so the relay list is looked for first. Found, its write relays are the outbox.
     * When a relay answers that the account has none, the defaults are its outbox (a key with no
     * relay list anywhere still writes somewhere). Null when no relay answered. [forKind] is the
     * kind the caller looks for, named in the log line when there is no outbox to ask.
     */
    private suspend fun knownOutbox(forKind: Int): Set<NormalizedRelayUrl>? {
        if (!nip65RelayList.isOwnListKnown()) {
            val relays = indexRelays() + Constants.eventFinderRelays
            val found = fetchNewestOwn(AdvertisedRelayListEvent.KIND, relays)
            val newest = found.newest
            if (newest == null) {
                if (!found.anyRelayAnswered) {
                    logNotLookedUp(forKind) { "no relay answered for the relay list, kind ${AdvertisedRelayListEvent.KIND} (asked=${relays.size})" }
                    return null
                }
            } else {
                cache.justConsume(newest.second, newest.first, wasVerified = true)
                if (!nip65RelayList.isOwnListKnown()) {
                    logNotLookedUp(forKind) { "the relay list found on ${newest.first.url} did not take" }
                    return null
                }
            }
        }
        return outboxRelays.current().ifEmpty {
            logNotLookedUp(forKind) { "the account has no outbox relay" }
            null
        }
    }

    // Under a tag of its own: the mute sets' and the emoji list's lookups both write it.
    private inline fun logNotLookedUp(
        kind: Int,
        why: () -> String,
    ) = Log.w(OWN_EVENT_LOOKUP_TAG) { "Own kind $kind not looked up: ${why()}" }

    private class OwnFetch(
        /** The newest version that verifies, and the relay that sent it. */
        val newest: Pair<NormalizedRelayUrl, Event>?,
        /** Whether any relay reached EOSE: without one, "no version" cannot be told from "not arrived". */
        val anyRelayAnswered: Boolean,
    )

    /** The newest verified event of [kind] by the account that [relays] hold, in one REQ. */
    private suspend fun fetchNewestOwn(
        kind: Int,
        relays: Set<NormalizedRelayUrl>,
    ): OwnFetch {
        if (relays.isEmpty()) return OwnFetch(newest = null, anyRelayAnswered = false)
        val filter = Filter(kinds = listOf(kind), authors = listOf(signer.pubKey), limit = 1)
        val result = client.fetchAllWithHooks(relays.associateWith { listOf(filter) }, idleTimeoutMs = 8_000) { _, _ -> true }
        // The fetch neither verifies nor stores: newest first (NIP-01's tie-break on the id), the first that verifies.
        val newest =
            result.events
                .filter { (_, event) -> event.kind == kind && event.pubKey == signer.pubKey }
                .sortedWith(compareByDescending<Pair<NormalizedRelayUrl, Event>> { it.second.createdAt }.thenBy { it.second.id })
                .firstOrNull { it.second.verify() }
        return OwnFetch(newest, result.anyRelayServed)
    }

    suspend fun createOwnedEmojiPack(
        title: String,
        description: String? = null,
        image: String? = null,
    ) = ownedEmojiPacks.createPack(title, description, image, this)

    suspend fun updateOwnedEmojiPackMetadata(
        dTag: String,
        newTitle: String,
        newDescription: String?,
        newImage: String?,
    ) = ownedEmojiPacks.updateMetadata(dTag, newTitle, newDescription, newImage, this)

    suspend fun addEmojiToOwnedPack(
        dTag: String,
        emoji: EmojiUrlTag,
        isPrivate: Boolean,
    ) = ownedEmojiPacks.addEmoji(dTag, emoji, isPrivate, this)

    suspend fun addEmojisToOwnedPack(
        dTag: String,
        emojis: List<EmojiUrlTag>,
        isPrivate: Boolean,
        onConflict: EmojiPackActions.OnConflict,
    ) = ownedEmojiPacks.addEmojis(dTag, emojis, isPrivate, onConflict, this)

    suspend fun removeEmojiFromOwnedPack(
        dTag: String,
        shortcode: String,
        isPrivate: Boolean,
    ) = ownedEmojiPacks.removeEmoji(dTag, shortcode, isPrivate, this)

    suspend fun deleteOwnedEmojiPack(dTag: String) = ownedEmojiPacks.deletePack(dTag, this)

    /** Publishes a new mute set of this account; the result carries it, so the caller has its address. */
    suspend fun createMuteSet(
        title: String,
        description: String?,
        initialWords: List<String> = emptyList(),
    ) = editMuteSet { ownedMuteSets.create(title, description, initialWords) }

    suspend fun renameMuteSet(
        identifier: String,
        title: String,
        description: String?,
    ) = editMuteSet { ownedMuteSets.rename(identifier, title, description) }

    /** A refused word ([MuteSetEditResult.WordRefused]) is neither signed nor sent. */
    suspend fun addWordToMuteSet(
        identifier: String,
        word: String,
    ) = editMuteSet { ownedMuteSets.addWord(identifier, word) }

    suspend fun removeWordFromMuteSet(
        identifier: String,
        word: String,
    ) = editMuteSet { ownedMuteSets.removeWord(identifier, word) }

    /** Like [delete] of a note: to the outbox and to every relay the set was seen on. */
    suspend fun deleteMuteSet(identifier: String) =
        editMuteSet(
            send = { deletion ->
                val setNote = cache.getAddressableNoteIfExists(MuteSetEvent.createAddress(signer.pubKey, identifier))
                client.publish(deletion, broadcaster.planner.computeDeletionRelays(listOfNotNull(setNote)))
                cache.justConsumeMyOwnEvent(deletion)
            },
        ) { ownedMuteSets.delete(identifier) }

    // Each edit builds on the version in the cache, and a remote signer can take seconds. Without
    // the lock, two edits started in that window (a double tap, words pasted in a loop) would both
    // build on the same version and one of them would be lost. Sending consumes the new version
    // into the cache before the lock is released, so the next edit builds on it, and the state reads
    // it from there at once instead of waiting for the cache's batcher. Subscription list
    // edits share the lock, so creating a set and subscribing to it run as one operation. On a
    // device with no copy of the subscription list, the outbox lookup runs under it too: the edit
    // must build on what it finds.
    private val muteSetEditLock = Mutex()

    private suspend fun <T : Event> editMuteSet(
        send: (T) -> Unit = { sendMyPublicAndPrivateOutbox(it) },
        edit: suspend () -> MuteSetEditResult<T>,
    ) = muteSetEditLock.withLock {
        logOwnSetFailure { edit() }.also {
            if (it is MuteSetEditResult.Signed) {
                send(it.event)
                ownedMuteSets.forceRefresh()
            }
        }
    }

    // An own set's edit throws what the signer threw up to the screen's launchSigner, which shows a
    // notice and, for a read-only key or a missing signer app, logs nothing. This is its line.
    private suspend inline fun <R> logOwnSetFailure(edit: () -> R): R = runCatchingCancellable(edit).onFailure { MuteSetsLog.failure("Own mute set edit not signed", it) }.getOrThrow()

    /**
     * Adds [address] to the subscription list, privately, and sends the list. The set's event does
     * not have to be in the cache. A signer that refuses or times out gives
     * [MuteSetSubscriptionResult.Failed], and nothing is sent.
     */
    suspend fun subscribeToMuteSet(
        address: Address,
        relayHint: NormalizedRelayUrl?,
    ): MuteSetSubscriptionResult = muteSetEditLock.withLock { subscribeToMuteSetLocked(address, relayHint) }

    /** Removes [address] from the subscription list and sends the list; the kind 10000 mute list is not touched. */
    suspend fun unsubscribeFromMuteSet(address: Address): MuteSetSubscriptionResult =
        muteSetEditLock.withLock {
            subscribedMuteSetsList.unsubscribe(address).also(::sendIfSigned)
        }

    /**
     * Publishes a new mute set, then subscribes to it: the editor's "Hide these for me too". The set
     * stays published when the subscription fails; [MuteSetCreation.Created.subscription] says so,
     * and retrying is an ordinary [subscribeToMuteSet]. One lock holds across both writes.
     */
    suspend fun createMuteSetAndSubscribe(
        title: String,
        description: String?,
        initialWords: List<String> = emptyList(),
    ): MuteSetCreation =
        muteSetEditLock.withLock {
            when (val created = logOwnSetFailure { ownedMuteSets.create(title, description, initialWords) }) {
                is MuteSetEditResult.Signed -> {
                    sendMyPublicAndPrivateOutbox(created.event)
                    ownedMuteSets.forceRefresh()
                    val subscription = subscribeToMuteSetLocked(created.event.address(), userProfile().bestRelayHint())
                    // The failure itself was logged where it happened. No d tag: the set is a subscribed one now.
                    if (subscription is MuteSetSubscriptionResult.Failed) Log.i(MuteSetsLog.TAG, "New own mute set published, but subscribing to it failed: it stays published and hides nothing")
                    MuteSetCreation.Created(created.event, subscription)
                }

                else -> {
                    MuteSetCreation.NotCreated(created)
                }
            }
        }

    private suspend fun subscribeToMuteSetLocked(
        address: Address,
        relayHint: NormalizedRelayUrl?,
    ): MuteSetSubscriptionResult = subscribedMuteSetsList.subscribe(address, relayHint).also(::sendIfSigned)

    private fun sendIfSigned(result: MuteSetSubscriptionResult) {
        if (result is MuteSetSubscriptionResult.Signed) sendMyPublicAndPrivateOutbox(result.event)
    }

    suspend fun addToGallery(
        idHex: HexKey,
        url: String,
        relay: NormalizedRelayUrl?,
        blurhash: String?,
        dim: DimensionTag?,
        hash: String?,
        mimeType: String?,
        thumbhash: String? = null,
        image: String? = null,
    ) {
        // A public kind 1163 that e-tags the note and copies the media's url, hash and size.
        val source = cache.getNoteIfExists(idHex)
        if (source != null && (refusesPrivateNote(source, "add to the gallery") || source.event is GiftWrapEvent || source.event is SealEvent)) return
        val template =
            ProfileGalleryTemplates.entry(idHex, url, relay, blurhash, dim, hash, mimeType, thumbhash, image)

        val event = signer.sign(template)
        sendMyPublicAndPrivateOutbox(event)
    }

    suspend fun removeFromGallery(note: Note) {
        delete(note)
    }

    suspend fun addGitRepositoryBookmark(note: AddressableNote) {
        if (!isWriteable()) return
        editList(gitRepositoryListState) { gitRepositoryListState.addRepository(note) }
    }

    suspend fun removeGitRepositoryBookmark(note: AddressableNote) {
        if (!isWriteable()) return
        editList(gitRepositoryListState) { gitRepositoryListState.removeRepository(note) }
    }

    suspend fun addBookmark(
        note: Note,
        isPrivate: Boolean,
    ) {
        if (!isWriteable() || note.isDraft()) return
        // A private bookmark is encrypted into the list; a public one names the note in its tags.
        if (!isPrivate && refusesPrivateNote(note, "bookmark publicly")) return

        editList(bookmarkState) { bookmarkState.addBookmark(note, isPrivate) }
    }

    suspend fun removeBookmark(
        note: Note,
        isPrivate: Boolean,
    ) {
        if (!isWriteable() || note.isDraft()) return

        editList(bookmarkState) { bookmarkState.removeBookmark(note, isPrivate) }
    }

    suspend fun removeBookmark(note: Note) {
        if (!isWriteable() || note.isDraft()) return

        editList(bookmarkState) { bookmarkState.removeBookmark(note) }
    }

    suspend fun removeDeletedBookmarks(
        deletedEventIds: Set<String>,
        deletedAddresses: Set<Address>,
    ) {
        if (!isWriteable()) return
        editList(bookmarkState) { bookmarkState.removeDeletedBookmarks(deletedEventIds, deletedAddresses) }
    }

    suspend fun removeDeletedOldBookmarks(
        deletedEventIds: Set<String>,
        deletedAddresses: Set<Address>,
    ) {
        if (!isWriteable()) return
        editList(oldBookmarkState) { oldBookmarkState.removeDeletedBookmarks(deletedEventIds, deletedAddresses) }
    }

    /** Takes [note] out of the old (kind 30001) bookmark list's private or public part. */
    suspend fun removeOldBookmark(
        note: Note,
        isPrivate: Boolean,
    ) {
        if (!isWriteable()) return
        editList(oldBookmarkState) { oldBookmarkState.removeBookmark(note, isPrivate) }
    }

    /**
     * Publishes a NIP-09 deletion of the whole old (kind 30001) bookmark list. False when there is
     * none to delete. Under the list's edit lock, so a removal or a Move All still signing lands
     * first: the deletion then names the version it made and is stamped after it, instead of
     * leaving a newer version alive or a migration reading a list already gone.
     */
    suspend fun deleteOldBookmarkList(): Boolean {
        if (!isWriteable()) return false
        var deleted = false
        // The lock takes an edit that yields a new version; a deletion yields none, so it runs
        // inside the build, which returns null.
        editList(oldBookmarkState) {
            if (oldBookmarkState.getBookmarkList() != null) deleted = delete(oldBookmarkState.bookmarkList)
            null
        }
        return deleted
    }

    /**
     * Creates a bookmark event without sending it.
     * Returns the event and target relays for tracked broadcasting.
     */
    suspend fun createAddBookmarkEvent(
        note: Note,
        isPrivate: Boolean,
    ): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!isWriteable() || note.isDraft()) return null

        val event = editListTracked(bookmarkState) { bookmarkState.addBookmark(note, isPrivate) } ?: return null
        val relays = outboxRelays.flow.value

        return event to relays
    }

    /**
     * Creates a remove bookmark event without sending it.
     * Returns the event and target relays for tracked broadcasting.
     */
    suspend fun createRemoveBookmarkEvent(
        note: Note,
        isPrivate: Boolean,
    ): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!isWriteable() || note.isDraft()) return null

        val event = editListTracked(bookmarkState) { bookmarkState.removeBookmark(note, isPrivate) } ?: return null
        val relays = outboxRelays.flow.value

        return event to relays
    }

    /**
     * Consumes a bookmark event into local cache.
     * Called when tracked broadcasting succeeds.
     */
    fun consumeBookmarkEvent(event: Event) {
        cache.justConsumeMyOwnEvent(event)
    }

    suspend fun migrateOldBookmarksToNew() {
        if (!isWriteable()) return
        // The old list's lock first, then the new one's: a delete of the old list waits for the
        // copy to finish instead of removing it from under the build. No path takes them the
        // other way around.
        editList(oldBookmarkState) {
            editList(bookmarkState) { migratedBookmarkList() }
            null
        }
    }

    /** The bookmark list with the old list's items added, or null when there is nothing to move. */
    private suspend fun migratedBookmarkList(): BookmarkListEvent? {
        val oldList = oldBookmarkState.getBookmarkList() ?: return null
        return BookmarkMigration.merge(oldList, bookmarkState.getBookmarkList(), signer)
    }

    suspend fun addPin(note: Note) {
        if (!isWriteable() || note.isDraft()) return
        if (refusesPrivateNote(note, "pin")) return

        editList(pinState) { pinState.addPin(note) }
    }

    suspend fun removePin(note: Note) {
        if (!isWriteable() || note.isDraft()) return

        editList(pinState) { pinState.removePin(note) }
    }

    suspend fun removeDeletedPins(deletedNotes: Set<Note>) {
        if (!isWriteable()) return

        editList(pinState) { pinState.removeDeletedPins(deletedNotes) }
    }

    suspend fun createAddPinEvent(note: Note): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!isWriteable() || note.isDraft()) return null

        val event = editListTracked(pinState) { pinState.addPin(note) } ?: return null
        val relays = outboxRelays.flow.value

        return event to relays
    }

    suspend fun createRemovePinEvent(note: Note): Pair<Event, Set<NormalizedRelayUrl>>? {
        if (!isWriteable() || note.isDraft()) return null

        val event = editListTracked(pinState) { pinState.removePin(note) } ?: return null
        val relays = outboxRelays.flow.value

        return event to relays
    }

    fun consumePinEvent(event: Event) {
        cache.justConsumeMyOwnEvent(event)
    }

    suspend fun createAuthEvent(
        relay: NormalizedRelayUrl,
        challenge: String,
    ): RelayAuthEvent = RelayAuthEvent.create(relay, challenge, signer)

    /**
     * NIP-FA's Editing: read the newest kind 12000 from the user's write relays before rewriting
     * it, so a key added on another device survives. Starting from nothing because the relays
     * could not be read would delete the user's other keys, so then nothing is written.
     */
    private suspend fun readAgentKeysBeforeWriting() {
        client.readAgentKeysForRewrite(agentKeyWriteRelays(), signer.pubKey, agentKeys.getAgentKeyEvent()) { event, relay ->
            cache.justConsume(event, relay, wasVerified = true)
        }
    }

    /**
     * The user's NIP-65 write relays, where NIP-FA reads and writes the keys: never a default or
     * a bootstrap relay. A fresh login may not hold the list yet ("no list" and "not loaded yet"
     * look the same), so it is asked of the bootstrap relays first; still none, there are none.
     */
    private suspend fun agentKeyWriteRelays(): Set<NormalizedRelayUrl> {
        nip65RelayList.nip65Event(nip65RelayList.nip65ListNote)?.let { return it.allWriteRelaysNorm()?.toSet().orEmpty() }
        val found =
            client.fetchOwnRelayList(indexerRelayList.flow.value + Constants.eventFinderRelays, signer.pubKey) { event, relay ->
                cache.justConsume(event, relay, wasVerified = true)
            }
        return found?.allWriteRelaysNorm()?.toSet().orEmpty()
    }

    /**
     * Saves, re-orders and removes AI agent keys one edit at a time, with the edit's progress in
     * its state: the settings screen shows it, and leaving the screen never drops a save halfway.
     */
    val agentKeyEditor =
        AgentKeyEditor(
            scope = scope,
            readBeforeWriting = ::readAgentKeysBeforeWriting,
            rewrite = { kind, key ->
                when (kind) {
                    AgentKeyEditKind.SAVE -> agentKeys.add(key)
                    AgentKeyEditKind.MAKE_DEFAULT -> agentKeys.setPreferred(key)
                    AgentKeyEditKind.REMOVE -> agentKeys.remove(key)
                }
            },
            current = { agentKeys.getAgentKeyEvent() },
            keepHere = { cache.justConsumeMyOwnEvent(it) },
            // To the same relays the read came from (NIP-FA, Editing).
            publish = { client.publishAndConfirm(it, agentKeyWriteRelays(), untilFirstAccept = true) },
        )

    /** Saves [key] as the preferred AI agent key (adding it if new) and publishes the event. */
    suspend fun addAgentKey(key: AgentKeyTag) = agentKeyEditor.run(AgentKeyEditKind.SAVE, key)

    suspend fun setPreferredAgentKey(key: AgentKeyTag) = agentKeyEditor.run(AgentKeyEditKind.MAKE_DEFAULT, key)

    suspend fun removeAgentKey(key: AgentKeyTag) = agentKeyEditor.run(AgentKeyEditKind.REMOVE, key)

    suspend fun hideWord(word: String) {
        editList(muteList) { muteList.hideWord(word) }
    }

    suspend fun showWord(word: String) {
        editList(blockPeopleList) { blockPeopleList.showWord(word) }
        editList(muteList) { muteList.showWord(word) }
    }

    suspend fun hideHashtag(hashtag: String) {
        editList(muteList) { muteList.hideHashtag(hashtag) }
    }

    suspend fun showHashtag(hashtag: String) {
        editList(muteList) { muteList.showHashtag(hashtag) }
    }

    suspend fun hideUser(pubkeyHex: HexKey) {
        // Optimistic: hidden now, not after the private mute list is decrypted, edited, encrypted
        // and signed. Back if that fails; otherwise hidden until the decrypted list names them,
        // so the feeds don't show them again for the moment in between. An unmute of them still
        // waiting for its lists ends here: it would otherwise win over this hide.
        hiddenUsers.endShow(pubkeyHex)
        hiddenUsers.beginHide(pubkeyHex)
        try {
            editList(muteList) { muteList.hideUser(pubkeyHex) }
        } catch (e: Throwable) {
            hiddenUsers.endHide(pubkeyHex)
            throw e
        }
        scope.launch {
            withTimeoutOrNull(PENDING_HIDE_TIMEOUT_MS) { hiddenUsers.awaitMuted(pubkeyHex) }
            hiddenUsers.endHide(pubkeyHex)
        }
    }

    /** [hideUser] for several people, in one edit of the mute list: all of them are muted, or none. */
    suspend fun hideUsers(pubkeys: List<HexKey>) {
        if (pubkeys.isEmpty()) return
        pubkeys.forEach {
            hiddenUsers.endShow(it)
            hiddenUsers.beginHide(it)
        }
        try {
            editList(muteList) { muteList.hideUsers(pubkeys) }
        } catch (e: Throwable) {
            pubkeys.forEach { hiddenUsers.endHide(it) }
            throw e
        }
        pubkeys.forEach { pubkeyHex ->
            scope.launch {
                withTimeoutOrNull(PENDING_HIDE_TIMEOUT_MS) { hiddenUsers.awaitMuted(pubkeyHex) }
                hiddenUsers.endHide(pubkeyHex)
            }
        }
    }

    /**
     * Nicknames a user by publishing the account's kind:30382 contact card about
     * them, with the petname, summary and their custom emoji mappings NIP-44
     * encrypted in the content. `null` clears a field. Goes out through the
     * account's extended outbox relays.
     */
    suspend fun updateUserAssertionPetName(
        pubkeyHex: HexKey,
        petName: String?,
        summary: String?,
    ) = editContactCard(pubkeyHex) { userAssertions.updatePetNameAndSummary(pubkeyHex, petName, summary) }

    /** A nickname and a spam mark share one card, so their edits take turns like a list's. */
    private suspend fun editContactCard(
        pubkeyHex: HexKey,
        build: suspend () -> Event?,
    ) = editList(userAssertions.createCardAddress(pubkeyHex), build)

    suspend fun showUser(pubkeyHex: HexKey) {
        // Optimistic: shown now, not after both lists are decrypted, edited, encrypted and signed.
        // Hidden again if that fails; otherwise shown until neither decrypted list names them.
        hiddenUsers.endHide(pubkeyHex)
        hiddenUsers.beginShow(pubkeyHex)
        val wasFlaggedAsSpam = hiddenUsers.isHidden(pubkeyHex)
        if (wasFlaggedAsSpam) spamFlags.clear(pubkeyHex)
        try {
            coroutineScope {
                launch { editList(blockPeopleList) { blockPeopleList.showUser(pubkeyHex) } }
                launch { editList(muteList) { muteList.showUser(pubkeyHex) } }
            }
        } catch (e: Throwable) {
            hiddenUsers.endShow(pubkeyHex)
            throw e
        }
        scope.launch {
            withTimeoutOrNull(PENDING_HIDE_TIMEOUT_MS) { hiddenUsers.awaitShown(pubkeyHex) }
            hiddenUsers.endShow(pubkeyHex)
        }
        if (wasFlaggedAsSpam) publishNotSpam(pubkeyHex)
    }

    /**
     * Saves that the user cleared [pubkeyHex] of spam on their contact card, encrypted, so the
     * filter skips them after a restart and on other devices. Without a key to sign it, or if this
     * fails, they stay cleared for this session.
     */
    private suspend fun publishNotSpam(pubkeyHex: HexKey) {
        if (!isWriteable()) return
        editContactCard(pubkeyHex) { userAssertions.markNotSpam(pubkeyHex) }
    }

    suspend fun showUsers(pubkeys: List<HexKey>) {
        if (pubkeys.isEmpty()) return
        // Before the lists, as in [showUser]: clearing a flag needs no key, so an account that
        // can't sign the lists still clears it for this session.
        val flagged = pubkeys.filter { hiddenUsers.isHidden(it) }
        flagged.forEach { spamFlags.clear(it) }

        editList(blockPeopleList) { blockPeopleList.showUsers(pubkeys) }
        editList(muteList) { muteList.showUsers(pubkeys) }

        // One refused signature doesn't cost the others their mark.
        var failure: Exception? = null
        flagged.forEach {
            try {
                publishNotSpam(it)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failure = failure ?: e
            }
        }
        failure?.let { throw it }
    }

    suspend fun showWords(words: List<String>) {
        if (words.isEmpty()) return
        editList(blockPeopleList) { blockPeopleList.showWords(words) }
        editList(muteList) { muteList.showWords(words) }
    }

    suspend fun muteThread(rootHex: HexKey) {
        if (isThreadMutedByAccount(rootHex)) return
        editList(muteList) { muteList.hideThread(rootHex) }
    }

    suspend fun unmuteThread(rootHex: HexKey) {
        if (!isThreadMutedByAccount(rootHex)) return
        editList(muteList) { muteList.showThread(rootHex) }
    }

    fun resolveThreadRoot(note: Note): HexKey = note.event?.threadRootIdOrSelf() ?: note.idHex

    fun isThreadMuted(rootHex: HexKey): Boolean = hiddenUsers.flow.value.isThreadMuted(rootHex)

    /** [isThreadMuted] by the account's own list, not by a subscribed mute set: what an unmute undoes. */
    fun isThreadMutedByAccount(rootHex: HexKey): Boolean = hiddenUsers.flow.value.isThreadMutedByAccount(rootHex)

    /** Where a content-discovery request to [dvm] goes, and so where its reply is heard. */
    fun relaysForDvmRequest(dvm: User): Set<NormalizedRelayUrl> = dvmRequestRelays(dvm, cache.relayHints::hintsForKey)

    suspend fun requestDVMContentDiscovery(
        dvmPublicKey: User,
        onReady: (event: DvmContentDiscoveryRequestEvent, relays: Set<NormalizedRelayUrl>) -> Unit,
    ) {
        val relays = nip65RelayList.inboxFlow.value.toSet()
        val request = signer.sign(DvmTemplates.contentDiscovery(dvmPublicKey.pubkeyHex, signer.pubKey, relays))

        val relayList = relaysForDvmRequest(dvmPublicKey)

        cache.justConsumeMyOwnEvent(request)
        onReady(request, relayList)
        delay(100)
        client.publish(request, relayList)
    }

    fun cachedDecryptContent(note: Note): String? = cachedDecryptContent(note.event)

    fun cachedDecryptContent(event: Event?): String? {
        if (event == null) return null

        return if (isWriteable()) {
            when {
                event is EncryptedDmEvent -> privateDMDecryptionCache.cachedDM(event)
                event is ZapRequestEvent && event.isPrivateZap() -> privateZapsDecryptionCache.cachedPrivateZap(event)?.content
                event is DraftWrapEvent -> draftsDecryptionCache.preCachedDraft(event)?.content
                else -> event.content
            }
        } else {
            // A read-only (npub-only) account holds no key, so nothing above can run. Returning
            // `content` verbatim would push the raw NIP-04/NIP-44 base64 blob straight into the
            // UI (chat bubbles, Messages previews, ...). Callers treat null as "not readable".
            if (event.hasEncryptedContent()) null else event.content
        }
    }

    suspend fun decryptContent(note: Note): String? {
        val event = note.event
        return when {
            event is EncryptedDmEvent && isWriteable() -> {
                privateDMDecryptionCache.decryptDM(event)
            }

            event is ZapRequestEvent && isWriteable() -> {
                if (event.isPrivateZap()) {
                    if (isWriteable()) {
                        privateZapsDecryptionCache.decryptPrivateZap(event)?.content
                    } else {
                        null
                    }
                } else {
                    event.content
                }
            }

            event is DraftWrapEvent && isWriteable() -> {
                draftsDecryptionCache.cachedDraft(event)?.content
            }

            // Encrypted kinds that reached here did so because this account is not writeable
            // (every branch above is gated on isWriteable). Their `content` is ciphertext —
            // hand back null rather than let the blob render. See cachedDecryptContent.
            event != null && event.hasEncryptedContent() -> {
                null
            }

            else -> {
                event?.content
            }
        }
    }

    suspend fun decryptZapOrNull(event: ZapRequestEvent): PrivateZapEvent? = if (event.isPrivateZap() && isWriteable()) privateZapsDecryptionCache.decryptPrivateZap(event) else null

    fun isAllHidden(users: Set<HexKey>): Boolean = users.all { isHidden(it) }

    override fun isHidden(user: User) = isHidden(user.pubkeyHex)

    fun isHidden(userHex: String): Boolean = hiddenUsers.flow.value.isUserHidden(userHex)

    /** [isHidden] by the account or its spam filter, not by a subscribed mute set: what an unblock undoes. */
    fun isHiddenByAccount(userHex: String): Boolean = hiddenUsers.flow.value.isUserHiddenByAccount(userHex)

    override fun followingKeySet(): Set<HexKey> = kind3FollowList.flow.value.authors

    /**
     * A note in a Concord community this account has joined. Notes keep a gatherer reference
     * from every account and community that ever touched them, so membership is checked here.
     */
    fun isInJoinedConcordCommunity(note: Note?): Boolean =
        // Not inGatherers: a post's likes, boosts, zaps and replies are all in that, and the
        // notifications ask this about the liked post for each like, so a viral post was quadratic.
        note?.roomGatherers()?.any { g ->
            g is ConcordChannel && concordSessions.sessionFor(g.channelId.communityId) != null
        } == true

    /**
     * A Concord message in a joined community, or a reaction/repost to one (those are not
     * attached to the channel themselves, so they are recognized through their target).
     */
    fun isConcordActivity(note: Note): Boolean {
        if (isInJoinedConcordCommunity(note)) return true
        val event = note.event
        return (event is ReactionEvent || event is RepostEvent || event is GenericRepostEvent) && isInJoinedConcordCommunity(note.replyTo?.lastOrNull())
    }

    /** True only when a trust network is active and [pubkey] is not in it (see [TrustVerdicts]). */
    fun isOutsideTrustNetwork(pubkey: HexKey): Boolean = currentTrustVerdicts().isOutside(pubkey)

    /**
     * [isKnownChatroom] for a room that may not be loaded yet (a push that beat it): then the
     * same rule is applied to [sender], the only member the message vouches for. The room's
     * other members are whoever the sender chose to tag, so a stranger tagging a follow (or a
     * well-ranked key) must not make the room Known.
     */
    fun isKnownChatroom(
        key: ChatroomKey,
        sender: HexKey,
    ): Boolean {
        val room = chatroomList.rooms.get(key)
        if (room != null) return isKnownChatroom(key, room)
        if (chatroomList.hasSentMessagesTo(key) || key in settings.syncedSettings.chats.pinnedChatrooms.value) return true
        if (sender in followingKeySet()) return true
        val verdicts = currentTrustVerdicts()
        return verdicts.isActive && verdicts.passes(sender)
    }

    /**
     * Whether a private chat room belongs in Known rather than New Requests: a sender is
     * followed or (when a trust network is active) in the network, this account has written to
     * the room, or the user pinned it (an explicit "I know this conversation"). The single rule
     * for the DM tabs and DM notifications, in-app and push.
     */
    fun isKnownChatroom(
        key: ChatroomKey,
        room: Chatroom,
        followingKeySet: Set<HexKey> = followingKeySet(),
    ): Boolean {
        if (room.senderIntersects(followingKeySet) || chatroomList.hasSentMessagesTo(key)) return true
        if (key in settings.syncedSettings.chats.pinnedChatrooms.value) return true
        val verdicts = currentTrustVerdicts()
        return verdicts.isActive && room.activeSenders.any { verdicts.passes(it.pubkeyHex) }
    }

    fun isAcceptable(user: User): Boolean {
        if (userProfile().pubkeyHex == user.pubkeyHex) {
            return true
        }

        if (user.pubkeyHex in followingKeySet()) {
            return true
        }

        if (!settings.syncedSettings.security.warnAboutPostsWithReports.value) {
            if (isHidden(user)) return false

            val reports = user.reportsOrNull() ?: return true

            return reports.reportsBy(userProfile()).isEmpty() // if user has not reported this post
        }

        if (isHidden(user)) return false

        val reports = user.reportsOrNull() ?: return true
        val reportWarningThreshold =
            settings.syncedSettings.security.reportWarningThreshold.value
                .coerceAtLeast(1)

        // if user hasn't hided this author
        return reports.reportsBy(userProfile()).isEmpty() &&
            // if user has not reported this post
            reports.countReportAuthorsBy(followingKeySet()) < reportWarningThreshold
    }

    private fun isAcceptableDirect(note: Note): Boolean {
        if (!settings.syncedSettings.security.warnAboutPostsWithReports.value) {
            return !note.hasReportsBy(userProfile())
        }
        val reportWarningThreshold =
            settings.syncedSettings.security.reportWarningThreshold.value
                .coerceAtLeast(1)
        return !note.hasReportsBy(userProfile()) &&
            // if user has not reported this post
            note.countReportAuthorsBy(followingKeySet()) < reportWarningThreshold
    }

    fun isDecryptedContentHidden(noteEvent: EncryptedDmEvent): Boolean {
        val matcher = hiddenUsers.flow.value.hiddenWordsMatcher
        if (matcher.isEmpty) return false
        return privateDMDecryptionCache.cachedDM(noteEvent)?.let { matcher.matches(it) } == true
    }

    fun isFollowing(user: User): Boolean = user.pubkeyHex in followingKeySet()

    fun isFollowing(user: HexKey): Boolean = user in followingKeySet()

    fun isKnown(user: User): Boolean = user.pubkeyHex in allFollows.flow.value.authors

    fun isKnown(user: HexKey): Boolean = user in allFollows.flow.value.authors

    fun maxHashtagLimit(): Int = settings.syncedSettings.security.maxHashtagLimit.value

    fun hasExcessiveHashtags(note: Note): Boolean {
        val limit = maxHashtagLimit()
        return limit > 0 && note.event?.hasMoreHashtagsThan(limit) == true
    }

    fun hideRepliesFasterThanSeconds(): Int = settings.syncedSettings.security.hideRepliesFasterThanSeconds.value

    /**
     * True when [note] is a stranger's reply posted no more than [hideRepliesFasterThanSeconds]
     * after its direct parent: likely a bot. My own replies and my follows' never count, nor do
     * private conversations: DMs and Marmot or Buzz DM groups. A parent not loaded yet can't be
     * judged, so the reply shows until it is.
     */
    fun isTooFastReply(note: Note): Boolean {
        val limit = hideRepliesFasterThanSeconds()
        val parentId = tooFastParentId(note, limit) ?: return false
        val parentEvent = tooFastParent(note, parentId)?.event ?: return false
        return TooFastReplies.isTooFast(note.event ?: return false, parentEvent, limit)
    }

    /** True when [isTooFastReply] would judge [note] but cannot yet: the parent it replies to has not loaded. */
    fun isTooFastReplyAwaitingParent(note: Note): Boolean {
        val parentId = tooFastParentId(note, hideRepliesFasterThanSeconds()) ?: return false
        return tooFastParent(note, parentId)?.event == null
    }

    /** The id of [note]'s direct parent when [isTooFastReply] applies to [note] at all, else null. */
    private fun tooFastParentId(
        note: Note,
        limit: Int,
    ): HexKey? {
        if (limit <= 0) return null
        val event = note.event ?: return null
        if (event.pubKey == signer.pubKey || event.pubKey in followingKeySet()) return null
        val parentId = TooFastReplies.directParentId(event) ?: return null
        if (note.roomGatherers().any { it is MarmotGroupChatroom }) return null
        if (event is ChatEvent && LocalCache.getRelayGroupChannelForContent(note)?.event?.isBuzzDm() == true) return null
        return parentId
    }

    private fun tooFastParent(
        note: Note,
        parentId: HexKey,
    ): Note? = note.replyTo?.firstOrNull { it.idHex == parentId } ?: LocalCache.getNoteIfExists(parentId)

    /**
     * True when the thread screen leaves [reply] out: a muted or blocked author, a spammer, a
     * muted thread, a hidden word or hashtag, sensitive content the user hides, or a stranger's
     * reply that came [too fast][isTooFastReply].
     */
    fun isHiddenReply(
        reply: Note,
        hidden: LiveHiddenUsers,
    ): Boolean = reply.isHiddenFor(hidden) || isTooFastReply(reply)

    /**
     * True if [note] is a Concord channel message whose author is banned in that
     * community's current fold. Bans are per-community (not global mutes), so they
     * are enforced here at read time — the same "filter, don't delete" approach the
     * rest of the app uses. A ban that arrives after a message is applied on the
     * next feed pass.
     */
    private fun isConcordBanned(note: Note): Boolean {
        val channel = note.roomGatherers().firstNotNullOfOrNull { it as? ConcordChannel } ?: return false
        val author = note.author?.pubkeyHex ?: note.event?.pubKey ?: return false
        val authority =
            concordSessions
                .sessionFor(channel.channelId.communityId)
                ?.state
                ?.value
                ?.authority ?: return false
        return authority.isBanned(author)
    }

    override fun isAcceptable(note: Note): Boolean {
        if (isConcordBanned(note)) return false
        if (isConcordExpired(note) || isUnbelievedConcordTimerNotice(note)) return false
        val pendingDeletes = hiddenUsers.flow.value.pendingDeletedNotes
        if (pendingDeletes.isNotEmpty() && note.idHex in pendingDeletes) return false
        val mutedThreads = hiddenUsers.flow.value.mutedThreads
        if (mutedThreads.isNotEmpty() && mutedThreads.contains(resolveThreadRoot(note))) return false
        return note.author?.let { isAcceptable(it) } ?: true &&
            // if user hasn't hided this author
            isAcceptableDirect(note) &&
            !hasExcessiveHashtags(note) &&
            !isTooFastReply(note) &&
            (
                (note.event !is RepostEvent && note.event !is GenericRepostEvent) ||
                    (
                        note.replyTo?.firstOrNull { isAcceptableDirect(it) } !=
                            null
                    )
            ) // is not a reaction about a blocked post
    }

    fun getRelevantReports(note: Note): Set<Note> {
        val innerReports =
            if (note.event is RepostEvent || note.event is GenericRepostEvent) {
                note.replyTo?.flatMap { getRelevantReports(it) } ?: emptyList()
            } else {
                emptyList()
            }

        return (
            note.reportsBy(kind3FollowList.flow.value.authorsPlusMe) +
                (note.author?.reportsOrNull()?.reportsBy(kind3FollowList.flow.value.authorsPlusMe) ?: emptyList()) +
                innerReports
        ).toSet()
    }

    suspend fun saveDMRelayList(dmRelays: List<NormalizedRelayUrl>) = sendLiterallyEverywhere(dmRelayList.saveRelayList(dmRelays))

    suspend fun saveKeyPackageRelayList(keyPackageRelays: List<NormalizedRelayUrl>) {
        val oldRelays = keyPackageRelayList.flow.value
        val newRelays = keyPackageRelays.toSet()
        sendLiterallyEverywhere(keyPackageRelayList.saveRelayList(keyPackageRelays))
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(myKeyPackageEvents(), addedRelays)
        }
    }

    suspend fun savePrivateOutboxRelayList(relays: List<NormalizedRelayUrl>) {
        val oldRelays = privateStorageRelayList.flow.value
        val newRelays = relays.toSet()
        sendMyPublicAndPrivateOutbox(privateStorageRelayList.saveRelayList(relays))
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(accountSettingsEvents(), addedRelays)
        }
    }

    /**
     * [shown] is what the user was looking at when they edited: a private relay that wasn't in it,
     * since the signer had not decrypted it, stays instead of counting as removed. Null means all of it.
     */
    suspend fun saveSearchRelayList(
        searchRelays: List<NormalizedRelayUrl>,
        shown: Set<NormalizedRelayUrl>? = null,
    ) {
        val oldRelays = searchRelayList.flowNoDefaults.value
        val unseen = if (shown == null) emptyList() else searchRelayList.listedRelays().filter { it !in shown && it !in searchRelays }
        val newRelays = searchRelays.toSet()
        sendMyPublicAndPrivateOutbox(searchRelayList.saveRelayList(searchRelays + unseen))
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(
                listOfNotNull(userMetadata.getUserMetadataEvent()),
                addedRelays,
            )
        }
    }

    /** Publishes the user's GRASP servers (kind 10317); from then on only these are asked for repositories. */
    suspend fun saveGraspRelayList(relays: List<NormalizedRelayUrl>) = sendMyPublicAndPrivateOutbox(graspRelayList.saveRelayList(relays))

    /** Publishes the user's app catalog relays (kind 10067); from then on only these are asked for apps. */
    suspend fun saveAppCatalogRelayList(
        relays: List<NormalizedRelayUrl>,
        shown: Set<NormalizedRelayUrl>? = null,
    ) = sendMyPublicAndPrivateOutbox(appCatalogRelayList.saveRelayList(relays, shown))

    suspend fun saveIndexerRelayList(trustedRelays: List<NormalizedRelayUrl>) {
        val oldRelays = indexerRelayList.flowNoDefaults.value
        val newRelays = trustedRelays.toSet()
        sendMyPublicAndPrivateOutbox(indexerRelayList.saveRelayList(trustedRelays))
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(
                listOfNotNull(
                    userMetadata.getUserMetadataEvent(),
                    kind3FollowList.getFollowListEvent(),
                ),
                addedRelays,
            )
        }
    }

    suspend fun saveBroadcastRelayList(trustedRelays: List<NormalizedRelayUrl>) {
        val oldRelays = broadcastRelayList.flow.value
        val newRelays = trustedRelays.toSet()
        sendMyPublicAndPrivateOutbox(broadcastRelayList.saveRelayList(trustedRelays))
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(accountSettingsEvents(), addedRelays)
        }
    }

    suspend fun saveLocalRelayList(relays: List<NormalizedRelayUrl>) {
        val oldRelays = localRelayList.flow.value
        val newRelays = relays.toSet()
        localRelayList.saveRelayList(relays) {}
        // Only relays that joined lack these; the rest already hold them, and a removal needs nothing.
        val addedRelays = newRelays - oldRelays
        if (addedRelays.isNotEmpty()) {
            republishEventsTo(accountSettingsEvents(), addedRelays)
            // A new local relay starts empty: copy the account's history once the list includes it,
            // and the profiles and relay lists of every user the app already knows.
            // Bounded: removed again before the list caught up, it would wait forever.
            scope.launch {
                val listed = withTimeoutOrNull(10_000) { localRelayList.flow.first { it.containsAll(addedRelays) } }
                if (listed != null) {
                    localRelaySync.syncNow()
                    (client as? LocalRelayCopyClient)?.copyUserInfo(cachedUserInfo(cache), addedRelays)
                }
            }
        }
    }

    suspend fun saveProxyRelayList(trustedRelays: List<NormalizedRelayUrl>) = editList(proxyRelayList) { proxyRelayList.saveRelayList(trustedRelays) }

    suspend fun saveTrustedRelayList(trustedRelays: List<NormalizedRelayUrl>) = editList(trustedRelayList) { trustedRelayList.saveRelayList(trustedRelays) }

    /** Adds [relay] to the trusted list, keeping whatever is already there. */
    suspend fun trustRelay(relay: NormalizedRelayUrl) = editList(trustedRelayList) { trustedRelayList.addRelay(relay) }

    /** Takes [relay] off the trusted list, so Tor treats it by the rules of the user's other lists. */
    suspend fun untrustRelay(relay: NormalizedRelayUrl) = editList(trustedRelayList) { trustedRelayList.removeRelay(relay) }

    suspend fun saveFavoriteRelayList(trustedRelays: List<NormalizedRelayUrl>) = editList(favoriteRelayList) { favoriteRelayList.saveRelayList(trustedRelays) }

    suspend fun followRelayFeed(url: NormalizedRelayUrl) = editList(favoriteRelayList) { favoriteRelayList.addRelay(url) }

    suspend fun unfollowRelayFeed(url: NormalizedRelayUrl) = editList(favoriteRelayList) { favoriteRelayList.removeRelay(url) }

    suspend fun saveBlockedRelayList(blockedRelays: List<NormalizedRelayUrl>) = editList(blockedRelayList) { blockedRelayList.saveRelayList(blockedRelays) }

    /**
     * Blocks a single relay, leaving the rest of the kind-10006 list alone.
     *
     * Once published, [com.vitorpamplona.amethyst.commons.relayClient.BlockedRelayFilteringClient]
     * strips the relay from every REQ, COUNT and publish, so the pool drops the socket as soon as
     * the subscriptions that wanted it are recomputed.
     */
    suspend fun blockRelay(relay: NormalizedRelayUrl) = editList(blockedRelayList) { blockedRelayList.addRelay(relay) }

    /**
     * Returns all known signed replaceable events that configure this account
     * (profile, contact list, relay lists, mute list, bookmarks, etc.). Events
     * that have never been created or downloaded are omitted.
     */
    fun accountSettingsEvents(): List<Event> =
        listOfNotNull(
            userMetadata.getUserMetadataEvent(),
            userMetadata.getExternalIdentitiesEvent(),
            kind3FollowList.getFollowListEvent(),
            nip65RelayList.getNIP65RelayList(),
            dmRelayList.getDMRelayList(),
            keyPackageRelayList.getKeyPackageRelayList(),
            privateStorageRelayList.getPrivateOutboxRelayList(),
            searchRelayList.getSearchRelayList(),
            graspRelayList.getGraspList(),
            appCatalogRelayList.getList(),
            installedSlashCommands.getList(),
            trustedRelayList.getTrustedRelayList(),
            proxyRelayList.getProxyRelayList(),
            broadcastRelayList.getBroadcastRelayList(),
            indexerRelayList.getIndexerRelayList(),
            favoriteRelayList.getFavoriteRelayList(),
            blockedRelayList.getBlockedRelayList(),
            muteList.getMuteList(),
            bookmarkState.getBookmarkList(),
            pinState.getPinList(),
            blossomServers.getBlossomServersList(),
            nestsServers.getNestsServersList(),
            paymentTargetsState.getPaymentTargetsEvent(),
            trustProviderList.getTrustProviderList(),
            cache.getAddressableNoteIfExists(appSpecific.getAppSpecificDataAddress())?.event,
        )

    /**
     * Returns all currently-known signed KeyPackage events authored by this account.
     */
    fun myKeyPackageEvents(): List<Event> =
        cache.addressables
            .filter(KeyPackageEvent.KIND, signer.pubKey)
            .mapNotNull { it.event }

    /**
     * Signs a NIP-62 request asking [relays] to delete this account's events, and sends it. Throws
     * when it could not be signed, so returning means the request went out.
     */
    suspend fun requestToVanish(
        relays: List<NormalizedRelayUrl>,
        reason: String,
        createdAt: Long,
    ) {
        if (!isWriteable()) throw SignerExceptions.ReadOnlyException()
        require(relays.isNotEmpty()) { "A request to vanish needs at least one relay" }

        val signedEvent = VanishActions.sign(signer, relays, reason, createdAt)
        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, outboxRelays.flow.value + relays.toSet())
    }

    /** [requestToVanish] addressed to every relay (`ALL_RELAYS`). Throws when it could not be signed. */
    suspend fun requestToVanishFromEverywhere(
        reason: String,
        createdAt: Long,
    ) {
        if (!isWriteable()) throw SignerExceptions.ReadOnlyException()

        val signedEvent = VanishActions.sign(signer, relays = null, reason, createdAt)
        cache.justConsumeMyOwnEvent(signedEvent)
        client.publish(signedEvent, followPlusAllMineWithIndex.flow.value + client.availableRelaysFlow().value)
    }

    suspend fun sendNip65RelayList(relays: List<AdvertisedRelayInfo>) {
        val oldOutbox = nip65RelayList.outboxFlowNoDefaults.value
        val newOutbox =
            relays
                .filter { it.type.isWrite() }
                .map { it.relayUrl }
                .toSet()
        sendLiterallyEverywhere(nip65RelayList.saveRelayList(relays))
        // Only outbox relays that joined lack these; an inbox-only change or a removal needs nothing.
        val addedOutbox = newOutbox - oldOutbox
        if (addedOutbox.isNotEmpty()) {
            republishEventsTo(accountSettingsEvents(), addedOutbox)
        }
    }

    suspend fun sendBlossomServersList(servers: List<String>) = sendMyPublicAndPrivateOutbox(blossomServers.saveBlossomServersList(servers))

    suspend fun sendNestsServersList(servers: List<com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServer>) = sendMyPublicAndPrivateOutbox(nestsServers.saveNestsServersList(servers))

    suspend fun savePaymentTargets(targets: List<PaymentTarget>) = sendMyPublicAndPrivateOutbox(paymentTargetsState.savePaymentTargets(targets))

    suspend fun saveBolt12Offers(offers: List<String>) = sendMyPublicAndPrivateOutbox(bolt12OfferList.saveOffers(offers))

    fun markAsRead(
        route: String,
        timestampInSecs: Long,
    ) = settings.markAsRead(route, timestampInSecs)

    fun loadLastRead(route: String): Long = settings.lastReadPerRoute.value[route]?.value ?: 0

    fun loadLastReadFlow(route: String) = settings.getLastReadFlow(route)

    fun hasDonatedInThisVersion() = settings.hasDonatedInVersion(appVersion)

    // Built once: the donation card reads it from composition, and a stateIn per call would add a
    // collector on [scope] every time the card recomposes, never to be removed.
    val donatedInThisVersion: StateFlow<Boolean> by lazy {
        settings
            .observeDonatedInVersion(appVersion)
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, hasDonatedInThisVersion())
    }

    fun markDonatedInThisVersion() = settings.markDonatedInThisVersion(appVersion)

    fun dismissPollNotification(noteId: String) = settings.dismissPollNotification(noteId)

    fun hasViewedPollResults(noteId: String) = settings.hasViewedPollResults(noteId)

    fun markPollResultsViewed(
        noteId: String,
        pollEndsAt: Long?,
    ) = settings.markPollResultsViewed(noteId, pollEndsAt)

    init {
        Log.d("AccountRegisterObservers", "Init")

        // Route incoming call signaling into the state machine as soon as the account exists, so
        // offers are not missed while no UI is mounted.
        newNotesPreProcessor.callManager = callManager

        // Blocking a relay has to forget any "just for now" login to it, or unblocking later would
        // silently resume authenticating off an answer given before the block. Blocking is the
        // strongest signal available here — the weaker per-relay "never" answer already drops the grant via
        // RelayAuthPermissionLedger.setDecision, so it would be odd for the stronger one not to.
        //
        // Observed rather than hooked onto the local block action because the kind-10006 list is
        // shared: a block published by another client arrives as a flow update with no call of ours
        // behind it.
        // Showing what was hidden: what the feeds and the pruner dropped for it is wanted again.
        // Hiding more only removes notes, so it keeps the cursors (see [HiddenSetWidenings]).
        scope.launch(Dispatchers.IO) {
            var applied = hiddenUsers.flow.value
            hiddenUsers.flow.drop(1).collect { now ->
                if (!now.onlyHidesMoreThan(applied, cache::isGoneOrDeleted)) {
                    cache.pruner.restoreHiddenPrunes()
                    HiddenSetWidenings.widened()
                }
                applied = now
            }
        }

        scope.launch {
            blockedRelayList.flow.collect { blocked ->
                relayAuthLedger.revokeSessionGrantsFor(blocked.map { it.url })
            }
        }

        // Start the Cashu wallet state observers AFTER all field initializers
        // complete — auto-redeem can fire as soon as start() returns, and it
        // calls back into sendLiterallyEverywhere which depends on
        // followPlusAllMineWithIndex (initialized after cashuWalletState).
        // Doing this in start() rather than in the state's own init { } closes
        // the race where a publish would land on a half-built Account.
        cashuWalletState.start { event, alsoTo -> broadcaster.sendLiterallyEverywhere(event, alsoTo) }

        // A user with no kind 10040 of their own runs on the house observer's.
        scope.launch(Dispatchers.IO) { followHouseTrustProviderList() }

        // Reopen the cordn coordinators this account used last time.
        //
        // Deliberately its own launch rather than a branch of Marmot's block
        // below: the two protocols are independent by design (§3.1 of
        // amethyst/plans/2026-09-19-cordn-ui.md), and a cordn coordinator that
        // is down must not delay Marmot's restore, or the reverse. Failures
        // are already contained per coordinator inside start().
        if (eagerBackgroundWork) {
            cordnRuntime?.let { runtime ->
                scope.launch(Dispatchers.IO) {
                    runtime.restore()
                }
            }

            nwcBackup.start()
        }

        // A Marmot chat muted here or on a linked device leaves nothing in the system shade. Every
        // mute counts, not only the ones a look at the conflated settings state would tell apart:
        // an unmute and a mute back to back, or a mute that ran out and was set again, may have
        // let a notification through in between.
        scope.launch(Dispatchers.IO) {
            marmotChatSettings.newlyMuted.collect { id ->
                runCatchingCancellable { marmotNotifier().clearGroupNotifications(id, this@Account) }
                    .onFailure { Log.w("Account", "could not clear the notifications of a muted chat", it) }
            }
        }

        // Restore Marmot MLS group state on startup
        if (marmotManager != null) {
            // Derived kind:1210 rows go straight into the conversation. Only
            // DERIVED rows arrive here — one received over the wire is an
            // assertion by its sender and is dropped at ingest — so these are
            // safe to render with attribution.
            marmotManager.onSystemRowDerived = { groupId, row ->
                // Indexed like any inner event: a bare `note.event = row` left the row with no
                // author, which the Messages tab read as "No messages yet".
                val note = marmot.indexMarmotInnerEvent(row).note
                marmotGroupList.addMessage(groupId, note)
            }

            // A disappearing message that is gone from disk but still on screen
            // has not disappeared. Drop it from the conversation as it expires,
            // rather than waiting for the next read to omit it.
            marmotManager.onMessagesExpired = { groupId, expiredIds ->
                expiredIds.forEach { id ->
                    cache.getNoteIfExists(id)?.let {
                        marmotGroupList.removeMessage(groupId, it)
                        cache.removeLocally(it)
                    }
                }
            }

            // The device group is not a chat: no room, so no list, feed or notification ever shows it.
            marmotGroupList.isHidden = { id -> marmotDevices?.isDeviceGroup(id) == true }

            if (eagerBackgroundWork) marmotRestore.value
        } else {
            marmotRestore.value
        }

        // Direct Invites (CORD-05 §6) on our DM relays arrive live through the account's gift-wrap
        // subscription. Senders that can't find our lists fall back to the stock Concord relays, which
        // are swept periodically instead (single-flight, so an overlap with the hub's own request is
        // dropped). Shown on Notifications and Messages, so swept without the hub open.
        if (eagerBackgroundWork) {
            scope.launch {
                delay(DIRECT_INVITE_SWEEP_START_MS)
                while (isActive) {
                    concord.requestConcordDirectInviteSweep()
                    delay(DIRECT_INVITE_SWEEP_EVERY_MS)
                }
            }
        }

        // An invite that parks may be a catch-up a Grant already authorizes, so adopt those as they
        // land rather than waiting for the next revision tick, and once Concord is turned back on.
        scope.launch {
            combine(
                concord.directInviteInbox.pending.map { it.keys },
                chatFeedToggles.applied.map { ChatFeedType.CONCORD in it },
            ) { keys, on -> keys to on }
                .distinctUntilChanged()
                .collect {
                    runCatchingCancellable { concord.drainConcordCatchUps() }.onFailure { Log.w("Concord", "catch-up drain failed", it) }
                }
        }

        // Keep Concord channel metadata (community name/icon, membership) live across the whole
        // app — not just the hub screen — so the Messages tab renders each channel's community
        // chip, and per-community bans apply, as soon as a Control Plane folds. The revision now
        // bumps only on *structural* change (a fold / membership / rekey, never a plain message),
        // so this fires rarely; sampleOnChange() stays as a cheap coalescer for a burst of folds.
        // The channel index is what every open Concord screen reads (canPost, the dissolved/banned/cut
        // notices), so it refreshes on its own collector. Sharing the loop below made it wait behind
        // the network-bound drains: a dissolution landing live left the composer up until a restart.
        scope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            concordSessions.revision.sampleOnChange(500).collect { refreshConcordChannelIndex() }
        }

        scope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            concordSessions.revision.sampleOnChange(500).collect {
                // A revision also bumps when a base-rotation rekey lands; adopt ours if present.
                runCatchingCancellable { concord.drainConcordRekeys() }.onFailure { Log.w("Concord", "rekey drain failed", it) }
                // A promotion to staff delivers the Control Plane write key inside the Grant
                // itself (CORD-04 §3), so the fold that seats the role is also when it arrives.
                runCatchingCancellable { concord.drainConcordStaffGrants() }.onFailure { Log.w("Concord", "staff grant drain failed", it) }
                // A Private Channel rotation lands on its channel-rekey address (CORD-06 §2): adopt the new
                // key, or drop the channel when it cut us.
                runCatchingCancellable { concord.drainConcordChannelRekeys() }.onFailure { Log.w("Concord", "channel rekey drain failed", it) }
                // On Roles v2 a Private Channel's key may come on its access plane instead (CORD-03 §5).
                runCatchingCancellable { concord.drainConcordAccessDeliveries() }.onFailure { Log.w("Concord", "access delivery drain failed", it) }
                // A Grant folding late turns a parked catch-up invite into one we adopt without a click.
                runCatchingCancellable { concord.drainConcordCatchUps() }.onFailure { Log.w("Concord", "catch-up drain failed", it) }
                // An honored Kick naming us (CORD-04 §6): leave the community locally and say so.
                runCatchingCancellable { concord.drainConcordKicks() }.onFailure { Log.w("Concord", "kick drain failed", it) }
                // A rotation we were *excluded* from produces no rekey to drain, so it can only be
                // found by re-resolving the invite link we joined through. Rate-limited internally.
                runCatchingCancellable { concord.recoverStrandedConcordCommunities() }.onFailure { Log.w("Concord", "stranded recovery failed", it) }
            }
        }

        // CORD-04 §7: a PIN_MESSAGES holder owes keyless readers the deletion omission and the Edit
        // refresh whether or not the channel is open, so the delayed pin duties run from the account —
        // on every structural tick (a new Pin List head, a fold) and whenever a delete or an Edit lands.
        // The scheduler itself waits 3–15 s, keeps one duty per channel and one attempt per debt.
        scope.launch {
            @OptIn(FlowPreview::class)
            merge(
                concordSessions.revision.map { },
                cache.live.newEventBundles
                    .filter { notes -> notes.any { it.event is DeletionRequestEvent || it.event is ConcordChatEditEvent } }
                    .map { },
            ).sampleOnChange(1000).collect {
                runCatching { concord.scheduleConcordPinDuties(scope) }.onFailure { Log.w("Concord", "pin duty scheduling failed", it) }
            }
        }

        // CORD-08 §3: purge disappearing Concord messages when they expire. Sleeps until the earliest
        // deadline any joined community holds and never wakes while nothing carries one, so a
        // community without a timer costs nothing. A new earlier deadline restarts the wait.
        scope.launch(Dispatchers.IO) {
            concordSessions.nextExpiry.collectLatest { at ->
                if (at == null) return@collectLatest
                // Coalesced: sleep a little past the deadline and sweep everything due by then, so a
                // burst of messages sent seconds apart expires in one pass instead of one sweep each.
                val waitMs = (at - TimeUtils.now()) * 1000 + CONCORD_EXPIRY_COALESCE_MS
                if (waitMs > 0) delay(waitMs)
                runCatching { sweepExpiredConcordMessages() }.onFailure { Log.w("Concord", "expired-message sweep failed", it) }
            }
        }

        spamFlags.start()

        chatFeedToggles.start(scope)

        // Apart from the collector below, which indexes one batch at a time: a remote signer's
        // decrypts start as each batch arrives instead of waiting for the batches ahead of it.
        scope.launch {
            cache.live.newEventBundles.collect { newNotes -> newNotesPreProcessor.prefetch(newNotes) }
        }

        scope.launch {
            // The flow keeps no bundle for a collector that is not listening yet, and this one starts
            // after the list states first read the cache: a list consumed in between (one made on
            // this device right after login, say) would never be listed. They read again once it
            // listens; later ones come in bundles.
            val newBundles =
                cache.live.newEventBundles.onSubscription {
                    followSets.forceRefresh()
                    starterPacks.forceRefresh()
                    bookmarkSets.forceRefresh()
                    interestSets.forceRefresh()
                    ownedMuteSets.forceRefresh()
                    subscribedMuteSets.forceRefresh()
                    ownedEmojiPacks.forceRefresh()
                    drss.forceRefresh()
                }
            newBundles.collect { newNotes ->
                logTime("Account ${userProfile().toBestDisplayName()} newEventBundle Update with ${newNotes.size} new notes") {
                    upgradeAttestations()
                    // Cards fetched for profiles on screen keep the trust network fresh between syncs.
                    trustNetwork.offer(newNotes.mapNotNull { it.event as? UserAssertionEvent })
                    newNotesPreProcessor.runNew(newNotes)
                    followSets.newNotes(newNotes)
                    starterPacks.newNotes(newNotes)
                    bookmarkSets.newNotes(newNotes)
                    interestSets.newNotes(newNotes)
                    ownedMuteSets.newNotes(newNotes)
                    subscribedMuteSets.newNotes(newNotes)
                    ownedEmojiPacks.newNotes(newNotes)
                    drss.newNotes(newNotes)
                }
            }
        }

        scope.launch {
            // As above, for a list deleted before this listened.
            val deletedBundles =
                cache.live.deletedEventBundles.onSubscription {
                    followSets.forceRefresh()
                    starterPacks.forceRefresh()
                    bookmarkSets.forceRefresh()
                    interestSets.forceRefresh()
                    ownedMuteSets.forceRefresh()
                    subscribedMuteSets.forceRefresh()
                    ownedEmojiPacks.forceRefresh()
                    drss.forceRefresh()
                }
            deletedBundles.collect { deletedNotes ->
                logTime("Account ${userProfile().toBestDisplayName()} deletedEventBundle Update with ${deletedNotes.size} new notes") {
                    newNotesPreProcessor.runDeleted(deletedNotes)
                    followSets.deletedNotes(deletedNotes)
                    starterPacks.deletedNotes(deletedNotes)
                    bookmarkSets.deletedNotes(deletedNotes)
                    interestSets.deletedNotes(deletedNotes)
                    ownedMuteSets.deletedNotes(deletedNotes)
                    subscribedMuteSets.deletedNotes(deletedNotes)
                    ownedEmojiPacks.deletedNotes(deletedNotes)
                    drss.deletedNotes(deletedNotes)
                }
            }
        }

        // The NIP-78 settings that live in AccountSettings publish on their own, so their many
        // setters (and the screens calling them) need no Account wrapper: a second after the last
        // change, or 30 s for top-bar feed filters. One wait serves both, so a feed switch never
        // holds back a setting changed just before it, and a pending feed switch rides along with
        // the next publish. See syncedSettingsPublishes. The publish runs on its own so a new
        // change cannot cancel it halfway through a remote signer's round trip.
        scope.launch(Dispatchers.IO) {
            syncedSettingsPublishes(settings.syncedChanges, settings.slowSyncedChanges).collect {
                if (!settings.isWriteable()) return@collect
                scope.launch(Dispatchers.IO) {
                    try {
                        sendNewAppSpecificData()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w("Account", "Could not publish the synced settings", e)
                    }
                }
            }
        }

        scope.launch(Dispatchers.IO) {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            settings.saveable.debounce(1000).collect {
                if (it.accountSettings != null) {
                    // Caught here: one failed write (a full disk, a locked keychain) escaping would
                    // end this collector, and nothing would be saved again until a restart.
                    try {
                        saveSettings(it.accountSettings)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.w("Account", "Could not save the account settings", e)
                    }
                }
            }
        }
    }
}

/** How long a user muted on this device stays hidden while waiting for the signed mute list to name them. */
private const val PENDING_HIDE_TIMEOUT_MS = 60_000L

/** How often the house observer's kind 10040 is read again while it stands in for the user's. */
private const val HOUSE_TRUST_LIST_REFRESH_MS = 6 * 60 * 60_000L
