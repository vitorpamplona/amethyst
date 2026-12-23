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

import android.util.LruCache
import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.model.AccountLanguagePreferences
import com.vitorpamplona.amethyst.commons.state.ModelDownloads
import com.vitorpamplona.amethyst.service.lang.opusmt.MarianOnnxTranslator
import com.vitorpamplona.amethyst.service.lang.opusmt.ModelDownloader
import com.vitorpamplona.amethyst.service.lang.opusmt.ModelLoadGuard
import com.vitorpamplona.amethyst.service.lang.opusmt.ModelStore
import com.vitorpamplona.amethyst.service.lang.opusmt.ModelVerificationException
import com.vitorpamplona.amethyst.service.lang.opusmt.OpusMtCatalog
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class ResultOrError(
    val result: String?,
    val sourceLang: String?,
    val targetLang: String?,
)

/**
 * The translation needs a model that isn't on the device and the download settings don't allow
 * fetching now (e.g. "Wi-Fi only" on mobile data). Callers must not cache it.
 */
class TranslationModelUnavailableException : Exception("Translation model unavailable under the current settings")

/**
 * On-device translation for the F-Droid flavor, with no Google libraries and no translation
 * server: language identification with bundled n-gram profiles ([OnDeviceLanguageIdentifier])
 * and OPUS-MT neural models run by ONNX Runtime ([MarianOnnxTranslator]). Note text, including
 * decrypted DMs, never leaves the phone. Only the model files are downloaded, once per language
 * pair, under the same "download translation models" setting the Play build uses.
 */
object LanguageTranslatorService {
    private const val TAG = "LanguageTranslatorService"

    private val modelsRoot: File by lazy { File(Amethyst.instance.appContext.noBackupFilesDir, "opus-mt") }

    // Every file is fetched from its pinned commit and kept only if its size and SHA-256 match.
    private val store: ModelStore by lazy {
        ModelStore(modelsRoot, ModelDownloader({ url -> Amethyst.instance.roleBasedHttpClientBuilder.okHttpClientForPreview(url) }))
    }

    // Each loaded pair holds ~110 MB of weights; keep at most a pivot chain in memory.
    private val translators =
        object : LruCache<String, MarianOnnxTranslator>(2) {
            override fun entryRemoved(
                evicted: Boolean,
                key: String,
                oldValue: MarianOnnxTranslator,
                newValue: MarianOnnxTranslator?,
            ) {
                oldValue.close()
            }
        }

    // A model that fails to verify or load is deleted once, then not fetched or loaded again for a
    // while, instead of on every note that needs it (each failed load also cost native memory).
    private val failedModels =
        ModelLoadGuard(delete = { name ->
            translators
                .snapshot()
                .keys
                .filter { it.startsWith(name) }
                .forEach { translators.remove(it) }
            File(modelsRoot, name).deleteRecursively()
        })

    private data class RequestKey(
        val text: String,
        val translateTo: String,
        val dontTranslateFrom: Set<String>,
        val downloads: ModelDownloads,
    )

    private val detectedLanguages = LruCache<String, String>(500)
    private val modelLocks = ConcurrentHashMap<String, Mutex>()
    private val runLock = Mutex()

    // Closing an ONNX session while OrtSession.run is using it in another thread is a native
    // use-after-free (SIGSEGV), so every close happens under [runLock], off the caller's thread.
    private val housekeeping = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The same note on screen several times (post, quote, reply) runs the chain once, as the Play
    // flavor's inFlight does; the run stops when none of them wait for it any more.
    private val requests = SharedRequests<RequestKey, ResultOrError?>(housekeeping)

    fun clear() {
        detectedLanguages.evictAll()
        TranslationsCache.clear()
        housekeeping.launch { runLock.withLock { translators.evictAll() } }
    }

    /**
     * Translates [text] into [translateTo] when its detected language has a model route and isn't
     * in [dontTranslateFrom]. Returns null when no translation applies (same language, unknown,
     * blocked, too short). Throws [TranslationModelUnavailableException] when a model is needed
     * but [downloads] doesn't allow fetching it now. [liveDownloads] is the setting as it changes:
     * a download that is running stops (and keeps its bytes for later) as soon as it says no, for
     * example when "Wi-Fi only" is on and the phone moves to mobile data. [languages] holds the live
     * language settings, read again after a download. Blocking: call it on Dispatchers.IO.
     */
    suspend fun autoTranslate(
        text: String,
        dontTranslateFrom: Set<String>,
        translateTo: String,
        downloads: ModelDownloads,
        liveDownloads: StateFlow<ModelDownloads>,
        languages: AccountLanguagePreferences,
    ): ResultOrError? {
        if (!TranslationDictionary.isWorthTranslating(text)) return null
        return requests.run(RequestKey(text, translateTo, dontTranslateFrom, downloads)) {
            translateNow(text, dontTranslateFrom, translateTo, downloads, liveDownloads, languages)
        }
    }

    private suspend fun translateNow(
        text: String,
        dontTranslateFrom: Set<String>,
        translateTo: String,
        downloads: ModelDownloads,
        liveDownloads: StateFlow<ModelDownloads>,
        languages: AccountLanguagePreferences,
    ): ResultOrError? {
        val dict = TranslationDictionary.build(text)
        val encoded = TranslationDictionary.encode(text, dict)

        val source = detectLanguage(encoded) ?: return null
        val target = OpusMtCatalog.normalize(translateTo) ?: return null
        if (source == target || blocks(dontTranslateFrom, source)) return null

        val route = OpusMtCatalog.route(source, OpusMtCatalog.targetTag(translateTo, Locale.getDefault().toLanguageTag())) ?: return null
        route.forEach { ensureDownloaded(it, downloads, liveDownloads) }

        // The settings may have changed while the models downloaded: if the language is blocked
        // now, drop what was just fetched for it, as the Play flavor does.
        if (OpusMtCatalog.isUnwanted(source, languages.translateTo.value, languages.dontTranslateFrom.value)) {
            deleteModelsOf(source)
            throw TranslationModelUnavailableException()
        }

        val translated =
            runLock.withLock {
                // Once nobody waits for this note (it scrolled away), stop between pieces.
                val context = currentCoroutineContext()
                val chain = route.map { translatorFor(it) }
                OnDeviceTextTranslator { sentence ->
                    context.ensureActive()
                    chain.fold(sentence) { acc, model -> model.translate(acc) { context.ensureActive() } }
                }.translate(encoded)
            }

        return ResultOrError(TranslationDictionary.decode(translated, dict), source, target)
    }

    /**
     * The user added [language] to "Don't translate from": delete the models that only serve it,
     * keeping English (the pivot) and the account's target. A download of one of them that is
     * running finishes, then [autoTranslate] sees the language is blocked and deletes it again.
     */
    fun onLanguageBlocked(
        language: String,
        translateTo: String,
    ) {
        val code = OpusMtCatalog.normalize(language) ?: return
        if (code == "en" || code == OpusMtCatalog.normalize(translateTo)) return
        housekeeping.launch { deleteModelsOf(code) }
    }

    private suspend fun deleteModelsOf(code: String) {
        runLock.withLock {
            val dirs = modelsRoot.listFiles() ?: return@withLock
            dirs
                .filter { it.name.startsWith("opus-mt-$code-") || it.name.endsWith("-$code") }
                .forEach { dir ->
                    translators
                        .snapshot()
                        .keys
                        .filter { it.startsWith(dir.name) }
                        .forEach { translators.remove(it) }
                    if (!dir.deleteRecursively()) Log.w(TAG, "Could not delete ${dir.name}")
                }
        }
    }

    private fun blocks(
        dontTranslateFrom: Set<String>,
        code: String,
    ): Boolean = dontTranslateFrom.any { OpusMtCatalog.normalize(it) == code }

    private fun detectLanguage(encoded: String): String? {
        val sample = PLACEHOLDER.replace(encoded, " ")
        detectedLanguages.get(sample)?.let { return it.ifEmpty { null } }
        val lang = OnDeviceLanguageIdentifier.identify(sample)
        detectedLanguages.put(sample, lang ?: "")
        return lang
    }

    private suspend fun ensureDownloaded(
        model: OpusMtCatalog.Model,
        downloads: ModelDownloads,
        liveDownloads: StateFlow<ModelDownloads>,
    ) {
        if (failedModels.isSuspended(model.dirName)) throw TranslationModelUnavailableException()
        if (store.isInstalled(model)) return
        if (downloads == ModelDownloads.NONE) throw TranslationModelUnavailableException()

        modelLocks.getOrPut(model.dirName) { Mutex() }.withLock {
            if (store.isInstalled(model)) return
            // Asked between files, between retries and on every read of the body.
            val context = currentCoroutineContext()
            try {
                store.install(model) { context.isActive && liveDownloads.value != ModelDownloads.NONE }
            } catch (e: ModelVerificationException) {
                // The store already deleted the folder.
                failedModels.markFailed(model.dirName, deleteFiles = false)
                throw e
            }
            Log.d(TAG) { "Downloaded translation model ${model.repo}" }
        }
    }

    private fun translatorFor(model: OpusMtCatalog.Model): MarianOnnxTranslator {
        val key = model.dirName + (model.targetToken ?: "")
        translators.get(key)?.let { return it }
        // Runs under [runLock], so no other translator of this model is in use while its files go.
        val created =
            failedModels.load(model.dirName) {
                MarianOnnxTranslator.open(store.dir(model), model.targetToken)
            }
        translators.put(key, created)
        return created
    }

    private val PLACEHOLDER = Regex("\\{\\d+\\}")
}
