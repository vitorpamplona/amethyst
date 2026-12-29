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
package com.vitorpamplona.amethyst.commons.chats.geohashChat

import com.vitorpamplona.amethyst.commons.model.GeohashChatIdentityState
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** A geohash chat message ready to sign: the identity it goes out under and its mined template. */
class GeohashChatPost<T : Event>(
    val signer: NostrSigner,
    val template: EventTemplate<T>,
)

/** Bitchat's PoW for location chats: 8 bits by default, the effort capped so a slow device still sends. */
object GeohashChatPow {
    const val DEFAULT_BITS = 8
    val DEFAULT_BUDGET: Duration = 2.seconds
}

/**
 * Picks the identity a geohash chat message (kind 20000, from `channelMessageTemplate`) is signed
 * with, the account's anonymous per-cell key from [identity] or [accountSigner] when [postAsSelf],
 * and mines it ([mineGeohashChatPost]). The chat composer and `amy geochat send` both prepare their
 * message here; each signs [GeohashChatPost.template] with [GeohashChatPost.signer] and publishes it
 * to the cell's relays.
 */
suspend fun <T : Event> prepareGeohashChatPost(
    template: EventTemplate<T>,
    geohash: String,
    identity: GeohashChatIdentityState,
    accountSigner: NostrSigner,
    postAsSelf: Boolean,
    minerWorkers: Int,
    bits: Int = GeohashChatPow.DEFAULT_BITS,
    budget: Duration = GeohashChatPow.DEFAULT_BUDGET,
): GeohashChatPost<T> {
    val signer =
        if (postAsSelf) {
            accountSigner
        } else {
            NostrSignerInternal(withContext(Dispatchers.IO) { identity.keyPair(geohash) })
        }
    return mineGeohashChatPost(template, signer, minerWorkers, bits, budget)
}

/**
 * Mines Bitchat's PoW on [template] for [signer]'s pubkey. Mining stops at [budget]; a template
 * that could not be mined (or did not reach [bits]) goes out as it is, so a slow device still sends.
 */
suspend fun <T : Event> mineGeohashChatPost(
    template: EventTemplate<T>,
    signer: NostrSigner,
    minerWorkers: Int,
    bits: Int = GeohashChatPow.DEFAULT_BITS,
    budget: Duration = GeohashChatPow.DEFAULT_BUDGET,
): GeohashChatPost<T> {
    if (bits <= 0) return GeohashChatPost(signer, template)
    // PoWMiner.mine moves itself onto its own mining threads.
    val started = TimeSource.Monotonic.markNow()
    val mined =
        try {
            PoWMiner.mine(template, signer.pubKey, bits, minerWorkers, isActive = { started.elapsedNow() < budget })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            template
        }
    return GeohashChatPost(signer, mined)
}

/**
 * A location-chat reaction under the per-cell key: a kind 7 on [target], or the NIP-09 deletion of
 * [mine], the reactions that key already sent with the same [reaction], when there are any (the app's
 * tap toggles). The caller signs it with the cell's key and sends it to the cell's relays.
 */
fun geohashReactionTemplate(
    target: EventHintBundle<Event>,
    reaction: String,
    mine: List<Event>,
): EventTemplate<out Event> = if (mine.isNotEmpty()) DeletionRequestEvent.build(mine) else ReactionEvent.build(reaction, target)
