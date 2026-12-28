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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter

/** `--name N` as a whole number of at least [min]; null when absent, `bad_args` when it is anything else. */
internal fun Args.wholeNumber(
    name: String,
    min: Long = 0,
): Long? = longFlagOrNull(name, min)

/** [wholeNumber] for a field kept as an `Int`. */
internal fun Args.wholeInt(
    name: String,
    min: Int = 0,
): Int? = intFlagOrNull(name, min)

/** `--name N` as a decimal number that is not negative; null when absent. */
internal fun Args.decimal(name: String): Double? = doubleFlagOrNull(name)?.also { require(it >= 0) { "--$name expects a number of at least 0, got '$it'" } }

/** `--name` / `--no-name`: true, false, or null when neither was given. */
internal fun Args.switch(name: String): Boolean? = either(name, "no-$name")

/** True for `--[yes]`, false for `--[no]`, null when neither was given. */
internal fun Args.either(
    yes: String,
    no: String,
): Boolean? {
    val on = if (given(yes)) bool(yes) else null
    val off = if (given(no)) bool(no) else null
    require(on == null || off == null) { "--$yes and --$no exclude each other" }
    return on ?: off?.not()
}

/** What the `… list [USER]` verbs of the content groups share: one author's events, newest first. */
internal object AuthoredEvents {
    /**
     * Lists the events of [kinds], each a [type], by the USER at position 0, or by this account, as `pubkey`,
     * `count` and [key]. Reads `--limit` and `--relay`; the caller reads its own flags first.
     */
    suspend fun <T : Event> list(
        dataDir: DataDir,
        args: Args,
        type: Class<T>,
        kinds: List<Int>,
        key: String,
        since: Long? = null,
        until: Long? = null,
        keep: (T) -> Boolean = { true },
        describe: suspend (Context, T) -> Map<String, Any?>,
    ): Int {
        val user = args.positionalOrNull(0)
        val limit = args.wholeInt("limit", 1) ?: DEFAULT_LIMIT
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return reader(dataDir, user).use { ctx ->
            ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = kinds, authors = listOf(pubkey), since = since, until = until, limit = limit)
            val events =
                ActionSupport
                    .collectFrom<Event>(ctx, args, pubkey, filter)
                    .filterIsInstance(type)
                    .filter(keep)
                    .sortedByDescending { it.createdAt }
                    .take(limit)
            Output.emit(mapOf("pubkey" to pubkey, "count" to events.size, key to events.map { describe(ctx, it) }))
            0
        }
    }

    /** Someone else's events need no account; our own do. */
    suspend fun reader(
        dataDir: DataDir,
        user: String?,
    ): Context = if (user == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)

    /**
     * The latest version of the [kind] event [ref] names: an `naddr1…`, a coordinate, an event id,
     * or the `d` of one of our own. Null when it names nothing, or something of another kind.
     */
    suspend fun find(
        ctx: Context,
        args: Args,
        ref: String,
        kind: Int,
    ): Event? {
        if (ActionSupport.address(ref) == null && GitSupport.resolveEventId(ref) == null) {
            return ActionSupport.latestAddressable(ctx, args, kind, ctx.identity.pubKeyHex, ref.trim())
        }
        val event = ActionSupport.event(ctx, args, ref)?.takeIf { it.kind == kind } ?: return null
        // An event id can name a version that was edited since: an edit must start from the newest.
        if (!kind.isAddressable() || ActionSupport.address(ref) != null) return event
        return ActionSupport.latestAddressable(ctx, args, kind, event.pubKey, StaticSiteManifests.dTag(event)) ?: event
    }

    private const val DEFAULT_LIMIT = 50
}
