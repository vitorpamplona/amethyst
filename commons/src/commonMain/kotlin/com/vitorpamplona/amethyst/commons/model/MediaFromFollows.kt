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

import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * Whether a post's images, videos and link previews wait for a tap instead of loading on their
 * own: the user turned on "media only from people you follow" and [author] is neither the user
 * nor someone they follow. Loading media shows the user's IP address to the server that hosts
 * it, which the author of a post picks. An author not known yet counts as a stranger.
 */
fun mediaWaitsForTap(
    onlyFromFollows: Boolean,
    author: HexKey?,
    me: HexKey,
    follows: Set<HexKey>,
): Boolean = onlyFromFollows && (author == null || (author != me && author !in follows))

/** [mediaWaitsForTap] for [note] in [account], as the settings and follow list stand now. */
fun Account.mediaWaitsForTap(
    note: Note,
    onlyFromFollows: Boolean,
): Boolean = mediaWaitsForTap(onlyFromFollows, note.author?.pubkeyHex, signer.pubKey, followingKeySet())
