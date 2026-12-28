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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.util.TimeExpression
import com.vitorpamplona.amethyst.commons.util.TimeExpression.Bias
import com.vitorpamplona.amethyst.commons.util.TimeExpression.Bound

/** A `bad_args` failure (exit 2), whose message never repeats a key ([withoutKeys]). [didYouMean] is the closest name amy does know, when one is close. */
class BadArgs(
    message: String,
    val didYouMean: String? = null,
) : IllegalArgumentException(withoutKeys(if (didYouMean == null) message else "$message (did you mean $didYouMean?)"))

/**
 * argv parser: flags (`--key value`, `--key=value`) and positional arguments, with one rule above
 * the others: **input a command did not use is an error, never ignored.** A command reads every flag
 * and positional it supports and then calls [rejectUnknown], before it signs, stores or dials anything.
 *
 * - A flag takes the next token as its value unless that token starts with `--`; a value that does
 *   is written `--key=--value`. A flag that takes no value ([ArgNames.BOOLEANS]) never takes one, so
 *   `--nip04 TEXT` is the flag and then the positional `TEXT`; `--nip04=false` is accepted.
 * - A flag may be repeated only when it is read as a list ([flagAll], [listFlag], [urlListFlag]).
 * - A single-dash token (`-k`) is a flag only when the command maps it in [aliases]; otherwise it is
 *   an error, except where text belongs in quotes (`"- a list"`) or after `--`.
 * - A literal `--` ends flag parsing: everything later is positional, whatever it starts with.
 *
 * How to use it in a verb: "Reading arguments" in `cli/DEVELOPMENT.md`.
 */
class Args(
    argv: Array<String>,
    /** Names that take no value here though [ArgNames] doesn't say so: the [ArgNames.DUAL_USE] ones. */
    private val booleanFlags: Set<String> = emptySet(),
    /** Names that take a value here though they are booleans elsewhere. */
    private val valueFlags: Set<String> = emptySet(),
    /** Short and alternative spellings, by the name typed without its dashes. */
    private val aliases: Map<String, FlagAlias> = emptyMap(),
    /** The arguments may hold a secret: an error counts surplus ones instead of repeating them. */
    private val sensitive: Boolean = false,
) {
    /** One use of a flag: [value] is null when it was given bare, [spelling] is what was typed (`-t`, `--tag`). */
    class Occurrence(
        val value: String?,
        val spelling: String,
    ) {
        /** Typed as a short flag, whose value is always one value and never a list. */
        val short: Boolean get() = !spelling.startsWith("--")
    }

    private val occurrences = LinkedHashMap<String, MutableList<Occurrence>>()
    private val words = mutableListOf<String>()

    /** How many of [words] stood before `--`, where a `-x` is a mistyped flag and not text. */
    private var wordsBeforeSentinel = 0

    /** Flag names a command declared support for by reading them. */
    private val consumed = mutableSetOf<String>()

    /** How many positionals the command has asked for; [Int.MAX_VALUE] once it took the whole list. */
    private var positionalsRead = 0

    init {
        var i = 0
        while (i < argv.size) {
            val token = argv[i++]
            if (token == "--") {
                wordsBeforeSentinel = words.size
                while (i < argv.size) words.add(argv[i++])
                break
            }
            val typed = nameTyped(token)
            if (typed == null) {
                words.add(token)
                wordsBeforeSentinel = words.size
                continue
            }
            val alias = aliases[typed]
            val name = alias?.flag ?: typed
            val inline = token.indexOf('=')
            val value =
                when {
                    inline >= 0 -> token.substring(inline + 1)
                    isBoolean(name) || i >= argv.size || argv[i].startsWith("--") -> null
                    else -> argv[i++]
                }
            val spelling = if (inline >= 0) token.substring(0, inline) else token
            occurrences.getOrPut(name) { mutableListOf() }.add(Occurrence(alias?.tag?.let { tag -> value?.let { "$tag=$it" } } ?: value, spelling))
        }
    }

    /** The flag name [token] spells, or null when it is not a flag. */
    private fun nameTyped(token: String): String? {
        if (token.startsWith("--")) return token.substring(2).substringBefore('=')
        if (!token.startsWith("-")) return null
        return token.substring(1).substringBefore('=').takeIf { it in aliases }
    }

    private fun isBoolean(name: String) = name in booleanFlags || (name in ArgNames.BOOLEANS && name !in valueFlags)

    /** Every use of [name], in order, for a reader that must know the spelling. Repeats are fine. */
    fun occurrences(name: String): List<Occurrence> {
        consumed.add(name)
        return occurrences[name].orEmpty().onEach { if (it.value == null) throw needsValue(it) }
    }

    /** Whether `--name` appears at all, for a verb that must refuse it beside something else. */
    fun given(name: String): Boolean {
        consumed.add(name)
        return name in occurrences
    }

    private fun needsValue(use: Occurrence) = BadArgs("${use.spelling} needs a value (write ${use.spelling}=VALUE when it starts with --)")

    /** True when the caller asked for help. */
    val help: Boolean get() = "help" in occurrences || words.firstOrNull() == "-h"

    // ── Flags with one value ─────────────────────────────────────────────

    /** The value of `--name`, or [default] without one. Given bare or twice it is `bad_args`. */
    fun flag(
        name: String,
        default: String? = null,
    ): String? {
        val uses = occurrences(name)
        // Never echoes the values: they may be secrets.
        if (uses.size > 1) throw BadArgs("${uses.last().spelling} was given more than once and takes one value")
        return uses.firstOrNull()?.value ?: default
    }

    /** [flag] under any of [names], spellings of one flag (`--d`, `--identifier`). Two of them at once is `bad_args`. */
    fun flagOf(vararg names: String): String? {
        val given = names.filter { flag(it) != null }
        if (given.size > 1) throw BadArgs("${given.joinToString(" and ") { "--$it" }} are the same flag: give one")
        return given.firstOrNull()?.let { flag(it) }
    }

    fun requireFlag(name: String): String = flag(name) ?: throw BadArgs("missing required flag: --$name")

    private inline fun <T> parsed(
        name: String,
        what: String,
        parse: (String) -> T?,
    ): T? = flag(name)?.let { raw -> parse(raw.trim()) ?: throw BadArgs("--$name expects $what, got '$raw'") }

    fun intFlagOrNull(
        name: String,
        min: Int = Int.MIN_VALUE,
    ): Int? = parsed(name, number(min != Int.MIN_VALUE, min.toLong())) { raw -> raw.toIntOrNull()?.takeIf { it >= min } }

    fun intFlag(
        name: String,
        default: Int,
        min: Int = Int.MIN_VALUE,
    ): Int = intFlagOrNull(name, min) ?: default

    fun longFlagOrNull(
        name: String,
        min: Long = Long.MIN_VALUE,
    ): Long? = parsed(name, number(min != Long.MIN_VALUE, min)) { raw -> raw.toLongOrNull()?.takeIf { it >= min } }

    fun longFlag(
        name: String,
        default: Long,
        min: Long = Long.MIN_VALUE,
    ): Long = longFlagOrNull(name, min) ?: default

    fun doubleFlagOrNull(name: String): Double? = parsed(name, "a number") { raw -> raw.toDoubleOrNull()?.takeIf { it.isFinite() } }

    fun doubleFlag(
        name: String,
        default: Double,
    ): Double = doubleFlagOrNull(name) ?: default

    private fun number(
        hasMin: Boolean,
        min: Long,
    ) = if (hasMin) "a number of at least $min" else "a number"

    /** One event kind, by number (0 to 65535) or by name ([KindInput]). */
    fun kindFlag(name: String = "kind"): Int? = flag(name)?.let { KindInput.parse(it, "--$name") }

    /** Read `--timeout` (seconds) and return milliseconds; anything but a non-negative number is bad_args. */
    fun timeoutMs(defaultSecs: Long): Long = timeoutMsOrNull() ?: (defaultSecs * 1000)

    /** Like [timeoutMs] but with no default: null when `--timeout` is absent. */
    fun timeoutMsOrNull(): Long? = longFlagOrNull("timeout", min = 0)?.let { it * 1000 }

    /**
     * A point in time: unix seconds, `2024-03-01`, `2024-03-01 15:30`, `yesterday`, `2h`, `3 days ago`
     * (everything [TimeExpression] reads). [bias] says which way a plain `2h` points, [bound] which
     * end of the day a date without a time means: START for a `since`, END for an `until`.
     */
    fun timeFlag(
        name: String,
        bias: Bias = Bias.PAST,
        bound: Bound = Bound.START,
    ): Long? = parsed(name, TIME) { TimeExpression.parse(it, bias = bias, bound = bound) }

    /** `--since`: the start of a day, a span back from now. */
    fun sinceFlag(name: String = "since"): Long? = timeFlag(name)

    /** `--until`: the end of a day, a span back from now. */
    fun untilFlag(name: String = "until"): Long? = timeFlag(name, bound = Bound.END)

    /** An expiration or any other time to come: the end of a day, a span from now. */
    fun futureFlag(name: String): Long? = timeFlag(name, Bias.FUTURE, Bound.END)

    // ── Flags with several values ────────────────────────────────────────

    /** Every value of `--name`, each as it was typed: for values that may hold a comma. */
    fun flagAll(name: String): List<String> = occurrences(name).map { it.value!! }

    /**
     * Every value of `--name`, repeated (`--kind 1 --kind 7`) or comma-separated (`--kind 1,7`), trimmed,
     * blanks dropped. A flag with nothing but blanks (`--kind "$UNSET"`) is bad_args, or it would read
     * as no flag at all.
     */
    fun listFlag(name: String): List<String> {
        val values = listFlagOrNull(name) ?: return emptyList()
        return values.ifEmpty { throw BadArgs("--$name is empty") }
    }

    /** [listFlag] for a verb where an empty list means something (`--topic ""` clears the topics): null without the flag. */
    fun listFlagOrNull(name: String): List<String>? =
        flagAll(name)
            .ifEmpty { null }
            ?.flatMap { it.split(',') }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }

    /**
     * [listFlag] for http(s) URLs, which may hold commas themselves (a CDN's `w_300,h_200`): one use
     * is split only where a comma is followed by another `scheme://`.
     */
    fun urlListFlag(name: String): List<String> =
        flagAll(name)
            .flatMap { it.split(URL_SEPARATOR) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .onEach { if (!HTTP_URL.containsMatchIn(it)) throw BadArgs("--$name expects http(s) URLs, got '$it'") }

    /** [listFlag] as event kinds, each a number or a name. */
    fun kindListFlag(name: String = "kind"): List<Int> = listFlag(name).map { KindInput.parse(it, "--$name") }

    // ── Flags without a value ────────────────────────────────────────────

    /** Whether `--name` was given. `--name=true` and `--name=false` are accepted, any other value is bad_args. */
    fun bool(name: String): Boolean {
        consumed.add(name)
        val given =
            occurrences[name]?.map { use ->
                when (use.value) {
                    null, "true" -> true

                    "false" -> false

                    // Not echoed: a secret may have ended up here.
                    else -> throw BadArgs("${use.spelling} takes no value")
                }
            } ?: return false
        if (given.distinct().size > 1) throw BadArgs("--$name was given both ways")
        return given.first()
    }

    /**
     * A switch that can carry a number: [bare] for `--name` alone, N for `--name=N`, null without it.
     * The number needs the `=`, so that `--name WORD` leaves WORD an argument of its own.
     */
    fun switchNumber(
        name: String,
        bare: Int,
    ): Int? {
        consumed.add(name)
        val uses = occurrences[name] ?: return null
        if (uses.size > 1) throw BadArgs("--$name was given more than once")
        val raw = uses.single().value ?: return bare
        return raw.toIntOrNull()?.takeIf { it > 0 } ?: throw BadArgs("--$name=N expects a number of at least 1, got '$raw'")
    }

    // ── Positional arguments ─────────────────────────────────────────────

    /**
     * Every positional, for a command that takes any number of them: reading it tells [rejectUnknown]
     * that none is surplus. To look without claiming them all, use [positionalCount].
     */
    val positional: List<String>
        get() {
            positionalsRead = Int.MAX_VALUE
            return words
        }

    val positionalCount: Int get() = words.size

    fun positional(
        index: Int,
        name: String,
    ): String = positionalOrNull(index) ?: throw BadArgs("missing positional arg: $name")

    fun positionalOrNull(index: Int): String? {
        positionalsRead = maxOf(positionalsRead, index + 1)
        return words.getOrNull(index)
    }

    /** The first [count] positionals, to destructure. Fewer is `bad_args` with [usage]; more is left to [rejectUnknown]. */
    fun firstPositionals(
        count: Int,
        usage: String,
    ): List<String> {
        if (words.size < count) throw BadArgs(usage)
        positionalsRead = maxOf(positionalsRead, count)
        return words.take(count)
    }

    /** Every positional, for a verb that takes a list of them: fewer than [atLeast] is `bad_args` with [usage]. */
    fun allPositionals(
        atLeast: Int,
        usage: String,
    ): List<String> {
        if (words.size < atLeast) throw BadArgs(usage)
        return positional
    }

    // ── The end check ────────────────────────────────────────────────────

    /**
     * Fail with `bad_args` (exit 2) on anything in argv the command did not use: an unknown flag, a
     * `-x`, a positional past the highest one read. Call it once every supported flag and positional
     * has been read (a conditional read still counts: an accessor records the name even when the flag
     * is absent), and before any side effect.
     *
     * [alsoAllowed] names flags read later. They are still checked here for a missing value, and for
     * a repeat unless some verb reads them as a list ([ArgNames.LISTS]).
     */
    fun rejectUnknown(vararg alsoAllowed: String) {
        val known = consumed + alsoAllowed + "help"
        val unknown = occurrences.filterKeys { it !in known }.values.map { it.first().spelling }
        val shorts = words.take(wordsBeforeSentinel).filter { SHORT_FLAG.matches(it) }
        if (unknown.isNotEmpty() || shorts.isNotEmpty()) {
            val all = unknown + shorts
            val hint = if (shorts.isNotEmpty()) " (put `--` before text that starts with -)" else ""
            val close = all.singleOrNull()?.takeIf { it.startsWith("--") }?.let { closest(it.substring(2), known) }
            throw BadArgs("unknown flag${plural(all)}: ${all.joinToString(", ")}$hint", close?.let { "--$it" })
        }
        (alsoAllowed.toSet() - consumed).forEach(::checkUnread)
        if (words.size > positionalsRead) throw surplus(words.drop(positionalsRead))
    }

    /**
     * Fail with `bad_args` when more than [max] positionals were given, for a verb whose limit the reads
     * alone don't show: one that reads some of them later, or takes the whole list for a fixed number.
     */
    fun rejectExtraPositionals(max: Int) {
        positionalsRead = maxOf(positionalsRead, max)
        if (words.size > max) throw surplus(words.drop(max))
    }

    private fun checkUnread(name: String) {
        val uses = occurrences[name] ?: return
        if (isBoolean(name) || name in ArgNames.DUAL_USE) return
        uses.firstOrNull { it.value == null }?.let { throw needsValue(it) }
        if (uses.size > 1 && name !in ArgNames.LISTS) throw BadArgs("${uses.last().spelling} was given more than once and takes one value")
    }

    private fun surplus(extra: List<String>): BadArgs {
        val what = if (sensitive) "${extra.size} more than this command takes" else extra.joinToString(" ", transform = ::shown)
        return BadArgs("unexpected argument${plural(extra)}: $what (quote a value that has spaces)")
    }

    private fun plural(list: List<*>) = if (list.size > 1) "s" else ""

    /** A stray argument as an error may repeat it: cut short, so a key pasted in the wrong place stays unreadable. */
    private fun shown(word: String): String {
        val safe = withoutKeys(word)
        return if (safe.length > SHOWN_CHARS) "${safe.take(8)}…" else safe
    }

    companion object {
        private const val TIME = "unix seconds, a date (2024-03-01, yesterday) or a span (2h, 3 days ago)"
        private const val SHOWN_CHARS = 40
        private val URL_SEPARATOR = Regex(",(?=\\s*[a-zA-Z][a-zA-Z0-9+.-]*://)")
        private val HTTP_URL = Regex("^https?://[^\\s/]", RegexOption.IGNORE_CASE)

        /** `-k` or `-k=v`. Text with a space in it was quoted, so it was meant as text. */
        private val SHORT_FLAG = Regex("^-[a-zA-Z]\\S*$")
    }
}
