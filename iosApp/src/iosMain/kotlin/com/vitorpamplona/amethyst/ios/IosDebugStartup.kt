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

import com.vitorpamplona.amethyst.commons.account.startup.StartupAccountOptions
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.stringWithContentsOfFile
import platform.posix.getenv
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/**
 * Debug builds only: a test run's account and relays, the desktop's `AMETHYST_*` options
 * ([StartupAccountOptions]) from the launch environment (`SIMCTL_CHILD_AMETHYST_LOCAL_RELAYS=…
 * xcrun simctl launch …`) or the launch arguments (`xcrun simctl launch <udid> <bundle>
 * -amethyst.localRelays ws://127.0.0.1:7777 -amethyst.localOnly 1`, which iOS puts in the
 * arguments domain of [NSUserDefaults]).
 *
 * The local relays, the reachable relays (`-amethyst.reachableRelays`: reached on a local-only run,
 * never added to an account) and the local-only flag are kept in the user defaults, so a later launch without
 * them (the simulator's icon) stays on the same relays; launch with `-amethyst.localOnly 0` and
 * `-amethyst.localRelays ''` (`-amethyst.reachableRelays ''`) to clear them. An nsec never goes on a command line: name a file with
 * `AMETHYST_LOGIN_FILE` (or `-amethyst.loginFile`); the simulator reads the Mac's files.
 */
internal object IosDebugStartup {
    private const val TAG = "IosDebugStartup"
    private const val SAVED_LOCAL_RELAYS = "debugStartup.localRelays"
    private const val SAVED_REACHABLE_RELAYS = "debugStartup.reachableRelays"
    private const val SAVED_LOCAL_ONLY = "debugStartup.localOnly"

    @OptIn(ExperimentalNativeApi::class)
    val isAvailable: Boolean get() = Platform.isDebugBinary

    /** This launch's options, merged over the saved relays and flag; empty in a release build. */
    fun read(): StartupAccountOptions {
        if (!isAvailable) return StartupAccountOptions()
        val defaults = NSUserDefaults.standardUserDefaults
        val launch =
            StartupAccountOptions.read(
                setting = ::setting,
                readFile = ::readFile,
            )
        val relaysSet = setting(StartupAccountOptions.LOCAL_RELAYS_ENV, StartupAccountOptions.LOCAL_RELAYS_KEY, keepBlank = true) != null
        val reachableSet =
            setting(StartupAccountOptions.REACHABLE_RELAYS_ENV, StartupAccountOptions.REACHABLE_RELAYS_KEY, keepBlank = true) != null
        val localOnlySet = setting(StartupAccountOptions.LOCAL_ONLY_ENV, StartupAccountOptions.LOCAL_ONLY_KEY, keepBlank = true) != null
        val options =
            launch.copy(
                localRelays = if (relaysSet) launch.localRelays else StartupAccountOptions.splitList(defaults.stringForKey(SAVED_LOCAL_RELAYS)),
                reachableRelays =
                    if (reachableSet) launch.reachableRelays else StartupAccountOptions.splitList(defaults.stringForKey(SAVED_REACHABLE_RELAYS)),
                localOnly = if (localOnlySet) launch.localOnly else defaults.boolForKey(SAVED_LOCAL_ONLY),
            )
        if (relaysSet) defaults.setObject(options.localRelays.joinToString(","), SAVED_LOCAL_RELAYS)
        if (reachableSet) defaults.setObject(options.reachableRelays.joinToString(","), SAVED_REACHABLE_RELAYS)
        if (localOnlySet) defaults.setBool(options.localOnly, SAVED_LOCAL_ONLY)
        if (!options.isEmpty) Log.i(TAG) { "Debug startup: $options" }
        return options
    }

    /** The environment first, then the launch arguments (the arguments domain of the user defaults). */
    @OptIn(ExperimentalForeignApi::class)
    private fun setting(
        env: String,
        key: String,
        keepBlank: Boolean,
    ): String? {
        val value = getenv(env)?.toKString() ?: NSUserDefaults.standardUserDefaults.stringForKey(key)
        return if (keepBlank) value else value?.trim()?.ifEmpty { null }
    }

    private fun setting(
        env: String,
        key: String,
    ): String? = setting(env, key, keepBlank = false)

    @OptIn(ExperimentalForeignApi::class)
    private fun readFile(path: String): String? = NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
}
