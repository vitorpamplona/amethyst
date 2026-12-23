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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.AmyLocalSettings
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip78AppSpecific.AppSpecificState
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `amy settings [get KEY | set KEY VALUE]`: the account's settings, the same [Account] settings
 * the apps keep. Synced ones (the NIP-89 client tag, the NIP-42 policy) travel in the account's
 * NIP-78 blob, so `set` first reads the newest blob from the outbox relays, changes the one key
 * on top of it (as a toggle in the apps does), and publishes the result: a change made in the app
 * meanwhile is kept, and the app picks this one up. amy-only keys stay on this machine.
 */
object SettingsCommand {
    private const val ON = "on"
    private const val OFF = "off"

    private class Key(
        val name: String,
        val synced: Boolean,
        val values: List<String>,
        val read: (Context, Account) -> String,
        /** Applies [value]; false when it was already set. */
        val write: (Context, Account, String) -> Boolean,
    )

    private val KEYS =
        listOf(
            Key(
                name = "client-tag",
                synced = true,
                values = listOf(ON, OFF),
                read = { _, a -> if (a.settings.syncedSettings.security.addClientTag.value) ON else OFF },
                write = { _, a, v ->
                    a.settings.syncedSettings.security
                        .updateAddClientTag(v == ON)
                },
            ),
            Key(
                name = "relay-auth-policy",
                synced = true,
                values = RelayAuthPolicy.entries.map { it.name.lowercase() },
                read = { _, a ->
                    a.settings.defaultRelayAuthPolicy.value.name
                        .lowercase()
                },
                // Not changeDefaultRelayAuthPolicy: that also queues the app's debounced publish, and
                // this verb publishes the blob itself before the run ends.
                write = { _, a, v ->
                    val policy = RelayAuthPolicy.valueOf(v.uppercase())
                    (a.settings.defaultRelayAuthPolicy.value != policy).also { if (it) a.settings.defaultRelayAuthPolicy.tryEmit(policy) }
                },
            ),
            Key(
                name = AmyLocalSettings.RELAY_AUTH_ASK,
                synced = false,
                values = listOf(AmyLocalSettings.ALLOW, AmyLocalSettings.DENY),
                read = { c, _ -> AmyLocalSettings(c.dataDir).relayAuthAsk },
                write = { c, _, v ->
                    val local = AmyLocalSettings(c.dataDir)
                    (local.relayAuthAsk != v).also { if (it) local.set(AmyLocalSettings.RELAY_AUTH_ASK, v) }
                },
            ),
        )

    val USAGE: String =
        """
        |amy settings — the account's settings (the apps' AccountSettings)
        |
        |  settings                      list every key and its value
        |  settings get KEY              one key
        |  settings set KEY VALUE [--timeout SECS]
        |                                change it; a synced key reads the newest NIP-78
        |                                 settings from your outbox first and publishes them
        |  keys: client-tag on|off (synced; NIP-89 tag on what you sign)
        |        relay-auth-policy always|never|custom (synced; NIP-42)
        |        relay-auth-ask allow|deny (amy only: the answer to a NIP-42 question the
        |                                 custom policy leaves open, which the apps ask in a dialog)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val verb = rest.firstOrNull() ?: "list"
        val args = Args(rest.drop(1).toTypedArray())
        return when (verb) {
            "list" -> {
                args.rejectUnknown()
                Context.open(dataDir).use { ctx ->
                    val account = ctx.account()
                    Output.emit(KEYS.associate { it.name to it.read(ctx, account) })
                }
                0
            }

            "get" -> {
                args.rejectUnknown()
                val key = keyFor(args.positional(0, "key")) ?: return unknownKey(args.positional(0, "key"))
                Context.open(dataDir).use { ctx ->
                    Output.emit(mapOf("key" to key.name, "value" to key.read(ctx, ctx.account()), "synced" to key.synced))
                }
                0
            }

            "set" -> {
                set(dataDir, args)
            }

            else -> {
                Output.error("bad_args", "settings [list|get KEY|set KEY VALUE]")
            }
        }
    }

    private fun keyFor(name: String): Key? = KEYS.firstOrNull { it.name == name }

    private fun unknownKey(name: String) = Output.error("bad_args", "unknown key '$name' (${KEYS.joinToString { it.name }})")

    private suspend fun set(
        dataDir: DataDir,
        args: Args,
    ): Int {
        val timeoutMs = args.longFlag("timeout", 8L) * 1000
        args.rejectUnknown()
        val name = args.positional(0, "key")
        val key = keyFor(name) ?: return unknownKey(name)
        val value = args.positional(1, "value").lowercase()
        if (value !in key.values) return Output.error("bad_args", "$name takes ${key.values.joinToString("|")}, not '$value'")

        Context.open(dataDir).use { ctx ->
            if (!key.synced) {
                val changed = key.write(ctx, ctx.account(), value)
                Output.emit(mapOf("key" to key.name, "value" to value, "changed" to changed, "synced" to false))
                return 0
            }

            ctx.prepare()
            val account = ctx.account()
            if (!account.signer.isWriteable()) return Output.error("read_only", "this account cannot sign; synced settings need a key or a bunker")
            val outbox = ctx.outboxRelays()

            // The newest blob first: the account applies it as it reaches the cache.
            val filter =
                Filter(
                    authors = listOf(account.pubKey),
                    kinds = listOf(AppSpecificDataEvent.KIND),
                    tags = mapOf("d" to listOf(AppSpecificState.APP_SPECIFIC_DATA_D_TAG)),
                    limit = 1,
                )
            val fetched = ctx.drainResult(outbox.associateWith { listOf(filter) }, timeoutMs)
            if (!fetched.anyRelayServed) return Output.error("no_relays", "none of your outbox relays answered; the synced settings were not changed")
            val newest = fetched.events.mapNotNull { it.second as? AppSpecificDataEvent }.maxByOrNull { it.createdAt }
            if (newest != null && !awaitApplied(account, newest, timeoutMs)) {
                return Output.error("not_applied", "could not read your synced settings (${newest.id}); nothing was changed")
            }

            val changed = key.write(ctx, account, value)
            if (!changed) {
                Output.emit(mapOf("key" to key.name, "value" to value, "changed" to false, "synced" to true))
                return 0
            }
            val signed = account.appSpecific.saveNewAppSpecificData()
            val ack = ctx.publish(signed, outbox)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            ctx.graph.platform.saveAccountSettings(account.settings)
            Output.emit(
                mapOf(
                    "key" to key.name,
                    "value" to value,
                    "changed" to true,
                    "synced" to true,
                    "event_id" to signed.id,
                    "based_on" to newest?.id,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** Whether the account took [event] as its settings within [timeoutMs] (it decrypts on IO). */
    private suspend fun awaitApplied(
        account: Account,
        event: AppSpecificDataEvent,
        timeoutMs: Long,
    ): Boolean =
        withTimeoutOrNull(timeoutMs) {
            while (account.settings.backupAppSpecificData?.id != event.id) {
                // Older than one the account already holds: that one is the newest.
                val held = account.settings.backupAppSpecificData
                if (held != null && held.createdAt >= event.createdAt) return@withTimeoutOrNull true
                delay(POLL_MS)
            }
            true
        } ?: false

    private const val POLL_MS = 50L
}
