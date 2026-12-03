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
import com.vitorpamplona.amethyst.commons.state.ModelDownloads
import com.vitorpamplona.amethyst.service.lang.opusmt.MarianOnnxTranslator
import com.vitorpamplona.amethyst.service.lang.opusmt.OpusMtCatalog
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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
    private const val DOWNLOAD_ATTEMPTS = 5
    private const val COMPLETE_MARKER = ".complete"

    private val modelsRoot: File by lazy { File(Amethyst.instance.appContext.noBackupFilesDir, "opus-mt") }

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

    private val detectedLanguages = LruCache<String, String>(500)
    private val modelLocks = ConcurrentHashMap<String, Mutex>()
    private val runLock = Mutex()

    // Closing an ONNX session while OrtSession.run is using it in another thread is a native
    // use-after-free (SIGSEGV), so every close happens under [runLock], off the caller's thread.
    private val housekeeping = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun clear() {
        detectedLanguages.evictAll()
        TranslationsCache.clear()
        housekeeping.launch { runLock.withLock { translators.evictAll() } }
    }

    /**
     * Translates [text] into [translateTo] when its detected language has a model route and isn't
     * in [dontTranslateFrom]. Returns null when no translation applies (same language, unknown,
     * blocked, too short). Throws [TranslationModelUnavailableException] when a model is needed
     * but [downloads] doesn't allow fetching it now. Blocking: call it on Dispatchers.IO.
     */
    suspend fun autoTranslate(
        text: String,
        dontTranslateFrom: Set<String>,
        translateTo: String,
        downloads: ModelDownloads,
    ): ResultOrError? {
        if (!TranslationDictionary.isWorthTranslating(text)) return null

        val dict = TranslationDictionary.build(text)
        val encoded = TranslationDictionary.encode(text, dict)

        val source = detectLanguage(encoded) ?: return null
        val target = OpusMtCatalog.normalize(translateTo) ?: return null
        if (source == target || blocks(dontTranslateFrom, source)) return null

        val route = OpusMtCatalog.route(source, target) ?: return null
        route.forEach { ensureDownloaded(it, downloads) }

        val translated =
            runLock.withLock {
                val chain = route.map { translatorFor(it) }
                OnDeviceTextTranslator { sentence ->
                    chain.fold(sentence) { acc, model -> model.translate(acc) }
                }.translate(encoded)
            }

        return ResultOrError(TranslationDictionary.decode(translated, dict), source, target)
    }

    /**
     * The user added [language] to "Don't translate from": delete the models that only serve it,
     * keeping English (the pivot) and the account's target.
     */
    fun onLanguageBlocked(
        language: String,
        translateTo: String,
    ) {
        val code = OpusMtCatalog.normalize(language) ?: return
        if (code == "en" || code == OpusMtCatalog.normalize(translateTo)) return
        housekeeping.launch {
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

    private fun modelDir(model: OpusMtCatalog.Model) = File(modelsRoot, model.dirName)

    private fun isOnDevice(model: OpusMtCatalog.Model) = File(modelDir(model), COMPLETE_MARKER).exists()

    private suspend fun ensureDownloaded(
        model: OpusMtCatalog.Model,
        downloads: ModelDownloads,
    ) {
        if (isOnDevice(model)) return
        if (downloads == ModelDownloads.NONE) throw TranslationModelUnavailableException()

        modelLocks.getOrPut(model.dirName) { Mutex() }.withLock {
            if (isOnDevice(model)) return
            val dir = modelDir(model)
            dir.mkdirs()
            for ((local, remote) in OpusMtCatalog.FILES) {
                val dest = File(dir, local)
                if (dest.exists()) continue
                download(model.url(remote), dest)
            }
            File(dir, COMPLETE_MARKER).writeText(model.repo)
            Log.d(TAG) { "Downloaded translation model ${model.repo}" }
        }
    }

    /**
     * Downloads [url] to [dest] through a `.part` file. Model files are 50+ MB and mobile links
     * drop streams, so a failed attempt resumes from the bytes already on disk (HTTP Range)
     * instead of starting over, up to [DOWNLOAD_ATTEMPTS] times.
     */
    private fun download(
        url: String,
        dest: File,
    ) {
        val client = Amethyst.instance.roleBasedHttpClientBuilder.okHttpClientForPreview(url)
        val partial = File(dest.parentFile, dest.name + ".part")
        var lastError: Exception? = null

        repeat(DOWNLOAD_ATTEMPTS) {
            try {
                val have = if (partial.exists()) partial.length() else 0L
                val request = Request.Builder().url(url)
                if (have > 0) request.header("Range", "bytes=$have-")

                client.newCall(request.build()).execute().use { response ->
                    when {
                        response.code == 416 -> {
                            // Nothing left to fetch past what we have (or a stale .part): restart clean.
                            partial.delete()
                            throw IOException("Range not satisfiable for $url")
                        }

                        !response.isSuccessful -> {
                            throw TranslationModelUnavailableException()
                        }

                        else -> {
                            val append = response.code == 206 && have > 0
                            FileOutputStream(partial, append).use { output ->
                                response.body.byteStream().use { input -> input.copyTo(output) }
                            }
                        }
                    }
                }

                if (!partial.renameTo(dest)) {
                    partial.delete()
                    throw TranslationModelUnavailableException()
                }
                return
            } catch (e: TranslationModelUnavailableException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "Model download interrupted (${partial.length()} bytes kept): ${e.message}")
            }
        }
        throw lastError ?: TranslationModelUnavailableException()
    }

    private fun translatorFor(model: OpusMtCatalog.Model): MarianOnnxTranslator {
        val key = model.dirName + (model.targetToken ?: "")
        translators.get(key)?.let { return it }
        val created = MarianOnnxTranslator(modelDir(model), model.targetToken)
        translators.put(key, created)
        return created
    }

    private val PLACEHOLDER = Regex("\\{\\d+\\}")
}
