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
package com.vitorpamplona.amethyst.commons.relayManagement.nip43

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip43RelayMembers.joinRequest.RelayJoinRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.leaveRequest.RelayLeaveRequestEvent

/**
 * NIP-43 membership requests, as the app's relay members screen and `amy relay-member join|leave` send
 * them: signed by the user and sent to that one relay only (a join carries the invite claim the
 * relay gave out; a relay that knows the user decides).
 */
object RelayMembershipActions {
    /** A join request carrying the invite [claim] the relay gave out. */
    fun join(claim: String): EventTemplate<RelayJoinRequestEvent> = RelayJoinRequestEvent.build(claim.trim())

    /** A leave request. */
    fun leave(): EventTemplate<RelayLeaveRequestEvent> = RelayLeaveRequestEvent.build()

    /** The only relay a membership request for [relay] goes to: that relay. */
    fun targets(relay: NormalizedRelayUrl): Set<NormalizedRelayUrl> = setOf(relay)
}

/** Signs [template], echoes it into the account's cache and sends it to [relay] alone. */
private suspend fun <T : Event> Account.sendMembershipRequest(
    template: EventTemplate<T>,
    relay: NormalizedRelayUrl,
): T {
    val signed = signer.sign(template)
    cache.justConsumeMyOwnEvent(signed)
    client.publish(signed, RelayMembershipActions.targets(relay))
    return signed
}

/** Asks [relay] to admit the user with [claim] ([RelayMembershipActions.join]). */
suspend fun Account.requestRelayJoin(
    relay: NormalizedRelayUrl,
    claim: String,
) = sendMembershipRequest(RelayMembershipActions.join(claim), relay)

/** Asks [relay] to drop the user ([RelayMembershipActions.leave]). */
suspend fun Account.requestRelayLeave(relay: NormalizedRelayUrl) = sendMembershipRequest(RelayMembershipActions.leave(), relay)
