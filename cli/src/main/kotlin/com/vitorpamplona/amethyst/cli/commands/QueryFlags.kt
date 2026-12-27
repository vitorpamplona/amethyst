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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyOnlyAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The query flags `fetch`, `subscribe`, `count`, `sync`, `filter` and `store` share:
 *
 *   --kind 1,7                  kind numbers
 *   --author a,b                npub / nprofile / 64-hex, an alias or name@domain
 *   --id x,y                    note / nevent / naddr / 64-hex
 *   --tag e=<id>,p=<who>,t=nostr   tag values, any of them; `&t=x` asks for all of them (NIP-91);
 *                               `\,` is a comma inside a value
 *   --since / --until           unix seconds
 *   --limit N, --search TEXT
 *   --filter JSON|-             whole NIP-01 filters instead: an object, an array, or one per line
 *
 * [parse] reads and checks everything that needs no network, so a malformed flag fails before
 * anything is opened. An entry that can't be read is always an error: dropping it would run a
 * *weaker* filter than the one asked for and return silently wrong results.
 */
class QueryFlags private constructor(
    private val kinds: List<Int>?,
    private val authors: List<Person>?,
    private val ids: List<HexKey>,
    private val addresses: List<Address>,
    private val tags: List<TagTerm>,
    private val since: Long?,
    private val until: Long?,
    /** `--limit` as given; null when it wasn't. */
    val limit: Int?,
    private val search: String?,
    private val written: List<Filter>?,
) {
    /** A key, or a name only an alias file or a NIP-05 server can turn into one. */
    internal class Person(
        val raw: String,
        val hex: HexKey?,
        /** The flag that named it, for the error. */
        val where: String,
    )

    /** One `name=value` of `--tag`. */
    internal class TagTerm(
        val name: String,
        /** `&name`: every value must be there. */
        val all: Boolean,
        private val value: String?,
        private val person: Person?,
    ) {
        suspend fun resolve(names: suspend (Person) -> HexKey): String = value ?: checkNotNull(person).let { it.hex ?: names(it) }

        suspend fun resolve(ctx: Context): String = resolve { ctx.requireUserHex(it.raw) }
    }

    /** The filters, names resolved through the account's aliases and NIP-05. */
    suspend fun filters(ctx: Context): List<Filter> = build { ctx.requireUserHex(it.raw) }

    /** The filters with no network: a name [alias] does not know is an error. */
    suspend fun localFilters(alias: (String) -> String? = { null }): List<Filter> =
        build { person ->
            alias(person.raw)?.let { decodePublicKeyOnlyAsHexOrNull(it) }
                ?: throw IllegalArgumentException("${person.where}: '${person.raw}' is not an npub, nprofile or 64-hex key (this verb is local: it can't look a name up)")
        }

    private suspend fun build(resolve: suspend (Person) -> HexKey): List<Filter> {
        if (written != null) return if (limit == null) written else written.map { it.copy(limit = limit) }

        suspend fun Person.key() = hex ?: resolve(this)

        val any = LinkedHashMap<String, MutableList<String>>()
        val every = LinkedHashMap<String, MutableList<String>>()
        tags.forEach { term ->
            (if (term.all) every else any).getOrPut(term.name) { mutableListOf() }.add(term.resolve(resolve))
        }
        val base =
            Filter(
                ids = ids.ifEmpty { null },
                authors = authors?.map { it.key() }?.distinct(),
                kinds = kinds,
                tags = any.ifEmpty { null },
                tagsAll = every.ifEmpty { null },
                since = since,
                until = until,
                limit = limit,
                search = search,
            )
        if (addresses.isEmpty()) return listOf(base)
        // An address is not an id: each one is its own filter, beside the one for the plain ids.
        val byAddress =
            addresses.map { address ->
                base.copy(
                    ids = null,
                    kinds = listOf(address.kind),
                    authors = listOf(address.pubKeyHex),
                    // A replaceable kind's naddr carries an empty `d`, a tag its event doesn't have.
                    tags = (base.tags.orEmpty() + (if (address.dTag.isEmpty() && address.kind < 30000) emptyMap() else mapOf("d" to listOf(address.dTag)))).ifEmpty { null },
                )
            }
        return if (ids.isEmpty()) byAddress else listOf(base) + byAddress
    }

    companion object {
        /** Flags of a hand-built filter, which `--filter` replaces as a whole. */
        private val FIELDS = listOf("kind", "author", "id", "tag", "since", "until", "search")
        private val FILTER_KEYS = setOf("ids", "authors", "kinds", "since", "until", "limit", "search")

        /** [readStdin] answers `--filter -`. */
        fun parse(
            args: Args,
            readStdin: () -> String = { System.`in`.readBytes().decodeToString() },
        ): QueryFlags {
            val json = args.flag("filter")
            val fields = FIELDS.associateWith { args.flag(it) }
            (FIELDS + "limit" + "filter").firstOrNull { it in args.booleans }?.let { throw IllegalArgumentException("--$it needs a value") }
            val limit = number(args, "limit")?.also { require(it in 0..Int.MAX_VALUE) { "--limit must be >= 0" } }?.toInt()
            if (json != null) {
                val both = fields.filterValues { it != null }.keys
                require(both.isEmpty()) { "--filter is the whole filter: drop ${both.joinToString(", ") { "--$it" }}" }
                return QueryFlags(null, null, emptyList(), emptyList(), emptyList(), null, null, limit, null, filters(if (json == "-") readStdin() else json))
            }
            val kinds = fields["kind"]?.let { list(it).map { raw -> raw.toIntOrNull() ?: throw IllegalArgumentException("--kind expects a number, got '$raw'") } }
            val authors = fields["author"]?.let { list(it).map { raw -> person(raw, "--author") } }
            val ids = mutableListOf<HexKey>()
            val addresses = mutableListOf<Address>()
            fields["id"]?.let { list(it) }?.forEach { raw ->
                val address = addressOrNull(raw)
                if (address != null) {
                    addresses.add(address)
                } else {
                    ids.add(decodeEventIdAsHexOrNull(raw) ?: throw IllegalArgumentException("--id expects note/nevent/naddr/64-hex, got '$raw'"))
                }
            }
            require(addresses.isEmpty() || (kinds == null && authors == null)) { "an naddr in --id already names its kind and author: drop --kind and --author" }
            return QueryFlags(
                kinds = kinds,
                authors = authors,
                ids = ids,
                addresses = addresses,
                tags = fields["tag"]?.let(::tags).orEmpty(),
                since = number(args, "since"),
                until = number(args, "until"),
                limit = limit,
                search = fields["search"],
                written = null,
            )
        }

        private fun number(
            args: Args,
            name: String,
        ): Long? =
            args.flag(name)?.let {
                it.toLongOrNull() ?: throw IllegalArgumentException("--$name expects ${if (name == "limit") "a number" else "unix seconds"}, got '$it'")
            }

        private fun list(raw: String): List<String> = raw.split(',').map { it.trim() }

        private fun person(
            raw: String,
            where: String,
        ): Person {
            // Never echoed: it is a secret in the wrong place.
            require(Nip19Parser.uriToRoute(raw)?.entity !is NSec) { "$where was given an nsec (a private key); pass the npub" }
            decodePublicKeyOnlyAsHexOrNull(raw)?.let { return Person(raw, it, where) }
            val name = raw.isNotEmpty() && raw.none { it.isWhitespace() } && ('@' in raw || '.' in raw || (raw.length < 60 && !raw.startsWith("npub1") && !raw.startsWith("nprofile1")))
            require(name) { "$where expects npub/nprofile/64-hex, an alias or name@domain, got '$raw'" }
            return Person(raw, null, where)
        }

        private fun addressOrNull(raw: String): Address? = (Nip19Parser.uriToRoute(raw)?.entity as? NAddress)?.address()

        internal fun tags(raw: String): List<TagTerm> =
            splitUnescaped(raw).map { pair ->
                val idx = pair.indexOf('=')
                require(idx > 0 && idx < pair.length - 1) { "--tag expects name=value pairs, got '$pair' (several values: t=a,t=b; a comma inside a value: \\,)" }
                val all = pair.startsWith("&")
                val name = pair.substring(if (all) 1 else 0, idx).trim()
                val value = pair.substring(idx + 1).trim()
                require(name.isNotEmpty() && value.isNotEmpty()) { "--tag expects name=value pairs, got '$pair'" }
                when (name) {
                    "p", "P" -> {
                        val who = person(value, "--tag $name=")
                        TagTerm(name, all, null, who)
                    }

                    "e", "E" -> {
                        TagTerm(name, all, eventId(value) ?: throw IllegalArgumentException("--tag $name= expects note/nevent/64-hex, got '$value'"), null)
                    }

                    "a", "A" -> {
                        val address = addressOrNull(value)?.toValue() ?: value.takeIf { Address.parse(it) != null }
                        TagTerm(name, all, address ?: throw IllegalArgumentException("--tag $name= expects naddr or kind:pubkey:d, got '$value'"), null)
                    }

                    "q" -> {
                        TagTerm(name, all, addressOrNull(value)?.toValue() ?: eventId(value) ?: value, null)
                    }

                    else -> {
                        TagTerm(name, all, value, null)
                    }
                }
            }

        private fun eventId(value: String): HexKey? = if (addressOrNull(value) != null) null else decodeEventIdAsHexOrNull(value)

        /** [raw] at its commas, `\,` being one that belongs to the value. */
        internal fun splitUnescaped(raw: String): List<String> {
            val out = mutableListOf<String>()
            val current = StringBuilder()
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\\' && raw.getOrNull(i + 1) == ',') {
                    current.append(',')
                    i += 2
                    continue
                }
                if (c == ',') {
                    out.add(current.toString().trim())
                    current.clear()
                } else {
                    current.append(c)
                }
                i++
            }
            out.add(current.toString().trim())
            return out
        }

        /** NIP-01 filters as JSON: one object, an array of them, or one object per line. */
        internal fun filters(text: String): List<Filter> {
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "--filter is empty" }
            val elements: List<JsonElement> =
                try {
                    listOf(CliJson.parse(trimmed))
                } catch (e: Exception) {
                    try {
                        trimmed.lines().filter { it.isNotBlank() }.map { CliJson.parse(it) }
                    } catch (_: Exception) {
                        throw IllegalArgumentException("--filter is not JSON: ${e.message}")
                    }
                }
            val objects = elements.flatMap { if (it is JsonArray) it.toList() else listOf(it) }
            require(objects.isNotEmpty()) { "--filter holds no filter" }
            return objects.map { element ->
                val filter = element as? JsonObject ?: throw IllegalArgumentException("--filter expects NIP-01 filter objects")
                filter.forEach { (key, value) -> checkField(key, value) }
                OptimizedJsonMapper.fromJsonTo<Filter>(filter.toString())
            }
        }

        /** The reader skips what it doesn't know, which would widen the query: refuse it instead. */
        private fun checkField(
            key: String,
            value: JsonElement,
        ) {
            require(key in FILTER_KEYS || ((key.startsWith("#") || key.startsWith("&")) && key.length > 1)) { "--filter: unknown field '$key'" }
            when (key) {
                "since", "until", "limit" -> require((value as? JsonPrimitive)?.longOrNull != null) { "--filter: '$key' must be a number" }
                "search" -> require((value as? JsonPrimitive)?.isString == true) { "--filter: 'search' must be a string" }
                "kinds" -> require(value is JsonArray && value.all { (it as? JsonPrimitive)?.longOrNull != null }) { "--filter: 'kinds' must be an array of numbers" }
                else -> require(value is JsonArray && value.all { (it as? JsonPrimitive)?.isString == true }) { "--filter: '$key' must be an array of strings" }
            }
            if (key == "ids" || key == "authors") {
                require((value as JsonArray).all { (it as JsonPrimitive).content.length == 64 }) { "--filter: '$key' must be 64-character hex" }
            }
        }
    }
}
