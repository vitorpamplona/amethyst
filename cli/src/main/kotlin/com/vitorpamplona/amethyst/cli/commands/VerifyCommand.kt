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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.devtools.EventInspectResult
import com.vitorpamplona.amethyst.commons.devtools.EventInspector

/**
 * `amy verify [EVENT-JSON]` — check a Nostr event's id hash and signature
 * (nak's `verify`). Local, no network, no account. The event JSON is read
 * from the positional argument, or from stdin when the argument is omitted
 * or `-`.
 *
 * Reports `id_ok` (computed id matches the `id` field) and `signature_ok`
 * separately so a caller can tell a tampered id apart from a bad sig.
 * `valid` is the conjunction. Exit code stays 0 — the result is data, not
 * a runtime failure (parse errors are runtime/bad_args).
 */
object VerifyCommand {
    val USAGE: String =
        """
        |amy verify — check an event's id hash + signature (stateless)
        |
        |  verify [EVENT-JSON]          reads stdin when the arg is omitted or `-`.
        |                                Reports id_ok and signature_ok separately;
        |                                `valid` is the conjunction. Exit stays 0 —
        |                                the result is data (parse errors are bad_args).
        |                                Also takes a relay frame (["EVENT",…]) or an nembed;
        |                                `issues` lists bad_signature, id_mismatch,
        |                                created_in_future, unknown_kind.
        """.trimMargin()

    fun run(rest: Array<String>): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val input = RawEventSupport.readArgOrStdin(args)
        val inspection =
            when (val result = EventInspector.inspect(input)) {
                EventInspectResult.Empty -> return Output.error("bad_args", "no event JSON on the argument or stdin")
                is EventInspectResult.Unparseable -> return Output.error("bad_args", "could not parse event JSON: ${result.message}")
                is EventInspectResult.Parsed -> result.inspection
            }

        Output.emit(
            mapOf(
                "valid" to inspection.isValid,
                "id" to inspection.event.id,
                "id_ok" to inspection.idValid,
                "signature_ok" to inspection.signatureValid,
                "computed_id" to inspection.computedId,
                "kind" to inspection.event.kind,
                "kind_name" to inspection.kindName,
                "kind_nip" to inspection.kindNip,
                "source" to inspection.source.name.lowercase(),
                "issues" to inspection.issues.map { it.name.lowercase() },
                "nevent" to inspection.codes.nevent,
                "naddr" to inspection.codes.naddr,
                "npub" to inspection.codes.npub,
            ),
        )
        return 0
    }
}
