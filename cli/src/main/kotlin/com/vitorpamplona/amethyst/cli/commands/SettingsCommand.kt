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

    val USAGE: String =
        """
        |amy settings — the account's settings (the apps' AccountSettings)
        |
        |  settings                      list every key and its value
        |  settings get KEY              one key
        |  settings set KEY VALUE [--timeout SECS]
        |                                change it; a synced key reads the newest NIP-78
        |                                 settings from your outbox first and publishes them
        |  settings set client-tag on|off|synced --local
        |                                this machine's own answer, over the synced one: nothing is
        |                                 published, and `synced` goes back to following it
        |  keys: client-tag on|off (synced; NIP-89 tag on what you post; `amy event`
        |                                 adds one only with --client-tag)
        |        relay-auth-policy always|never|custom (synced; NIP-42)
        |        nip17 on|off (synced; Messages › NIP-17: off, `dm send` sends nothing)
        |        pow-difficulty 0..40 (synced; NIP-13 bits mined into the categories below, 0 off)
        |        pow-categories ID,ID…|none (synced; short_notes, comments, reports, long_form,
        |                                 voice, reposts, reactions, public_chat, gift_wraps,
        |                                 other_public)
        |        max-hashtags 0..${SettingKeys.MAX_HASHTAGS} (synced; Home hides notes with more, 0 never)
        |        sensitive-content show|hide|warn · warn-reports on|off · report-threshold 1..100
        |        filter-spam on|off · hide-fast-replies 0..60 (seconds) · min-trust-score 0..100
        |        hide-community-violations on|off
        |        relay-auth-trust-my-relays, -read-follows, -message-follows, -message-strangers
        |                                 on|off (what relay-auth-policy custom logs in for)
        |        zap-type public|private|anonymous|nonzap · zap-amounts SATS,SATS…
        |        reactions A,B,… · signature TEXT ("" for none)
        |        translate-to CODE · dont-translate CODE,CODE…|none
        |        upload-server URL · upload-strip-location, upload-mirror, upload-optimize on|off
        |        chat-feeds CODE,…|all|none (nip17, nip04, nip28, nip29, marmot, concord, cordn,
        |                                 geohash, ephemeral) · home-tabs CODE,…|all|none
        |        relay-group-view, concord-view inline|grouped · calls, captions on|off
        |                                 (all synced)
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
                    Output.emit(SettingKeys.ALL.associate { it.name to it.read(ctx, account) } + local)
                }
                0
            }

            "get" -> {
                val name = args.positional(0, "key")
                args.rejectUnknown()
                val key = SettingKeys.named(name) ?: return unknownKey(name)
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

    private fun unknownKey(name: String) = Output.error("bad_args", "unknown key '$name' (${SettingKeys.ALL.joinToString { it.name }})")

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
        val typed = args.positional(1, "value")
        val local = args.bool("local")
        args.rejectUnknown()
        if (local) return setLocal(dataDir, name, typed.trim().lowercase())
        val key = SettingKeys.named(name) ?: return unknownKey(name)
        val value = if (key.lowercase) typed.trim().lowercase() else typed
        if (!key.accepts(value)) return Output.error("bad_args", "$name takes ${key.values.joinToString("|")}, not '$value'")

        Context.open(dataDir).use { ctx ->
            if (!key.synced) {
                val changed = key.write(ctx, ctx.account(), value)
                Output.emit(mapOf("key" to key.name, "value" to value, "changed" to changed, "synced" to false))
                return 0
            }

            ctx.prepare()
            return SyncedSettingsSupport.edit(ctx, timeoutMs, mapOf("key" to key.name, "value" to value)) { account -> key.write(ctx, account, value) }
        }
    }
}
