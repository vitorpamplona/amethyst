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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.service.webaddress.WebAddress
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.GroupInviteLink
import com.vitorpamplona.quartz.nip29RelayGroups.GroupNAddrInvite
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent

/**
 * A group as a person types it. The form is decided by the token alone, never by what follows it:
 * a command that takes more words after the group could not tell `HOST/PATH TEXT` from `RELAY GID`.
 *
 * - `naddr1…[?invite=CODE]` and `RELAY'GID[?code=CODE]` name a whole group ([Named]).
 * - `ws(s)://…`, or a host with no path, is a relay, and the group id is the next word ([OnRelay]).
 * - `HOST/PATH` or `http(s)://HOST/PATH` is a web address to look up ([OnTheWeb]). A relay whose URL
 *   has a path is therefore written with its `wss://`.
 */
sealed interface RelayGroupAddress {
    /** [relayKey] is the key the address says signs the group: the relay's own. */
    data class Named(
        val groupId: GroupId,
        val relayKey: HexKey? = null,
        val inviteCode: String? = null,
    ) : RelayGroupAddress

    data class OnRelay(
        val relay: NormalizedRelayUrl,
    ) : RelayGroupAddress

    data class OnTheWeb(
        val address: WebAddress,
    ) : RelayGroupAddress

    companion object {
        /** Null when [token] is none of the forms, or an naddr that isn't a kind-39000 with a relay. */
        fun parse(token: String): RelayGroupAddress? {
            val text = token.trim().removePrefix("nostr:")
            if (text.startsWith("naddr1", ignoreCase = true)) {
                val reference = GroupNAddrInvite.parseReference(text) ?: return null
                if (reference.groupId.id.isEmpty()) return null
                return Named(reference.groupId, NAddress.parse(text.substringBefore('?'))?.author, reference.inviteCode)
            }
            if ('\'' in text) return GroupInviteLink.parse(text)?.let { Named(it.toGroupId(), null, it.code) }
            if (text.startsWith("ws://", ignoreCase = true) || text.startsWith("wss://", ignoreCase = true)) return onRelay(text)
            val web = WebAddress.parse(text)
            return when {
                web != null && web.path != "/" -> OnTheWeb(web)
                "://" in text -> null
                else -> onRelay(text)
            }
        }

        private fun onRelay(text: String): OnRelay? {
            val scheme = text.substringBefore("://", "")
            return RelayUrlNormalizer.normalizeOrNull(scheme.lowercase() + text.substring(scheme.length))?.let(::OnRelay)
        }

        /** The group a web address resolved to: a kind-39000 filter naming one `d`, on the first relay listed. */
        fun ofWebTarget(target: WebAddress.Target): Named? {
            val filter = target.filter
            if (filter.kinds?.contains(GroupMetadataEvent.KIND) == false) return null
            val id =
                filter.tags
                    ?.get("d")
                    ?.singleOrNull()
                    ?.ifBlank { null } ?: return null
            val relay = target.relays.firstOrNull() ?: return null
            return Named(GroupId(id, relay), filter.authors?.singleOrNull())
        }
    }
}
