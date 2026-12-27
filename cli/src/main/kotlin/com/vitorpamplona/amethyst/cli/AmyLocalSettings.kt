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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthDecision
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import java.io.File
import java.io.StringWriter
import java.util.Properties

/**
 * The few settings only amy has, which no [AccountSettings][com.vitorpamplona.amethyst.commons.model.AccountSettings]
 * field holds (how a relay-auth question is answered without a dialog, this machine's client-tag
 * switch), and copies of synced ones that verbs need without loading the account. A properties file in
 * the account's `app/` directory ([DataDir.appDir]); read once per run, written by `amy settings set`.
 */
class AmyLocalSettings(
    private val dataDir: DataDir,
) {
    private val file = File(dataDir.appDir, FILE_NAME)

    private val props: Properties =
        Properties().also { p -> if (file.exists()) file.inputStream().use { p.load(it) } }

    /** [ALLOW] (amy's answer before the ledger, the default) or [DENY]. */
    val relayAuthAsk: String get() = props.getProperty(RELAY_AUTH_ASK, ALLOW)

    /**
     * The account's synced client-tag setting as of the last run that loaded the account, so a
     * verb that never loads it still signs as the app would. Null until one did: the app's
     * default (on) applies.
     */
    val clientTagMirror: Boolean? get() = props.getProperty(CLIENT_TAG_MIRROR)?.toBooleanStrictOrNull()

    /** `settings set client-tag on|off --local`: this machine's own answer, over the synced setting. Null follows it. */
    val clientTagLocal: Boolean? get() = props.getProperty(CLIENT_TAG_LOCAL)?.toBooleanStrictOrNull()

    /**
     * The account's NIP-42 settings as of the last run that loaded the account, for the verbs that
     * never load it ([RelayAuthGate]). Null until one did.
     */
    val relayAuthMirror: SavedRelayAuth?
        get() {
            val policy = RelayAuthPolicy.entries.firstOrNull { it.name == props.getProperty(RELAY_AUTH_MIRROR) } ?: return null
            val decisions =
                props
                    .getProperty(RELAY_AUTH_RELAYS_MIRROR, "")
                    .split(' ')
                    .mapNotNull { entry ->
                        val decision = RelayAuthDecision.entries.firstOrNull { it.name == entry.substringBefore('=') }
                        decision?.let { entry.substringAfter('=') to it }
                    }.toMap()
            return SavedRelayAuth(policy, decisions)
        }

    fun setRelayAuthMirror(saved: SavedRelayAuth) {
        props.setProperty(RELAY_AUTH_MIRROR, saved.policy.name)
        props.setProperty(RELAY_AUTH_RELAYS_MIRROR, saved.decisions.entries.joinToString(" ") { "${it.value.name}=${it.key}" })
        save()
    }

    fun set(
        key: String,
        value: String?,
    ) {
        if (value == null) props.remove(key) else props.setProperty(key, value)
        save()
    }

    private fun save() {
        val text = StringWriter().also { props.store(it, "amy settings") }.toString()
        SecureFileIO.writeTextAtomic(file, text)
    }

    companion object {
        const val FILE_NAME = "amy.properties"
        const val RELAY_AUTH_ASK = "relay-auth-ask"
        const val ALLOW = "allow"
        const val DENY = "deny"
        const val CLIENT_TAG_MIRROR = "client-tag.synced"
        const val CLIENT_TAG_LOCAL = "client-tag.local"
        private const val RELAY_AUTH_MIRROR = "relay-auth-policy.synced"
        private const val RELAY_AUTH_RELAYS_MIRROR = "relay-auth-relays.synced"
    }
}
