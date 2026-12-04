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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * Whether a new message from [sender] in [room] may push a notification: only in a group the
 * user knows ([MarmotGroupChatroom.isKnown]: joined from a followed person's invite, accepted by
 * hand, or one the user took part in), and never from a sender the user hid. A stranger's group
 * sits in New Requests and stays quiet until the user answers it.
 */
fun marmotGroupMessageMayNotify(
    room: MarmotGroupChatroom?,
    sender: HexKey,
    followingKeySet: Set<HexKey>,
    isHidden: (HexKey) -> Boolean,
): Boolean {
    if (room == null || !room.isKnown(followingKeySet)) return false
    return !isHidden(sender)
}
