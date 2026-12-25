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
package com.vitorpamplona.amethyst.service.lang.opusmt

/**
 * The OPUS-MT language pairs this flavor can download, and how to route a request through them.
 *
 * Models are Helsinki-NLP's OPUS-MT (Marian NMT, CC-BY 4.0 / Apache-2.0 per model card), in the
 * ONNX export published under `Xenova/opus-mt-<src>-<tgt>` on Hugging Face. A pair without a
 * direct model pivots through English (two models). Codes are ISO 639-1 as Locale.language gives
 * them; [normalize] folds the legacy and regional spellings into these.
 */
object OpusMtCatalog {
    const val SOURCE_SPM = "source.spm"
    const val VOCAB = "vocab.json"
    const val ENCODER = "encoder_model_quantized.onnx"

    // The merged export holds both the first decoding step and the cached steps that follow, so
    // each new token runs the decoder on one position instead of on everything generated so far.
    const val DECODER = "decoder_model_merged_quantized.onnx"

    /** One file of a model: its path in the Hugging Face repo, and the size and SHA-256 it must have. */
    data class ModelFile(
        val path: String,
        val size: Long,
        val sha256: String,
    ) {
        /** Name inside the model's folder on disk. */
        val localName: String get() = path.substringAfterLast('/')
    }

    /** The commit a model is fetched from and every file it needs, see [OpusMtPins]. */
    data class Pin(
        val commit: String,
        val files: List<ModelFile>,
    ) {
        /**
         * What the `.complete` marker of an install of this pin holds: the commit and every file
         * with its SHA-256, so changing which files a model needs (as when the decoder changed) is
         * noticed even when the commit stays the same.
         */
        val marker: String get() = (listOf(commit) + files.map { "${it.localName} ${it.sha256}" }).joinToString("\n")
    }

    /** A downloadable model: repo name and, for multi-target models, the target token. */
    data class Model(
        val repo: String,
        val targetToken: String? = null,
    ) {
        /** Folder name on disk; distinct per repo. */
        val dirName: String get() = repo.substringAfter('/')

        val pin: Pin get() = OpusMtPins.byRepo[repo] ?: error("No pinned files for $repo")
    }

    const val HOST = "https://huggingface.co"

    private val toEnglish =
        setOf(
            "af",
            "ar",
            "cs",
            "da",
            "de",
            "es",
            "et",
            "fi",
            "fr",
            "hi",
            "hu",
            "id",
            "it",
            "ja",
            "ko",
            "nl",
            "pl",
            "ru",
            "sv",
            "th",
            "tr",
            "uk",
            "vi",
            "xh",
            "zh",
        )

    private val fromEnglish =
        setOf(
            "af",
            "ar",
            "cs",
            "da",
            "de",
            "es",
            "fi",
            "fr",
            "hi",
            "hu",
            "id",
            "it",
            "nl",
            "ro",
            "ru",
            "sv",
            "uk",
            "vi",
            "xh",
        )

    // Source languages the multi-source ROMANCE-en model covers that have no direct model.
    private val romanceToEnglish = setOf("pt", "ca", "gl", "ro")

    // Target languages reached through en-ROMANCE / en-zh with a sentence-initial token.
    private val fromEnglishWithToken =
        mapOf(
            "pt" to Model("Xenova/opus-mt-en-ROMANCE", ">>pt<<"),
            "ca" to Model("Xenova/opus-mt-en-ROMANCE", ">>ca<<"),
            "gl" to Model("Xenova/opus-mt-en-ROMANCE", ">>gl<<"),
            "zh" to Model("Xenova/opus-mt-en-zh", ">>cmn_Hans<<"),
        )

    private val direct =
        setOf(
            "da-de",
            "de-es",
            "de-fr",
            "es-de",
            "es-fr",
            "es-it",
            "es-ru",
            "fi-de",
            "fr-de",
            "fr-es",
            "fr-ro",
            "fr-ru",
            "it-es",
            "it-fr",
            "nl-fr",
            "no-de",
            "ro-fr",
            "ru-es",
            "ru-fr",
            "ru-uk",
            "uk-ru",
        )

    /** Every language that can be translated from or into, for settings and blocklists. */
    val languages: Set<String> = toEnglish + fromEnglish + romanceToEnglish + fromEnglishWithToken.keys + "en" + "no"

    /** Whether a note detected as [code] has a model to translate it with (into English, at least). */
    fun canTranslateFrom(code: String): Boolean {
        val s = normalize(code) ?: return false
        return s == "en" || single(s, "en") != null || direct.any { it.startsWith("$s-") }
    }

    /**
     * Whether the live settings no longer want models for [code]: it is in [dontTranslateFrom] and
     * is neither English (the pivot) nor the account's [translateTo].
     */
    fun isUnwanted(
        code: String,
        translateTo: String,
        dontTranslateFrom: Set<String>,
    ): Boolean {
        val c = normalize(code) ?: return false
        if (c == "en" || c == normalize(translateTo)) return false
        return dontTranslateFrom.any { normalize(it) == c }
    }

    /** Folds codes from Locale / language identification into the catalog's spelling. */
    fun normalize(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        val base = tag.lowercase().substringBefore('-').substringBefore('_')
        return when (base) {
            "iw" -> "he"
            "in" -> "id"
            "nb", "nn" -> "no"
            "fil" -> "tl"
            "und" -> null
            else -> base
        }
    }

    private fun single(
        source: String,
        target: String,
    ): Model? =
        when {
            "$source-$target" in direct -> Model("Xenova/opus-mt-$source-$target")
            target == "en" && source in toEnglish -> Model("Xenova/opus-mt-$source-en")
            target == "en" && source in romanceToEnglish -> Model("Xenova/opus-mt-ROMANCE-en")
            source == "en" && target in fromEnglish -> Model("Xenova/opus-mt-en-$target")
            source == "en" -> fromEnglishWithToken[target]
            else -> null
        }

    /**
     * The models to run, in order, to go from [source] to [target]: one when a direct model
     * exists, two when pivoting through English, or null when the pair isn't covered.
     */
    fun route(
        source: String,
        target: String,
    ): List<Model>? {
        val s = normalize(source) ?: return null
        val t = normalize(target) ?: return null
        if (s == t) return null
        val traditional = t == "zh" && isTraditionalChinese(target)
        val intoTarget = { from: String -> if (traditional && from == "en") EN_TO_TRADITIONAL_CHINESE else single(from, t) }
        intoTarget(s)?.let { return listOf(it) }
        if (s == "en" || t == "en") return null
        val first = single(s, "en") ?: return null
        val second = intoTarget("en") ?: return null
        return listOf(first, second)
    }

    // opus-mt-en-zh writes Simplified after >>cmn_Hans<< and Traditional after >>cmn_Hant<<.
    private val EN_TO_TRADITIONAL_CHINESE = Model("Xenova/opus-mt-en-zh", ">>cmn_Hant<<")

    /** Whether a Chinese language tag asks for Traditional characters: zh-Hant, zh-TW, zh-HK, zh-MO. */
    fun isTraditionalChinese(tag: String): Boolean {
        val parts = tag.lowercase().replace('_', '-').split('-')
        if (parts.first() != "zh") return false
        if ("hans" in parts) return false
        return "hant" in parts || parts.any { it == "tw" || it == "hk" || it == "mo" }
    }

    /**
     * The target tag to route with. The account stores only a language ("zh"), so for Chinese the
     * device's locale ([deviceTag], such as "zh-TW") says which script to write.
     */
    fun targetTag(
        translateTo: String,
        deviceTag: String,
    ): String {
        if (normalize(translateTo) != "zh" || translateTo.contains('-') || translateTo.contains('_')) return translateTo
        return if (normalize(deviceTag) == "zh") deviceTag else translateTo
    }
}
