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
package com.vitorpamplona.amethyst.web.napplet

import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletWebContract
import com.vitorpamplona.amethyst.commons.napplet.session.NappletStorageProfile
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path

/**
 * The `localStorage` of the sites and webxdc apps, and a webxdc app's updates: a frame without an origin
 * has none, so this page keeps them, in one file per account and app under [root].
 */
class SandboxStorage(
    private val root: Path,
    private val scope: CoroutineScope,
) {
    /** What one app of one account stored. */
    inner class Jar(
        private val file: Path,
    ) {
        private val items = LinkedHashMap<String, String>()
        private var size = 0L
        private var saving: Job? = null

        // Its account left: nothing is written again.
        internal var gone = false

        init {
            try {
                if (platformFileSystem.exists(file)) {
                    val stored = Json.parseToJsonElement(platformFileSystem.read(file) { readUtf8() }).jsonObject
                    stored.forEach { (key, value) -> set(key, value.jsonPrimitive.content) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not read what an app stored", e)
            }
        }

        val content: JsonObject get() = JsonObject(items.mapValues { JsonPrimitive(it.value) })

        /** [changes] as `site.js` sends them: `"k" + key` to a value or null, and `""` for "all of it, first". */
        fun apply(changes: String) {
            val parsed = runCatching { Json.parseToJsonElement(changes).jsonObject }.getOrNull() ?: return
            if ("" in parsed) {
                items.clear()
                size = 0
            }
            parsed.forEach { (name, value) ->
                if (name.isEmpty()) return@forEach
                val key = name.drop(1)
                if (value is JsonNull) remove(key) else (value as? JsonPrimitive)?.contentOrNull?.let { set(key, it) }
            }
            if (saving?.isActive == true) return
            saving =
                scope.launch {
                    // Each save writes all of it, so an app that stores a lot is saved less often.
                    delay(SAVE_DELAY_MS + size / CHARS_PER_DELAY_MS)
                    save()
                }
        }

        fun save() {
            if (gone) return
            try {
                file.parent?.let(platformFileSystem::createDirectories)
                platformFileSystem.write(file) { writeUtf8(content.toString()) }
            } catch (e: Exception) {
                Log.w(TAG, "Could not save what an app stored", e)
            }
        }

        private fun remove(key: String) {
            items.remove(key)?.let { size -= key.length + it.length }
        }

        // The frame holds itself to a limit; one that was taken over might not.
        private fun set(
            key: String,
            value: String,
        ) {
            val grown = size + value.length - (items[key]?.length ?: -key.length)
            if (grown > MAX_CHARS) return
            items[key] = value
            size = grown
        }
    }

    // Two runs of one app (in a note and as a screen) share one. One thread: no lock.
    private val jars = HashMap<Path, Jar>()

    fun jarOf(
        account: HexKey,
        author: HexKey,
        identifier: String,
        profile: HostProfile,
    ): Jar {
        val file = accountDir(account) / (NappletWebContract.appId(author, identifier, null, profile) + ".json")
        return jars.getOrPut(file) { Jar(file) }
    }

    /** [account] was removed from this browser: what its apps stored goes too. */
    fun forget(account: HexKey) {
        val dir = accountDir(account)
        jars.keys.filter { it.parent == dir }.forEach { jars.remove(it)?.gone = true }
        if (platformFileSystem.exists(dir)) platformFileSystem.deleteRecursively(dir)
    }

    // Named by a hash, as the other apps name an account's web storage.
    private fun accountDir(account: HexKey): Path = root / (NappletStorageProfile.forPubKey(account) ?: "none")

    private companion object {
        const val TAG = "SandboxStorage"
        const val SAVE_DELAY_MS = 500L
        const val CHARS_PER_DELAY_MS = 1_500L
        const val MAX_CHARS = 6L * 1024 * 1024
    }
}
