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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrintHost
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * What iOS does around a print the reader started: it asks for background time while the print
 * runs, so switching away for a moment doesn't stop a print that may already be paid for. iOS
 * grants only a short while; past it the app is suspended and the print fails as unreachable,
 * which the screen says on return. Scheduled prints don't run here at all (no install info), as
 * nothing wakes a suspended app for minutes of writing.
 */
internal object IosFrontPagePrintHost : FrontPagePrintHost {
    private const val TAG = "IosFrontPagePrintHost"

    /** Each running print's background task; touched on the main thread only. */
    private val tasks = mutableMapOf<HexKey, UIBackgroundTaskIdentifier>()

    override fun printStarted(account: HexKey) =
        onMain {
            if (tasks.containsKey(account)) return@onMain
            val app = UIApplication.sharedApplication
            val task =
                app.beginBackgroundTaskWithName("amethyst.front-page") {
                    // Time is up: iOS suspends the app whether or not the print finished.
                    Log.w(TAG) { "Background time ran out while printing for ${account.take(8)}" }
                    end(account)
                }
            if (task != UIBackgroundTaskInvalid) tasks[account] = task
        }

    override fun printEnded(account: HexKey) = onMain { end(account) }

    private fun end(account: HexKey) {
        tasks.remove(account)?.let { UIApplication.sharedApplication.endBackgroundTask(it) }
    }

    private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)
}
