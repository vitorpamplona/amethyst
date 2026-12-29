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
package com.vitorpamplona.amethyst.commons.ui

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.ResourceEnvironment
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.rememberResourceEnvironment
import org.jetbrains.compose.resources.stringResource

/**
 * The Compose-resources twin of the Android app's `stringRes` family
 * (`amethyst/.../ui/StringResourceCache.kt`). Same call shape, portable
 * backing: a file migrating from the app changes only the import and swaps
 * `R.string.key` for `Res.string.key` — every `stringRes(...)` call site
 * stays as written.
 *
 * No extra cache on purpose: unlike Android's `Resources.getString` (the
 * >1 ms lookups the app-side LruCache exists for), compose-resources parses
 * each locale's string file once into a process-wide cache, so repeat
 * lookups are map hits and the library handles locale changes itself. If
 * profiling ever says otherwise, this is the one place to add it.
 *
 * Format args use the positional `%1$s` form. Compose-resources does NOT
 * understand bare `%s`/`%d` — `tools/strings-migrate` flags those at
 * migration time.
 *
 * Args are nullable because the commonest one is `Throwable.message`. A null
 * becomes an empty string rather than the literal "null" Android's
 * `Resources.getString` would have printed at the user; compose-resources
 * takes a non-null `Any` and would not accept it at all.
 */
private fun Array<out Any?>.orEmptyStrings(): Array<Any> = Array(size) { this[it] ?: "" }

/**
 * Each string read once per resource environment (language, region, theme, density), for the
 * process. compose-resources' `stringResource` resolves a string the first time each call site
 * composes, through `rememberResourceState`, which on the JVM and Android is a `runBlocking` on a
 * load it starts on `Dispatchers.Default`: every card a feed composes paid that again for every
 * string in it, and a load waiting behind busy Default workers parked the UI thread 20-175 ms
 * (desktop scroll benchmark, JFR). Here a string the process has read returns at once.
 *
 * Read and written only from composition, which runs on the UI thread on every platform here (all
 * desktop windows share the AWT event thread), so it takes no lock.
 */
private val templates = HashMap<ResourceEnvironment, HashMap<StringResource, String>>()

/**
 * The user's language, for a platform that reads it before the first frame. Set once, at start-up.
 * The browser does: there each string otherwise takes several turns of the one thread, behind every
 * event the relays sent, so labels came in seconds after their screen. Null where a string is read at
 * once anyway.
 */
var stringsReadAhead: CompiledStrings? = null

@Composable
private fun template(id: StringResource): String {
    val known = templates.getOrPut(rememberResourceEnvironment()) { HashMap() }
    (known[id] ?: stringsReadAhead?.get(id.key)?.also { known[id] = it })?.let { return it }
    // A platform that resolves strings asynchronously would show "" first: cache only a value.
    return stringResource(id).also { if (it.isNotEmpty()) known[id] = it }
}

/**
 * [template] formatted with [args], unless a [StringKeyRecorder] is listening: then it is recorded,
 * an override the recorder holds for [key] draws instead, and the key may show instead of either.
 * Not @Composable: a group at each of the 9,000-odd call sites would cost every frame that composes.
 */
private fun keyed(
    recorder: StringKeyRecorder?,
    key: String,
    template: String,
    args: Array<out Any?>? = null,
): String {
    if (recorder == null) return if (args == null) template else template.withArgs(args.map { it?.toString() ?: "" })
    val drawn = recorder.overrides[key]?.templateFor(template) ?: template
    val text = if (args == null) drawn else drawn.withArgs(args.map { it?.toString() ?: "" })
    recorder.record(key, template, text)
    return if (recorder.showKeys) key else text
}

@Composable
fun stringRes(id: StringResource): String = keyed(LocalStringKeys.current, id.key, template(id))

/**
 * stringResource(id, *args)'s formatting, which compose-resources keeps internal: each positional
 * `%1$s` / `%1$d` becomes that argument's text. StringResTest checks it against the library's. A
 * placeholder past the arguments stays as written (an override's text may hold one).
 */
private val positionalArg = Regex("""%(\d+)\$[ds]""")

internal fun String.withArgs(args: List<String>): String = positionalArg.replace(this) { args.getOrNull(it.groupValues[1].toInt() - 1) ?: it.value }

@Composable
fun stringRes(
    id: StringResource,
    vararg args: Any?,
): String = keyed(LocalStringKeys.current, id.key, template(id), args)

/**
 * [templates] for plurals: the unformatted string compose-resources picks for a resource and a
 * count. Keyed by the count itself, since the CLDR rule that maps a count to its category is
 * internal to compose-resources; feeds show the same small counts over and over, and the map is
 * dropped whenever it outgrows [MAX_PLURAL_TEMPLATES] so a stream of distinct counts can't grow it.
 */
private data class PluralKey(
    val id: PluralStringResource,
    val count: Int,
)

private const val MAX_PLURAL_TEMPLATES = 1024

private val pluralTemplates = HashMap<ResourceEnvironment, HashMap<PluralKey, String>>()

@Composable
private fun pluralTemplate(
    id: PluralStringResource,
    count: Int,
): String {
    val known = pluralTemplates.getOrPut(rememberResourceEnvironment()) { HashMap() }
    val key = PluralKey(id, count)
    known[key]?.let { return it }
    // Without args, compose-resources returns the template unformatted.
    return pluralStringResource(id, count).also {
        if (it.isNotEmpty()) {
            if (known.size >= MAX_PLURAL_TEMPLATES) known.clear()
            known[key] = it
        }
    }
}

@Composable
fun pluralStringRes(
    id: PluralStringResource,
    count: Int,
): String = keyed(LocalStringKeys.current, id.key, pluralTemplate(id, count))

@Composable
fun pluralStringRes(
    id: PluralStringResource,
    count: Int,
    vararg args: Any?,
): String = keyed(LocalStringKeys.current, id.key, pluralTemplate(id, count), args)

/** Non-composable resolver (launch/onClick scopes) — twin of the `ctx`-taking overloads. */
suspend fun loadStringRes(id: StringResource): String = stringsReadAhead?.get(id.key) ?: getString(id)

suspend fun loadStringRes(
    id: StringResource,
    vararg args: Any?,
): String = stringsReadAhead?.get(id.key)?.withArgs(args.map { it?.toString() ?: "" }) ?: getString(id, *args.orEmptyStrings())

/** Non-composable plural resolver — twin of the app's `pluralStringRes(ctx, ...)`. */
suspend fun loadPluralStringRes(
    id: PluralStringResource,
    count: Int,
    vararg args: Any?,
): String = if (args.isEmpty()) getPluralString(id, count) else getPluralString(id, count, *args.orEmptyStrings())
