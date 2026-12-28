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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayKeysendMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.TlvRecord
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.podcasts.PodcastBoostagram
import com.vitorpamplona.quartz.podcasts.PodcastEpisode
import com.vitorpamplona.quartz.podcasts.PodcastShow
import com.vitorpamplona.quartz.podcasts.PodcastValue
import com.vitorpamplona.quartz.podcasts.PodcastValueShare

/**
 * What a zap of a podcast episode or show pays: not its author, but the recipients of its
 * Podcasting-2.0 value-for-value block. The app's V4V handler and `amy zap event` build their
 * payments here, so the same people get the same shares with the same records.
 */
object V4VPlanner {
    /** The value block a zap of [event] pays, or null when it has none that names a payable recipient. */
    fun payableValueOf(event: Event?): PodcastValue? {
        val value = (event as? PodcastEpisode)?.episodeValue() ?: (event as? PodcastShow)?.showValue() ?: return null
        return value.takeIf { it.recipients.any { recipient -> recipient.split > 0 && !recipient.address.isNullOrBlank() } }
    }

    /** The boostagram a one-off zap of [event] sends with its keysend shares. */
    fun boost(
        event: Event?,
        totalMillisats: Long,
        senderName: String?,
        message: String? = null,
    ) = boostagram((event as? PodcastShow)?.showTitle(), (event as? PodcastEpisode)?.episodeTitle(), PodcastBoostagram.ACTION_BOOST, totalMillisats, senderName, message)

    /** What the recipients of a keysend read about it, for a payment of [totalMillisats] over all shares. */
    fun boostagram(
        podcastName: String?,
        episodeName: String?,
        action: String,
        totalMillisats: Long,
        senderName: String?,
        message: String? = null,
    ) = PodcastBoostagram(
        podcast = podcastName,
        episode = episodeName,
        action = action,
        appName = APP_NAME,
        valueMsatTotal = totalMillisats,
        message = message,
        senderName = senderName,
    )

    /**
     * `pay_keysend` lives in the NWC-04 extension. Only a wallet whose info event publishes an
     * `extensions` tag without 04 (and doesn't list `pay_keysend` in its content) is skipped;
     * a legacy wallet, or one whose info is unknown, is still asked, as before extensions
     * existed. See [NwcInfoEvent.mayUseExtensionMethod].
     */
    fun mayKeysend(info: NwcInfoEvent?): Boolean = info?.mayUseExtensionMethod(NwcMethod.PAY_KEYSEND) != false

    /**
     * The keysend paying a `node` [share], with the boostagram TLV and the recipient's own custom
     * record. Null when the share names no node.
     */
    fun keysend(
        share: PodcastValueShare,
        boostagram: PodcastBoostagram,
    ): PayKeysendMethod? {
        val pubkey = share.recipient.address ?: return null
        val records = mutableListOf(TlvRecord(PodcastValue.PODCAST_TLV_RECORD, hexTlv(boostagram.toJson())))
        val customType = share.recipient.customKey?.toLongOrNull()
        val customValue = share.recipient.customValue
        if (customType != null && customValue != null) records.add(TlvRecord(customType, hexTlv(customValue)))
        return PayKeysendMethod.create(amount = share.amountMilliSats, pubkey = pubkey, tlvRecords = records)
    }

    /**
     * The zap request an `lnaddress` [share] of a zap of [event] carries. It is attributed to the
     * zapped event, not to the payee: a value block's address is a raw payee, not necessarily a
     * Nostr identity.
     */
    suspend fun zapRequest(
        ctx: ZapContext,
        event: Event,
        share: PodcastValueShare,
        message: String,
        zapType: ZapReceiptEvent.ZapType = ZapReceiptEvent.ZapType.PUBLIC,
    ): ZapRequestEvent? =
        ZapPlanner.eventZapRequest(
            ctx = ctx,
            event = event,
            toUser = null,
            amountMillisats = share.amountMilliSats,
            lnAddress = share.recipient.address,
            message = message,
            zapType = zapType,
        )

    /** The app name a boostagram carries. */
    private const val APP_NAME = "Amethyst"

    /** Hex-encodes a TLV value string as NIP-47 `pay_keysend` requires (UTF-8 bytes → hex). */
    private fun hexTlv(value: String): String = value.encodeToByteArray().toHexKey()
}
