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
package com.vitorpamplona.amethyst.commons.nipACWebRtcCalls

import com.vitorpamplona.amethyst.commons.model.CallTurnServer

/** One ICE server, platform-neutral: each WebRTC binding turns it into its own type. */
data class IceServerSpec(
    val url: String,
    val username: String? = null,
    val credential: String? = null,
)

/**
 * The ICE servers every platform's calls use, so Android and iOS reach the same STUN and TURN
 * servers and honour the same user setting.
 */
object CallIceServers {
    val defaultStunServers =
        listOf(
            IceServerSpec("stun:stun.l.google.com:19302"),
            IceServerSpec("stun:stun1.l.google.com:19302"),
            IceServerSpec("stun:stun.cloudflare.com:3478"),
        )

    val defaultTurnServers =
        listOf(
            IceServerSpec("turn:openrelay.metered.ca:80", "openrelayproject", "openrelayproject"),
            IceServerSpec("turn:openrelay.metered.ca:443", "openrelayproject", "openrelayproject"),
            IceServerSpec("turn:openrelay.metered.ca:443?transport=tcp", "openrelayproject", "openrelayproject"),
        )

    /**
     * Builds the ICE server list. If the user has configured custom TURN servers they replace the
     * built-in OpenRelay defaults so that credentials can be rotated without an app update. STUN
     * servers are always included.
     */
    fun build(userTurnServers: List<CallTurnServer> = emptyList()): List<IceServerSpec> {
        val turnServers =
            if (userTurnServers.isNotEmpty()) {
                userTurnServers.map { IceServerSpec(it.url, it.username, it.credential) }
            } else {
                defaultTurnServers
            }
        return defaultStunServers + turnServers
    }
}
