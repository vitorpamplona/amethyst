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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.call

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.AudioRoute
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallAudioRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

private val WORN = Regex("bluetooth|airpods|buds|headset|headphone|hands-?free", RegexOption.IGNORE_CASE)

internal class AudioOutput(
    val id: String,
    val name: String,
) {
    /** A browser gives a name, not a kind: this only picks the button's icon. */
    val route: AudioRoute
        get() =
            when {
                WORN.containsMatchIn(name) -> AudioRoute.BLUETOOTH
                name.contains("earpiece", ignoreCase = true) -> AudioRoute.EARPIECE
                else -> AudioRoute.SPEAKER
            }
}

/**
 * Where one call plays: the browser's sound outputs, in turn. [canCycle] is false where there is
 * only one, or the browser doesn't let a page choose.
 */
internal class WebCallAudioRouter(
    private val playOn: (outputId: String) -> Unit,
    private val onChanged: (AudioOutput) -> Unit,
) : CallAudioRouter {
    private val _audioRoute = MutableStateFlow(AudioRoute.SPEAKER)
    override val audioRoute: StateFlow<AudioRoute> = _audioRoute.asStateFlow()

    private val _canCycle = MutableStateFlow(false)
    val canCycle: StateFlow<Boolean> = _canCycle.asStateFlow()

    private var outputs: List<AudioOutput> = emptyList()
    private var chosen: AudioOutput? = null
    private var watch: JsAny? = null

    /** Lists the outputs; their names come only with the microphone's permission. */
    fun start() {
        if (watch != null) return
        watch = watchAudioOutputs(::onOutputs)
    }

    private fun onOutputs(lines: String) {
        outputs =
            lines
                .split('\n')
                .filter { it.isNotEmpty() }
                .map { AudioOutput(it.substringBefore('\t'), it.substringAfter('\t')) }
        val picked = chosen
        if (picked != null && outputs.none { it.id == picked.id }) {
            // Unplugged: back to the browser's own choice.
            chosen = null
            playOn("")
        }
        _canCycle.value = outputs.size > 1
        _audioRoute.value = (chosen ?: outputs.firstOrNull())?.route ?: AudioRoute.SPEAKER
    }

    override fun cycleAudioRoute() {
        if (outputs.size < 2) return
        val now = outputs.indexOfFirst { it.id == chosen?.id }.coerceAtLeast(0)
        val next = outputs[(now + 1) % outputs.size]
        chosen = next
        _audioRoute.value = next.route
        playOn(next.id)
        onChanged(next)
    }

    fun stop() {
        watch?.let(::stopWatchingDevices)
        watch = null
    }
}
