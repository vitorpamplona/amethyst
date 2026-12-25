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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/** A subscribed set row by [curator], as `SubscribedMuteSetsState` would hand it on. */
internal fun subscribedSet(
    dTag: String,
    vararg words: String,
    title: String = dTag,
    state: SubscribedMuteSet.State = SubscribedMuteSet.State.Loaded,
    curator: String = "c".repeat(64),
) = SubscribedMuteSet(
    address = Address(MuteSetEvent.KIND, curator, dTag),
    relayHint = null,
    title = title,
    description = null,
    words = words.toList(),
    rawWordCount = words.size,
    createdAt = 1L,
    state = state,
)

/** A user whose profile's about text is [about]. */
internal fun userWithAbout(
    pubKey: String,
    about: String,
) = User(pubKey) { Note(it.toValue()) }.also {
    it.updateUserInfo(
        UserMetadata().apply { this.about = about },
        MetadataEvent("meta-$pubKey", pubKey, 0L, emptyArray(), "{}", "sig"),
    )
}
