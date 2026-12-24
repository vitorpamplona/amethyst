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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnSystemEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_system_admins_changed
import com.vitorpamplona.amethyst.commons.resources.cordn_system_admins_changed_by
import com.vitorpamplona.amethyst.commons.resources.cordn_system_member_added
import com.vitorpamplona.amethyst.commons.resources.cordn_system_member_added_by
import com.vitorpamplona.amethyst.commons.resources.cordn_system_member_removed
import com.vitorpamplona.amethyst.commons.resources.cordn_system_member_removed_by
import com.vitorpamplona.amethyst.commons.resources.cordn_system_renamed
import com.vitorpamplona.amethyst.commons.resources.cordn_system_renamed_by
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** A membership or name change, centred between the messages it happened among. */
@Composable
fun CordnSystemRow(
    event: CordnSystemEvent,
    accountViewModel: AccountViewModel,
) {
    // Worded as cordn-web words its system messages ("Alice added Bob to the group") when the
    // committer is known, and without an actor when it is not. No "joined" or "left": a member is
    // only ever added or removed by another's Commit (cordn has no external commits, and MLS no
    // self-removal by Commit), so the committer is never the member.
    val by = event.by?.let { observeUserNameByHex(it, accountViewModel) }
    val text =
        when (event) {
            is CordnSystemEvent.MemberAdded -> {
                val member = observeUserNameByHex(event.member, accountViewModel)
                if (by == null) stringRes(Res.string.cordn_system_member_added, member) else stringRes(Res.string.cordn_system_member_added_by, by, member)
            }

            is CordnSystemEvent.MemberRemoved -> {
                val member = observeUserNameByHex(event.member, accountViewModel)
                if (by == null) stringRes(Res.string.cordn_system_member_removed, member) else stringRes(Res.string.cordn_system_member_removed_by, by, member)
            }

            is CordnSystemEvent.Renamed -> {
                if (by == null) stringRes(Res.string.cordn_system_renamed, event.name) else stringRes(Res.string.cordn_system_renamed_by, by, event.name)
            }

            is CordnSystemEvent.AdminsChanged -> {
                if (by == null) stringRes(Res.string.cordn_system_admins_changed) else stringRes(Res.string.cordn_system_admins_changed_by, by)
            }
        }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}
