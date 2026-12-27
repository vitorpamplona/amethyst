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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip40Expiration.expiration

/** One decrypted message as `dm list`, `dm await`, `dm watch` and `dm show` print it. */
internal sealed interface DecryptedDm {
    /** `text`, `file`, `reaction` or `nip04`. */
    val type: String
    val id: HexKey
    val wrapId: HexKey
    val from: HexKey
    val to: List<HexKey>
    val createdAt: Long
    val relay: String
    val searchText: String

    /** The other members of the conversation, when known (a reaction names only whom it reacts to). */
    val room: List<HexKey>?

    fun toJson(): Map<String, Any?>
}

internal data class TextDm(
    override val id: HexKey,
    override val wrapId: HexKey,
    override val from: HexKey,
    override val to: List<HexKey>,
    val content: String,
    val replyTo: List<HexKey>,
    val subject: String?,
    val contentWarning: String?,
    val expiration: Long?,
    override val createdAt: Long,
    override val relay: String,
    override val room: List<HexKey>? = null,
) : DecryptedDm {
    override val type: String get() = "text"
    override val searchText: String get() = content

    override fun toJson(): Map<String, Any?> =
        mapOf(
            "type" to type,
            "event_id" to id,
            "wrap_id" to wrapId,
            "author" to from,
            "to" to to,
            "content" to content,
            "reply_to" to replyTo,
            "subject" to subject,
            "content_warning" to contentWarning,
            "expiration" to expiration,
            "created_at" to createdAt,
            "relay" to relay,
            "room" to room,
        )
}

/** A NIP-25 reaction that arrived inside a gift wrap (a rumor, not a public kind:7). */
internal data class ReactionDm(
    override val id: HexKey,
    override val wrapId: HexKey,
    override val from: HexKey,
    override val to: List<HexKey>,
    val content: String,
    val target: List<HexKey>,
    override val createdAt: Long,
    override val relay: String,
    override val room: List<HexKey>? = null,
) : DecryptedDm {
    override val type: String get() = "reaction"
    override val searchText: String get() = content

    override fun toJson(): Map<String, Any?> =
        mapOf(
            "type" to type,
            "event_id" to id,
            "wrap_id" to wrapId,
            "author" to from,
            "to" to to,
            "content" to content,
            "target" to target,
            "created_at" to createdAt,
            "relay" to relay,
            "room" to room,
        )
}

internal data class FileDm(
    override val id: HexKey,
    override val wrapId: HexKey,
    override val from: HexKey,
    override val to: List<HexKey>,
    val url: String,
    val mimeType: String?,
    val encryptionAlgo: String?,
    val decryptionKey: String?,
    val decryptionNonce: String?,
    val hash: String?,
    val originalHash: String?,
    val size: Int?,
    val dimensions: String?,
    val blurhash: String?,
    val thumbhash: String?,
    val alt: String?,
    val contentWarning: String?,
    val expiration: Long?,
    val replyTo: List<HexKey>,
    override val createdAt: Long,
    override val relay: String,
    override val room: List<HexKey>? = null,
) : DecryptedDm {
    override val type: String get() = "file"
    override val searchText: String get() = if (alt == null) url else "$url $alt"

    override fun toJson(): Map<String, Any?> {
        val out =
            mutableMapOf<String, Any?>(
                "type" to type,
                "event_id" to id,
                "wrap_id" to wrapId,
                "author" to from,
                "to" to to,
                "url" to url,
                "created_at" to createdAt,
                "relay" to relay,
            )
        if (mimeType != null) out["mime_type"] = mimeType
        if (encryptionAlgo != null) out["encryption_algorithm"] = encryptionAlgo
        if (decryptionKey != null) out["decryption_key"] = decryptionKey
        if (decryptionNonce != null) out["decryption_nonce"] = decryptionNonce
        if (hash != null) out["hash"] = hash
        if (originalHash != null) out["original_hash"] = originalHash
        if (size != null) out["size"] = size
        if (dimensions != null) out["dim"] = dimensions
        if (blurhash != null) out["blurhash"] = blurhash
        if (thumbhash != null) out["thumbhash"] = thumbhash
        if (alt != null) out["alt"] = alt
        if (contentWarning != null) out["content_warning"] = contentWarning
        if (expiration != null) out["expiration"] = expiration
        out["reply_to"] = replyTo
        out["room"] = room
        return out
    }
}

/** A legacy NIP-04 DM (kind:4), decrypted. */
internal data class Nip04Dm(
    override val id: HexKey,
    override val from: HexKey,
    override val to: List<HexKey>,
    val content: String,
    val replyTo: HexKey?,
    override val createdAt: Long,
    override val relay: String,
    override val room: List<HexKey>? = null,
) : DecryptedDm {
    override val type: String get() = "nip04"
    override val wrapId: HexKey get() = id
    override val searchText: String get() = content

    override fun toJson(): Map<String, Any?> =
        mapOf(
            "type" to type,
            "event_id" to id,
            "author" to from,
            "to" to to,
            "content" to content,
            "reply_to" to listOfNotNull(replyTo),
            "created_at" to createdAt,
            "relay" to relay,
            "room" to room,
        )
}

/** The row of a kind:14 or kind:15 rumor, null for another kind of [BaseDMGroupEvent]. */
internal fun decryptedRow(
    inner: BaseDMGroupEvent,
    wrapId: HexKey,
    relayUrl: String,
    me: HexKey,
): DecryptedDm? =
    when (inner) {
        is ChatMessageEvent -> {
            TextDm(
                id = inner.id,
                wrapId = wrapId,
                from = inner.pubKey,
                to = inner.recipientsPubKey(),
                content = inner.content,
                replyTo = inner.replyTo(),
                subject = inner.tags.subject(),
                contentWarning = inner.warning(),
                expiration = inner.expiration(),
                createdAt = inner.createdAt,
                relay = relayUrl,
                room = inner.chatroomKey(me).users.sorted(),
            )
        }

        is ChatMessageEncryptedFileHeaderEvent -> {
            FileDm(
                id = inner.id,
                wrapId = wrapId,
                from = inner.pubKey,
                to = inner.recipientsPubKey(),
                url = inner.url(),
                mimeType = inner.mimeType(),
                encryptionAlgo = inner.algo(),
                decryptionKey = inner.key()?.toHexKey(),
                decryptionNonce = inner.nonce()?.toHexKey(),
                hash = inner.hash(),
                originalHash = inner.originalHash(),
                size = inner.size(),
                dimensions = inner.dimensions()?.let { "${it.width}x${it.height}" },
                blurhash = inner.blurhash(),
                thumbhash = inner.thumbhash(),
                alt = inner.alt(),
                contentWarning = inner.warning(),
                expiration = inner.expiration(),
                replyTo = inner.replyTo(),
                createdAt = inner.createdAt,
                relay = relayUrl,
                room = inner.chatroomKey(me).users.sorted(),
            )
        }

        else -> {
            null
        }
    }

/** The NIP-36 warning's reason, empty when it gives none; null without a warning. */
private fun BaseDMGroupEvent.warning(): String? = if (isSensitive()) contentWarningReason().orEmpty() else null
