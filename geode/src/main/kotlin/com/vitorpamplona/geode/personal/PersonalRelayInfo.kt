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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation

/**
 * The NIP-11 doc of each of a personal server's three relays. They share one `[info]` section, so
 * without this every route would say the same thing; each says instead what it is for, names the
 * owner as `pubkey`, and tells its rules in `limitation`:
 *
 *  - [INBOX]: anyone reads; the owner and their web of trust write.
 *  - [DM]: anyone delivers a gift wrap for the owner without signing in; only the owner, signed in,
 *    reads. Not `auth_required`, which NIP-11 means for every action of a connection.
 *  - [PRIVATE]: nothing happens before the owner signs in, so `auth_required`.
 *
 * Every relay's writes are restricted. Wraps are ciphertext, so the DM relay keeps no search index
 * and doesn't list NIP-50.
 */
enum class PersonalRelayInfo(
    val defaultName: String,
    val defaultDescription: String,
    private val authRequired: Boolean,
    private val search: Boolean,
) {
    INBOX(
        defaultName = "Personal inbox",
        defaultDescription = "One person's public relay, their outbox and inbox: their own posts, and the replies, mentions and zaps from people they trust. Anyone can read it.",
        authRequired = false,
        search = true,
    ),
    DM(
        defaultName = "Personal DM inbox",
        defaultDescription = "One person's direct messages: anyone can deliver a gift wrap (NIP-17) addressed to them, and only they can read it.",
        authRequired = false,
        search = false,
    ),
    PRIVATE(
        defaultName = "Personal private storage",
        defaultDescription = "One person's private relay: drafts, settings and other events only they can write and read.",
        authRequired = true,
        search = true,
    ),
    ;

    /**
     * This relay's doc at boot: [shared] (the `[info]` section) with this route's defaults, the
     * [owner] as `pubkey` unless `[info]` names one, and what the owner set over NIP-86 in [saved]
     * (this route's state file, or the seed on a first boot). [saved] wins for name, description
     * and icon only where it differs from both [shared] and the default: a state file written
     * before the routes had their own names holds the shared doc, whose generic name is no choice
     * of the owner's, and one holding today's default text takes the next version's.
     */
    fun boot(
        shared: Nip11RelayInformation,
        owner: HexKey,
        saved: Nip11RelayInformation,
    ): Nip11RelayInformation =
        shared.copy(
            name = saved.name.ownerSet(shared.name, defaultName) ?: defaultName,
            description = saved.description.ownerSet(shared.description, defaultDescription) ?: defaultDescription,
            icon = saved.icon.ownerSet(shared.icon, null) ?: shared.icon,
            pubkey = shared.pubkey ?: owner,
            supported_nips = if (search) shared.supported_nips else shared.supported_nips?.minus(NIP_50),
            limitation =
                (shared.limitation ?: RelayInformationLimitation()).copy(
                    auth_required = authRequired,
                    restricted_writes = true,
                ),
        )

    /** The seed of a first boot, before any state file: this route's doc with nothing the owner set. */
    fun seed(
        shared: Nip11RelayInformation,
        owner: HexKey,
    ): Nip11RelayInformation = boot(shared, owner, shared)

    private companion object {
        const val NIP_50 = "50"

        fun String?.ownerSet(
            shared: String?,
            default: String?,
        ): String? = this?.takeIf { it.isNotBlank() && it != shared && it != default }
    }
}
