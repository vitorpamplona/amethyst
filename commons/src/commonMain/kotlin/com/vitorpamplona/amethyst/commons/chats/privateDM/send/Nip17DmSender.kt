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
import com.vitorpamplona.amethyst.commons.model.refuseSecretKey
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip13Pow.miner.PoWMiner
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapTemplateConversion
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException

/**
 * What [Nip17DmSender] needs from the account it sends for. The app implements it over
 * `Account` (its NIP-17 switch, proof-of-work settings, mining queue, chat bubble and delivery
 * ticks); `amy dm` over its signer and relay client, with the defaults for what it has none of.
 */
interface Nip17SendPort {
    val signer: NostrSigner

    /**
     * The Messages setting that turns NIP-17 on. Off, a message would be dropped on arrival, our
     * own copy included, so it never goes out. amy has no such setting.
     */
    fun nip17Enabled(): Boolean = true

    /** The NIP-13 difficulty each wrap is mined to (the gift-wrap proof-of-work setting), or null. */
    fun wrapPowDifficulty(): Int? = null

    /**
     * Shows our own [rumor] in its room before anything is signed. [retry] re-runs the whole
     * send, for a bubble that failed.
     */
    fun showLocally(
        rumor: BaseDMGroupEvent,
        retry: suspend () -> Unit,
    ) {}

    /**
     * Hands wrap mining to a background queue, for [seals] already signed in the caller's
     * interaction context (a remote signer cannot prompt from a worker). True when queued: the
     * port then delivers the wraps and runs [onSent] once mined. False mines inline.
     */
    fun queueWrapMining(
        seals: NIP17Factory.SealsForWrapping,
        difficulty: Int,
        message: NIP17Factory.Result,
        onSent: suspend () -> Unit,
    ): Boolean = false

    /**
     * Runs [block], a whole send, with [people] and what was loaded about them kept in memory: the
     * wraps are routed by their relay lists only after the signer has answered. amy's cache already
     * keeps everyone it loads.
     */
    suspend fun <T> holding(
        people: Set<HexKey>,
        block: suspend () -> T,
    ): T = block()

    /**
     * The user sends a message to [people] again: finds the relays they read at, when those aren't known.
     * They may not be after a restart with no connection, and without them it reaches no one.
     */
    suspend fun findInboxes(people: Set<HexKey>) {}

    /** The user sends [result] again: the relays its wraps go to are dialed at once, however often they failed. */
    fun forgiveDials(result: NIP17Factory.Result) {}

    /** Publishes [result]'s wraps, each to the relays [com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelays] picks for its recipient. */
    suspend fun deliver(result: NIP17Factory.Result)

    /**
     * [deliver], for a send that runs [onSent] once its wraps reach the relay pool. A port that
     * replaces the sender's failed-bubble retry must carry [onSent] into that retry; the sender
     * invokes it for this initial delivery after this returns.
     */
    suspend fun deliver(
        result: NIP17Factory.Result,
        onSent: suspend () -> Unit,
    ) = deliver(result)

    /**
     * Waits until a relay the other person reads said it has their wrap of [result], which [deliver]
     * only handed over. False when none did in time, or for a port that can't tell.
     */
    suspend fun isAccepted(result: NIP17Factory.Result): Boolean = false

    /** [isAccepted] for as long as it is collected, for a relay that takes [message], by its id, late. Never true from a port that can't tell. */
    fun acceptance(message: HexKey): Flow<Boolean> = flowOf(false)

    /** The send of [rumor] threw: its bubble shows the failure. */
    fun markFailed(rumor: BaseDMGroupEvent) {}
}

/**
 * Sends a NIP-17 message or file: the one sender behind `Account.sendNip17PrivateMessage`,
 * `Account.sendNip17EncryptedFile` and `amy dm send` / `send-file`. It decides, in this order:
 * nothing goes out with NIP-17 off; a message's rumor (its id final, client tag included) is
 * shown before the seals are built; wraps are mined when the account mines gift wraps, in the
 * background when the port has a queue; each wrap is delivered by the port.
 */
class Nip17DmSender(
    private val port: Nip17SendPort,
) {
    /**
     * Sends [template]. Returns the result handed to [Nip17SendPort.deliver] (null when nothing
     * went out yet: NIP-17 off, or the wraps are mining in the background). [onSent] runs once the
     * wraps are handed to the relays.
     */
    suspend fun sendMessage(
        template: EventTemplate<ChatMessageEvent>,
        onSent: suspend () -> Unit = {},
    ): NIP17Factory.Result? = port.holding(template.tags.taggedUserIds().toSet()) { sendHeldMessage(template, onSent) }

    private suspend fun sendHeldMessage(
        template: EventTemplate<ChatMessageEvent>,
        onSent: suspend () -> Unit,
    ): NIP17Factory.Result? {
        if (!port.nip17Enabled()) return null
        val signer = port.signer
        // The seals encrypt it, so signing them would not notice a private key in the text.
        signer.refuseSecretKey(template)
        // The message shown is the rumor that is wrapped: recipients open it under the same id, and
        // no signer call is spent on it (a rumor travels unsigned).
        val rumor = RumorAssembler.assembleRumor(signer, template)
        port.showLocally(rumor) { sendMessage(template, onSent) }
        val result =
            try {
                val difficulty = port.wrapPowDifficulty()
                if (difficulty != null) {
                    // Seal inline, in the caller's interaction context; only the local wrap mining may queue.
                    val seals = PrivateWraps.seal(rumor, rumor.groupMembers(), signer)
                    val unmined = NIP17Factory.Result(rumor, emptyList())
                    if (port.queueWrapMining(seals, difficulty, unmined, onSent)) return null
                    NIP17Factory.Result(rumor, mineWrapsCancellably(seals, difficulty))
                } else {
                    PrivateWraps.sealAndWrap(rumor, rumor.groupMembers(), signer)
                }.also { port.deliver(it, onSent) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                port.markFailed(rumor)
                throw e
            }
        onSent()
        return result
    }

    /** [sendMessage] for an encrypted file header (kind 15), signed as the app has always sent it. */
    suspend fun sendFile(template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>): NIP17Factory.Result? = port.holding(template.tags.taggedUserIds().toSet()) { sendHeldFile(template) }

    private suspend fun sendHeldFile(template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>): NIP17Factory.Result? {
        if (!port.nip17Enabled()) return null
        val signer = port.signer
        signer.refuseSecretKey(template)
        val difficulty = port.wrapPowDifficulty()
        val result =
            if (difficulty != null) {
                val message = signer.sign(template)
                val seals = PrivateWraps.seal(message, message.groupMembers(), signer)
                if (port.queueWrapMining(seals, difficulty, NIP17Factory.Result(message, emptyList())) {}) return null
                NIP17Factory.Result(message, mineWrapsCancellably(seals, difficulty))
            } else {
                val message = signer.sign(template)
                PrivateWraps.sealAndWrap(message, message.groupMembers(), signer)
            }
        port.deliver(result)
        return result
    }

    /**
     * Sends an Open Markets order message, shown under its final id like a chat message. Its rumor is
     * never signed: a signature would turn a kind 16 or 17 into a public repost or reaction. Its wraps
     * are mined here even when the port has a queue: a checkout has to know that the order went out.
     * Returns null when NIP-17 is off. [onSending] runs once it is signed, right before a relay can get
     * it, and stops the send by throwing.
     */
    suspend fun <T : OrderMessageEvent> sendOrder(
        template: EventTemplate<T>,
        onSending: suspend () -> Unit = {},
    ): NIP17Factory.Result? {
        port.signer.refuseSecretKey(template)
        val rumor: OrderMessageEvent = RumorAssembler.assembleRumor(port.signer, template)
        return port.holding(rumor.groupMembers()) { sendHeldOrder(rumor, isRetry = false, onSending) }
    }

    /** [sendOrder] for a [rumor] already assembled: the user sends it again, so its relays are dialed at once. */
    suspend fun sendOrder(
        rumor: OrderMessageEvent,
        onSending: suspend () -> Unit = {},
    ): NIP17Factory.Result? = port.holding(rumor.groupMembers()) { sendHeldOrder(rumor, isRetry = true, onSending) }

    /** [Nip17SendPort.isAccepted]. */
    suspend fun isAccepted(result: NIP17Factory.Result): Boolean = port.isAccepted(result)

    /** [Nip17SendPort.acceptance]. */
    fun acceptance(message: HexKey): Flow<Boolean> = port.acceptance(message)

    private suspend fun sendHeldOrder(
        rumor: OrderMessageEvent,
        isRetry: Boolean,
        onSending: suspend () -> Unit,
    ): NIP17Factory.Result? {
        if (!port.nip17Enabled()) return null
        // It holds a home address or spendable proofs: one person reads it, never a group.
        requireNotNull(rumor.recipient()) { "An order message goes to exactly one user" }
        port.showLocally(rumor) { sendOrder(rumor, onSending) }
        return try {
            if (isRetry) port.findInboxes(rumor.groupMembers())
            val difficulty = port.wrapPowDifficulty()
            if (difficulty != null) {
                NIP17Factory.Result(rumor, mineWrapsCancellably(PrivateWraps.seal(rumor, rumor.groupMembers(), port.signer), difficulty))
            } else {
                NIP17Factory().wrapOrderNIP17(rumor, port.signer.withoutClientTag())
            }.also {
                onSending()
                if (isRetry) port.forgiveDials(it)
                port.deliver(it)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            port.markFailed(rumor)
            throw e
        }
    }

    /** [mineWraps] inline, stopping (with a [CancellationException]) once the calling coroutine is cancelled. */
    private suspend fun mineWrapsCancellably(
        seals: NIP17Factory.SealsForWrapping,
        difficulty: Int,
    ): List<GiftWrapEvent> {
        val context = currentCoroutineContext()
        return mineWraps(seals, difficulty) { context.isActive }
    }

    companion object {
        /** Wraps each of [seals] in an envelope mined to [difficulty] on its ephemeral key, here. */
        fun mineWraps(
            seals: NIP17Factory.SealsForWrapping,
            difficulty: Int,
            isActive: () -> Boolean = { true },
        ): List<GiftWrapEvent> {
            val mine: GiftWrapTemplateConversion = { template, ephemeralPubKey ->
                PoWMiner.run(template, ephemeralPubKey, difficulty, isActive)
            }
            return seals.seals.map { NIP17Factory().wrapSeal(it, seals.expirationDelta, templateConversion = mine) }
        }
    }
}
