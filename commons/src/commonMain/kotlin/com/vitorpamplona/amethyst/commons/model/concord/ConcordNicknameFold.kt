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
package com.vitorpamplona.amethyst.commons.model.concord

import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.ConcordTimeout
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * Community nicknames (CORD-04 §10) as folded, read at a given time. A running Timeout (§8) silences
 * its member's own Nickname, so whether a self-chosen name shows depends on *when* it is read, not
 * on when the Guestbook was last folded: [silenced] is the fold with every running Timeout applied,
 * [open] the fold with none, and [at] picks, per member, by whether their Timeout still runs then.
 * A Timeout touches only its own target's self-naming, so the choice is independent per member.
 */
class ConcordNicknameFold(
    private val silenced: Map<HexKey, String>,
    private val open: Map<HexKey, String>,
    private val timeouts: Map<HexKey, ConcordTimeout>,
) {
    /** The nicknames to show at [nowSecs], by lowercase pubkey; a cleared one is absent. */
    fun at(nowSecs: Long): Map<HexKey, String> {
        if (silenced == open) return silenced
        val out = HashMap<HexKey, String>(open.size + silenced.size)
        for (k in open.keys + silenced.keys) {
            val name = if (timeouts[k]?.isRunning(nowSecs) == true) silenced[k] else open[k]
            if (name != null) out[k] = name
        }
        return out
    }

    /**
     * [pubKey]'s nickname to show at [nowSecs], or null for none: one member of [at], for a row that
     * names a single author (a channel's last-message preview, a typing line).
     */
    fun nameOf(
        pubKey: HexKey,
        nowSecs: Long,
    ): String? {
        val key = pubKey.lowercase()
        return if (timeouts[key]?.isRunning(nowSecs) == true) silenced[key] else open[key]
    }

    companion object {
        val EMPTY = ConcordNicknameFold(emptyMap(), emptyMap(), emptyMap())
    }
}
