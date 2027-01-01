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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent

/**
 * amy's side of [MarmotKeyPackageUpkeep]: a KeyPackage passes the device group's gate
 * ([Context.publishKeyPackage], the app's path), is published and confirmed once a relay takes it;
 * a slot deletion is published. One the gate holds back is not published and lands in [held], for
 * the verb to report. A run per command keeps no retry, so the first KeyPackage no relay takes
 * stops the upkeep ([Refused], with the exit code [RawEventSupport.publishGuard] already reported).
 */
class CliKeyPackagePublisher(
    private val ctx: Context,
) : MarmotKeyPackageUpkeep.Publisher {
    /** No relay took a KeyPackage; [exitCode] was already reported on stdout. */
    class Refused(
        val exitCode: Int,
    ) : Exception("no relay accepted the KeyPackage")

    /** Every KeyPackage published, with the relays' answers, in order. */
    val published = mutableListOf<Pair<KeyPackageEvent, Map<NormalizedRelayUrl, PublishResult>>>()

    /** Every KeyPackage the device group's gate held back, unpublished, in order. */
    val held = mutableListOf<KeyPackageEvent>()

    /** The slot deletion a relay took, when there was one. */
    var slotDeletion: DeletionRequestEvent? = null
        private set

    override suspend fun publishKeyPackage(
        event: KeyPackageEvent,
        relays: Set<NormalizedRelayUrl>,
    ) {
        // A linked device names it in its roster entry first (`device-group.md` "Slot announcements").
        val ack = ctx.publishKeyPackage(event, relays)
        if (ack == null) {
            held.add(event)
            return
        }
        RawEventSupport.publishGuard(ack, event.id)?.let { throw Refused(it) }
        // Confirmed by a relay: starts the grace period of any bundle this displaced.
        ctx.marmot.confirmKeyPackagePublished(event)
        published.add(event to ack)
    }

    override suspend fun publishSlotDeletion(
        deletion: DeletionRequestEvent,
        relays: Set<NormalizedRelayUrl>,
    ): Boolean {
        val ack = ctx.publish(deletion, relays)
        val accepted = ack.values.any { it.accepted }
        if (accepted) slotDeletion = deletion
        return accepted
    }
}
