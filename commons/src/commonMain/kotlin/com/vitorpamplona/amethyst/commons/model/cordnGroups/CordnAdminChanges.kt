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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import androidx.compose.runtime.Immutable
import com.vitorpamplona.cordn.groups.CordnGroupPolicy
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * What making a member an admin, or taking it away, does to a cordn group's admin list, checked
 * before the info screen offers it.
 *
 * The list rides in the group's metadata extension (`spec/01.md` §5.3): empty is egalitarian,
 * where any member may change the group and so may also name admins; otherwise only the named
 * admins may. Two outcomes need the user's say before they go out: [Change.costsMe], a change
 * after which this account can no longer change the group (stepping down, or naming somebody
 * else as the first admin of an egalitarian group); and [LastAdmin], which this screen refuses
 * outright, because an emptied list would silently turn the group egalitarian rather than leave
 * it with nobody in charge.
 */
object CordnAdminChanges {
    @Immutable
    sealed interface Outcome

    /** [admins] is the new list. */
    data class Change(
        val admins: List<HexKey>,
        val costsMe: Boolean,
    ) : Outcome

    /** Taking it from the only admin left. */
    data object LastAdmin : Outcome

    /** This account may not change the list, or the change would change nothing. */
    data object NotAllowed : Outcome

    fun makeAdmin(
        admins: List<HexKey>,
        member: HexKey,
        me: HexKey,
    ): Outcome {
        if (!CordnGroupPolicy.isAdmin(admins, me) || member in admins) return NotAllowed
        val next = admins + member
        return Change(next, costsMe = me !in next)
    }

    fun removeAdmin(
        admins: List<HexKey>,
        member: HexKey,
        me: HexKey,
    ): Outcome {
        if (!CordnGroupPolicy.isAdmin(admins, me) || member !in admins) return NotAllowed
        val next = admins - member
        if (next.isEmpty()) return LastAdmin
        return Change(next, costsMe = me !in next)
    }
}
