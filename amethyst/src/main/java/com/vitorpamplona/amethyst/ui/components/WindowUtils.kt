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

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.vitorpamplona.amethyst.Amethyst

tailrec fun Context.getActivity(): ComponentActivity =
    when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.getActivity()
        else -> error("Requires a ComponentActivity to run")
    }

tailrec fun Context.getActivityOrNull(): ComponentActivity? =
    when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.getActivityOrNull()
        else -> null
    }

/**
 * Takes the link (a notification's `nostr:` URI, a deep link) off the launch intent and returns it.
 *
 * An activity keeps its launch intent for life (`onNewIntent` does not replace it), so whoever reads
 * the link must clear it, or every later read (a screen that re-enters composition after an unlock
 * or an account switch) opens the same destination again.
 */
fun Activity.consumeIntentData(): String? {
    val uri = intent?.data?.toString()?.ifBlank { null }
    intent?.data = null
    return uri
}

private const val INTENT_DATA_CONSUMED = "intentDataConsumed"
private const val INTENT_SHARE_CONSUMED = "intentShareConsumed"

private fun Intent.isShare() = action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE

/**
 * Records in the saved state whether the launch intent's link and share were already acted on;
 * see [dropReplayedLaunchIntent].
 */
fun Activity.saveLaunchIntentConsumed(outState: Bundle) {
    outState.putBoolean(INTENT_DATA_CONSUMED, intent?.data == null)
    outState.putBoolean(INTENT_SHARE_CONSUMED, intent?.isShare() != true)
}

/**
 * Drops the link and the share of a launch intent the system is replaying rather than sending: the
 * activity rebuilt after Android reclaimed it (or the process) in the background, or relaunched
 * from Recents. Either way the system hands back the original intent, though the user already went
 * to its link, or already closed the composer its share opened. One not yet acted on when the state
 * was saved (a rotation while the account loads) stays. Call in `onCreate`, before the content
 * reads the intent.
 */
fun Activity.dropReplayedLaunchIntent(savedInstanceState: Bundle?) {
    val intent = intent ?: return
    val launchedFromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
    if (launchedFromHistory || savedInstanceState?.getBoolean(INTENT_DATA_CONSUMED, false) == true) {
        intent.data = null
    }
    if (intent.isShare() && (launchedFromHistory || savedInstanceState?.getBoolean(INTENT_SHARE_CONSUMED, false) == true)) {
        // The share readers treat an intent without a share action as no share (AppNavigation).
        intent.action = null
    }
}

@Composable
fun amethystApp(): Amethyst = LocalContext.current.asAmethystApp()

fun Context.asAmethystApp(): Amethyst = this.applicationContext as Amethyst
