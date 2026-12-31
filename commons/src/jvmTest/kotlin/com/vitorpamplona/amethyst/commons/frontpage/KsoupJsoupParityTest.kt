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

import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The paper boundary moved from jsoup to Ksoup, its Kotlin Multiplatform port, so the web and iOS
 * check a page too. The boundary checks the page as it settles after a write-and-read round trip,
 * so the two parsers must read and write the markup attackers use the same way: each page here,
 * from the 2026-11-11 audit's families (shadow DOM, noscript, SVG/MathML, comments, misnested
 * and foster-parented markup, odd attributes), serialises to the same text on both.
 */
class KsoupJsoupParityTest {
    private val pages =
        listOf(
            "<html><head><title>The Observer</title></head><body><h1>Lead</h1><p>Text</p></body></html>",
            "<blockquote><p>quoted <em>words</em></p><footer><cite><a href=\"https://jumble.social/notes/x\">Bob</a></cite></footer></blockquote>",
            "<div><template shadowrootmode=\"open\"><p>hidden</p></template>visible</div>",
            "<noscript><!--</noscript><img src=x>--></noscript>",
            "<svg><a href=\"javascript:alert(1)\"><text>x</text></a><animate attributeName=href to=javascript:1 /></svg>",
            "<!-- a comment --><p>after</p><!-- unterminated",
            "<table><tr><td>cell</td></tr><p>fostered</p><style>p{}</style></table>",
            "<p><b><i>misnested</b></i></p><a href=1><a href=2>nested anchors</a></a>",
            "<q>it's <span style=\"display:none\">not</span> true</q>",
            "<img src=\"art-1\" alt=a\"b><img src = ' art-2 '><img/src=art-3>",
            "<a href=\" java&#9;script:alert(1)\">x</a><a href=\"&#x6a;avascript:1\">y</a>",
            "<style>@import 'x'; blockquote em { display: none } p::before { content: \"x\" }</style>",
            "<textarea><p>raw</p></textarea>",
            "<p>a&nbsp;b&amp;c &lt;tag&gt; &quot;q&quot; &#8217; &copy</p>",
            "<details open><summary>s</summary><p>d</p></details><dl><dt>t<dd>d</dl>",
            "<form><input value=\"x\"><button formaction=javascript:1>b</button></form>",
            "<iframe srcdoc=\"<script>alert(1)</script>\"></iframe><object data=x></object>",
            "<p dir=rtl>\u202Ereversed</p><p data-x=\"<b>\">d</p>",
            "<base href=//evil.example><link rel=stylesheet href=x><meta http-equiv=refresh content=0>",
            "</p></div></body></html><p>after the end</p>",
        )

    /**
     * Where the two read a page differently, each inside an element the allowlist refuses, so the
     * verdict is the same: Ksoup keeps a `<noscript>` in the head as text (jsoup as elements), and
     * drops a `<style>` inside a `<select>` (jsoup keeps it), and on reading the MathML
     * `<mglyph><style>` mutation back keeps the `<img>` inside the style (jsoup moves it out).
     */
    private val refusedEitherWay =
        listOf(
            "<noscript><p title=\"</noscript><img src=x onerror=alert(1)>\"></noscript>",
            "<select><style><img src=x></style></select>",
            "<math><mtext><table><mglyph><style><img src=x onerror=1></style></mglyph></table></mtext></math>",
        )

    private fun jsoupSettled(html: String): String {
        val doc = Jsoup.parse(html).also { it.outputSettings().prettyPrint(false) }
        return "<!doctype html>\n" + (doc.selectFirst("html")?.outerHtml() ?: doc.outerHtml())
    }

    @Test
    fun ksoupSerialisesEveryPageAsJsoupDoes() {
        val differ = pages.filter { jsoupSettled(it) != HtmlPaperBoundary.serialize(HtmlPaperBoundary.parsePage(it)) }
        assertEquals(emptyList(), differ.map { it + "\n  jsoup: " + jsoupSettled(it) + "\n  ksoup: " + HtmlPaperBoundary.serialize(HtmlPaperBoundary.parsePage(it)) })
    }

    @Test
    fun whereTheyDifferThePageIsRefusedAnyway() {
        val corpus = Fixtures.corpus(emptyMap())
        for (page in refusedEitherWay) {
            val kinds = HtmlPaperBoundary.check(HtmlPaperBoundary.parsePage(page), corpus).violations.map { it.kind }
            assertTrue(Violation.Kind.MARKUP in kinds, page)
        }
    }

    @Test
    fun theRoundTripSettlesTheSameWay() {
        for (page in pages) {
            val (doc, stable) = HtmlPaperBoundary.settle(HtmlPaperBoundary.parsePage(page))
            var text = jsoupSettled(page)
            var jsoupStable = false
            repeat(3) {
                val next = jsoupSettled(text)
                if (next == text) {
                    jsoupStable = true
                    return@repeat
                }
                text = next
            }
            assertEquals(jsoupStable, stable, page)
            if (stable) assertEquals(text, HtmlPaperBoundary.serialize(doc), page)
        }
    }
}
