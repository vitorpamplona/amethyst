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

import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.claudecode.AccountToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ActivitiesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.BlossomToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ConfigToolServer
import com.vitorpamplona.amethyst.commons.claudecode.MessagesToolServer
import com.vitorpamplona.amethyst.commons.claudecode.PostingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ReadingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.RelaySessions
import com.vitorpamplona.amethyst.commons.claudecode.RelayToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SocialToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SourceToolServer
import com.vitorpamplona.amethyst.commons.claudecode.WalletToolServer
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.notices.ResolvedNotice
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountUiQueryState
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.SingleRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.lnurl.OkHttpLnurlTransport
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobFailure
import com.vitorpamplona.amethyst.commons.service.uploads.JvmMediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.state.UiSettingsState
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.amethyst.commons.tor.TorRelayEvaluation
import com.vitorpamplona.amethyst.commons.tor.TorRelaySettings
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The Amethyst assistant's tool servers on amy's [Context]: its real [Account] behind the same
 * [BaseAccountViewModel] the apps hand those servers (Android's App Functions bridge builds one the
 * same way), with the account's always-on subscriptions running as in the apps. Only the servers
 * that need no screen: navigation, the screen, settings screens, the Observer's printer and the
 * user's own server are left out.
 */
internal object AppToolServers {
    suspend fun of(ctx: Context): List<HostToolServer> {
        val account = ctx.account()
        // One builder for the view model and the uploader, as the apps share theirs.
        val httpClients = SingleRoleBasedHttpClientBuilder(ctx.okhttp)
        val viewModel =
            BaseAccountViewModel(
                account = account,
                settings = UiSettingsState(UiSettingsFlow(), MutableStateFlow(false), ctx.graph.scope),
                torSettings = TorSettingsFlow(torType = MutableStateFlow(TorType.OFF)),
                dataSources = ctx.graph.sources,
                httpClientBuilder = httpClients,
                nip05ClientBuilder = { ctx.nip05Client },
                host = AmyAccountViewModelHost(ctx, httpClients),
                // The tools' answers say what happened; a notice beside them goes to stderr, out of the protocol.
                notices = { notice -> System.err.println("amy mcp: $notice") },
                noticeResolver = { notice -> ResolvedNotice(notice::class.simpleName ?: "Notice", notice.toString()) },
            )
        // What the apps' shell keeps subscribed while an account is open (AccountFilterAssemblerSubscription):
        // its lists, DMs and notifications, which the tools read from the cache. For the life of the process.
        ctx.graph.sources.account
            .subscribe(AccountUiQueryState(account, viewModel.feedStates, emptySet()))
        return listOf(
            AccountToolServer(viewModel),
            SocialToolServer(viewModel),
            ActivitiesToolServer(viewModel),
            ConfigToolServer(viewModel),
            PostingToolServer(viewModel),
            WalletToolServer(viewModel),
            MessagesToolServer(viewModel),
            ReadingToolServer(viewModel),
            RelayToolServer(viewModel, RelaySessions()),
            BlossomToolServer(viewModel) { _ -> ctx.blossom },
            SourceToolServer(viewModel),
        )
    }
}

/** What the account's view model asks of its platform, from amy: no Tor, notifications or scheduled posts. */
private class AmyAccountViewModelHost(
    private val ctx: Context,
    private val httpClients: IRoleBasedHttpClientBuilder,
) : AccountViewModelHost {
    override val memoryPressure: Flow<Unit> = emptyFlow()
    override val localBlossomCacheAvailable: Flow<Boolean> = flowOf(false)
    override val powPublishFailures: Flow<PoWJobFailure> = emptyFlow()
    override val relayStats: RelayStats get() = ctx.graph.relayStats
    override val websocketBuilder: WebsocketBuilder = BasicOkHttpWebSocket.Builder { ctx.sockets }
    override val lnurlTransport = OkHttpLnurlTransport { _ -> ctx.okhttp }
    override val moneyOpRelays = MoneyOpRelayRouting.None
    override val torRelayEvaluation: StateFlow<TorRelayEvaluation> = MutableStateFlow(TorRelayEvaluation(TorRelaySettings()))
    override val relayAuthState: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>> get() = ctx.graph.authCoordinator.receiver.authStateFlow

    // The desktop's pipeline without Skia (ffprobe measures WebP and AVIF; without ffmpeg they go up
    // with no size) and without a NIP-96 client: Blossom only.
    override val mediaUploader: MediaUploader by lazy {
        JvmMediaUploader(
            clientFor = { _ -> ctx.blossom },
            httpClients = httpClients,
            notices = { notice -> System.err.println("amy mcp: $notice") },
        )
    }
    override val savedAccounts: Flow<Set<HexKey>> = flowOf(setOf(ctx.identity.pubKeyHex))

    override fun dismissNotificationFor(eventId: HexKey) = Unit

    override fun openLightningWallet(invoice: String) = false
}
