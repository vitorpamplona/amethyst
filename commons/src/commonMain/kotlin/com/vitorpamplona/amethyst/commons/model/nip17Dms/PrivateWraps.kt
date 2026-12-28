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
package com.vitorpamplona.amethyst.commons.model.nip17Dms

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag

/**
 * The seals and wraps of a private event. NIP-59 wants a seal (kind 13) with no tags, and an
 * account's signer appends the NIP-89 client tag to whatever it signs, so everything private is
 * sealed here, with the signer under that decorator. The rumor inside keeps the tag: only its
 * recipients read it.
 */
object PrivateWraps {
    /** One seal per recipient in [to], signed by [signer] without the client tag, not wrapped yet. */
    suspend fun seal(
        rumor: Event,
        to: Set<HexKey>,
        signer: NostrSigner,
    ): NIP17Factory.SealsForWrapping = NIP17Factory().createSeals(rumor, to, signer.withoutClientTag())

    /** [seal]s [rumor] to everyone in [to] and gift-wraps each seal. */
    suspend fun sealAndWrap(
        rumor: Event,
        to: Set<HexKey>,
        signer: NostrSigner,
    ): NIP17Factory.Result {
        val seals = seal(rumor, to, signer)
        return NIP17Factory.Result(rumor, seals.seals.map { NIP17Factory().wrapSeal(it, seals.expirationDelta) })
    }

    /**
     * Signs [template] as the account signs everything (client tag included) and wraps it to
     * everyone in [to] and to ourselves: a private note, or the deletion of a private event.
     */
    suspend fun <T : Event> signAndWrap(
        template: EventTemplate<T>,
        to: Collection<HexKey>,
        signer: NostrSigner,
    ): NIP17Factory.Result = sealAndWrap(signer.sign(template), to.toSet() + signer.pubKey, signer)

    /** A reaction to a private event, wrapped to everyone in [to] and to ourselves. */
    suspend fun reaction(
        content: String,
        target: EventHintBundle<Event>,
        to: Collection<HexKey>,
        signer: NostrSigner,
    ): NIP17Factory.Result = signAndWrap(ReactionEvent.build(content, target), to, signer)

    /** [reaction] with a custom emoji. */
    suspend fun reaction(
        emoji: EmojiUrlTag,
        target: EventHintBundle<Event>,
        to: Collection<HexKey>,
        signer: NostrSigner,
    ): NIP17Factory.Result = signAndWrap(ReactionEvent.build(emoji, target), to, signer)
}
