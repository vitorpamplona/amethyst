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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.PinnedRumor
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotMediaPolicyServers
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotMentionTags
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadataReader
import com.vitorpamplona.amethyst.commons.service.upload.upload
import com.vitorpamplona.amethyst.commons.service.upload.withPreparedMediaFile
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.marmot.appComponents.BlobStoreEndpointV2
import com.vitorpamplona.marmot.appComponents.EncryptedMediaPolicyV2
import com.vitorpamplona.marmot.appComponents.EncryptedMediaReferenceV2
import com.vitorpamplona.marmot.appComponents.EncryptedMediaV2
import com.vitorpamplona.marmot.appComponents.MarmotMediaType
import com.vitorpamplona.marmot.appComponents.MediaLocatorV2
import com.vitorpamplona.marmot.groups.MarmotEpochMovedException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import java.io.File

/**
 * `amy marmot media` — `encrypted-media-v2` attachments (`0x800b`).
 *
 * The server only ever sees ciphertext and its hash. The key is derived from
 * the group's own MLS exporter and never leaves the group, so the blob store
 * is storage and not a party to the conversation.
 */
object MarmotMediaCommands {
    val USAGE: String =
        """
        |amy marmot media — encrypted-media-v2 attachments
        |
        |  marmot media policy GID                    print the group's media policy
        |  marmot media set-policy GID URL[,URL…]     commit a policy naming these blob stores,
        |                                              in upload/fetch fallback order
        |  marmot media enable GID                    commit a policy naming your own Blossom servers
        |                                              (kind 10063, else the app's defaults)
        |  marmot media send GID FILE [--caption TXT] encrypt, upload, and post the kind:9
        |    [--server URL] [--mime TYPE]              (--server overrides the policy's first endpoint);
        |    [--keep-metadata]                         a photo's EXIF (location, camera) is stripped unless
        |                                              you pass --keep-metadata
        |  marmot media get GID EVENT_ID --out PATH   fetch, decrypt and verify an attachment
        |    [--index N]                               (the Nth of a message's attachments, from 0)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "media",
            tail,
            "media <policy|set-policy|enable|send|get> …",
            mapOf(
                "policy" to { rest -> policy(dataDir, rest) },
                "set-policy" to { rest -> setPolicy(dataDir, rest) },
                "enable" to { rest -> enable(dataDir, rest) },
                "send" to { rest -> send(dataDir, rest) },
                "get" to { rest -> get(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun policy(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 1) return Output.error("bad_args", "media policy <gid>")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val policy = ctx.marmot.encryptedMediaPolicy(gid)
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "media_format" to policy?.mediaFormat,
                    "allowed_locator_kinds" to policy?.allowedLocatorKinds,
                    "default_blob_endpoints" to
                        policy?.defaultBlobEndpoints?.map {
                            mapOf("locator_kind" to it.locatorKind, "base_url" to it.baseUrl)
                        },
                ),
            )
            return 0
        }
    }

    private suspend fun setPolicy(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 2) return Output.error("bad_args", "media set-policy <gid> <base-url>[,<base-url>…]")
        val urls = rest[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) return Output.error("bad_args", "media set-policy needs at least one base URL")

        val policy =
            try {
                // Order is kept: it IS the upload/fetch fallback priority.
                EncryptedMediaPolicyV2.forBlossom(urls)
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "invalid media policy")
            }

        return commitPolicy(dataDir, rest[0]) { policy }
    }

    /** `media enable <gid>`: the policy the app's "enable media" button commits, from the account's own server list. */
    private suspend fun enable(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 1) return Output.error("bad_args", "media enable <gid>")
        return commitPolicy(dataDir, rest[0]) { ctx -> accountPolicy(ctx) }
    }

    /** The policy naming the account's Blossom servers, or null when it has none a policy can name. */
    internal suspend fun accountPolicy(ctx: Context): EncryptedMediaPolicyV2? {
        val own = MarmotMediaPolicyServers.of(ctx.accountBlossomServers())
        return own.ifEmpty { ctx.account().marmot.marmotMediaPolicyServers() }.takeIf { it.isNotEmpty() }?.let { EncryptedMediaPolicyV2.forBlossom(it) }
    }

    private suspend fun commitPolicy(
        dataDir: DataDir,
        group: String,
        policyOf: suspend (Context) -> EncryptedMediaPolicyV2?,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(group)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            if (!ctx.marmot.isGroupAdmin(gid)) return Output.error("not_admin", "only a group admin may set the media policy of $gid")
            val policy = policyOf(ctx) ?: return Output.error("no_endpoint", "you have no Blossom server a policy can name; publish a server list or use media set-policy")

            val commit = ctx.marmot.setEncryptedMediaPolicy(gid, policy)
            val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            val ack = ctx.publish(commit.signedEvent, targets)
            RawEventSupport.publishGuard(ack, commit.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "default_blob_endpoints" to policy.defaultBlobEndpoints.map { it.baseUrl },
                    "epoch" to ctx.marmot.groupEpoch(gid),
                    "commit_event_id" to commit.signedEvent.id,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val gid = args.positional(0, "gid")
        val path = args.positional(1, "file")
        val serverFlag = args.flag("server")
        val caption = args.flag("caption") ?: ""
        val mime = args.flag("mime")
        val keepMetadata = args.bool("keep-metadata")
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        val file = File(path)
        if (!file.isFile) return Output.error("bad_args", "no such file: $path")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val resolved = ctx.resolveGroupId(gid)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(resolved)) return Output.error("not_member", "not a member of group $resolved")

            val endpoint =
                serverFlag
                    ?: ctx.marmot
                        .encryptedMediaPolicy(resolved)
                        ?.defaultBlobEndpoints
                        ?.firstOrNull { it.locatorKind == EncryptedMediaPolicyV2.INITIAL_LOCATOR_KIND }
                        ?.baseUrl
                    ?: return Output.error(
                        "no_endpoint",
                        "group $resolved has no encrypted-media policy; pass --server or commit one with media set-policy",
                    )
            val store = BlobStoreEndpointV2(EncryptedMediaPolicyV2.INITIAL_LOCATOR_KIND, endpoint)

            // `m` has to be byte-for-byte canonical: it feeds both the key
            // derivation and the AEAD associated data, so "image/JPEG" and
            // "image/jpeg" would be different keys for the same file.
            val rawMediaType = mime ?: guessMediaType(file.name)
            // A media type that will not canonicalize is refused rather than
            // guessed at: `m` is inside both the key derivation and the AEAD
            // associated data, so a sender and a receiver that canonicalized it
            // differently would not agree on the key at all.
            val mediaType =
                MarmotMediaType.canonicalize(rawMediaType)
                    ?: return Output.error("bad_args", "'$rawMediaType' is not a usable media type")
            // The message is pinned to the epoch whose key encrypted the file, so a commit that
            // lands during the upload refuses the send instead of delivering an unreadable file.
            // What is sent is the file without its metadata, as the app's uploader sends it: a photo's
            // EXIF says where it was taken, and every member would read it.
            val bytes = if (keepMetadata) file.readBytes() else withoutMetadata(file)
            // The size and preview a receiver lays the attachment out with before it has fetched
            // and decrypted it, as the app's uploader sends them. Read from the plaintext, so they
            // describe what the receiver will see.
            val meta = if (mediaType.startsWith("image/")) MediaMetadataReader.compute(bytes, mediaType) else null
            val dim = meta?.width?.let { w -> meta.height?.let { h -> "${w}x$h" } }
            val pinned =
                try {
                    ctx.marmot.encryptMediaForSend(resolved, bytes, mediaType, file.name)
                } catch (e: IllegalArgumentException) {
                    return Output.error("bad_args", e.message ?: "cannot encrypt this attachment")
                }

            val encrypted = pinned.result
            val ciphertextHash = encrypted.ciphertextSha256.toHexKey()
            val uploadedUrl: String
            try {
                val auth =
                    BlossomAuth.createUploadAuth(
                        ciphertextHash,
                        encrypted.ciphertext.size.toLong(),
                        "Encrypted attachment",
                        ctx.signer,
                    )
                val result =
                    ctx.blossom.upload(encrypted.ciphertext, "application/octet-stream", store.serverRoot, auth)
                if (result.sha256 != null && result.sha256 != ciphertextHash) {
                    return Output.error("hash_mismatch", "blossom returned ${result.sha256}, expected $ciphertextHash")
                }
                // The locator is the canonical BUD-01 URL for the ciphertext
                // hash, not whatever the server echoed: the hash is what a
                // receiver verifies, and a server-chosen URL could name
                // something else entirely.
                uploadedUrl = store.blossomFetchUrl(ciphertextHash)
            } catch (e: Exception) {
                return Output.error("upload_failed", "${e.message}")
            }

            val reference =
                EncryptedMediaReferenceV2(
                    locators = listOf(MediaLocatorV2(EncryptedMediaPolicyV2.INITIAL_LOCATOR_KIND, uploadedUrl)),
                    ciphertextSha256 = encrypted.ciphertextSha256,
                    plaintextSha256 = encrypted.plaintextSha256,
                    nonce = encrypted.nonce,
                    mediaType = mediaType,
                    filename = file.name,
                    dim = dim,
                    thumbhash = meta?.thumbhash,
                )

            // The caption goes through the composer's tagger, so whoever it mentions gets a `p`.
            val tagged = MarmotSendSupport.tag(ctx, caption)
            val rumor = MarmotMentionTags.added(ctx.marmot.buildMediaRumor(reference, tagged.message))
            val sent =
                try {
                    MarmotSendSupport.deliver(ctx, resolved, PinnedRumor(rumor, pinned.epoch))
                } catch (e: MarmotEpochMovedException) {
                    return Output.error("epoch_moved", e.message ?: "the group moved to a new epoch during the upload; send it again")
                }
            RawEventSupport.publishGuard(sent.ack, sent.outbound.signedEvent.id)?.let { return it }

            Output.emit(
                mapOf(
                    "group_id" to resolved,
                    "inner_event_id" to sent.rumor.id,
                    "outer_event_id" to sent.outbound.signedEvent.id,
                    "locator" to uploadedUrl,
                    "ciphertext_sha256" to ciphertextHash,
                    "plaintext_sha256" to encrypted.plaintextSha256.toHexKey(),
                    "m" to mediaType,
                    "filename" to file.name,
                    "dim" to dim,
                    "thumbhash" to meta?.thumbhash,
                    "metadata_stripped" to !keepMetadata,
                ) + RawEventSupport.ackFields(sent.ack),
            )
            return 0
        }
    }

    private suspend fun get(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val gid = args.positional(0, "gid")
        val eventId = args.positional(1, "event-id")
        val out = args.flag("out") ?: return Output.error("bad_args", "media get <gid> <event_id> --out PATH [--index N]")
        // A message can carry several attachments, one imeta tag each, in the order sent.
        val index = args.intFlag("index", 0)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val resolved = ctx.resolveGroupId(gid)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(resolved)) return Output.error("not_member", "not a member of group $resolved")

            val message =
                ctx.marmot
                    .loadStoredMessages(resolved)
                    .mapNotNull { Event.fromJsonOrNull(it) }
                    .firstOrNull { it.id == eventId }
                    ?: return Output.error("not_found", "no stored message $eventId in group $resolved")

            val imetas = message.tags.filter { it.isNotEmpty() && it[0] == "imeta" }
            val reference =
                imetas
                    .getOrNull(index)
                    ?.let {
                        try {
                            EncryptedMediaV2.parseImetaTag(it)
                        } catch (e: IllegalArgumentException) {
                            return Output.error("bad_reference", e.message ?: "invalid imeta tag")
                        }
                    }
                    ?: return Output.error("no_media", "message $eventId carries no encrypted-media reference at index $index (it has ${imetas.size})")

            val locator =
                reference.locators.firstOrNull { it.kind == EncryptedMediaPolicyV2.INITIAL_LOCATOR_KIND }
                    ?: return Output.error("no_locator", "no blossom-v1 locator in message $eventId")

            val ciphertext =
                try {
                    ctx.blossom.download(locator.value)
                } catch (e: Exception) {
                    return Output.error("download_failed", "${e.message}")
                } ?: return Output.error("download_failed", "blob ${locator.value} not available")

            // The ciphertext hash is checked BEFORE decryption: it is what the
            // locator names, so a server that served something else is caught
            // here rather than as a confusing AEAD failure.
            if (!sha256(ciphertext).contentEquals(reference.ciphertextSha256)) {
                return Output.error("hash_mismatch", "the blob at ${locator.value} is not the one the message names")
            }

            // The media secret is per-epoch: the attachment opens under the key
            // of the epoch that carried this message, not the current one, or,
            // for history a linked device delivered, under the file key it gave.
            val cipher =
                ctx.marmot.mediaCipherForMessage(resolved, eventId, reference)
                    ?: return Output.error("decrypt_failed", "the media key of the epoch that carried $eventId is no longer held")
            val plaintext =
                try {
                    cipher.decrypt(ciphertext)
                } catch (e: Exception) {
                    return Output.error("decrypt_failed", "${e.message}")
                }

            File(out).writeBytes(plaintext)
            Output.emit(
                mapOf(
                    "group_id" to resolved,
                    "event_id" to eventId,
                    "locator" to locator.value,
                    "out" to out,
                    "bytes" to plaintext.size,
                    "m" to reference.mediaType,
                    "filename" to reference.filename,
                    "dim" to reference.dim,
                    "index" to index,
                    "attachments" to imetas.size,
                ),
            )
            return 0
        }
    }

    /** The bytes of [file] with a photo's EXIF taken out, its orientation kept. */
    internal suspend fun withoutMetadata(file: File): ByteArray = withPreparedMediaFile(file, stripExif = true, quality = null) { prepared, _ -> prepared.readBytes() }

    /** Extension-based guess, only as a default for `--mime`. */
    internal fun guessMediaType(name: String): String =
        when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
}
