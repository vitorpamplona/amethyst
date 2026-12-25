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
package com.vitorpamplona.amethyst.commons.followPacks

import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * What "follow this pack" adds: the pack's members that [followed] does not contain yet, in pack
 * order. The account's own key is left out (its kind 3 carries it anyway) and so is a member listed
 * twice. Empty once the whole pack is followed.
 */
fun membersToFollow(
    packMembers: List<HexKey>,
    followed: Set<HexKey>,
    self: HexKey,
): List<HexKey> {
    val result = ArrayList<HexKey>(packMembers.size)
    for (member in packMembers) {
        if (member != self && member !in followed && member !in result) result.add(member)
    }
    return result
}
