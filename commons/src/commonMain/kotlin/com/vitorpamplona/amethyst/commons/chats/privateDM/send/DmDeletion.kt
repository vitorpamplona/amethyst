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
package com.vitorpamplona.amethyst.commons.chats.privateDM.send

import com.vitorpamplona.amethyst.commons.model.nip17Dms.PrivateWraps
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory

/**
 * Who a gift-wrapped NIP-09 deletion of our rumors around [target] goes to: everyone [target]
 * was wrapped to (its p-tags and its author), without ourselves, whose copy the deletion adds.
 * A public kind 5 would e-tag the private rumor ids onto public relays, so `Account.deletePrivately`
 * and `amy dm delete` both wrap it to exactly these people.
 */
fun privateDeletionRecipients(
    target: Event,
    me: HexKey,
): List<HexKey> = (target.taggedUserIds() + target.pubKey).distinct().minus(me)

/** The gift-wrapped deletion of [rumors], all ours and all sent around [target], to everyone who got them. */
suspend fun privateDeletion(
    rumors: List<Event>,
    target: Event,
    signer: NostrSigner,
): NIP17Factory.Result = PrivateWraps.signAndWrap(DeletionRequestEvent.build(rumors), privateDeletionRecipients(target, signer.pubKey), signer)
