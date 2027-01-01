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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.halilibo.richtext.ui.CodeBlockStyle
import com.halilibo.richtext.ui.ListStyle
import com.halilibo.richtext.ui.RichTextStyle
import com.halilibo.richtext.ui.TableStyle
import com.halilibo.richtext.ui.string.RichTextStringStyle
import com.vitorpamplona.amethyst.commons.content.CodeBlock
import com.vitorpamplona.amethyst.commons.ui.content.LocalDocumentChipColor
import com.vitorpamplona.amethyst.commons.ui.content.LocalDocumentCodeBlock
import com.vitorpamplona.amethyst.commons.ui.content.RenderPlainMarkdown
import com.vitorpamplona.amethyst.commons.ui.theme.CompactHeadingStyle
import com.vitorpamplona.amethyst.commons.ui.theme.CompactListItemSpacing
import com.vitorpamplona.amethyst.commons.ui.theme.CompactMarkdownTextStyle
import com.vitorpamplona.amethyst.commons.ui.theme.CompactParagraphSpacing

/**
 * The chat's reading text, a Claude reply read like a document: [CompactMarkdownTextStyle], which git
 * issues and pull requests share.
 */
internal val ChatTextStyle: TextStyle
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.typography.bodyLarge.merge(CompactMarkdownTextStyle)

/**
 * Markdown in the chat: the shared document renderer with the chat's look. Inline code sits on
 * the documents' rounded chips ([chips]); with [codeBlocks], code blocks go across the column with a copy button.
 */
@Composable
internal fun ChatMarkdown(
    text: String,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: RichTextStyle? = null,
    textStyle: TextStyle? = null,
    chips: Boolean = true,
    codeBlocks: Boolean = false,
    cached: Boolean = true,
) {
    // The documents' own chip (null) or none at all.
    val chipColor = if (chips) null else Color.Transparent
    CompositionLocalProvider(
        LocalDocumentChipColor provides chipColor,
        LocalDocumentCodeBlock provides if (codeBlocks) ChatCodeBlocks else null,
    ) {
        // A Nostr event's link in a reply (the proposal open_pull_request sent) opens in the app ([rememberChatLinks]).
        val linked = remember(text) { linkNostrEvents(text) }
        RenderPlainMarkdown(linked, onLink, modifier, style = style, textStyle = textStyle, cached = cached, moreSchemes = NOSTR_SCHEME)
    }
}

private val NOSTR_SCHEME = setOf("nostr")

/** A bare `nostr:nevent1…` or `nostr:note1…`, not already a link's text or address. */
private val BARE_NOSTR_EVENT = Regex("""(?<![\[(<\w/])nostr:(?:nevent1|note1)[02-9ac-hj-np-z]+""")

/**
 * [text] with each bare Nostr event link made a Markdown link, outside code spans and fenced
 * blocks: the plain renderer reads no Nostr, so they would be only text.
 */
internal fun linkNostrEvents(text: String): String {
    if (!text.contains("nostr:")) return text
    var fenced = false
    return text.lines().joinToString("\n") { line ->
        if (line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")) {
            fenced = !fenced
            line
        } else if (fenced || !line.contains("nostr:")) {
            line
        } else {
            // Even pieces are text, odd ones inside backquotes.
            line.split('`').mapIndexed { i, piece -> if (i % 2 == 1) piece else BARE_NOSTR_EVENT.replace(piece) { "[${it.value}](${it.value})" } }.joinToString("`")
        }
    }
}

private val ChatCodeBlocks: @Composable (CodeBlock) -> Unit = { ChatCodeBlock(it.code, it.language ?: "") }

/**
 * Markdown for replies: paragraphs spaced like prose, modest headings (a reply's `##` is a
 * section, not a page title), inline code in a monospace face (its chip comes from [ChatMarkdown]), and code
 * blocks on a quiet rounded surface.
 */
@Composable
internal fun rememberChatMarkdownStyle(codeBackground: Color = MaterialTheme.colorScheme.surfaceContainerHigh): RichTextStyle {
    val colors = MaterialTheme.colorScheme
    return remember(colors, codeBackground) {
        RichTextStyle(
            paragraphSpacing = CompactParagraphSpacing,
            headingStyle = CompactHeadingStyle,
            listStyle = ListStyle(itemSpacing = CompactListItemSpacing),
            tableStyle =
                TableStyle(
                    headerTextStyle = TextStyle(fontWeight = FontWeight.SemiBold),
                    cellPadding = 8.sp,
                    borderColor = colors.outlineVariant,
                    borderStrokeWidth = 1f,
                ),
            codeBlockStyle =
                CodeBlockStyle(
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(codeBackground),
                    padding = 12.sp,
                    wordWrap = true,
                ),
            stringStyle =
                RichTextStringStyle(
                    // No span background: [ChatMarkdown] draws a rounded chip instead,
                    // where a span background would fill the whole line as a square slab.
                    codeStyle =
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.5.sp,
                            color = colors.onSurface,
                        ),
                ),
        )
    }
}
