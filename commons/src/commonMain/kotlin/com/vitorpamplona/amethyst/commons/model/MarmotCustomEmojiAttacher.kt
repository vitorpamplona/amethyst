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
package com.vitorpamplona.amethyst.commons.model

import androidx.collection.LruCache
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotEmojiMediaPort
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotEmojiUploadCache
import com.vitorpamplona.marmot.appComponents.EncryptedMediaPolicyV2
import com.vitorpamplona.marmot.appComponents.EncryptedMediaReferenceV2
import com.vitorpamplona.marmot.appComponents.EncryptedMediaV2
import com.vitorpamplona.marmot.appComponents.MarmotMediaType
import com.vitorpamplona.marmot.appComponents.MediaLocatorV2
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.foundation.appEvents.MarmotCustomEmoji
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * Custom emoji in a Marmot group, MDK's way: each picture is downloaded once, encrypted as an
 * `encrypted-media-v2` attachment of the group and uploaded, and the message carries the reference
 * (`imeta` + `emoji` tags) instead of a public URL other Marmot clients refuse to fetch.
 *
 * Headless: the app's `AccountMarmotActions` and amy's `marmot message send|edit` both attach
 * through one of these, so a message from either carries the same tags. [manager] and [port] are
 * read on each call (both can be set after construction); [signerPubKey] authors the rumor.
 */
class MarmotCustomEmojiAttacher(
    private val manager: () -> MarmotManager?,
    private val port: () -> MarmotEmojiMediaPort?,
    private val signerPubKey: HexKey,
) {
    /**
     * Pack pictures already downloaded, by URL: a pack is a handful of small images used over and
     * over, so each is fetched once. Bounded by bytes; the port caps every download.
     */
    private val emojiImages =
        object : LruCache<String, MarmotEmojiMediaPort.Image>(EMOJI_IMAGE_CACHE_BYTES) {
            override fun sizeOf(
                key: String,
                value: MarmotEmojiMediaPort.Image,
            ) = value.bytes.size
        }

    private val emojiUploads = MarmotEmojiUploadCache()

    /**
     * Encrypt the picture of [emoji] as an `encrypted-media-v2` attachment of
     * [nostrGroupId] and upload it, the way MDK sends a custom emoji: the
     * picture travels as ciphertext and the group sees only the reference.
     *
     * Encrypted under the current epoch's media key, which [AttachedEmoji.epoch] names: the message
     * carrying it must go out pinned to that epoch (`AccountMarmotActions.sendMarmotGroupMessage`, amy's `marmot message send`).
     * Returns null when the platform has no port, the image cannot be fetched,
     * or no blob server takes it.
     */
    suspend fun encrypt(
        nostrGroupId: HexKey,
        emoji: EmojiUrlTag,
    ): AttachedEmoji? {
        val manager = manager() ?: return null
        val port = port() ?: return null
        return try {
            val key = manager.mediaUploadKey(nostrGroupId) ?: return null
            emojiUploads.get(nostrGroupId, key.epoch, emoji.url)?.let { return AttachedEmoji(it, key.epoch) }
            val image = emojiImages[emoji.url] ?: port.download(emoji.url)?.also { emojiImages.put(emoji.url, it) } ?: return null
            val mediaType =
                image.contentType
                    ?.substringBefore(';')
                    ?.trim()
                    ?.let { MarmotMediaType.canonicalize(it) }
                    ?.takeIf { it.startsWith("image/") }
                    ?: mediaTypeFromUrl(emoji.url)
                    ?: return null
            val filename = emojiFilename(emoji.code, mediaType)
            val sealed = EncryptedMediaV2.encrypt(image.bytes, key.mediaSecret, mediaType, filename)
            val url = port.uploadCiphertext(sealed.ciphertext) ?: return null
            val reference =
                EncryptedMediaReferenceV2(
                    locators = listOf(MediaLocatorV2(EncryptedMediaPolicyV2.INITIAL_LOCATOR_KIND, url)),
                    ciphertextSha256 = sealed.ciphertextSha256,
                    plaintextSha256 = sealed.plaintextSha256,
                    nonce = sealed.nonce,
                    mediaType = mediaType,
                    filename = filename,
                )
            emojiUploads.remember(nostrGroupId, key.epoch, emoji.url, reference)
            AttachedEmoji(reference, key.epoch)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("MarmotDbg", "could not attach :${emoji.code}: in ${nostrGroupId.take(8)}", e)
            null
        }
    }

    /**
     * [rumor] (a kind:9 or kind:7 Marmot payload) with every custom emoji in
     * [emojis] attached MDK's way: one `imeta` per picture, and an `emoji` tag
     * naming it by the reference's first locator. An emoji whose picture could
     * not be attached is left out, so its `:shortcode:` shows as text rather
     * than pointing receivers at a URL they must never fetch.
     *
     * Every picture is encrypted under one epoch, returned with the payload: send it pinned to
     * that epoch. A commit that lands while the pictures upload leaves them behind, so they are
     * attached again, once, under the new one.
     */
    suspend fun attach(
        nostrGroupId: HexKey,
        rumor: Event,
        emojis: List<EmojiUrlTag>,
        /**
         * A cap on all of the event's tags, for kinds MDK bounds that way (a poll: MarmotPolls.MAX_TAGS).
         * Null applies a message's limits on its extra tags.
         */
        maxTotalTags: Int? = null,
        /** Called when at least one emoji could not be attached and goes out as text. */
        onEmojiNotAttached: () -> Unit = {},
    ): PinnedRumor {
        if (emojis.isEmpty()) return PinnedRumor(rumor, null)
        val distinct = emojis.distinctBy { it.code }
        val base = rumor.tags.filter { !(it.isNotEmpty() && it[0] == MarmotCustomEmoji.TAG_EMOJI) }
        // Only as many as the tag count can take, before any download or upload: a poll spends two
        // tags per emoji (imeta + emoji), a message's limit counts the emoji tags alone.
        val room = if (maxTotalTags != null) (maxTotalTags - base.size) / 2 else MarmotCustomEmoji.MAX_MESSAGE_TAGS - base.size
        val wanted = distinct.take(room.coerceAtLeast(0))

        // In parallel: each one is a download and an upload, and one slow host should not
        // hold the others back.
        suspend fun attachAll() =
            coroutineScope {
                wanted
                    .map { emoji -> async { encrypt(nostrGroupId, emoji)?.let { emoji.code to it } } }
                    .awaitAll()
                    .filterNotNull()
            }

        var attached = attachAll()
        if (attached.any { (_, it) -> it.epoch != currentMarmotEpoch(nostrGroupId) }) attached = attachAll()
        // Still split after a second try (commits in a row): keep the newest epoch's, the only
        // ones a send can still carry.
        val epoch = attached.maxOfOrNull { (_, it) -> it.epoch }
        val kept = attached.filter { (_, it) -> it.epoch == epoch }

        val imetas = kept.map { (_, it) -> it.reference.toImetaTag() }
        val emojiTags =
            kept.map { (code, it) ->
                arrayOf(
                    MarmotCustomEmoji.TAG_EMOJI,
                    code,
                    it.reference.locators
                        .first()
                        .value,
                )
            }
        // MDK refuses to SEND past its limits on a message's extra tags (the
        // imeta rows are counted apart), and so must we, or a peer that one day
        // enforces them on receive drops the message.
        val fits =
            if (maxTotalTags != null) {
                imetas.size + emojiTags.size + base.size <= maxTotalTags
            } else {
                MarmotCustomEmoji.withinTagLimits(emojiTags + base)
            }
        if (kept.size < distinct.size || (!fits && kept.isNotEmpty())) onEmojiNotAttached()
        val tags = if (fits) imetas + emojiTags + base else base
        val template = EventTemplate<Event>(rumor.createdAt, rumor.kind, tags.toTypedArray(), rumor.content)
        return PinnedRumor(RumorAssembler.assembleRumor(signerPubKey, template), if (fits) epoch else null)
    }

    /**
     * A kind:7 on [targetId] with the custom emoji [emoji], as MDK's `reactWithMedia` builds it: `e`
     * names the target, then the picture's `imeta`, then the `emoji` tag naming it. Null when the
     * picture could not be attached; the caller then reacts with the bare shortcode as text, so no
     * receiver fetches a public URL.
     */
    suspend fun reaction(
        nostrGroupId: HexKey,
        targetId: HexKey,
        emoji: EmojiUrlTag,
    ): PinnedRumor? {
        var attached = encrypt(nostrGroupId, emoji) ?: return null
        // Left behind by a commit during the upload: attach again under the new epoch, once.
        if (attached.epoch != currentMarmotEpoch(nostrGroupId)) attached = encrypt(nostrGroupId, emoji) ?: return null
        val tags =
            arrayOf(
                arrayOf("e", targetId),
                attached.reference.toImetaTag(),
                arrayOf(
                    MarmotCustomEmoji.TAG_EMOJI,
                    emoji.code,
                    attached.reference.locators
                        .first()
                        .value,
                ),
            )
        val template = EventTemplate<Event>(TimeUtils.now(), ReactionEvent.KIND, tags, ":${emoji.code}:")
        return PinnedRumor(RumorAssembler.assembleRumor(signerPubKey, template), attached.epoch)
    }

    /** Forget the uploads of [nostrGroupId] (a group left or wiped). */
    suspend fun forget(nostrGroupId: HexKey) {
        emojiUploads.forget(nostrGroupId)
    }

    private fun currentMarmotEpoch(nostrGroupId: HexKey): Long? =
        manager()
            ?.groupManager
            ?.getGroup(nostrGroupId)
            ?.epoch

    private fun mediaTypeFromUrl(url: String): String? =
        when (url.substringBefore('?').substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "svg" -> "image/svg+xml"
            else -> null
        }

    private fun emojiFilename(
        code: String,
        mediaType: String,
    ): String {
        val ext =
            when (mediaType) {
                "image/jpeg" -> "jpg"
                "image/svg+xml" -> "svg"
                else -> mediaType.substringAfter('/').substringBefore('+')
            }
        val safe = code.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "emoji" }.take(200)
        return "$safe.$ext"
    }
}

/** A custom emoji's picture attached to a group message, and the epoch whose media key encrypted it. */
class AttachedEmoji(
    val reference: EncryptedMediaReferenceV2,
    val epoch: Long,
)

/** A Marmot payload ready to send, and the epoch its attachments were encrypted in; null when it has none. */
class PinnedRumor(
    val rumor: Event,
    val epoch: Long?,
)

/** Pack pictures kept in memory for re-sending, in bytes. */
private const val EMOJI_IMAGE_CACHE_BYTES = 4 * 1024 * 1024
