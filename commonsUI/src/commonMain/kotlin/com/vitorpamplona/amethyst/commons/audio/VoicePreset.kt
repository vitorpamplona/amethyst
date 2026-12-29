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
package com.vitorpamplona.amethyst.commons.audio

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.voice_preset_deep
import com.vitorpamplona.amethyst.commons.resources.voice_preset_high
import com.vitorpamplona.amethyst.commons.resources.voice_preset_neutral
import com.vitorpamplona.amethyst.commons.resources.voice_preset_none
import org.jetbrains.compose.resources.StringResource
import kotlin.random.Random

enum class VoicePreset(
    val pitchFactor: Double,
    val labelRes: StringResource,
) {
    NONE(1.0, Res.string.voice_preset_none),
    DEEP(1.4, Res.string.voice_preset_deep),
    HIGH(0.75, Res.string.voice_preset_high),
    NEUTRAL(1.1, Res.string.voice_preset_neutral),
    ;

    /**
     * The output-to-input frequency ratio for the pitch shifter. [pitchFactor] says it inversely (above 1
     * lowers the pitch). Deep and high vary by up to 10% each time, so the shift can't simply be undone.
     */
    fun frequencyRatio(): Double =
        when (this) {
            DEEP, HIGH -> 1.0 / (pitchFactor * Random.nextDouble(0.9, 1.1))
            else -> 1.0 / pitchFactor
        }
}
