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
package com.vitorpamplona.amethyst.commons.ui.note.highlight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design prototypes for how a feed marks posts the user has not seen yet. Each [HighlightStyle]
 * is one candidate; [PrototypeFeed] draws the same mock feed (three new posts above three seen
 * ones) with it so they can be compared side by side. Not shipped: rendered by
 * NewPostHighlightRenderTest.
 */
enum class HighlightStyle(
    val title: String,
    val caption: String,
) {
    CURRENT("Current", "accent @ 12% fills the card"),
    DUSTY("A. Dusty tint", "accent pulled to gray, 7% light / 12% dark"),
    NEUTRAL("B. Neutral tint", "onSurface @ 5%, no hue"),
    BAR("C. Accent bar", "3dp accent stripe on the leading edge"),
    BAR_TINT("C+. Bar + faint tint", "stripe plus onSurface @ 3%"),
    DOT("D. Unread dot", "8dp accent dot after the timestamp"),
    DIVIDER("E. Divider", "one labeled line where the seen posts start"),
}

class MockPost(
    val name: String,
    val handle: String,
    val time: String,
    val text: String,
    val hue: Color,
    val isNew: Boolean,
)

val mockPosts =
    listOf(
        MockPost("Satoshi Fan", "@sats", "1m", "Just shipped the new relay set editor. Feedback welcome, especially on the outbox picker.", Color(0xFFE8743D), true),
        MockPost("Alice", "@alice", "3m", "Sunsets on the coast never get old. Posting from the beach with three bars of signal.", Color(0xFF3D8DE8), true),
        MockPost("Bob the Builder", "@bob", "8m", "Hot take: zaps under 21 sats should come with a short message by default.", Color(0xFF3DE874), true),
        MockPost("Carol", "@carol", "42m", "Reading the NIP-22 comments spec again. Threads on long-form content are getting good.", Color(0xFFC83DE8), false),
        MockPost("Dave", "@dave", "1h", "Coffee, code, and a clean build on the first try. Today is a good day.", Color(0xFF8A6A3D), false),
        MockPost("Erin", "@erin", "2h", "Anyone else running their own relay at home? Looking for tips on backups.", Color(0xFF3DC8C0), false),
    )

/** Same sRGB pull to mid gray as AmethystColorScheme's private dustyTint (chatBubbleMe). */
private fun dusty(
    accent: Color,
    alpha: Float,
): Color = Color((accent.red + 0.5f) / 2f, (accent.green + 0.5f) / 2f, (accent.blue + 0.5f) / 2f, alpha)

@Composable
private fun isLight() = MaterialTheme.colorScheme.background.red > 0.5f

@Composable
fun cardBackground(
    style: HighlightStyle,
    isNew: Boolean,
): Color {
    val scheme = MaterialTheme.colorScheme
    if (!isNew) return scheme.background
    val light = isLight()
    val tint =
        when (style) {
            HighlightStyle.CURRENT -> scheme.primary.copy(alpha = 0.12f)
            HighlightStyle.DUSTY -> dusty(scheme.primary, if (light) 0.07f else 0.12f)
            HighlightStyle.NEUTRAL -> scheme.onSurface.copy(alpha = if (light) 0.05f else 0.07f)
            HighlightStyle.BAR_TINT -> scheme.onSurface.copy(alpha = if (light) 0.03f else 0.05f)
            else -> Color.Transparent
        }
    return tint.compositeOver(scheme.background)
}

@Composable
fun PrototypeFeed(
    style: HighlightStyle,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.background(scheme.background)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(style.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = scheme.onBackground)
            Text(style.caption, fontSize = 12.sp, color = scheme.onSurface.copy(alpha = 0.52f))
        }
        HorizontalDivider(thickness = 0.5.dp, color = scheme.onSurface.copy(alpha = 0.12f))
        mockPosts.forEachIndexed { index, post ->
            val firstSeen = !post.isNew && (index == 0 || mockPosts[index - 1].isNew)
            if (style == HighlightStyle.DIVIDER && firstSeen) {
                SeenDivider()
            } else if (index > 0) {
                HorizontalDivider(thickness = 0.5.dp, color = scheme.onSurface.copy(alpha = 0.12f))
            }
            PrototypeCard(post, style)
        }
    }
}

@Composable
private fun SeenDivider() {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), thickness = 1.dp, color = accent.copy(alpha = 0.6f))
        Text(
            "Seen before",
            Modifier.padding(horizontal = 10.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        HorizontalDivider(Modifier.weight(1f), thickness = 1.dp, color = accent.copy(alpha = 0.6f))
    }
}

@Composable
private fun PrototypeCard(
    post: MockPost,
    style: HighlightStyle,
) {
    val scheme = MaterialTheme.colorScheme
    val gray = scheme.onSurface.copy(alpha = 0.52f)
    val bg = cardBackground(style, post.isNew)
    val showBar = post.isNew && (style == HighlightStyle.BAR || style == HighlightStyle.BAR_TINT)
    val accent = scheme.primary

    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .drawBehind {
                if (showBar) drawRect(accent, Offset.Zero, Size(3.dp.toPx(), size.height))
            }.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(post.hue))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(post.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = scheme.onBackground)
                Spacer(Modifier.width(4.dp))
                Text("${post.handle} · ${post.time}", fontSize = 13.sp, color = gray, modifier = Modifier.weight(1f, fill = false))
                if (style == HighlightStyle.DOT && post.isNew) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(post.text, fontSize = 14.sp, lineHeight = 19.sp, color = scheme.onBackground)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("Reply", "Boost", "Like", "Zap", "").forEach {
                    Text(it, fontSize = 12.sp, color = gray)
                }
            }
        }
    }
}
