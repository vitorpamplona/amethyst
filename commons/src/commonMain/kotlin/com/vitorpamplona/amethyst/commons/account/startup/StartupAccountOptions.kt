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
package com.vitorpamplona.amethyst.commons.account.startup

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.utils.Log

/**
 * How a test run starts the app: logged in with a key, or with a new account, on relays it set up
 * itself, optionally reaching nothing else. Every front end reads the same settings from where its
 * platform passes them at launch (the desktop's environment, Android's intent extras, iOS's launch
 * environment and arguments), in debug builds only, and hands them to [StartupAccountRunner] and
 * [LocalOnlyNetwork]. `tools/desktop-run/README.md` ("Accounts", "Android and iOS") documents them.
 */
data class StartupAccountOptions(
    /** A key to log in with instead of the saved account: an nsec, npub, nprofile, hex or `name@domain`. */
    val loginKey: String? = null,
    /** A display name to sign up a new account with, as the Sign Up button does. */
    val signUpName: String? = null,
    /** Relays added to the startup account's local relays, which count as its outbox, inbox and Global. */
    val localRelays: List<String> = emptyList(),
    /**
     * Relays a local-only run may also reach, besides [localRelays] (an account's outbox relay, a
     * NIP-29 group relay). Not added to any account: nothing is copied to them, unlike local relays.
     */
    val reachableRelays: List<String> = emptyList(),
    /** Relays a sign-up names in every list it starts with, in place of the defaults. */
    val signUpRelays: List<String> = emptyList(),
    /**
     * Reach nothing but [localRelays], [reachableRelays] (and loopback): no other relay is dialed, no other host gets an
     * HTTP request, and the internal Tor engine stays off (it dials the Tor network by itself).
     */
    val localOnly: Boolean = false,
    /**
     * The relay the front page reads its desks from, in place of Brainstorm's search relay: a test
     * run's own relay, so a print needs nothing public. A local-only run may reach it.
     */
    val pressRelay: String? = null,
) {
    val isEmpty: Boolean get() = this == StartupAccountOptions()

    val normalizedLocalRelays: List<NormalizedRelayUrl> by lazy { normalize(localRelays, "local") }

    val normalizedReachableRelays: List<NormalizedRelayUrl> by lazy { normalize(reachableRelays, "reachable") }

    /** What a local-only run may reach: [normalizedLocalRelays], then [normalizedReachableRelays]. */
    val localOnlyRelays: List<NormalizedRelayUrl> by lazy { (normalizedLocalRelays + normalizedReachableRelays + listOfNotNull(normalizedPressRelay)).distinct() }

    val normalizedPressRelay: NormalizedRelayUrl? by lazy { pressRelay?.let { normalize(listOf(it), "press").firstOrNull() } }

    /**
     * What a sign-up gives the new account: [signUpRelays], or on a local-only run [localRelays], so
     * a test account never names a public relay. Null keeps Amethyst's defaults.
     */
    val effectiveSignUpRelays: Set<NormalizedRelayUrl>? by lazy {
        val relays = normalize(signUpRelays.ifEmpty { if (localOnly) localRelays else emptyList() }, "sign-up").toSet()
        relays.ifEmpty { null }
    }

    /** Without the key: what can be written to a log or a config file. */
    override fun toString(): String =
        "StartupAccountOptions(login=${if (loginKey != null) "<key>" else "none"}, signUp=$signUpName, " +
            "localRelays=$localRelays, reachableRelays=$reachableRelays, signUpRelays=$signUpRelays, localOnly=$localOnly, pressRelay=$pressRelay)"

    companion object {
        private const val TAG = "StartupAccountOptions"

        // Each setting's environment name and its property / extra / argument name.
        const val LOGIN_ENV = "AMETHYST_LOGIN"
        const val LOGIN_KEY = "amethyst.login"
        const val LOGIN_FILE_ENV = "AMETHYST_LOGIN_FILE"
        const val LOGIN_FILE_KEY = "amethyst.loginFile"
        const val SIGNUP_ENV = "AMETHYST_SIGNUP"
        const val SIGNUP_KEY = "amethyst.signup"
        const val LOCAL_RELAYS_ENV = "AMETHYST_LOCAL_RELAYS"
        const val LOCAL_RELAYS_KEY = "amethyst.localRelays"
        const val REACHABLE_RELAYS_ENV = "AMETHYST_REACHABLE_RELAYS"
        const val REACHABLE_RELAYS_KEY = "amethyst.reachableRelays"
        const val SIGNUP_RELAYS_ENV = "AMETHYST_SIGNUP_RELAYS"
        const val SIGNUP_RELAYS_KEY = "amethyst.signupRelays"
        const val LOCAL_ONLY_ENV = "AMETHYST_LOCAL_ONLY"
        const val LOCAL_ONLY_KEY = "amethyst.localOnly"
        const val PRESS_RELAY_ENV = "AMETHYST_PRESS_RELAY"
        const val PRESS_RELAY_KEY = "amethyst.pressRelay"

        /**
         * Reads the options through [setting], which answers a setting by its environment name and
         * its property name (null when unset), and [readFile], which returns a file's text (null when
         * it can't). A login file wins over a login key, and a login over a sign-up.
         */
        fun read(
            setting: (envName: String, keyName: String) -> String?,
            readFile: (path: String) -> String?,
        ): StartupAccountOptions {
            val loginFile = setting(LOGIN_FILE_ENV, LOGIN_FILE_KEY)?.trim()?.ifEmpty { null }
            val keyFromFile =
                loginFile?.let { path ->
                    val text = readFile(path)?.filterNot { it.isWhitespace() }?.ifEmpty { null }
                    if (text == null) Log.w(TAG) { "Could not read a key from the startup login file $path" }
                    text
                }
            val loginKey = keyFromFile ?: setting(LOGIN_ENV, LOGIN_KEY)?.trim()?.ifEmpty { null }
            val signUpName = setting(SIGNUP_ENV, SIGNUP_KEY)?.trim()?.ifEmpty { null }
            if (loginKey != null && signUpName != null) {
                Log.w(TAG) { "Both a startup login and a sign-up are set: logging in, not signing up" }
            }
            return StartupAccountOptions(
                loginKey = loginKey,
                signUpName = if (loginKey != null) null else signUpName,
                localRelays = splitList(setting(LOCAL_RELAYS_ENV, LOCAL_RELAYS_KEY)),
                reachableRelays = splitList(setting(REACHABLE_RELAYS_ENV, REACHABLE_RELAYS_KEY)),
                signUpRelays = splitList(setting(SIGNUP_RELAYS_ENV, SIGNUP_RELAYS_KEY)),
                localOnly = parseFlag(setting(LOCAL_ONLY_ENV, LOCAL_ONLY_KEY)),
                pressRelay = setting(PRESS_RELAY_ENV, PRESS_RELAY_KEY)?.trim()?.ifEmpty { null },
            )
        }

        /** A comma-separated list, blanks dropped. */
        fun splitList(value: String?): List<String> =
            value
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()

        /** `1`, `true`, `yes` or `on`, in any case. */
        fun parseFlag(value: String?): Boolean = value?.trim()?.lowercase() in setOf("1", "true", "yes", "on")

        private fun normalize(
            urls: List<String>,
            what: String,
        ): List<NormalizedRelayUrl> {
            val relays = urls.mapNotNull { it.normalizeRelayUrlOrNull() }.distinct()
            if (relays.size != urls.distinct().size) {
                Log.w(TAG) { "Ignoring unparsable $what relays in ${urls.joinToString()}" }
            }
            return relays
        }
    }
}
