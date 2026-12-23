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
package com.vitorpamplona.amethyst.service.lang

import com.optimaize.langdetect.LanguageDetector
import com.optimaize.langdetect.LanguageDetectorBuilder
import com.optimaize.langdetect.ngram.NgramExtractors
import com.optimaize.langdetect.profiles.LanguageProfileReader
import com.optimaize.langdetect.text.CommonTextObjectFactories
import com.vitorpamplona.amethyst.service.lang.opusmt.OpusMtCatalog

/**
 * Offline language identification for the F-Droid flavor (ML Kit's identifier is Google-only).
 * Uses every n-gram profile bundled in optimaize language-detector (Apache-2.0). They all compete,
 * so a language the catalog has no model for (Slovak, Croatian, Bulgarian...) is recognized as
 * itself instead of being pushed onto a close neighbour that has one; such a note then gets null,
 * as does one the detector isn't sure about, and callers leave the text as written.
 */
object OnDeviceLanguageIdentifier {
    private const val MIN_PROBABILITY = 0.80

    private val detector: LanguageDetector by lazy {
        val profiles = LanguageProfileReader().readAllBuiltIn()
        LanguageDetectorBuilder
            .create(NgramExtractors.standard())
            .withProfiles(profiles)
            .build()
    }

    private val textFactory by lazy { CommonTextObjectFactories.forDetectingShortCleanText() }

    /** Warms the profiles up off the main thread. */
    fun preload() {
        detector
    }

    /**
     * ISO 639-1 code of [text]'s language, or null when no language is clearly ahead or the one
     * that is can't be translated from.
     */
    fun identify(text: String): String? {
        val code = detect(text) ?: return null
        return code.takeIf { OpusMtCatalog.canTranslateFrom(it) }
    }

    /** The language [text] is clearly in, whether or not the catalog covers it. */
    fun detect(text: String): String? {
        val best = detector.getProbabilities(textFactory.forText(text)).firstOrNull() ?: return null
        if (best.probability < MIN_PROBABILITY) return null
        return OpusMtCatalog.normalize(best.locale.language)
    }
}
