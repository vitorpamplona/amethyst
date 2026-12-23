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
package com.vitorpamplona.amethyst.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.AccountLanguagePreferences
import com.vitorpamplona.amethyst.commons.state.ModelDownloads
import com.vitorpamplona.amethyst.commons.ui.components.TranslationConfig
import com.vitorpamplona.amethyst.commons.ui.components.TranslationPlatform
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.service.lang.LanguageTranslatorService
import com.vitorpamplona.amethyst.service.lang.TranslationsCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The F-Droid build's translator: same behavior and "translated from" bar as the Play build's
 * ML Kit one, but fully on-device with open models (see [LanguageTranslatorService]).
 */
object OnDeviceTranslationPlatform : TranslationPlatform {
    @Composable
    override fun Translatable(
        content: String,
        id: String,
        translationMessageModifier: Modifier,
        accountViewModel: AccountViewModel,
        displayText: @Composable (String) -> Unit,
    ) {
        val languagePreferences by accountViewModel.account.settings.syncedSettings.languages.languagePreferences
            .collectAsStateWithLifecycle()
        val config = rememberTranslationConfig(content, id, accountViewModel)

        val source = config.sourceLang
        val target = config.targetLang
        val translationOccurred = source != null && target != null && source != target

        val storedPreference = if (translationOccurred) languagePreferences["$source,$target"] else null
        var showOriginal by remember(config, storedPreference) { mutableStateOf(storedPreference == source) }

        Column {
            displayText(if (showOriginal || !translationOccurred) content else config.result)

            if (translationOccurred) {
                TranslationStatusBar(
                    source = source,
                    target = target,
                    modifier = translationMessageModifier,
                    accountViewModel = accountViewModel,
                ) { showOriginal = it }
            }
        }
    }

    @Composable
    override fun rememberTranslation(
        content: String,
        accountViewModel: AccountViewModel,
    ): String {
        val config = rememberTranslationConfig(content, null, accountViewModel)
        val translated = config.sourceLang != null && config.targetLang != null && config.sourceLang != config.targetLang
        return if (translated) config.result else content
    }

    override fun cachedTranslation(
        content: String,
        accountViewModel: AccountViewModel,
    ): String? {
        val languages = accountViewModel.account.settings.syncedSettings.languages
        val config = TranslationsCache.get(content, languages.translateTo.value, languages.dontTranslateFrom.value) ?: return null
        val source = config.sourceLang ?: return null
        val target = config.targetLang ?: return null
        if (source == target || config.result == content) return null
        return config.result
    }

    override val downloadsModels: Boolean = true

    override fun onLanguageBlocked(
        language: String,
        accountViewModel: AccountViewModel,
    ) = LanguageTranslatorService.onLanguageBlocked(
        language,
        accountViewModel.account.settings.syncedSettings.languages.translateTo.value,
    )
}

val FlavorTranslationPlatform: TranslationPlatform = OnDeviceTranslationPlatform

@Composable
private fun rememberTranslationConfig(
    content: String,
    id: String?,
    accountViewModel: AccountViewModel,
): TranslationConfig {
    val languages = accountViewModel.account.settings.syncedSettings.languages
    val translateTo by languages.translateTo.collectAsStateWithLifecycle()
    val dontTranslateFrom by languages.dontTranslateFrom.collectAsStateWithLifecycle()
    val modelDownloads by accountViewModel.settings.translationModelDownloads.collectAsStateWithLifecycle()

    val state =
        remember(id, content, translateTo, dontTranslateFrom) {
            mutableStateOf(
                TranslationsCache.get(content, translateTo, dontTranslateFrom)
                    ?: TranslationConfig(content, null, null),
            )
        }

    LaunchedEffect(content, translateTo, dontTranslateFrom, modelDownloads) {
        try {
            state.value =
                withContext(Dispatchers.IO) {
                    translateAndCache(content, translateTo, dontTranslateFrom, modelDownloads, accountViewModel.settings.translationModelDownloads, languages)
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Model not allowed to download yet, download failure, or ONNX error: keep the
            // original and don't cache, so a later attempt can succeed.
        } catch (_: LinkageError) {
            // A native library or class that can't load on this device (for example ONNX
            // Runtime on an unsupported ABI) must not take the feed down: keep the original.
        }
    }

    return state.value
}

private suspend fun translateAndCache(
    content: String,
    translateTo: String,
    dontTranslateFrom: Set<String>,
    modelDownloads: ModelDownloads,
    liveDownloads: StateFlow<ModelDownloads>,
    languages: AccountLanguagePreferences,
): TranslationConfig {
    TranslationsCache.get(content, translateTo, dontTranslateFrom)?.let { return it }

    val noOp = TranslationConfig(content, null, null)
    val raw = LanguageTranslatorService.autoTranslate(content, dontTranslateFrom, translateTo, modelDownloads, liveDownloads, languages)

    val translated = raw?.result
    val config =
        if (raw == null || translated == null || raw.sourceLang == null || raw.targetLang == null || translated == content) {
            noOp
        } else {
            TranslationConfig(translated, raw.sourceLang, raw.targetLang)
        }
    TranslationsCache.set(content, translateTo, dontTranslateFrom, config)
    return config
}
