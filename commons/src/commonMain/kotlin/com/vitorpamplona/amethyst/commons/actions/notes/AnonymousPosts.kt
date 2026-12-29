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
package com.vitorpamplona.amethyst.commons.actions.notes

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.OptionTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.RelayTag

/**
 * A post signed by a throwaway key must not say who wrote it in its tags either. The composer
 * builds it over the account's cache and lists, so before it is mined and signed [scrub] takes out:
 *  * the relays a poll reads its answers from (the account's outbox): [pollRelays] instead;
 *  * a relay hint, in a tag or in a `nostr:` reference of the text, that is one of [ourRelays] and
 *    not one the person hinted at writes to: it only says where the account happened to see them;
 *  * the address of an emoji set the account made (the emoji itself stays).
 *
 * Doing it twice changes nothing, so a mined template keeps its work.
 */
class AnonymousPosts(
    private val cache: EventCache,
    private val me: HexKey,
    private val ourRelays: Set<NormalizedRelayUrl>,
    private val pollRelays: Set<NormalizedRelayUrl>,
) {
    fun <T : Event> scrub(template: EventTemplate<T>): EventTemplate<T> {
        // A group's event is read by its members only, on the host its hints name.
        val keepsHints = template.tags.hTag() != null
        val tags = if (template.kind == PollEvent.KIND) withPollRelays(template.tags) else template.tags
        return EventTemplate(
            template.createdAt,
            template.kind,
            Array(tags.size) { scrub(tags[it], keepsHints) },
            if (keepsHints) template.content else scrub(template.content),
        )
    }

    private fun withPollRelays(tags: TagArray): TagArray = (tags.filter { it.firstOrNull() != RelayTag.TAG_NAME } + RelayTag.assemble(pollRelays.toList())).toTypedArray()

    private fun scrub(
        tag: Array<String>,
        keepsHints: Boolean,
    ): Array<String> =
        when (tag.firstOrNull()) {
            EmojiUrlTag.TAG_NAME -> if (tag.size > 3 && ownerOf(tag[3]) == me) tag.copyOf(3).requireNoNulls() else tag
            in HINTED -> if (keepsHints) tag else withoutOurHint(tag)
            OptionTag.TAG_NAME, PollOptionTag.TAG_NAME -> if (keepsHints || tag.size < 3) tag else with(tag, 2, scrub(tag[2]))
            else -> tag
        }

    private fun withoutOurHint(tag: Array<String>): Array<String> {
        if (tag.size < 3 || tag[2].isEmpty()) return tag
        val relay = RelayUrlNormalizer.normalizeOrNull(tag[2]) ?: return tag
        val whose =
            when (tag[0]) {
                "p", "P", "zap" -> tag[1]
                "a", "A" -> ownerOf(tag[1])
                else -> if (':' in tag[1]) ownerOf(tag[1]) else authorOf(tag[1])
            }
        if (!givesUsAway(relay, whose)) return tag
        return if (tag.size == 3) tag.copyOf(2).requireNoNulls() else with(tag, 2, "")
    }

    private fun scrub(text: String): String {
        if ("nostr:" !in text) return text
        return REFERENCE.replace(text) { match ->
            when (val entity = Nip19Parser.uriToRoute(match.value)?.entity) {
                is NProfile -> cleaned(entity.relay, entity.hex) { NProfile.createNostrUri(entity.hex, it) }
                is NEvent -> cleaned(entity.relay, entity.author ?: authorOf(entity.hex)) { NEvent.createNostrUri(entity.hex, entity.author, entity.kind, it) }
                is NAddress -> cleaned(entity.relay, entity.author) { NAddress.createNostrUriOrNull(entity.kind, entity.author, entity.dTag, it) }
                else -> null
            } ?: match.value
        }
    }

    /** [encode] of [relays] without those that give us away, or null when none does. */
    private inline fun cleaned(
        relays: List<NormalizedRelayUrl>,
        whose: HexKey?,
        encode: (List<NormalizedRelayUrl>) -> String?,
    ): String? {
        val kept = relays.filterNot { givesUsAway(it, whose) }
        return if (kept.size == relays.size) null else encode(kept)
    }

    private fun givesUsAway(
        relay: NormalizedRelayUrl,
        whose: HexKey?,
    ): Boolean = relay in ourRelays && whose?.let { cache.getUserIfExists(it)?.outboxRelays()?.contains(relay) } != true

    private fun authorOf(eventId: HexKey): HexKey? = cache.getNoteIfExists(eventId)?.let { it.event?.pubKey ?: it.author?.pubkeyHex }

    private fun ownerOf(address: String): HexKey? = address.split(':', limit = 3).getOrNull(1)

    private fun with(
        tag: Array<String>,
        index: Int,
        value: String,
    ) = tag.copyOf().also { it[index] = value }

    companion object {
        /** Tags whose third value is a relay hint. */
        private val HINTED = setOf("e", "E", "a", "A", "q", "p", "P", "zap")

        private val REFERENCE = Regex("nostr:(nevent1|nprofile1|naddr1)[qpzry9x8gf2tvdw0s3jn54khce6mua7l]+")
    }
}
