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
package com.vitorpamplona.amethyst.cli.stores

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.cli.readStoredOrNull
import com.vitorpamplona.amethyst.commons.model.concord.ConcordDirectInviteInbox
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.io.File

/** amy's bookkeeping for Concord Direct Invites (CORD-05 §6): the wrap ids the user declined and the communities they blocked. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class StoredInviteInbox(
    val declined: List<String> = emptyList(),
    // Left out while empty, so a file nobody blocked anything in stays as it was.
    @EncodeDefault(EncodeDefault.Mode.NEVER) val blocked: List<String> = emptyList(),
)

/**
 * `~/.amy/<account>/concord-invites.json` — the declined Direct Invite wrap ids, so a declined
 * invite (whose wrap relays keep serving until its NIP-40 expiration) never resurfaces in
 * `amy concord invites`.
 */
class ConcordInviteInboxStore(
    private val file: File,
) {
    /** Fails with `unreadable_file` when the file is there but cannot be read. */
    fun load(): StoredInviteInbox = readStoredOrNull(file, "the Concord invites you declined and blocked") ?: StoredInviteInbox()

    fun declined(): Set<String> = load().declined.toSet()

    /** The community ids whose Direct Invites never surface. */
    fun blocked(): Set<String> = load().blocked.toSet()

    /** Blocks or unblocks [communityId]; false when it already was. */
    fun setBlocked(
        communityId: String,
        blocked: Boolean,
    ): Boolean {
        val current = load()
        val id = communityId.lowercase()
        if ((id in current.blocked) == blocked) return false
        val next = if (blocked) current.blocked + id else current.blocked - id
        SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(current.copy(blocked = next)))
        return true
    }

    fun decline(wrapId: String) {
        val current = load()
        if (wrapId in current.declined) return
        // Bounded like the app's store: the newest declines are kept, a long-expired one is not worth a line.
        val next = (current.declined + wrapId).takeLast(ConcordDirectInviteInbox.DECLINED_CAP)
        SecureFileIO.writeTextAtomic(file, CliJson.files.encodeToString(current.copy(declined = next)))
    }
}
