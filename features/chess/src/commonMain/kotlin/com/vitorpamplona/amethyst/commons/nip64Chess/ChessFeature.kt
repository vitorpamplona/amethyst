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
package com.vitorpamplona.amethyst.commons.nip64Chess

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip64Chess.dal.ChessLobbyFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.chess.ChessFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.chess.ChessGameFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.chess.ChessLobbyGamesFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.HeldNotes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.core.isTagged
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.tags.people.isTaggedUser
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterProtocol

/** Live chess (NIP-64 and Jester): the lobby feed and the game subscriptions, plugged into the core. */
object ChessFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = ChessDataSources(cache, client)

    override fun feeds(states: AccountFeedContentStates) = ChessFeeds(states)
}

/** The chess lobby's and an open game's relay subscriptions. */
class ChessDataSources(
    cache: LocalCache,
    client: INostrClient,
) : FeatureDataSources() {
    val chess = ChessFilterAssembler(client)
    val chessLobbyGames = ChessLobbyGamesFilterAssembler(cache, client)
    val chessGame = ChessGameFilterAssembler(cache, client)

    override val all = listOf(chess, chessLobbyGames, chessGame)
}

/** One account's chess feeds. */
class ChessFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    // Kept current, not rebuilt on resume: a move reaches it as its game (ChessLobbyFeedFilter.applyFilter
    // maps a move to its start) and the update sorts the list again by activity.
    val lobby = with(states) { FeedContentState(ChessLobbyFeedFilter(account).withCandidates(), scope, LocalCache, lazy = true, refreshOnResume = false) }

    /**
     * The account's own chess games (started, moved in, or challenging it), held while these feeds
     * live: the lobby lists them whatever the top bar picked, but its feed only holds the listed
     * ones. Holds the cursors of the lobby's own-games subscription too. Made when the lobby opens.
     */
    val mine by lazy {
        val me = states.account.userProfile().pubkeyHex
        val challengeRef = JesterProtocol.privateStartRef(me)
        HeldNotes(LocalCache, states.scope) { note ->
            val event = note.event
            event is JesterEvent &&
                (event.pubKey == me || event.isTaggedUser(me) || event.tags.isTagged("e", challengeRef))
        }
    }

    override val feeds = listOf(lobby)

    // Chess sorts by activity, but its activity is moves, which reach it as their games.
    override val keptCurrent = listOf(states.keptCurrent(lobby, states.account.liveChessFollowLists))
}
