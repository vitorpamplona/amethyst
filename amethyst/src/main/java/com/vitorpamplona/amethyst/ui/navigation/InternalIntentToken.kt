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
package com.vitorpamplona.amethyst.ui.navigation

import android.content.Context
import android.content.Intent
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.utils.Log
import java.io.File

/**
 * Marks the intents Amethyst builds for itself (notification taps, conversation shortcuts,
 * reminders), so [MainActivity][com.vitorpamplona.amethyst.ui.MainActivity], which is exported,
 * can tell them from a link another app or a web page sent. Only a marked intent may switch the
 * active account through `?account=` ([com.vitorpamplona.amethyst.commons.model.navigation.uri.DeepLinkAccountSwitch]).
 *
 * The mark is a random secret kept in the app's private no-backup storage. It must outlive the
 * process (a notification posted yesterday still carries it), and no other app can read it: the
 * extras of our PendingIntents and shortcuts are not visible to them.
 */
object InternalIntentToken {
    private const val EXTRA = "com.vitorpamplona.amethyst.extra.INTERNAL_INTENT_TOKEN"
    private const val FILE_NAME = "internal_intent_token"
    private const val TAG = "InternalIntentToken"

    @Volatile private var cached: String? = null

    private fun token(context: Context): String =
        cached ?: synchronized(this) {
            cached ?: load(context.applicationContext).also { cached = it }
        }

    private fun load(context: Context): String {
        val file = File(context.noBackupFilesDir, FILE_NAME)
        runCatching { file.readText().trim() }
            .getOrNull()
            ?.takeIf { it.length >= 32 }
            ?.let { return it }
        val fresh = RandomInstance.randomChars(48)
        runCatching { file.writeText(fresh) }.onFailure { Log.w(TAG, "could not persist the internal intent token", it) }
        return fresh
    }

    /** Adds the mark to [intent], an intent this app builds for itself. */
    fun mark(
        intent: Intent,
        context: Context,
    ): Intent = intent.putExtra(EXTRA, token(context))

    /** Whether [intent] carries this app's mark. */
    fun isInternal(
        intent: Intent?,
        context: Context,
    ): Boolean {
        // A malformed parcel from another app throws on read: that is not our mark either.
        val presented = runCatching { intent?.getStringExtra(EXTRA) }.getOrNull() ?: return false
        return presented == token(context)
    }
}
