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
package com.vitorpamplona.amethyst.service.call

import com.vitorpamplona.amethyst.commons.model.CallTurnServer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallIceServers
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceServerSpec
import org.webrtc.PeerConnection

/** The shared [CallIceServers] list (the same servers iOS uses), as org.webrtc types. */
object IceServerConfig {
    val defaultStunServers = CallIceServers.defaultStunServers.map { it.toWebRtc() }

    val defaultTurnServers = CallIceServers.defaultTurnServers.map { it.toWebRtc() }

    /**
     * Builds the ICE server list.  If the user has configured custom TURN
     * servers they replace the built-in OpenRelay defaults so that
     * credentials can be rotated without an app update.  STUN servers
     * are always included.
     */
    fun buildIceServers(userTurnServers: List<CallTurnServer> = emptyList()): List<PeerConnection.IceServer> = CallIceServers.build(userTurnServers).map { it.toWebRtc() }

    private fun IceServerSpec.toWebRtc(): PeerConnection.IceServer {
        val builder = PeerConnection.IceServer.builder(url)
        if (username != null) builder.setUsername(username)
        if (credential != null) builder.setPassword(credential)
        return builder.createIceServer()
    }
}
