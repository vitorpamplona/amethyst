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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.frontpage

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageViewModel
import com.vitorpamplona.amethyst.commons.frontpage.PaperReading
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_failed
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_next
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_no_engine
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_no_language
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_previous
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_speed
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_stop
import com.vitorpamplona.amethyst.commons.resources.front_page_listen_story
import com.vitorpamplona.amethyst.commons.resources.front_page_title
import com.vitorpamplona.amethyst.commons.resources.pause
import com.vitorpamplona.amethyst.commons.resources.play
import com.vitorpamplona.amethyst.commons.speech.SpeechFailure
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatDecimal

/** The paces the speed button steps through, round and round. */
internal val READING_SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

internal fun nextReadingSpeed(speed: Float): Float = READING_SPEEDS[(READING_SPEEDS.indexOf(speed) + 1) % READING_SPEEDS.size]

/** Below this the headline gets a line of its own over the controls. */
private val ONE_ROW_WIDTH = 480.dp

@Composable
internal fun PaperReaderBar(
    reading: PaperReading,
    viewModel: FrontPageViewModel,
) = PaperReaderBar(
    reading,
    onPlay = viewModel::resumeReading,
    onPause = viewModel::pauseReading,
    onSkip = viewModel::skipStory,
    onSpeed = viewModel::setReadingSpeed,
    onStop = viewModel::stopReading,
)

/** The paper being read aloud: the story's headline (or why the voice stopped), and the controls. */
@Composable
internal fun PaperReaderBar(
    reading: PaperReading,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        BoxWithConstraints(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            if (maxWidth >= ONE_ROW_WIDTH) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NowReading(reading, Modifier.weight(1f))
                    ReaderControls(reading, onPlay, onPause, onSkip, onSpeed)
                    StopReading(onStop)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NowReading(reading, Modifier.weight(1f))
                        StopReading(onStop)
                    }
                    ReaderControls(reading, onPlay, onPause, onSkip, onSpeed)
                }
            }
        }
    }
}

@Composable
private fun NowReading(
    reading: PaperReading,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        when (val failure = reading.failure) {
            null -> {
                Text(
                    reading.title ?: stringRes(Res.string.front_page_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringRes(Res.string.front_page_listen_story, reading.story + 1, reading.stories),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            else -> {
                Text(failureWords(failure), style = MaterialTheme.typography.bodyMedium, color = scheme.error)
            }
        }
    }
}

@Composable
private fun failureWords(failure: SpeechFailure): String =
    stringRes(
        when (failure) {
            SpeechFailure.NO_ENGINE -> Res.string.front_page_listen_no_engine
            SpeechFailure.NO_LANGUAGE -> Res.string.front_page_listen_no_language
            SpeechFailure.FAILED -> Res.string.front_page_listen_failed
        },
    )

@Composable
private fun ReaderControls(
    reading: PaperReading,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val pace = "${formatDecimal(reading.speed.toDouble(), maxFractionDigits = 2)}x"
        val speedWords = stringRes(Res.string.front_page_listen_speed, pace)
        TextButton(onClick = { onSpeed(nextReadingSpeed(reading.speed)) }) {
            Text(pace, maxLines = 1, modifier = Modifier.clearAndSetSemantics { contentDescription = speedWords })
        }
        IconButton(onClick = { onSkip(-1) }, enabled = reading.story > 0) {
            Icon(MaterialSymbols.SkipPrevious, contentDescription = stringRes(Res.string.front_page_listen_previous))
        }
        FilledIconButton(onClick = if (reading.playing) onPause else onPlay) {
            Icon(
                if (reading.playing) MaterialSymbols.Pause else MaterialSymbols.PlayArrow,
                contentDescription = stringRes(if (reading.playing) Res.string.pause else Res.string.play),
            )
        }
        IconButton(onClick = { onSkip(1) }, enabled = reading.story < reading.stories - 1) {
            Icon(MaterialSymbols.SkipNext, contentDescription = stringRes(Res.string.front_page_listen_next))
        }
    }
}

@Composable
private fun StopReading(onStop: () -> Unit) {
    IconButton(onClick = onStop) {
        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.front_page_listen_stop))
    }
}
