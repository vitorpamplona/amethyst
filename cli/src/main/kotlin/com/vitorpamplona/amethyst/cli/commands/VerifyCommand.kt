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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachPrepared
import com.vitorpamplona.amethyst.commons.devtools.EventInspectResult
import com.vitorpamplona.amethyst.commons.devtools.EventInspection
import com.vitorpamplona.amethyst.commons.devtools.EventInspector
import com.vitorpamplona.amethyst.commons.devtools.EventSource
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasherSerializer
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * `amy verify [EVENT-JSON…]`: check events' id hash and signature (nak's `verify`). Local, no network, no
 * account. The events come from the arguments, or from stdin without one or with `-`.
 *
 * Reports `id_ok` (computed id matches the `id` field) and `signature_ok`
 * separately so a caller can tell a tampered id apart from a bad sig, and `expected_id` when the id is
 * wrong. `valid` is the conjunction. Exit code stays 0: the result is data, not a runtime failure.
 * `--strict` makes it a gate instead, and `--pass` a stage in a pipe. What isn't a signed event at all,
 * by its form, is `bad_args` either way.
 */
object VerifyCommand {
    val USAGE: String =
        """
        |amy verify — check an event's id hash + signature (stateless)
        |
        |  verify [EVENT-JSON…]         reads stdin when the arg is omitted or `-`: any number of
        |                                events, one per line or pretty-printed, also the output
        |                                of `amy --json fetch`. Several give one result each.
        |                                Reports id_ok and signature_ok separately;
        |                                `valid` is the conjunction. Exit stays 0 —
        |                                the result is data (parse errors and events without an
        |                                id, pubkey or sig are bad_args). A wrong id comes with
        |                                the expected_id, and under --verbose with the text it is
        |                                the hash of (`serialized`).
        |                                Also takes a relay frame (["EVENT",…]) or an nembed;
        |                                `issues` lists bad_signature, id_mismatch,
        |                                created_in_future, unknown_kind.
        |         [--strict]            exit 1 when any is invalid, and print only those
        |         [--pass]              print the valid events as they came, one per line, and leave
        |                                the others out with a warning; with --strict they are errors
        """.trimMargin()

    suspend fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest)
        val strict = args.bool("strict")
        val pass = args.bool("pass")
        // An nembed is no JSON, so it is opened before the arguments are read as that.
        val embeds = args.positional.mapNotNull(::openEmbed).toMap()
        val inputs = InputReader.jsonValues(args.positional.map { embeds[it] ?: it }, "event JSON")
        args.rejectUnknown()
        if (Output.mode == Output.Mode.JSONL && !pass) throw BadArgs("--jsonl prints events, which verify does with --pass; use --json for the results")
        return forEachPrepared(inputs, { check(it, embedded = it in embeds.values) }) { checked ->
            when {
                pass -> pass(checked, strict)
                else -> report(checked, strict)
            }
        }
    }

    private class Checked(
        val json: String,
        val inspection: EventInspection,
    ) {
        val event get() = inspection.event
        val idOk get() = inspection.idValid
        val signatureOk get() = inspection.signatureValid
        val valid get() = inspection.isValid
    }

    /** The JSON of the event that [argument] holds, by the argument; null when it is no nembed. */
    private fun openEmbed(argument: String): Pair<String, String>? {
        if (!argument.trim().removePrefix("nostr:").startsWith("nembed1", ignoreCase = true)) return null
        val opened = EventInspector.inspect(argument) as? EventInspectResult.Parsed ?: throw BadArgs("could not read the nembed")
        return argument to opened.inspection.event.toJson()
    }

    /** What the input is missing to be a signed event, named; [expectedId] is what its id would be. */
    private class NotSigned(
        val missing: List<String>,
        val expectedId: String?,
    ) : IllegalArgumentException("not a signed event: it has no ${missing.joinToString(" and no ")}")

    private fun check(
        json: String,
        embedded: Boolean,
    ): Result<Checked> {
        val element = CliJson.parseOrNull(json)
        if (element is JsonArray) {
            return when (val result = EventInspector.inspect(json)) {
                is EventInspectResult.Parsed -> Result.success(Checked(result.inspection.event.toJson(), result.inspection))
                is EventInspectResult.Unparseable -> Result.failure(BadArgs("could not parse event JSON: ${result.message}"))
                EventInspectResult.Empty -> Result.failure(BadArgs("no event JSON"))
            }
        }
        val fields = element as? JsonObject ?: return Result.failure(BadArgs("not a JSON object"))
        val missing = listOf("id", "pubkey", "sig").filter { fields[it] == null || fields[it] is JsonNull }
        if (missing.isNotEmpty()) return Result.failure(NotSigned(missing, expectedId(json)))
        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                return Result.failure(BadArgs("could not parse event JSON: ${e.message}"))
            }
        return Result.success(Checked(json, EventInspector.inspect(event, if (embedded) EventSource.NEMBED else EventSource.JSON)))
    }

    private fun expectedId(json: String): String? {
        val partial = runCatching { Rumor.fromJson(json) }.getOrNull() ?: return null
        return EventHasher.hashId(partial.pubKey ?: return null, partial.createdAt ?: return null, partial.kind ?: return null, partial.tags ?: emptyArray(), partial.content ?: "")
    }

    private fun report(
        result: Result<Checked>,
        strict: Boolean,
    ): Int {
        val checked = result.getOrElse { return malformed(it) }
        if (strict && checked.valid) return 0
        Output.emit(describe(checked))
        return if (strict) 1 else 0
    }

    private fun pass(
        result: Result<Checked>,
        strict: Boolean,
    ): Int {
        val checked = result.getOrElse { return malformed(it) }
        if (checked.valid) {
            Output.bare(Output.oneLine(checked.json))
            return 0
        }
        if (strict) return Output.error("invalid_event", "event ${checked.event.id} does not verify", describe(checked))
        Output.warn("event ${checked.event.id} does not verify and was left out (id_ok: ${checked.idOk}, signature_ok: ${checked.signatureOk})")
        return 0
    }

    private fun malformed(cause: Throwable): Int = Output.error("bad_args", cause.message, mapOf("expected_id" to (cause as? NotSigned)?.expectedId))

    private fun describe(checked: Checked): Map<String, Any?> {
        val event = checked.event
        val result =
            mapOf(
                "valid" to checked.valid,
                "id" to event.id,
                "id_ok" to checked.idOk,
                "signature_ok" to checked.signatureOk,
                "kind" to event.kind,
                "kind_name" to checked.inspection.kindName,
                "kind_nip" to checked.inspection.kindNip,
                "source" to
                    checked.inspection.source.name
                        .lowercase(),
                "issues" to checked.inspection.issues.map { it.name.lowercase() },
                "nevent" to checked.inspection.codes.nevent,
                "naddr" to checked.inspection.codes.naddr,
                "npub" to checked.inspection.codes.npub,
            )
        if (checked.idOk) return result
        val why = mapOf("expected_id" to checked.inspection.computedId)
        if (Log.minLevel != LogLevel.DEBUG) return result + why
        return result + why + ("serialized" to EventHasherSerializer.fastMakeJsonForId(event.pubKey, event.createdAt, event.kind, event.tags, event.content).decodeToString())
    }
}
