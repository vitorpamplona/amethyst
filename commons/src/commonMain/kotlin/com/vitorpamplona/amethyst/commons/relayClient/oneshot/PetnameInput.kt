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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip02FollowList.petnames.PetnamePath
import com.vitorpamplona.quartz.nip02FollowList.petnames.PetnameResolver
import com.vitorpamplona.quartz.nip02FollowList.petnames.PetnameRoot
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.utils.Hex

/**
 * NIP-02 petname paths as someone types them: `~/erin/david` is whoever Erin calls david, where Erin
 * is whoever the reader calls erin. Beside the spec's forms this takes the ones nak does: `~erin/david`
 * without the first slash, a `nostr:` in front, and a 64-hex key or a bare domain as the root. They
 * are rewritten to the spec's before quartz's strict [PetnamePath.parse] reads them.
 */
object PetnameInput {
    fun looksLikePath(input: String): Boolean = bare(input).startsWith(PetnamePath.PREFIX)

    private fun bare(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("nostr:", ignoreCase = true)) trimmed.substring(6) else trimmed
    }

    fun parseOrNull(input: String): PetnamePath? {
        val text = bare(input)
        if (!text.startsWith(PetnamePath.PREFIX)) return null
        val path = text.substring(1).trimEnd(PetnamePath.SEPARATOR)
        if (path.startsWith(PetnamePath.SEPARATOR)) return PetnamePath.parse("~$path")

        val root = path.substringBefore(PetnamePath.SEPARATOR)
        val rest = path.substring(root.length)
        val key = UserInput.keyOrNull(root)?.pubKey
        return when {
            key != null -> PetnamePath.parse("~${NPub.create(key)}$rest")
            '@' in root -> PetnamePath.parse(text)
            '.' in root -> PetnamePath.parse("~_@$root$rest")
            else -> PetnamePath.parse("~/$path")
        }
    }

    /**
     * The person [path] leads to from [reader]'s own follow list (null when there is no account, and
     * so no `~/…`). [followListOf] is asked for each hop, a second time with `refresh` when the list
     * it gave does not know the name; an [UnresolvedUser] says which hop led nowhere.
     */
    suspend fun walk(
        path: PetnamePath,
        reader: HexKey?,
        followListOf: suspend (pubKey: HexKey, refresh: Boolean) -> TagArray?,
        resolveNip05: suspend (String) -> HexKey,
    ): HexKey {
        var current =
            when (val root = path.root) {
                PetnameRoot.CurrentUser -> reader ?: throw UnresolvedUser("${path.encode()} starts from your own follow list, and there is no account here: start it with a key or name@domain (~npub1…/erin)")
                is PetnameRoot.PubKey -> root.pubKey
                is PetnameRoot.Nip05 -> resolveNip05(root.identifier)
            }
        path.names.forEachIndexed { hop, name ->
            val whose = if (hop == 0) NPub.create(current) else "'${path.names[hop - 1]}' (${NPub.create(current)})"
            val stored = followListOf(current, false)
            val list = if (stored == null || PetnameResolver.findByPetname(stored, name) == null) followListOf(current, true) ?: stored else stored
            if (list == null) throw UnresolvedUser("${path.encode()} stops at '$name': no follow list found for $whose")
            current = PetnameResolver.findByPetname(list, name)?.takeIf(Hex::isHexKey)?.lowercase()
                ?: throw UnresolvedUser("${path.encode()} stops at '$name': nobody in the follow list of $whose has that petname")
        }
        return current
    }

    /** [pubKey]'s follow list: the stored one if any, or with [refresh] the newest their relays have. */
    suspend fun followList(
        access: OneShotRelayAccess,
        pubKey: HexKey,
        refresh: Boolean,
        timeoutMs: Long,
    ): TagArray? {
        val filter = Filter(authors = listOf(pubKey), kinds = listOf(ContactListEvent.KIND), limit = 1)
        val received = if (refresh) access.fetch(ProfileLookup.readTargets(access, NamedUser(pubKey), timeoutMs), filter, timeoutMs).map { it.second } else emptyList()
        return (received + access.query(filter)).filter { it.pubKey == pubKey && it.kind == ContactListEvent.KIND }.maxByOrNull { it.createdAt }?.tags
    }
}
