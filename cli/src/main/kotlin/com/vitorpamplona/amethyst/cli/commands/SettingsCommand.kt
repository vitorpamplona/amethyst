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
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.service.pow.PoWCategory
import com.vitorpamplona.amethyst.commons.service.pow.PoWPolicy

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
    private const val SYNCED = "synced"
    private const val CLIENT_TAG_LOCAL = "client-tag-local"

    private class Key(
        val name: String,
        val synced: Boolean,
        val values: List<String>,
        val read: (Context, Account) -> String,
        /** Applies [value]; false when it was already set. */
        val write: (Context, Account, String) -> Boolean,
        /** Whether [value] is one this key takes; [values] by default. */
        val accepts: (String) -> Boolean = { it in values },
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
                name = "nip17",
                synced = true,
                values = listOf(ON, OFF),
                read = { _, a -> if (ChatFeedType.NIP17 in a.settings.enabledChatFeeds.value) ON else OFF },
                // Not setChatFeedEnabled: that queues the app's debounced publish, and this verb publishes itself.
                write = { _, a, v ->
                    val now = a.settings.enabledChatFeeds.value
                    val next = if (v == ON) now + ChatFeedType.NIP17 else now - ChatFeedType.NIP17
                    (next != now).also { if (it) a.settings.enabledChatFeeds.tryEmit(next) }
                },
            ),
            Key(
                name = "pow-difficulty",
                synced = true,
                values = listOf("0..${PoWPolicy.MAX_DIFFICULTY}"),
                read = { _, a ->
                    a.settings.syncedSettings.proofOfWork.difficulty.value
                        .toString()
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.proofOfWork
                        .updateDifficulty(v.toInt())
                },
                accepts = { v -> v.toIntOrNull()?.let { it in 0..PoWPolicy.MAX_DIFFICULTY } == true },
            ),
            Key(
                name = "pow-categories",
                synced = true,
                values = listOf(PoWCategory.entries.joinToString(",") { it.id }, "none"),
                read = { _, a ->
                    PoWCategory.entries
                        .filter { it in a.settings.syncedSettings.proofOfWork.enabledCategories.value }
                        .joinToString(",") { it.id }
                        .ifEmpty { "none" }
                },
                write = { _, a, v ->
                    val wanted = if (v == "none") emptySet() else PoWCategory.fromIds(v.split(',').map { it.trim() })
                    val prefs = a.settings.syncedSettings.proofOfWork
                    (prefs.enabledCategories.value != wanted).also { if (it) prefs.enabledCategories.tryEmit(wanted) }
                },
                accepts = { v ->
                    v == "none" || v.split(',').map { it.trim() }.let { ids -> ids.isNotEmpty() && ids.all { id -> PoWCategory.entries.any { it.id == id } } }
                },
            ),
            Key(
                name = "max-hashtags",
                synced = true,
                values = listOf("0..$MAX_HASHTAGS"),
                read = { _, a ->
                    a.settings.syncedSettings.security.maxHashtagLimit.value
                        .toString()
                },
                write = { _, a, v ->
                    a.settings.syncedSettings.security
                        .updateMaxHashtagLimit(v.toInt())
                },
                accepts = { v -> v.toIntOrNull()?.let { it in 0..MAX_HASHTAGS } == true },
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
        |  settings set client-tag on|off|synced --local
        |                                this machine's own answer, over the synced one: nothing is
        |                                 published, and `synced` goes back to following it
        |  settings set KEY VALUE [--timeout SECS]
        |                                change it; a synced key reads the newest NIP-78
        |                                 settings from your outbox first and publishes them
        |  keys: client-tag on|off (synced; NIP-89 tag on what you post; `amy event`
        |                                 adds one only with --client-tag)
        |        relay-auth-policy always|never|custom (synced; NIP-42)
        |        nip17 on|off (synced; Messages › NIP-17: off, `dm send` sends nothing)
        |        pow-difficulty 0..40 (synced; NIP-13 bits mined into the categories below, 0 off)
        |        pow-categories ID,ID…|none (synced; short_notes, comments, reports, long_form,
        |                                 voice, reposts, reactions, public_chat, gift_wraps,
        |                                 other_public)
        |        max-hashtags 0..$MAX_HASHTAGS (synced; Home hides notes with more, 0 never)
        |        relay-auth-ask allow|deny (amy only: the answer to a NIP-42 question the
        |                                 custom policy leaves open, which the apps ask in a dialog)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val verb = rest.firstOrNull() ?: "list"
        val args = Args(rest.drop(1).toTypedArray())
        return when (verb) {
            "list" -> {
                args.rejectUnknown()
                Context.open(dataDir).use { ctx ->
                    val account = ctx.account()
                    val local = ctx.clientTagLocal?.let { mapOf(CLIENT_TAG_LOCAL to if (it) ON else OFF) }.orEmpty()
                    Output.emit(KEYS.associate { it.name to it.read(ctx, account) } + local)
                }
                0
            }

            "get" -> {
                val name = args.positional(0, "key")
                args.rejectUnknown()
                val key = keyFor(name) ?: return unknownKey(name)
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

    private const val MAX_HASHTAGS = 100

    private fun keyFor(name: String): Key? = KEYS.firstOrNull { it.name == name }

    private fun unknownKey(name: String) = Output.error("bad_args", "unknown key '$name' (${KEYS.joinToString { it.name }})")

    /** `settings set client-tag … --local`: in amy's own file, so it needs neither relays nor the key. */
    private fun setLocal(
        dataDir: DataDir,
        name: String,
        value: String,
    ): Int {
        if (name != "client-tag") return Output.error("bad_args", "--local is for client-tag; '$name' has no setting of this machine's own")
        if (value !in listOf(ON, OFF, SYNCED)) return Output.error("bad_args", "client-tag --local takes $ON|$OFF|$SYNCED, not '$value'")
        require(dataDir.hasAccount) { dataDir.noAccountDetail ?: "no account selected; pass --account <name> or run `amy use <name>`" }
        val settings = AmyLocalSettings(dataDir)
        val next = if (value == SYNCED) null else value == ON
        val changed = settings.clientTagLocal != next
        if (changed) settings.set(AmyLocalSettings.CLIENT_TAG_LOCAL, next?.toString())
        Output.emit(mapOf("key" to name, "value" to value, "changed" to changed, "synced" to false, "local" to true))
        return 0
    }

    private suspend fun set(
        dataDir: DataDir,
        args: Args,
    ): Int {
        val timeoutMs = args.timeoutMs(8)
        val name = args.positional(0, "key")
        val value = args.positional(1, "value").lowercase()
        val local = args.bool("local")
        args.rejectUnknown()
        if (local) return setLocal(dataDir, name, value)
        val key = keyFor(name) ?: return unknownKey(name)
        if (!key.accepts(value)) return Output.error("bad_args", "$name takes ${key.values.joinToString("|")}, not '$value'")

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
            val (fetched, newest) = AccountSync.readSyncedSettings(ctx, account, timeoutMs)
            if (!fetched.anyRelayServed) return Output.error("no_relays", "none of your outbox relays answered; the synced settings were not changed")
            if (account.settings.backupAppSpecificData == null) {
                val read = OwnLists.of(newest, fetched, ctx.dialable(outbox))
                if (read.unknown) return read.refuse("copy of your synced settings", "no_relays")
            }
            if (newest != null && !AccountSync.awaitApplied(account, newest, timeoutMs)) {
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
}
