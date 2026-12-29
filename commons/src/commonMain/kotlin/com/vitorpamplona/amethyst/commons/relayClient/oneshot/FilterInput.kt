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

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.utils.Hex

/**
 * The value of a tag as someone typed it, for a filter or for an event: the NIP-19 code a person
 * copies becomes the hex or coordinate relays index. Decided by the tag's letter, in either case:
 * `p` holds a person, `e` an event id, `a` a coordinate and `q` an id or a coordinate. A value none
 * of them could ever hold is an [IllegalArgumentException]; every other tag keeps its value as typed.
 */
object TagInput {
    /** The value tag [name] holds for [value], or null when it is a person's name that has to be looked up. */
    fun decodeOrNull(
        name: String,
        value: String,
    ): String? =
        when (name.lowercase()) {
            "p" -> {
                UserInput.refusal(value)?.let { throw IllegalArgumentException("tag $name: $it") }
                UserInput.keyOrNull(value)?.pubKey ?: if (value.isBlank()) throw wrong(name, "a person", value) else null
            }

            "e" -> {
                eventIdOrNull(value) ?: throw wrong(name, "an event id (64-hex, note or nevent)", value)
            }

            "a" -> {
                coordinateOrNull(value) ?: throw wrong(name, "an address (naddr or kind:pubkey:identifier)", value)
            }

            "q" -> {
                eventIdOrNull(value) ?: coordinateOrNull(value) ?: throw wrong(name, "an event id or an address", value)
            }

            else -> {
                value
            }
        }

    /** [decodeOrNull], with [user] resolving a person's name. */
    suspend fun decode(
        name: String,
        value: String,
        user: suspend (String) -> HexKey,
    ): String = decodeOrNull(name, value) ?: user(value)

    /** The id [input] is, as 64 hex, a note or a nevent. */
    fun eventIdOrNull(input: String): HexKey? {
        val trimmed = input.trim()
        if (Hex.isHexKey(trimmed)) return trimmed.lowercase()
        return when (val entity = UserInput.codeOrNull(trimmed)) {
            is NNote -> entity.hex
            is NEvent -> entity.hex
            else -> null
        }
    }

    /** The coordinate [input] is, as an naddr or written out (`30023:<pubkey>:<identifier>`). */
    fun coordinateOrNull(input: String): String? {
        (UserInput.codeOrNull(input) as? NAddress)?.let { return it.aTag() }
        val trimmed = input.trim()
        return trimmed.takeIf { text -> COORDINATE_START.containsMatchIn(text) && Address.parse(text)?.let { Hex.isHexKey(it.pubKeyHex) } == true }
    }

    private val COORDINATE_START = Regex("^[0-9]{1,5}:[0-9a-fA-F]{64}:")

    private fun wrong(
        name: String,
        expected: String,
        value: String,
    ) = IllegalArgumentException("tag $name takes $expected, got ${UserInput.shown(value)}")
}

/**
 * A NIP-01 filter as someone typed it: people, events and tag values in any form a person copies.
 * Building one checks everything that needs no network, so a value no event could match fails
 * before anything is asked; [toFilter] then looks up the people given by name.
 *
 * - An `naddr` among [ids] is a whole query of its own: its kind, author and `d`.
 * - An address among [authors] asks for what refers to it, as `#a`.
 * - A tag named `&t` asks for events with every value given to it (NIP-91), and `t` for any of them.
 */
class FilterInput(
    private val kinds: List<Int> = emptyList(),
    private val authors: List<String> = emptyList(),
    private val ids: List<String> = emptyList(),
    private val tags: List<Pair<String, String>> = emptyList(),
    private val since: Long? = null,
    private val until: Long? = null,
    private val limit: Int? = null,
    private val search: String? = null,
) {
    /** A person given by key ([key]) or by a name still to look up. */
    private class Person(
        val typed: String,
        val key: HexKey?,
    )

    private class Tag(
        val name: String,
        /** Every value must be there, not just one. */
        val all: Boolean,
        val typed: String,
        val value: String?,
    )

    private val address: NAddress? = ids.firstNotNullOfOrNull { UserInput.codeOrNull(it) as? NAddress }
    private val eventIds: List<HexKey> =
        if (address != null) {
            emptyList()
        } else {
            ids.map { TagInput.eventIdOrNull(it) ?: throw IllegalArgumentException("--id takes a 64-hex id, note, nevent or naddr, got ${UserInput.shown(it)}") }
        }

    private val coordinates: List<String> = authors.mapNotNull { TagInput.coordinateOrNull(it) }
    private val people: List<Person> =
        authors.filter { TagInput.coordinateOrNull(it) == null }.map { typed ->
            UserInput.refusal(typed)?.let { throw IllegalArgumentException("--author: $it") }
            Person(typed, UserInput.keyOrNull(typed)?.pubKey)
        }

    private val tagValues: List<Tag> =
        tags.map { (typedName, typed) ->
            val name = typedName.removePrefix("&")
            require(name.isNotEmpty()) { "a tag needs a name after the &" }
            Tag(name, all = name != typedName, typed, TagInput.decodeOrNull(name, typed))
        }

    init {
        require(search == null || !UserInput.holdsPrivateKey(search)) { "--search: that text holds a private key, which relays would see. Nothing was sent" }
        if (address != null) {
            require(ids.size == 1) { "an naddr in --id is a whole query: ask for it on its own, not beside other ids" }
            require(kinds.isEmpty() && authors.isEmpty() && tagValues.none { it.name == "d" }) { "an naddr in --id already names the kind, author and identifier" }
        }
        require(coordinates.isEmpty() || people.isEmpty()) {
            "--author with an address asks for what refers to it, and with a person for what they wrote: a relay would want both at once. Use --tag a=… for the address"
        }
    }

    /** Whether [toFilter] will have to look somebody up. */
    val hasNames: Boolean get() = people.any { it.key == null } || tagValues.any { it.value == null }

    suspend fun toFilter(user: suspend (String) -> HexKey): Filter {
        val base = address?.let { EventRef.filterOf(it.address()) }
        val byName = LinkedHashMap<String, MutableList<String>>()
        base?.tags?.forEach { (name, values) -> byName.getOrPut(name) { mutableListOf() } += values }
        if (coordinates.isNotEmpty()) byName.getOrPut("a") { mutableListOf() } += coordinates
        val everyByName = LinkedHashMap<String, MutableList<String>>()
        tagValues.forEach { (if (it.all) everyByName else byName).getOrPut(it.name) { mutableListOf() } += it.value ?: naming("tag ${it.name}") { user(it.typed) } }
        return Filter(
            ids = eventIds.distinct().ifEmpty { null },
            authors = base?.authors ?: people.map { it.key ?: naming("--author") { user(it.typed) } }.distinct().ifEmpty { null },
            kinds = base?.kinds ?: kinds.distinct().ifEmpty { null },
            tags = byName.mapValues { it.value.distinct() }.ifEmpty { null },
            tagsAll = everyByName.mapValues { it.value.distinct() }.ifEmpty { null },
            since = since,
            until = until,
            limit = limit,
            search = search,
        )
    }

    /** [lookUp], with [where] the name was given in front of the reason it led to nobody. */
    private inline fun naming(
        where: String,
        lookUp: () -> HexKey,
    ): HexKey =
        try {
            lookUp()
        } catch (e: UnresolvedUser) {
            throw UnresolvedUser("$where: ${e.message}")
        }
}
