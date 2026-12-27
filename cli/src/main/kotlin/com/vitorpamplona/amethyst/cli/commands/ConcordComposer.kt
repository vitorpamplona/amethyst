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

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordMedia
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.customEmojiTagsIn
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.upload
import com.vitorpamplona.quartz.concord.cord02Community.ImagePointer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import kotlinx.coroutines.CancellationException
import java.io.File

/** What a Concord message carries beyond its words, resolved the way the app's composer does. */
internal object ConcordComposer {
    /** A `:shortcode:` somewhere in the text: without one the account's emoji packs are not fetched. */
    val SHORTCODE = Regex(":[A-Za-z0-9_-]+:")

    class Body(
        val text: String,
        val tags: Array<Array<String>>,
    )

    /**
     * [text] through the composer's tagger: a cited npub becomes a `nostr:` reference and a `p` tag,
     * which is how every Concord client finds a mention, and each of the account's custom emoji it
     * names gets its NIP-30 `emoji` tag. [alreadyTagged]: people the reply builders credit themselves.
     */
    suspend fun body(
        ctx: Context,
        text: String,
        alreadyTagged: Set<HexKey> = emptySet(),
    ): Body {
        val tagged = OneShotNoteCache(NoteSupport.access(ctx)).tag(text)
        val mentions = ConcordActions.mentionTags(tagged.mentions.map { it.pubKey }, ctx.signer.pubKey, alreadyTagged)
        return Body(tagged.message, emojiTags(ctx, tagged.message) + mentions)
    }

    /** The NIP-30 `emoji` tags of the account's packs for every `:shortcode:` in [text]. */
    suspend fun emojiTags(
        ctx: Context,
        text: String,
    ): Array<Array<String>> {
        if (!SHORTCODE.containsMatchIn(text)) return emptyArray()
        return customEmojiTagsIn(text, ChatSupport.selectedEmojis(ctx, EMOJI_TIMEOUT_MS)).map { it.toTagArray() }.toTypedArray()
    }

    /** One file sealed (CORD-03 §3) and its ciphertext uploaded. */
    class Uploaded(
        val url: String,
        val sealed: ConcordMedia.Sealed,
        val mimeType: String?,
    ) {
        fun imeta(): IMetaTag = sealed.imeta(url, mimeType)

        fun pointer(): ImagePointer = sealed.imagePointer(url)

        fun json(): Map<String, Any?> = mapOf("url" to url, "ox" to sealed.plaintextSha256, "x" to sealed.ciphertextSha256, "size" to sealed.size)
    }

    /** `--file PATH[,PATH…]` as files, or one path that itself has a comma; a missing one is `bad_args`. */
    fun files(raw: String): List<File> {
        val whole = File(raw)
        if (whole.isFile) return listOf(whole)
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { path ->
            File(path).also { require(it.isFile) { "no file at $path" } }
        }
    }

    /**
     * Seals each of [files] under its own fresh key and uploads the ciphertext to [server], else the
     * first server of the account's Blossom list (kind 10063). Fails before any upload without one.
     */
    suspend fun upload(
        ctx: Context,
        files: List<File>,
        server: String?,
        mime: String? = null,
    ): List<Uploaded> {
        val target =
            server ?: ctx.accountBlossomServers().firstOrNull()
                ?: throw CliFailure("no_server", "this account lists no Blossom server (kind 10063); pass --server URL")
        return files.map { file ->
            val sealed = ConcordMedia.seal(file.readBytes())
            val auth = BlossomAuth.createUploadAuth(sealed.ciphertextSha256, sealed.ciphertext.size.toLong(), "Encrypted attachment", ctx.signer)
            val result =
                try {
                    ctx.blossom.upload(sealed.ciphertext, "application/octet-stream", target, auth)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw CliFailure("upload_failed", "${file.name}: ${e.message}")
                }
            if (result.sha256 != null && result.sha256 != sealed.ciphertextSha256) {
                throw CliFailure("hash_mismatch", "blossom returned ${result.sha256}, expected ${sealed.ciphertextSha256}")
            }
            Uploaded(result.url ?: (target.trimEnd('/') + "/" + sealed.ciphertextSha256), sealed, mime ?: guessMime(file.name))
        }
    }

    /** A MIME type from [path]'s extension, for an attachment's `m`. */
    private fun guessMime(path: String): String? =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "txt" -> "text/plain"
            "pdf" -> "application/pdf"
            else -> null
        }

    private const val EMOJI_TIMEOUT_MS = 8_000L
}
