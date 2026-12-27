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
package com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEventCache

/**
 * The private (NIP-44) emojis of the account's own packs, decrypted once per pack version.
 * [EmojiPackState] and [OwnedEmojiPacksState] read every pack again on each emission of their
 * flows, which with a remote signer was a round trip per own pack each time. A pack the account
 * didn't author has no private emojis to read and is not kept.
 */
class EmojiPackDecryptionCache(
    val signer: NostrSigner,
) {
    val cachedPrivateLists = PrivateTagArrayEventCache<EmojiPackEvent>(signer, cacheSize = 64)

    /** The pack's private emojis, or null when there are none this signer can read. */
    suspend fun privateEmojis(pack: EmojiPackEvent): List<EmojiUrlTag>? = cachedPrivateLists.privateTags(pack)?.emojis()

    /** The public emojis, then the private ones when this signer authored the pack. */
    suspend fun allEmojis(pack: EmojiPackEvent): List<EmojiUrlTag> {
        val public = pack.publicEmojis()
        val private = privateEmojis(pack) ?: return public
        return public + private
    }
}
