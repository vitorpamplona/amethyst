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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.RequestContext
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.LimitsPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PassThroughPolicy
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.PolicyResult
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.RelayLimits
import com.vitorpamplona.quartz.nip77Negentropy.NegOpenCmd

/**
 * [LimitsPolicy] for sessions that came over the network, which all carry a client address.
 *
 * The relay's own sessions have none and are let through: a `[[mirror]]` that pushes up reads the
 * local store with one REQ, and `max_limit` would cut its backfill to the newest page.
 */
class ClientLimitsPolicy(
    limits: RelayLimits,
) : PassThroughPolicy() {
    private val enforced = LimitsPolicy(limits)

    /** Until [onConnect] says otherwise, a session is a client's. */
    @Volatile
    private var isClient = true

    override fun onConnect(
        scope: RequestContext,
        send: (Message) -> Unit,
    ) {
        isClient = scope.clientAddress != null
    }

    override fun acceptMessage(message: String): String? = if (isClient) enforced.acceptMessage(message) else null

    override fun acceptSubscription(
        subId: String,
        openSubscriptions: Int,
    ): String? = if (isClient) enforced.acceptSubscription(subId, openSubscriptions) else null

    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = if (isClient) enforced.accept(cmd) else PolicyResult.Accepted(cmd)

    override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = if (isClient) enforced.accept(cmd) else PolicyResult.Accepted(cmd)

    override fun accept(cmd: CountCmd): PolicyResult<CountCmd> = if (isClient) enforced.accept(cmd) else PolicyResult.Accepted(cmd)

    /** A reconcile is not a page: [LimitsPolicy] never applies `max_limit` to it. */
    override fun accept(cmd: NegOpenCmd): PolicyResult<NegOpenCmd> = if (isClient) enforced.accept(cmd) else PolicyResult.Accepted(cmd)
}
