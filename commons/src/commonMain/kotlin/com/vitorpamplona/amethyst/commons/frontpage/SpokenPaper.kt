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
package com.vitorpamplona.amethyst.commons.frontpage

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.content.markdown.HtmlText

/** One story as it is read aloud: its headline (null for what comes before the first one) and what is said, a breath at a time. */
@Immutable
data class SpokenStory(
    val title: String?,
    val passages: List<String>,
)

/** A paper as it is read aloud. [language] is the page's own `lang`, when it says one. */
@Immutable
data class SpokenPaper(
    val language: String?,
    val stories: List<SpokenStory>,
)

/**
 * The words of a kept paper ([html]) in reading order, cut into stories at its headlines.
 *
 * Left out, because a listener has no use for them: the nameplate, folio, dateline and footer (with
 * the edition [code]), pictures and their captions, kickers, and the "Source" link after each quote.
 * A band's heading with no text of its own is said with the headline under it. A small scanner and not
 * jsoup: the page already passed the paper's boundary, and commons has no parser on every platform.
 */
fun spokenPaper(
    html: String,
    code: String? = null,
): SpokenPaper = PaperScanner(html, code?.ifBlank { null }).scan()

private class PaperScanner(
    private val html: String,
    private val code: String?,
) {
    private class Open(
        val tag: String,
        val silent: Boolean,
        val headline: Boolean,
    )

    private class Story(
        val title: String?,
        val blocks: MutableList<String> = mutableListOf(),
    )

    private val open = mutableListOf<Open>()
    private val block = StringBuilder()
    private val stories = mutableListOf(Story(null))
    private var language: String? = null

    /** Citation links by their text: one that comes back again and again is "Source", in any language. */
    private val citationTexts: Map<String, Int> =
        CITATION
            .findAll(html)
            .groupingBy { plain(it.groupValues[1]).lowercase() }
            .eachCount()

    fun scan(): SpokenPaper {
        var i = 0
        while (i < html.length) {
            if (html[i] != '<') {
                val end = html.indexOf('<', i).let { if (it < 0) html.length else it }
                if (open.none { it.silent }) block.append(html, i, end)
                i = end
                continue
            }
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                i = if (end < 0) html.length else end + 3
                continue
            }
            val tag = TAG_NAME.matchAt(html, i)
            if (tag == null) {
                // A bare "<", or a doctype.
                val end = if (html.startsWith("<!", i)) html.indexOf('>', i) else i
                if (end == i && open.none { it.silent }) block.append('<')
                i = if (end < 0) html.length else end + 1
                continue
            }
            val name = tag.groupValues[2].lowercase()
            val nameEnd = tag.range.last + 1
            i = tagEnd(html, nameEnd) ?: break
            val attributes = html.substring(nameEnd, i - 1)
            when {
                tag.groupValues[1].isNotEmpty() -> {
                    close(name)
                }

                name in RAW -> {
                    val end = html.indexOf("</$name", i, ignoreCase = true)
                    i = if (end < 0) html.length else end
                }

                name == "a" && isSourceLink(i, attributes) -> {
                    val end = html.indexOf("</a", i, ignoreCase = true)
                    i = if (end < 0) html.length else end
                }

                else -> {
                    open(name, attributes, i)
                }
            }
        }
        flush(headline = false)
        return SpokenPaper(language, spoken())
    }

    private fun open(
        name: String,
        attributes: String,
        from: Int,
    ) {
        if (name == "html") language = attribute(attributes, "lang")?.trim()?.ifEmpty { null }
        if (name == "br" || name in CELLS) block.append(if (name == "br") " " else CELL_BREAK)
        if (name in VOID) return
        if (name in BLOCKS) {
            flush(headline = false)
            // HTML ends an open paragraph where the next block starts.
            if (open.lastOrNull()?.tag == "p") open.removeLast()
        }
        // Who said it: the foot of a quote, and a figure that holds one, are the quote's.
        val quoted = (name == "footer" && open.any { it.tag == "blockquote" }) || (name == "figure" && holdsQuote(from))
        val classes = attribute(attributes, "class")?.split(' ').orEmpty()
        open +=
            Open(
                name,
                silent = (name in SILENT && !quoted) || classes.any { it in SILENT_CLASSES },
                headline = name in HEADLINES || HEADLINE_CLASS in classes,
            )
    }

    private fun holdsQuote(from: Int): Boolean {
        val end = html.indexOf("</figure", from, ignoreCase = true).let { if (it < 0) html.length else it }
        return html.substring(from, end).contains("<blockquote", ignoreCase = true)
    }

    private fun close(name: String) {
        val at = open.indexOfLast { it.tag == name }
        if (at < 0) return
        if (name in BLOCKS) flush(headline = open[at].headline)
        while (open.size > at) open.removeLast()
    }

    /** What was gathered becomes a paragraph of the story, or the headline that starts the next one. */
    private fun flush(headline: Boolean) {
        val text = plain(block.toString()).forTheEar()
        block.clear()
        if (text.none { it.isLetterOrDigit() } || (code != null && text.contains(code))) return
        // A block inside a headline (a <br>, a <span>'s own line) is still the headline.
        if (headline || open.any { it.headline }) stories += Story(text) else stories.last().blocks += text
    }

    private fun spoken(): List<SpokenStory> {
        val said = mutableListOf<SpokenStory>()
        var heading = emptyList<String>()
        for (story in stories) {
            if (story.blocks.isEmpty()) {
                story.title?.let { heading = heading + it }
                continue
            }
            val titles = heading + listOfNotNull(story.title)
            said += SpokenStory(story.title ?: heading.lastOrNull(), titles + story.blocks.flatMap(::passagesOf))
            heading = emptyList()
        }
        // Headlines at the very end with nothing under them are still news.
        if (heading.isNotEmpty()) said += SpokenStory(heading.first(), heading)
        return said
    }

    private fun isSourceLink(
        from: Int,
        attributes: String,
    ): Boolean {
        if (!CITED.containsMatchIn(attribute(attributes, "href").orEmpty())) return false
        val end = html.indexOf("</a", from, ignoreCase = true)
        if (end < 0) return false
        val text = plain(html.substring(from, end)).lowercase()
        return text == "source" || (text.length <= MAX_SOURCE_WORD && (citationTexts[text] ?: 0) >= REPEATED)
    }

    private fun attribute(
        attributes: String,
        name: String,
    ): String? =
        ATTRIBUTE
            .findAll(attributes)
            .firstOrNull { it.groupValues[1].equals(name, ignoreCase = true) }
            ?.let { m -> HtmlText.decodeEntities(m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }) }

    private companion object {
        val TAG_NAME = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)")
        val ATTRIBUTE = Regex("""([a-zA-Z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")

        /** A link to a post (an event or an address, never a profile), and its text. */
        val CITED = Regex("(?:nevent1|naddr1|note1)")
        val CITATION = Regex("""<a\b[^>]*(?:nevent1|naddr1|note1)[^>]*>(.*?)</a""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        const val MAX_SOURCE_WORD = 20
        const val REPEATED = 3

        const val HEADLINE_CLASS = "box-head"
        const val CELL_BREAK = ", "
        val HEADLINES = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        val RAW = setOf("style", "script", "title", "template")
        val CELLS = setOf("td", "th")
        val SILENT = setOf("figure", "footer", "svg")
        val SILENT_CLASSES = setOf("masthead", "folio", "dateline", "kicker")
        val VOID = setOf("br", "img", "hr", "meta", "link", "input", "wbr", "col", "source", "base", "area", "embed", "track")
        val BLOCKS =
            HEADLINES +
                setOf(
                    "body",
                    "main",
                    "header",
                    "footer",
                    "section",
                    "article",
                    "aside",
                    "nav",
                    "div",
                    "p",
                    "ul",
                    "ol",
                    "li",
                    "dl",
                    "dt",
                    "dd",
                    "blockquote",
                    "figure",
                    "figcaption",
                    "table",
                    "caption",
                    "thead",
                    "tbody",
                    "tfoot",
                    "tr",
                    "pre",
                    "address",
                    "hr",
                )
    }
}

private val TAGS = Regex("<[^>]*>")
private val SPACES = Regex("""[\s\u00A0]+""")

private fun plain(markup: String): String = HtmlText.decodeEntities(markup.replace(TAGS, "")).replace(SPACES, " ").trim()

private val WEB_ADDRESS = Regex("""https?://(?:www\.)?([^\s/?#)\]]+)[^\s)\]]*""", RegexOption.IGNORE_CASE)
private val IDENTIFIER = Regex("""(?:nostr:)?\b(?:npub|nprofile|note|nevent|naddr|lnbc)1?[a-z0-9]{20,}\b|\b[0-9a-f]{32,}\b""")
private val SEPARATORS = Regex("""\s*[·•|]\s*""")
private val EMPTY_BRACKETS = Regex("""\(\s*\)|\[\s*]""")
private val LONE_COMMAS = Regex("""^(?:\s*,)+\s*|(?:\s*,)+\s*$""")
private val DOUBLE_COMMAS = Regex("""\s*,(?:\s*,)+""")
private val SPACE_BEFORE_MARK = Regex("""\s+([,.;:!?])""")

/** A comma left alone against a bracket, where a Source link was. */
private val COMMA_IN_BRACKET = Regex("""\s*,\s*([)\]])""")

/** The sentence's own full stop after a quote that already ended ("disclosure.” (Source)."). Three dots stay. */
private val EXTRA_STOP = Regex("""(?<![.])([.!?…]["'”’»]?)\.(?!\.)""")

/** What the eye skips and a voice would spell out: addresses down to their site, keys and ids gone, dots between items as pauses. */
private fun String.forTheEar(): String =
    replace(WEB_ADDRESS) { it.groupValues[1].trimEnd('.', ',', ';', ':') }
        .replace(IDENTIFIER, "")
        .replace(EMPTY_BRACKETS, "")
        .replace(SEPARATORS, ", ")
        .replace(DOUBLE_COMMAS, ",")
        .replace(LONE_COMMAS, "")
        .replace(COMMA_IN_BRACKET, "$1")
        .replace(SPACE_BEFORE_MARK, "$1")
        .replace(EXTRA_STOP, "$1")
        .replace(SPACES, " ")
        .trim()

/** Long enough that a voice keeps its intonation, short enough that resuming goes back only a sentence or two. */
private const val PASSAGE = 280

/** A sentence with no end in sight is cut at a space, well under what an engine takes in one go (4000 on Android). */
private const val LONGEST_SENTENCE = 900

/** Where a sentence ends: after its mark and any closing quote, before a space; CJK marks need no space. */
private val SENTENCE_END = Regex("""[.!?…]+["'”’»)\]]*\s+|[。！？]+[」』”）]*\s*""")

/** [text] in whole sentences, gathered up to about [PASSAGE] characters each. */
internal fun passagesOf(text: String): List<String> {
    val sentences = mutableListOf<String>()
    var from = 0
    for (end in SENTENCE_END.findAll(text)) {
        sentences += text.substring(from, end.range.last + 1)
        from = end.range.last + 1
    }
    if (from < text.length) sentences += text.substring(from)

    val passages = mutableListOf<String>()
    val current = StringBuilder()

    fun cut() {
        current
            .toString()
            .trim()
            .ifEmpty { null }
            ?.let(passages::add)
        current.clear()
    }
    for (sentence in sentences.flatMap(::cutLong)) {
        if (current.isNotEmpty() && current.length + sentence.length > PASSAGE) cut()
        current.append(sentence)
    }
    cut()
    return passages
}

private fun cutLong(sentence: String): List<String> {
    if (sentence.length <= LONGEST_SENTENCE) return listOf(sentence)
    val space = sentence.lastIndexOf(' ', LONGEST_SENTENCE)
    var at = if (space > 0) space + 1 else LONGEST_SENTENCE
    if (sentence[at - 1].isHighSurrogate()) at--
    return listOf(sentence.substring(0, at)) + cutLong(sentence.substring(at))
}
