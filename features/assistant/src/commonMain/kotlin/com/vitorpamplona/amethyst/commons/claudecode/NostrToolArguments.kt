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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Reading raw Nostr from a tool call, for the relay and Blossom tools: NIP-01 filters, relay
 * addresses, and an event that is either signed already or a template for the user to sign.
 * A model may send a JSON value as the value itself or as a string holding it; both are taken.
 */

/** Either what was asked for, or why the call can't be read: the text to answer with. */
sealed interface Parsed<out T> {
    data class Ok<T>(
        val value: T,
    ) : Parsed<T>

    data class Problem(
        val text: String,
    ) : Parsed<Nothing>
}

/** [element], or the JSON a string holds when it was given as one. Null when it is neither. */
internal fun jsonValueOf(element: JsonElement?): JsonElement? =
    when {
        element == null || element is JsonNull -> {
            null
        }

        element is JsonPrimitive && element.isString -> {
            element.content
                .trim()
                .takeIf { it.startsWith("{") || it.startsWith("[") }
                ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
        }

        else -> {
            element
        }
    }

/**
 * The NIP-01 filters in `filters` (an array of filter objects) or `filter` (one), read the way
 * a relay reads them. Each needs at least one field: an empty filter asks a relay for everything.
 */
internal fun filtersOf(arguments: JsonObject): Parsed<List<Filter>> {
    val given = jsonValueOf(arguments["filters"]) ?: jsonValueOf(arguments["filter"]) ?: return Parsed.Problem(FILTER_SHAPE)
    val objects =
        when (given) {
            is JsonArray -> given.map { it as? JsonObject ?: return Parsed.Problem(FILTER_SHAPE) }
            is JsonObject -> listOf(given)
            else -> return Parsed.Problem(FILTER_SHAPE)
        }
    if (objects.isEmpty()) return Parsed.Problem(FILTER_SHAPE)
    if (objects.size > MAX_FILTERS) return Parsed.Problem("At most $MAX_FILTERS filters per call.")
    val filters =
        objects.mapIndexed { index, obj ->
            if (obj.isEmpty()) return Parsed.Problem("Filter ${index + 1} is empty: give at least one of ids, authors, kinds, #<tag>, since, until or limit.")
            try {
                OptimizedJsonMapper.fromJsonTo<Filter>(withHexKeys(obj).toString())
            } catch (e: IllegalArgumentException) {
                return Parsed.Problem("Filter ${index + 1} isn't a NIP-01 filter: ${e.message}")
            }
        }
    return Parsed.Ok(filters)
}

/**
 * [filter] with the bech32 a model tends to paste turned into the hex relays expect: npub and
 * nprofile in `authors` and `#p`, note and nevent in `ids` and `#e`. Anything else stays as given.
 */
internal fun withHexKeys(filter: JsonObject): JsonObject =
    JsonObject(
        filter.mapValues { (key, value) ->
            val convert: ((String) -> String?)? =
                when (key) {
                    "authors", "#p", "#P" -> ::decodePublicKeyAsHexOrNull
                    "ids", "#e", "#E", "#q" -> { text -> (noteRefOf(text) as? NoteRef.Id)?.hex }
                    else -> null
                }
            if (convert == null || value !is JsonArray) {
                value
            } else {
                JsonArray(value.map { item -> (item as? JsonPrimitive)?.takeIf { it.isString }?.let { JsonPrimitive(convert(it.content.trim()) ?: it.content) } ?: item })
            }
        },
    )

/** The relay addresses in [key] (an array, or one string), normalized; null when the call gave none. */
internal fun relaysOf(
    arguments: JsonObject,
    key: String = "relays",
): Parsed<List<NormalizedRelayUrl>>? {
    val given = arguments[key] ?: return null
    val texts =
        when (val value = jsonValueOf(given) ?: given) {
            is JsonArray -> value.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return Parsed.Problem("Give $key as relay addresses (wss://…).") }
            is JsonPrimitive -> if (value.isString) listOf(value.content) else return Parsed.Problem("Give $key as relay addresses (wss://…).")
            else -> return Parsed.Problem("Give $key as relay addresses (wss://…).")
        }.map { it.trim() }.filter { it.isNotEmpty() }
    if (texts.isEmpty()) return null
    val relays = texts.map { RelayUrlNormalizer.normalizeOrNull(it) ?: return Parsed.Problem("$it isn't a relay address.") }.distinct()
    return Parsed.Ok(relays)
}

/** An event from a tool call: [Signed] as it is, or a [Template] the user's key would sign. */
sealed interface EventInput {
    data class Signed(
        val event: Event,
    ) : EventInput

    data class Template(
        val template: EventTemplate<Event>,
    ) : EventInput

    val kind: Int get() = if (this is Signed) event.kind else (this as Template).template.kind
    val content: String get() = if (this is Signed) event.content else (this as Template).template.content
    val tags: Array<Array<String>> get() = if (this is Signed) event.tags else (this as Template).template.tags
}

/**
 * The event in [element]: with `id` and `sig` it is signed already and must verify; without,
 * it is a template (`kind`, `content`, `tags`, optional `created_at`) for the user to sign.
 */
internal fun eventInputOf(element: JsonElement?): Parsed<EventInput> {
    val obj = jsonValueOf(element) as? JsonObject ?: return Parsed.Problem(EVENT_SHAPE)
    if (obj["sig"] != null || obj["id"] != null) {
        val event =
            try {
                Event.fromJson(obj.toString())
            } catch (e: Exception) {
                return Parsed.Problem("That isn't a signed Nostr event: ${e.message}. To have the user sign it, leave out id, pubkey and sig.")
            }
        if (!event.verify()) return Parsed.Problem("The event's id or signature doesn't check out, so relays would refuse it. Leave out id, pubkey and sig to have the user sign it.")
        return Parsed.Ok(EventInput.Signed(event))
    }
    val kind = (obj["kind"] as? JsonPrimitive)?.intOrNull ?: return Parsed.Problem("The event needs a whole-number kind. $EVENT_SHAPE")
    if (kind < 0 || kind > MAX_KIND) return Parsed.Problem("Kind $kind is out of range (0 to $MAX_KIND).")
    val content =
        when (val c = obj["content"]) {
            null, is JsonNull -> ""
            is JsonPrimitive -> if (c.isString) c.content else return Parsed.Problem("content must be a string.")
            else -> return Parsed.Problem("content must be a string; JSON content goes in as its text.")
        }
    val tags =
        when (val t = jsonValueOf(obj["tags"])) {
            null -> {
                emptyArray()
            }

            is JsonArray -> {
                t
                    .map { tag ->
                        (tag as? JsonArray)
                            ?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return Parsed.Problem("Every tag is an array of strings: $tag") }
                            ?.toTypedArray()
                            ?.takeIf { it.isNotEmpty() }
                            ?: return Parsed.Problem("Every tag is a non-empty array of strings: $tag")
                    }.toTypedArray()
            }

            else -> {
                return Parsed.Problem("tags must be an array of arrays of strings.")
            }
        }
    val createdAt = (obj["created_at"] as? JsonPrimitive)?.longOrNull ?: TimeUtils.now()
    return Parsed.Ok(EventInput.Template(EventTemplate(createdAt, kind, tags, content)))
}

/** What kind of event [kind] is, as NIP-01 sorts them. */
internal enum class KindClass { REGULAR, REPLACEABLE, EPHEMERAL, ADDRESSABLE }

internal fun kindClassOf(kind: Int): KindClass =
    when {
        kind == 0 || kind == 3 || kind in 10_000 until 20_000 -> KindClass.REPLACEABLE
        kind in 20_000 until 30_000 -> KindClass.EPHEMERAL
        kind in 30_000 until 40_000 -> KindClass.ADDRESSABLE
        else -> KindClass.REGULAR
    }

/** The `d` tag of [tags], for an addressable event's address. */
internal fun dTagOf(tags: Array<Array<String>>): String = tags.firstOrNull { it.size > 1 && it[0] == "d" }?.get(1) ?: ""

/** A number argument read from a number or a numeric string, kept within [range]. */
internal fun JsonObject.longIn(
    key: String,
    default: Long,
    range: LongRange,
): Long = ((this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: default).coerceIn(range)

/** A frame or event JSON cut at [max] characters, with how much was left out. */
internal fun clip(
    text: String,
    max: Int,
): String = if (text.length <= max) text else text.take(max) + "… (${text.length - max} more characters)"

internal const val MAX_FILTERS = 10
internal const val MAX_KIND = 65_535

internal const val FILTER_SHAPE =
    "Give `filters`: an array of NIP-01 filter objects, like [{\"kinds\":[1],\"authors\":[\"<hex pubkey>\"],\"limit\":20}]. " +
        "Fields: ids, authors (hex), kinds, #e/#p/#t/#d… (tag values), since, until (unix seconds), limit, search (NIP-50)."

internal const val EVENT_SHAPE =
    "Give `event`: either a signed event (id, pubkey, created_at, kind, tags, content, sig), or a template for the user to sign: " +
        "{\"kind\":1,\"content\":\"…\",\"tags\":[[\"t\",\"nostr\"]]} with an optional created_at (unix seconds; default now)."
