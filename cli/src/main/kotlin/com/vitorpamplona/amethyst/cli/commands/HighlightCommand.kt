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
import com.vitorpamplona.amethyst.commons.highlights.actions.HighlightTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import com.vitorpamplona.quartz.nip84Highlights.parse.SharedHighlightParser

/**
 * `amy highlight QUOTE (--url URL | --event NOTE | --article ADDR) [--comment C] [--context C]`:
 * a NIP-84 highlight (kind 9802) built by commons' [HighlightTemplates] (the app's highlight
 * composer): the comment goes through the composer's tagger, the event through its broadcast
 * planner. A shared text-fragment link (`https://…#:~:text=…`) carries its own quote.
 * `highlight list [USER]` and `highlight delete ID… --yes` read and remove them.
 */
object HighlightCommand {
    const val USAGE =
        "highlight QUOTE (--url URL | --event NOTE | --article ADDR) [--comment TEXT] [--context TEXT] [--prefix P] [--suffix S] [--author USER] [--pow BITS] [--relay URL]" +
            " | highlight 'https://…#:~:text=…' [--comment TEXT] | highlight list [USER] [--url URL | --article ADDR | --event NOTE] [--limit N] | highlight delete ID… --yes"

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        when (rest.firstOrNull()) {
            "list" -> LongformSupport.list(dataDir, rest.drop(1).toTypedArray(), "highlight", listOf(HighlightEvent.KIND), ::about)
            "delete" -> LongformSupport.delete(dataDir, rest.drop(1).toTypedArray(), "highlight", HighlightEvent.KIND)
            else -> highlight(dataDir, rest)
        }

    /** The source `highlight list` is narrowed to. */
    private fun about(args: Args): Map<String, List<String>>? {
        val url = args.flag("url")
        val article = args.flag("article")
        val event = args.flag("event")
        require(listOf("url", "article", "event").none { it in args.booleans }) { USAGE }
        require(listOfNotNull(url, article, event).size <= 1) { "name the source once: --url, --event or --article" }
        return when {
            url != null -> mapOf("r" to listOf(url))
            article != null -> mapOf("a" to listOf(ActionSupport.address(article)?.address?.toValue() ?: throw IllegalArgumentException("--article is an naddr1… or <kind>:<pubkey>:<d>")))
            event != null -> mapOf("e" to listOf(GitSupport.resolveEventId(event) ?: throw IllegalArgumentException("--event is a note/nevent/64-hex id")))
            else -> null
        }
    }

    private suspend fun highlight(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val typed = args.positionalOrNull(0)?.trim()?.ifBlank { null }
        val urlArg = args.flag("url")
        val eventArg = args.flag("event")
        val articleArg = args.flag("article")
        // A browser's "copy link to highlight": the quote is in the link, typed or in --url.
        val shared =
            when {
                eventArg != null || articleArg != null -> null
                urlArg != null && FRAGMENT in urlArg -> SharedHighlightParser.parse(urlArg)
                urlArg == null && typed != null && FRAGMENT in typed -> SharedHighlightParser.parse(typed)
                else -> null
            }
        val quote = (if (urlArg == null && shared != null) shared.quote else typed ?: shared?.quote) ?: return Output.error("bad_args", USAGE)
        val url = shared?.url ?: urlArg
        if (listOfNotNull(url, eventArg, articleArg).size != 1) return Output.error("bad_args", "name the source once: --url, --event or --article")
        val comment = args.flag("comment")
        val context = args.flag("context")
        val prefix = args.flag("prefix") ?: shared?.prefix
        val suffix = args.flag("suffix") ?: shared?.suffix
        val authorArg = args.flag("author")
        if (authorArg != null && url == null) return Output.error("bad_args", "--author goes with --url: an event's or article's author is known")
        val pow = NotePostFlags.parsePow(args)
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (eventArg != null && ActionSupport.address(eventArg) != null) return Output.error("bad_args", "$eventArg is an addressable event: use --article")

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            var source = HighlightTemplates.Source(quote = quote, url = url, prefix = prefix, suffix = suffix, context = context, author = authorArg?.let { ctx.requireUserHex(it) })
            if (eventArg != null) {
                val id = GitSupport.resolveEventId(eventArg) ?: return@use Output.error("bad_args", "--event is a note/nevent/64-hex id")
                val event = GitSupport.fetchEvent(ctx, id, args) ?: return@use Output.error("not_found", "no event $eventArg")
                source = source.copy(eventId = event.id, author = event.pubKey)
            }
            if (articleArg != null) {
                val ref = ActionSupport.address(articleArg) ?: return@use Output.error("bad_args", "--article is an naddr1… or <kind>:<pubkey>:<d>")
                source = source.copy(address = ref.address.toValue(), author = ref.address.pubKeyHex)
            }

            val notes = OneShotNoteCache(NoteSupport.access(ctx))
            val tagged = comment?.let { notes.tag(it.trim()) }
            val template =
                HighlightTemplates.highlight(source, tagged?.message, tagged?.mentions.orEmpty(), LongformSupport.packEmojis(ctx, tagged?.message.orEmpty()))
                    ?: return@use Output.error("bad_args", "an empty quote")
            NoteDelivery.publishLikeTheApp(ctx, notes, template, pow, relays) { mapOf("source" to (source.url ?: source.address ?: source.eventId)) }
        }
    }

    private const val FRAGMENT = ":~:text="
}
