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
import com.vitorpamplona.quartz.nip30CustomEmoji.CustomEmoji
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent

/**
 * The NIP-30 `emoji` tags [message] needs for its `:shortcode:`s to render, resolved against
 * [emojis] (one entry per code, the first pack's winning: [EmojiPackState.firstByCode]). Unknown
 * codes are skipped. [EmojiPackState.findEmojiTags] and amy's composers both resolve here.
 */
fun customEmojiTagsIn(
    message: String,
    emojis: List<EmojiPackState.EmojiMedia>,
): List<EmojiUrlTag> {
    if (emojis.isEmpty()) return emptyList()
    val byCode = emojis.associateBy { it.code }
    return CustomEmoji
        .findAllEmojiCodes(message)
        .distinct()
        .mapNotNull { code -> byCode[code]?.let { EmojiUrlTag(it.code, it.link) } }
}

/**
 * The emojis of the account's selected [packs] (kind:30030, in the kind:10030 list's order), with
 * the private ones of the packs [signer] authored, after the list's own [looseEmojis], one per code with the first pack winning: what
 * [EmojiPackState.myEmojis] holds once every pack has loaded, for a front end without that state
 * (amy).
 */
suspend fun selectedPackEmojis(
    packs: List<EmojiPackEvent>,
    signer: NostrSigner,
    looseEmojis: List<EmojiPackState.EmojiMedia> = emptyList(),
): List<EmojiPackState.EmojiMedia> =
    (
        looseEmojis +
            packs
                .distinctBy { it.addressTag() }
                .flatMap { pack -> pack.allEmojis(signer).map { EmojiPackState.EmojiMedia(it.code, it.url) } }
    ).distinctBy { it.code }
