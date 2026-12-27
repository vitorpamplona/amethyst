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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.chats.publicChannels.buzzMessageTemplate
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzGroupMentions
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.buzzWorkspaceServer
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.buzz.groupMentions.BuzzGroupMentionTag
import com.vitorpamplona.quartz.buzz.media.BuzzImeta
import com.vitorpamplona.quartz.buzz.threading.buzzThreadRootForReplyTo
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * A message as `buzz post`, `reply` and `send-later schedule` take it from the command line. Reading
 * the flags ([parse]) touches nothing; [compose] looks up what the text cites and uploads the files.
 */
internal class BuzzComposer private constructor(
    private val text: String,
    private val mentions: List<HexKey>,
    private val groupHandles: List<String>,
    private val files: List<File>,
    private val keepMetadata: Boolean,
    private val warning: String?,
    private val expiresAt: Long?,
) {
    class Composed(
        val template: EventTemplate<ChatEvent>,
        /** What the verb reports beside the published event. */
        val fields: Map<String, Any?>,
    )

    suspend fun compose(
        ctx: Context,
        relay: NormalizedRelayUrl,
        groupId: String,
        parent: Event? = null,
        broadcast: Boolean = false,
        createdAt: Long? = null,
    ): Composed {
        val groups = if (groupHandles.isEmpty()) emptyList() else resolveGroups(ctx, relay)
        val cited = cite(ctx, text)
        val attachments = files.map { upload(ctx, relay, it, keepMetadata) }
        val body = (listOf(BuzzGroupMentionTag.withHandles(cited.text, groups.map { it.handle })) + attachments.map { it.url }).filter { it.isNotEmpty() }.joinToString("\n")
        val template =
            buzzMessageTemplate(
                channelId = groupId,
                message = body,
                // The relay checks the ancestry: a nested reply names the thread's root, not its parent.
                threadRoot = parent?.let { it.tags.buzzThreadRootForReplyTo(it.id) },
                replyTo = parent?.id,
                mentions = (listOfNotNull(parent?.pubKey) + mentions + cited.mentions).distinct(),
                broadcast = broadcast,
                emojis = cited.emojis,
                attachments = attachments,
                warning = warning,
                expiresAt = expiresAt,
                createdAt = createdAt ?: TimeUtils.now(),
            ) {
                groups.forEach { add(BuzzGroupMentionTag.assemble(it.groupId)) }
            }
        return Composed(
            template,
            buildMap {
                put("content", template.content)
                if (groups.isNotEmpty()) put("mentioned_groups", groups.map { mapOf("group_id" to it.groupId, "handle" to it.handle) })
                if (attachments.isNotEmpty()) put("attachments", attachments.map(::attachmentRow))
            },
        )
    }

    /**
     * Each `--mention-group` handle's one unarchived, mentionable group ([BuzzGroupMentions]). Like
     * Buzz's CLI it refuses on a relay without [BuzzMentionableTag.NIP11_EXTENSION], which would
     * store the tag and notify nobody.
     */
    private suspend fun resolveGroups(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): List<BuzzGroupMentions.Resolution.Found> {
        if (ctx.relayInfo(relay)?.supportsExtension(BuzzMentionableTag.NIP11_EXTENSION) != true) {
            throw CliFailure("unsupported", "${relay.url} does not advertise ${BuzzMentionableTag.NIP11_EXTENSION}, so it would notify no group; nothing was sent")
        }
        val filter = Filter(kinds = listOf(GroupMetadataEvent.KIND), tags = mapOf("t" to listOf(BuzzMentionableTag.DISCOVERY_LABEL)), limit = 500)
        val snapshots = ctx.drain(mapOf(relay to listOf(filter)), 6_000).map { it.second }.filterIsInstance<GroupMetadataEvent>()
        return groupHandles.map { input ->
            when (val found = BuzzGroupMentions.resolve(input, snapshots)) {
                is BuzzGroupMentions.Resolution.Found -> found
                is BuzzGroupMentions.Resolution.Invalid -> throw CliFailure("bad_args", "not a group handle: '$input'")
                is BuzzGroupMentions.Resolution.NotFound -> throw CliFailure("not_found", "no mentionable group has the handle @${found.handle} on ${relay.url}")
                is BuzzGroupMentions.Resolution.Ambiguous -> throw CliFailure("ambiguous", "@${found.handle} names several mentionable groups (${found.groupIds.joinToString()}); not guessing")
            }
        }
    }

    /** What a text cites, as the app's composer finds it. */
    class Cited(
        val text: String,
        val mentions: List<HexKey>,
        val emojis: List<EmojiUrlTag>,
    )

    companion object {
        const val FLAGS_USAGE = "[--mention P,P] [--mention-group H,H] [--file PATH[,PATH] [--keep-metadata]] [--cw REASON] [--expiration UNIX]"

        /** Reads the shared message flags off [args]; a file alone needs no [text]. Throws bad_args. */
        fun parse(
            args: Args,
            text: String,
        ): BuzzComposer {
            val files = args.flag("file")?.let(ConcordComposer::files).orEmpty()
            require(text.isNotBlank() || files.isNotEmpty()) { "message text must not be blank" }
            val expiration = args.flag("expiration")?.let { requireNotNull(it.toLongOrNull()) { "--expiration must be a unix time" } }
            return BuzzComposer(
                text = text,
                mentions = requireNotNull(mentionsOf(args.flag("mention"))) { "--mention takes pubkeys (hex or npub), comma separated" },
                groupHandles =
                    args
                        .flag("mention-group")
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty(),
                files = files,
                keepMetadata = args.bool("keep-metadata"),
                warning = args.flag("cw"),
                expiresAt = expiration,
            )
        }

        /** Comma-separated hex/npub pubkeys, or null when one is not a pubkey. */
        fun mentionsOf(raw: String?): List<HexKey>? {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(',').map { decodePublicKeyAsHexOrNull(it.trim()) ?: return null }
        }

        /** [text] with each cited npub as a `nostr:` reference, who they are, and the account's custom emoji it uses. */
        suspend fun cite(
            ctx: Context,
            text: String,
        ): Cited {
            val tagged = OneShotNoteCache(NoteSupport.access(ctx)).tag(text)
            val emojis = if (ConcordComposer.SHORTCODE.containsMatchIn(tagged.message)) customEmojiTagsIn(tagged.message, ChatSupport.selectedEmojis(ctx, EMOJI_TIMEOUT_MS)) else emptyList()
            return Cited(tagged.message, tagged.mentions.map { it.pubKey }, emojis)
        }

        fun attachmentRow(tag: IMetaTag): Map<String, Any?> =
            mapOf(
                "url" to tag.url,
                "type" to tag.properties["m"]?.firstOrNull(),
                "sha256" to tag.properties["x"]?.firstOrNull(),
                "size_bytes" to tag.properties["size"]?.firstOrNull()?.toLongOrNull(),
            )

        /** Puts [file] on the workspace's own media server, the only one whose links it accepts. */
        private suspend fun upload(
            ctx: Context,
            relay: NormalizedRelayUrl,
            file: File,
            keepMetadata: Boolean,
        ): IMetaTag {
            val account =
                object : UploadAccount {
                    override val signer: NostrSigner = ctx.signer
                    override val offeredServers: List<ServerName> = emptyList()
                    override val mirrorServers: List<String> = emptyList()
                    override val optimizeMedia = false
                    override val mirrorUploads = false
                    override val mirrorScope: CoroutineScope? = null
                }
            val clean = MediaUploads.cleanBytes(file, keepMetadata)
            val bytes = clean.bytes
            val mime = clean.mimeType
            val state =
                ServerUploader(blossomFor = { ctx.blossom }).upload(
                    progress = UploadOrchestrator(),
                    blob = UploadBlob(HttpBody.of(bytes, mime), sha256(bytes).toHexKey(), file.name),
                    server = buzzWorkspaceServer(relay.url),
                    account = account,
                    alt = file.name,
                )
            val result =
                when (state) {
                    is UploadingState.Finished -> state.result as UploadOrchestrator.OrchestratorResult.ServerResult
                    is UploadingState.Error -> throw CliFailure("upload_failed", "${file.name}: ${state.error} ${state.params.joinToString()}".trim())
                }
            val header = result.fileHeader
            return BuzzImeta.sanitize(
                IMetaTag(result.url, mapOf("m" to listOf(header.mimeType ?: mime), "x" to listOf(header.hash), "size" to listOf(header.size.toString()))),
            )
        }

        private const val EMOJI_TIMEOUT_MS = 8_000L
    }
}
