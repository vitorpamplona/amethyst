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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProbeWriteTest
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The events the Checkup's write probes publish. Each is short-lived: ephemeral (20166, which
 * relays pass on without storing) or with a NIP-40 expiration, and the stranger's are deleted
 * (NIP-09) once checked.
 *
 * The stranger probes are signed by a fresh throwaway key, never the user's: they test whether
 * someone the relay has never seen can reach the user there (plan §9 decided they run by default).
 */
object StrangerProbes {
    const val OWN_WRITE_CONTENT = "Amethyst write test: checks that this relay accepts the user's events. Not stored (ephemeral)."

    /** How long the stranger's reaction may live on relays that ignore its deletion (10 minutes). */
    const val REACTION_EXPIRATION_SECONDS = 600L

    /** How long the stranger's gift wrap may live on relays that store it (plan §4: 10 minutes). */
    const val GIFT_WRAP_EXPIRATION_SECONDS = 600L

    /** The user's own write probe: quartz's NIP-66 ephemeral 20166 with a 60-second expiration. */
    fun ownWrite(createdAt: Long = TimeUtils.now()): EventTemplate<Event> = RelayProbeWriteTest.build(content = OWN_WRITE_CONTENT, createdAt = createdAt)

    /**
     * A stranger's like (NIP-25, kind 7) of [target], one of [recipient]'s own events (their
     * profile when known), tagging [recipient]: what reaches an inbox from someone the user does
     * not know. A real kind, so relays treat it like any reaction; it likes no note of theirs, it
     * expires in [REACTION_EXPIRATION_SECONDS] and the Checkup deletes it right after. With no
     * [target] it only tags the user.
     */
    fun reaction(
        recipient: HexKey,
        target: Event?,
        createdAt: Long = TimeUtils.now(),
    ): EventTemplate<ReactionEvent> {
        val expiration = ExpirationTag.assemble(createdAt + REACTION_EXPIRATION_SECONDS)
        return if (target != null && target.pubKey == recipient) {
            ReactionEvent.build(ReactionEvent.LIKE, EventHintBundle(target), createdAt) { add(expiration) }
        } else {
            eventTemplate(ReactionEvent.KIND, ReactionEvent.LIKE, createdAt) {
                add(PTag.assemble(recipient, null))
                add(expiration)
            }
        }
    }

    /**
     * A stranger's kind 1059 addressed to [recipient], expiring in [GIFT_WRAP_EXPIRATION_SECONDS].
     *
     * Its content is EMPTY on purpose. The user's own app downloads it in its gift-wrap
     * subscription, and an empty wrap is one it drops without asking the signer anything:
     * `GiftWrapPrefetch.offer` skips wraps with no content, and `GiftWrapEvent.unwrapThrowing`
     * reads `""`, which is not an event, so `GiftWrapEventHandler` logs and returns. A wrap
     * encrypted to some other key would instead reach a NIP-46 or NIP-55 signer as a decrypt
     * request. Envelopes never render in DMs or notifications (`NotificationFeedFilter.NOTIFICATION_KINDS`).
     * Pinned by `StrangerProbesTest`.
     */
    fun giftWrap(
        recipient: HexKey,
        createdAt: Long = TimeUtils.now(),
    ): EventTemplate<Event> =
        eventTemplate(GiftWrapEvent.KIND, "", createdAt) {
            add(PTag.assemble(recipient, null))
            add(ExpirationTag.assemble(createdAt + GIFT_WRAP_EXPIRATION_SECONDS))
        }

    /** The `d` tag of the private-storage probe: one address, so every run replaces the last. */
    const val PRIVATE_ITEM_D_TAG = "amethyst-relay-checkup"

    /** How long the private-storage probe may live if its deletion fails (plan §4: 10 minutes). */
    const val PRIVATE_ITEM_EXPIRATION_SECONDS = 600L

    const val PRIVATE_ITEM_CONTENT = ""

    /**
     * The user's private-storage probe: an empty NIP-78 app-data event (30078) under
     * [PRIVATE_ITEM_D_TAG], expiring in [PRIVATE_ITEM_EXPIRATION_SECONDS]. No app reads that `d`
     * tag, so nothing shows it; the Checkup deletes it right after reading it back.
     */
    fun privateItem(createdAt: Long = TimeUtils.now()): EventTemplate<AppSpecificDataEvent> =
        AppSpecificDataEvent.build(PRIVATE_ITEM_D_TAG, PRIVATE_ITEM_CONTENT, createdAt) {
            add(ExpirationTag.assemble(createdAt + PRIVATE_ITEM_EXPIRATION_SECONDS))
        }

    /**
     * The user's NIP-09 deletion request (kind 5) of [probe]: its `e` tag (and `a` for an
     * addressable) and a `k` tag with its kind. It expires with the probe, so it does not outlive
     * what it deletes.
     *
     * For a stranger's gift wrap the user is not the signer: NIP-59 ("Other Considerations") says
     * relays SHOULD delete `kind:1059` events whose p-tag matches the signer of NIP-09 deletions,
     * and NIP-17 ("Delete, edit and disappearing messages") relies on gift wraps being deletable by
     * their `p`-tagged recipient.
     */
    fun deletionOf(
        probe: Event,
        createdAt: Long = TimeUtils.now(),
    ): EventTemplate<DeletionRequestEvent> =
        DeletionRequestEvent.build(listOf(probe), createdAt) {
            val expiresAt = probe.expiration() ?: (createdAt + PRIVATE_ITEM_EXPIRATION_SECONDS)
            add(ExpirationTag.assemble(maxOf(expiresAt, createdAt + 60)))
        }

    /**
     * True for a deletion ([deletionOf]) or a stranger's like ([reaction]) an earlier run left on a
     * relay that ignores NIP-40. Only the Checkup gives either an expiration: a person's likes and
     * deletions are meant to stay.
     */
    fun isCleanupOrLikeProbe(event: Event): Boolean = (event.kind == DeletionRequestEvent.KIND || event.kind == ReactionEvent.KIND) && event.expiration() != null

    /** True for the private-storage probe of an earlier run, left by a relay that ignores NIP-40 and NIP-09. */
    fun isPrivateItemProbe(event: Event): Boolean = event.kind == AppSpecificDataEvent.KIND && event.tags.any { it.size > 1 && it[0] == "d" && it[1] == PRIVATE_ITEM_D_TAG }
}
