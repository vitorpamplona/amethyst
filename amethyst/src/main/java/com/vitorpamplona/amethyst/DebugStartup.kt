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
package com.vitorpamplona.amethyst

import android.content.Intent
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.account.startup.StartupAccountOptions
import com.vitorpamplona.amethyst.commons.account.startup.StartupAccountRunner
import com.vitorpamplona.amethyst.commons.frontpage.PressRelayOverride
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.preferences.TorSettingsStore
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.Properties

/**
 * Debug builds only: a test run's account and relays, the desktop's `AMETHYST_*` options
 * ([StartupAccountOptions]) passed as launch-intent extras of the same names:
 *
 * ```
 * adb shell am start -n <package>/com.vitorpamplona.amethyst.ui.MainActivity \
 *   --es amethyst.localRelays ws://127.0.0.1:7777 --ez amethyst.localOnly true --es amethyst.signup "Lab"
 * ```
 *
 * The local relays, the reachable relays (`amethyst.reachableRelays`: reached on a local-only run,
 * never added to an account) and the local-only flag are kept in [CONFIG_FILE], so every later process start
 * (a launcher tap, a push wake-up) applies them in [AppModules] before anything connects; pass
 * `--es amethyst.localRelays ""` / `--es amethyst.reachableRelays ""` / `--ez amethyst.localOnly false` to clear them. A login or sign-up
 * runs once, for the intent that carries it, and its account is saved like any login. An nsec never
 * goes in an extra (the `am` command line shows in `ps`): write it to a file in the app's own folder
 * (`run-as <package> sh -c 'cat > files/startup.nsec'`) and pass `--es amethyst.loginFile startup.nsec`;
 * the file is deleted once read. A startup sign-up leaves its nsec in `files/signup.nsec` for the
 * harness to copy out. `tools/desktop-run/README.md` ("Android and iOS") has the details.
 */
class DebugStartup(
    private val filesDir: File,
) {
    private val configFile = File(filesDir, CONFIG_FILE)

    /** The one collector that adds the local relays to each account; replaced on every apply. */
    private var localRelaysJob: Job? = null
    private val localRelaysLock = Any()

    /**
     * Runs [runner]'s [StartupAccountRunner.keepLocalRelaysAdded] in place of the last one: each
     * launch intent (and the process start) applies its own relays, and the collectors never end.
     */
    fun keepLocalRelaysAdded(runner: StartupAccountRunner) {
        synchronized(localRelaysLock) {
            localRelaysJob?.cancel()
            localRelaysJob = runner.keepLocalRelaysAdded()
        }
    }

    /** What the last launch with extras left: its local and reachable relays and local-only flag. */
    fun saved(): StartupAccountOptions {
        if (!configFile.exists()) return StartupAccountOptions()
        val props = Properties()
        try {
            configFile.inputStream().use { props.load(it) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read $configFile", e)
            return StartupAccountOptions()
        }
        return StartupAccountOptions(
            localRelays = StartupAccountOptions.splitList(props.getProperty(StartupAccountOptions.LOCAL_RELAYS_KEY)),
            reachableRelays = StartupAccountOptions.splitList(props.getProperty(StartupAccountOptions.REACHABLE_RELAYS_KEY)),
            localOnly = StartupAccountOptions.parseFlag(props.getProperty(StartupAccountOptions.LOCAL_ONLY_KEY)),
        )
    }

    /** At process start: the saved local-only gate, before any relay or HTTP client exists. */
    fun applySaved(): StartupAccountOptions {
        val saved = saved()
        if (saved.localOnly) LocalOnlyNetwork.restrictTo(saved.localOnlyRelays)
        if (!saved.isEmpty) Log.i(TAG) { "Debug startup from $CONFIG_FILE: $saved" }
        return saved
    }

    /**
     * Applies [intent]'s extras, if it carries any: keeps the local and reachable relays and local-only flag for
     * later starts, turns the gate and Tor to match now, then logs in or signs up, on [scope].
     * Returns whether the intent carried options.
     */
    fun applyLaunchIntent(
        intent: Intent,
        sessionManager: AccountSessionManager,
        torPrefs: TorSettingsStore,
        client: INostrClient,
        scope: CoroutineScope,
    ): Boolean {
        val extras = intent.extras ?: return false
        val keys = OPTION_KEYS.filter { extras.containsKey(it) }
        if (keys.isEmpty()) return false

        @Suppress("DEPRECATION") // Bundle.get: a value may come as --es, --ez or --ei.
        val values = keys.associateWith { extras.get(it)?.toString() }
        // Read once: a recreated activity gets the same intent back.
        keys.forEach { intent.removeExtra(it) }

        // The files (the key file, the saved options) off the main thread.
        scope.launch { apply(values, sessionManager, torPrefs, client, scope) }
        return true
    }

    private suspend fun apply(
        values: Map<String, String?>,
        sessionManager: AccountSessionManager,
        torPrefs: TorSettingsStore,
        client: INostrClient,
        scope: CoroutineScope,
    ) {
        val fromIntent =
            StartupAccountOptions.read(
                setting = { _, key -> values[key] },
                readFile = ::readLoginFile,
            )
        val saved = saved()
        val options =
            fromIntent.copy(
                localRelays = if (StartupAccountOptions.LOCAL_RELAYS_KEY in values) fromIntent.localRelays else saved.localRelays,
                reachableRelays = if (StartupAccountOptions.REACHABLE_RELAYS_KEY in values) fromIntent.reachableRelays else saved.reachableRelays,
                localOnly = if (StartupAccountOptions.LOCAL_ONLY_KEY in values) fromIntent.localOnly else saved.localOnly,
            )
        save(options)
        Log.i(TAG) { "Debug startup from the launch intent: $options" }
        // This launch only, as the login: the front page reads the test run's relay.
        options.normalizedPressRelay?.let { PressRelayOverride.relay = it }

        if (options.localOnly) {
            LocalOnlyNetwork.restrictTo(options.localOnlyRelays)
            // Off for this process only: Arti dials the Tor network by itself.
            torPrefs.forceTorOffInMemory()
            // The gate only stops new dials. The saved account may have logged in before this
            // intent arrived, so its public relays are already connected: tear every socket down,
            // and the redial goes through canDial, which now refuses all but the local ones.
            client.reconnect(onlyIfChanged = false)
        } else if (LocalOnlyNetwork.isOn) {
            LocalOnlyNetwork.lift()
            torPrefs.restoreTorType()
            // The relays the gate refused wait out a backoff it earned them: dial them now.
            client.reconnect(onlyIfChanged = true, ignoreRetryDelays = true)
        }

        val runner =
            StartupAccountRunner(
                options = options,
                sessionManager = sessionManager,
                scope = scope,
                transientAccount = false,
                openSavedAccount = { sessionManager.loginWithDefaultAccountIfLoggedOff() },
                onSignedUp = ::saveSignUpKey,
            )
        keepLocalRelaysAdded(runner)
        if (options.loginKey != null || options.signUpName != null) {
            // After the process's own saved-account check (AppModules), which would otherwise
            // land on the login screen over the new session.
            sessionManager.accountContent.first { it !is AccountState.Loading }
            runner.startSession()
        }
    }

    private fun save(options: StartupAccountOptions) {
        val props = Properties()
        props.setProperty(StartupAccountOptions.LOCAL_RELAYS_KEY, options.localRelays.joinToString(","))
        props.setProperty(StartupAccountOptions.REACHABLE_RELAYS_KEY, options.reachableRelays.joinToString(","))
        props.setProperty(StartupAccountOptions.LOCAL_ONLY_KEY, options.localOnly.toString())
        try {
            configFile.outputStream().use { props.store(it, "Debug startup options (DebugStartup.kt)") }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save $configFile", e)
        }
    }

    /**
     * Leaves a startup sign-up's nsec in [SIGNUP_KEY_FILE], in the app's private folder, as the
     * desktop does: a test harness copies it out (`run-as <package> cat files/signup.nsec`) to log
     * the same account in again on a fresh device (`amethyst.loginFile`).
     */
    private fun saveSignUpKey(account: AccountSettings) {
        val nsec = account.keyPair.privKey?.toNsec() ?: return
        val file = File(filesDir, SIGNUP_KEY_FILE)
        try {
            file.writeText(nsec + "\n")
            Log.i(TAG) { "The signed-up account's nsec is in $file" }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save the signed-up account's key to $file", e)
        }
    }

    /** A key file named by the intent, relative to the app's files folder; deleted once read. */
    private fun readLoginFile(path: String): String? {
        val file = File(path).let { if (it.isAbsolute) it else File(filesDir, path) }
        val text =
            try {
                file.readText()
            } catch (e: IOException) {
                Log.w(TAG, "Could not read the login file $file", e)
                return null
            }
        if (!file.delete() && file.exists()) Log.w(TAG) { "Could not delete the login file $file" }
        return text
    }

    companion object {
        private const val TAG = "DebugStartup"
        const val CONFIG_FILE = "debug-startup.properties"

        /** Where a startup sign-up leaves its nsec, in the app's files folder. */
        const val SIGNUP_KEY_FILE = "signup.nsec"

        private val OPTION_KEYS =
            listOf(
                StartupAccountOptions.LOGIN_KEY,
                StartupAccountOptions.PRESS_RELAY_KEY,
                StartupAccountOptions.LOGIN_FILE_KEY,
                StartupAccountOptions.SIGNUP_KEY,
                StartupAccountOptions.LOCAL_RELAYS_KEY,
                StartupAccountOptions.REACHABLE_RELAYS_KEY,
                StartupAccountOptions.SIGNUP_RELAYS_KEY,
                StartupAccountOptions.LOCAL_ONLY_KEY,
            )
    }
}
