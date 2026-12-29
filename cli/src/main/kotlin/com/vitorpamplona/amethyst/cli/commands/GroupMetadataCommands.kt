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
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.upload
import com.vitorpamplona.amethyst.commons.util.deleteOrWarn
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.marmot.OutboundGroupEvent
import com.vitorpamplona.marmot.appComponents.GroupAvatarUrlV1
import com.vitorpamplona.marmot.appComponents.MarmotWebUrl
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import java.io.File

/**
 * Metadata-only commits: rename, promote/demote, set/clear image. Each loads current
 * metadata, edits the right field, publishes a GCE commit to the group relays.
 */
object GroupMetadataCommands {
    suspend fun rename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(2, "group rename <gid> <name> (quote a name with spaces)")
        args.rejectUnknown()
        return commit(dataDir, given[0]) { ctx, gid, view ->
            ctx.marmot.setGroupProfile(gid, given[1], view.description)
        }
    }

    /** `group set-description <gid> <text...>` (alias `describe`): the group profile's description, name kept. */
    suspend fun setDescription(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.allPositionals(2, "group set-description <gid> <text>")
        args.rejectUnknown()
        return commit(dataDir, given[0]) { ctx, gid, view ->
            ctx.marmot.setGroupProfile(gid, view.name, given.drop(1).joinToString(" "))
        }
    }

    suspend fun promote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(2, "group promote <gid> <npub>")
        args.rejectUnknown()
        return commit(dataDir, given[0]) { ctx, gid, view ->
            val newAdmin = ctx.requireUserHex(given[1])
            ctx.marmot.setGroupAdmins(gid, (view.adminPubkeys + newAdmin).distinct())
        }
    }

    suspend fun demote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(2, "group demote <gid> <npub>")
        args.rejectUnknown()
        return commit(dataDir, given[0]) { ctx, gid, view ->
            val target = ctx.requireUserHex(given[1])
            ctx.marmot.setGroupAdmins(gid, view.adminPubkeys.filter { it != target })
        }
    }

    /**
     * Set the group avatar: encrypt the image in the scheme of the group's carrier
     * (`0x8002` for a current-profile group, MIP-01 v2 for a legacy one), optionally
     * push the ciphertext to Blossom (`--server`), and commit the image fields. Both
     * schemes are byte-for-byte interoperable with mdk/whitenoise.
     *
     * `group set-image <gid> <image-file> [--server URL] [--mime TYPE]`
     */
    suspend fun setImage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val gid = args.positional(0, "gid")
        val path = args.positional(1, "image-file")
        val server = BlossomArgs.server(args)
        // Read before rejectUnknown(), which refuses any flag not consumed yet.
        val mime = args.flag("mime")
        args.rejectUnknown()
        val file = File(path)
        if (!file.isFile) return Output.error("bad_args", "no such file: $path")

        val mediaType = mime ?: imageType(file)
        // Every member downloads it, so it never carries a photo's EXIF, as in the app.
        val plaintext = MediaUploads.cleanBytes(file).bytes
        // Filled in once the group is open: the scheme depends on the group's
        // avatar carrier, so the key material cannot be minted before that.
        val extra = mutableMapOf<String, Any?>()

        return try {
            setImageCommit(dataDir, gid, extra, plaintext, mediaType, server)
        } catch (e: BlobHashMismatch) {
            Output.error("hash_mismatch", e.message ?: "blossom returned a different hash")
        }
    }

    internal class BlobHashMismatch(
        message: String,
    ) : Exception(message)

    /** What [file]'s name says it is, or a JPEG when it says no picture type. */
    internal fun imageType(file: File): String = MediaUploads.mimeTypeOf(file).takeIf { it.startsWith("image/") } ?: "image/jpeg"

    private suspend fun setImageCommit(
        dataDir: DataDir,
        gid: String,
        extra: MutableMap<String, Any?>,
        plaintext: ByteArray,
        mediaType: String,
        server: String?,
    ): Int = commit(dataDir, gid, extra) { ctx, resolved, _ -> buildImageCommit(ctx, resolved, plaintext, mediaType, server, extra) }

    /** The commit setting [plaintext] as the avatar of [gid]; [extra] gets its hash and where it was uploaded. */
    internal suspend fun buildImageCommit(
        ctx: Context,
        gid: String,
        plaintext: ByteArray,
        mediaType: String,
        server: String?,
        extra: MutableMap<String, Any?>,
    ): OutboundGroupEvent {
        // `0x8002` (raw key, media type in the AAD, raw upload key) for a
        // current-profile group, MIP-01 v2 for a legacy one. Encrypting with
        // MIP-01 and storing it in `0x8002` gave avatars no conformant
        // client could open.
        val plan = ctx.marmot.planGroupImageUpload(gid, mediaType)
        val ciphertext = plan.cipher.encrypt(plaintext)
        val imageHash = sha256(ciphertext).toHexKey()

        // Optionally push the encrypted blob to Blossom, signed by the
        // scheme's upload key so an admin holding it can later replace or
        // delete the blob.
        var uploadedUrl: String? = null
        if (server != null) {
            val uploadSigner = NostrSignerInternal(KeyPair(privKey = plan.uploadSecretKey))
            val tmp = File.createTempFile("marmot-icon", ".bin")
            try {
                tmp.writeBytes(ciphertext)
                val auth = BlossomAuth.createUploadAuth(imageHash, ciphertext.size.toLong(), "Group image", uploadSigner)
                val result = ctx.blossom.upload(tmp, "application/octet-stream", server, auth)
                if (result.sha256 != null && result.sha256 != imageHash) {
                    throw BlobHashMismatch("blossom returned ${result.sha256}, expected $imageHash")
                }
                uploadedUrl = result.url
            } finally {
                tmp.deleteOrWarn("GroupMetadataCommands", "encrypted group image")
            }
        }
        extra["image_hash"] = imageHash
        extra["image_url"] = uploadedUrl
        return ctx.marmot.setGroupImage(gid, plan.componentFor(imageHash))
    }

    /**
     * Fetch the group avatar's blob from `--server` and decrypt it in the scheme
     * of the group's carrier (`0x8002` or MIP-01), writing the plaintext to `--out`.
     *
     * `group download-image <gid> --server URL --out FILE`
     */
    suspend fun downloadImage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val rawGid = args.positional(0, "gid")
        val server = BlossomArgs.server(args) ?: return Output.error("bad_args", "group download-image <gid> --server URL --out FILE")
        val out = args.flag("out") ?: return Output.error("bad_args", "group download-image <gid> --server URL --out FILE")
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rawGid)
            ctx.syncIncoming()
            val view = ctx.marmot.groupView(gid) ?: return Output.error("not_member", "not a member of group $gid")
            val image = view.image ?: return Output.error("not_found", "group $gid has no Blossom avatar")
            val ciphertext =
                ctx.blossom.download(BlossomServerUrl.blob(server, image.hash))
                    ?: return Output.error("download_failed", "blob ${image.hash} not on $server")
            val plaintext =
                image.cipher().decryptOrNull(ciphertext)
                    ?: return Output.error("decrypt_failed", "the avatar did not decrypt under the ${image.scheme} scheme")
            File(out).writeBytes(plaintext)
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "image_hash" to image.hash,
                    "scheme" to image.scheme.name,
                    "media_type" to image.mediaType,
                    "bytes" to plaintext.size,
                    "out" to out,
                ),
            )
            return 0
        }
    }

    /** Remove the group avatar. `group clear-image <gid>` */
    suspend fun clearImage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group clear-image <gid>")
        args.rejectUnknown()
        return commit(dataDir, given[0]) { ctx, gid, _ -> ctx.marmot.setGroupImage(gid, null) }
    }

    /**
     * Point the group avatar at a plain `https` URL (`0x8007`).
     *
     * The URL is normalized by the component's encoder, so what gets committed
     * may differ from what was typed — the emitted `avatar_url` is the stored
     * form, not the argument.
     *
     * `group set-avatar-url <gid> <https-url> [--dim WIDTHxHEIGHT] [--thumbhash TEXT]`
     */
    suspend fun setAvatarUrl(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val gid = args.positional(0, "gid")
        val url = args.positional(1, "url")
        val dim = args.flag("dim")
        val thumbhash = args.flag("thumbhash")
        args.rejectUnknown()

        val avatar =
            try {
                GroupAvatarUrlV1(
                    url = MarmotWebUrl.normalize(url, label = "avatar URL"),
                    dim = dim?.encodeToByteArray() ?: ByteArray(0),
                    thumbhash = thumbhash?.encodeToByteArray() ?: ByteArray(0),
                )
            } catch (e: IllegalArgumentException) {
                return Output.error("bad_args", e.message ?: "invalid avatar URL")
            }

        return commit(dataDir, gid, mapOf("avatar_url" to avatar.url)) { ctx, resolved, _ ->
            ctx.marmot.setGroupAvatarUrl(resolved, avatar)
        }
    }

    /**
     * Set the disappearing-message duration. `group set-retention <gid> <secs>`
     *
     * `0` turns disappearing messages off. The change is not retroactive:
     * every message already carries the expiry pinned from the epoch that
     * delivered it, so this only governs what arrives after the commit.
     */
    suspend fun setRetention(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val gid = args.positional(0, "gid")
        val raw = args.positional(1, "secs")
        args.rejectUnknown()

        val secs =
            raw.toULongOrNull()
                ?: return Output.error("bad_args", "secs must be a whole number of seconds (0 disables)")

        return commit(dataDir, gid, mapOf("disappearing_secs" to secs.toString())) { ctx, resolved, _ ->
            ctx.marmot.setMessageRetention(resolved, secs)
        }
    }

    /** Remove the https avatar link. `group clear-avatar-url <gid>` */
    suspend fun clearAvatarUrl(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val given = args.firstPositionals(1, "group clear-avatar-url <gid>")
        args.rejectUnknown()
        return commit(dataDir, given[0], unchanged = { it.avatarUrl == null }) { ctx, gid, _ -> ctx.marmot.setGroupAvatarUrl(gid, null) }
    }

    /**
     * Run one metadata commit and report it.
     *
     * The mutation goes through [MarmotManager]'s profile-agnostic setters
     * rather than being applied to a legacy `MarmotGroupData` here. Building
     * that blob locally was the bug: `groupMetadata` is null for every
     * current-profile group, so this bootstrapped a legacy `0xF2EE` extension
     * and committed it INTO a current-profile group — the rename appeared to
     * succeed locally and every peer kept showing the old name.
     */
    private suspend fun commit(
        dataDir: DataDir,
        rawGid: HexKey,
        extra: Map<String, Any?> = emptyMap(),
        /** True when the group already is what this commit would make it: nothing is committed. */
        unchanged: (MarmotManager.GroupView) -> Boolean = { false },
        mutate: suspend (Context, HexKey, MarmotManager.GroupView) -> OutboundGroupEvent,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rawGid)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")
            val view = ctx.marmot.groupView(gid) ?: return Output.error("not_member", "not a member of group $gid")

            // MIP-01 and the current profile alike: only an admin may change a group's metadata.
            if (!ctx.marmot.isGroupAdmin(gid)) return Output.error("not_admin", "only a group admin may change group $gid")
            if (unchanged(view)) {
                Output.emit(
                    mapOf("group_id" to gid, "name" to view.name, "admins" to view.adminPubkeys, "epoch" to ctx.marmot.groupEpoch(gid), "changed" to false) + extra,
                )
                return 0
            }

            val commit = mutate(ctx, gid, view)
            val targets = ctx.marmotGroupRelays(gid).ifEmpty { ctx.outboxRelays() }
            val ack = ctx.publish(commit.signedEvent, targets)
            RawEventSupport.publishGuard(ack, commit.signedEvent.id)?.let { return it }

            val after = ctx.marmot.groupView(gid)
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "name" to (after?.name ?: view.name),
                    "admins" to (after?.adminPubkeys ?: view.adminPubkeys),
                    "epoch" to ctx.marmot.groupEpoch(gid),
                    "commit_event_id" to commit.signedEvent.id,
                    "changed" to true,
                ) + RawEventSupport.ackFields(ack) + extra,
            )
            return 0
        }
    }
}
