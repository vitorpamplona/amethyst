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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.marmot.MarmotEmojiMediaService
import com.vitorpamplona.amethyst.commons.model.MarmotCustomEmojiAttacher
import com.vitorpamplona.amethyst.commons.model.PinnedRumor
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotCustomEmoji
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji

/**
 * The app's Marmot text sends (`BaseAccountViewModel.sendMarmotGroupMessageWithCustomEmoji` and
 * `sendMarmotGroupMessageEdit`) for amy: the text runs through the app's tagger (`@npub…` become
 * `nostr:` links with a `p` each), the rumor comes from the manager's builder, and every custom
 * emoji of the account's packs the text uses is attached encrypted by the shared
 * [MarmotCustomEmojiAttacher], so the message is pinned to the epoch its pictures were
 * encrypted in.
 */
object MarmotSendSupport {
    class Sent(
        val rumor: Event,
        val outbound: OutboundGroupEvent,
        val ack: Map<NormalizedRelayUrl, PublishResult>,
        /** Custom emoji in the text that went out as plain `:shortcode:` text. */
        val emojiNotAttached: Boolean,
    )

    /** The tagged text and its mentions, as the composer's tagger leaves them. */
    suspend fun tag(
        ctx: Context,
        text: String,
    ): OneShotNoteCache.Tagged = OneShotNoteCache(NoteSupport.access(ctx)).tag(text)

    /**
     * [rumor] with the custom emoji of [text] attached, sealed for the group, published to its relays
     * and persisted as our own message. [maxTotalTags] as [MarmotCustomEmojiAttacher.attach] takes it.
     */
    suspend fun send(
        ctx: Context,
        gid: String,
        rumor: Event,
        text: String,
        timeoutMs: Long = 4_000,
        maxTotalTags: Int? = null,
    ): Sent {
        var notAttached = false
        val emojis = emojisIn(ctx, text, timeoutMs)
        val pinned = if (emojis.isEmpty()) PinnedRumor(rumor, null) else attacher(ctx).attach(gid, rumor, emojis, maxTotalTags) { notAttached = true }
        return deliver(ctx, gid, pinned, notAttached)
    }

    /**
     * The app's reaction to [target]: a custom emoji of the account's packs (`:name:`, or the
     * `:name:url` a chip carries) goes as an encrypted picture of the reaction, and as its bare
     * shortcode when it can't be attached; anything else is a plain kind 7.
     */
    suspend fun react(
        ctx: Context,
        gid: String,
        target: Event,
        reaction: String,
        timeoutMs: Long = 4_000,
    ): Sent {
        val shortcode = MarmotCustomEmoji.reactionShortcode(reaction) ?: return deliver(ctx, gid, PinnedRumor(ctx.marmot.buildReactionRumor(target, reaction), null), keepUnsent = false)
        val attached = emojisIn(ctx, shortcode, timeoutMs).firstOrNull()?.let { attacher(ctx).reaction(gid, target.id, it) }
        return deliver(ctx, gid, attached ?: PinnedRumor(ctx.marmot.buildReactionRumor(target, shortcode), null), attached == null, keepUnsent = false)
    }

    private suspend fun emojisIn(
        ctx: Context,
        text: String,
        timeoutMs: Long,
    ) = if (CustomEmoji.findAllEmojiCodes(text).isEmpty()) emptyList() else customEmojiTagsIn(text, ChatSupport.selectedEmojis(ctx, timeoutMs))

    /**
     * [pinned] sealed for the group in its epoch, published to the group's relays and kept as our own
     * message. With [keepUnsent] false it is kept only once a relay took it: a reaction or a
     * retraction on file counts as made, so running the command again would send nothing.
     */
    suspend fun deliver(
        ctx: Context,
        gid: String,
        pinned: PinnedRumor,
        emojiNotAttached: Boolean = false,
        keepUnsent: Boolean = true,
    ): Sent {
        val outbound = ctx.marmot.buildGroupMessage(gid, pinned.rumor, pinned.epoch)
        val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
        val ack = ctx.publish(outbound.signedEvent, targets)
        // As the manager's own text builder: our message is in the stored log whatever the relays said.
        if (keepUnsent || ack.values.any { it.accepted }) ctx.marmot.persistDecryptedMessage(gid, pinned.rumor.toJson(), outbound.epoch)
        if (emojiNotAttached) Output.warn("a custom emoji could not be attached and goes as text")
        return Sent(pinned.rumor, outbound, ack, emojiNotAttached)
    }

    /** The shared attacher over amy's HTTP client and the account's first Blossom server (kind 10063). */
    private suspend fun attacher(ctx: Context): MarmotCustomEmojiAttacher {
        val server = ctx.accountBlossomServers().firstOrNull()
        val port =
            MarmotEmojiMediaService(
                imageClient = { ctx.okhttp },
                uploadClient = { ctx.okhttp },
                uploadServer = { server },
                uploadAuth = { hash, size -> BlossomAuth.createUploadAuth(hash, size, "Uploading $hash", ctx.signer) },
            )
        return MarmotCustomEmojiAttacher({ ctx.marmot }, { port }, ctx.signer.pubKey)
    }
}
