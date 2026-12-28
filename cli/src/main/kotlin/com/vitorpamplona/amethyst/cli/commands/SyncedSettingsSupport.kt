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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.Account

/** Changing the account settings its devices share (the NIP-78 blob the apps read and write). */
object SyncedSettingsSupport {
    /**
     * Applies [change] on top of the newest settings on the account's relays, publishes the result
     * and saves it, then emits [fields] with `changed` (false when [change] had nothing to do and
     * nothing was sent). Refuses when no relay could say what the current settings are: writing over
     * an old copy would undo what another device set.
     */
    suspend fun edit(
        ctx: Context,
        timeoutMs: Long,
        fields: Map<String, Any?>,
        change: suspend (Account) -> Boolean,
    ): Int {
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

        if (!change(account)) {
            Output.emit(fields + mapOf("changed" to false, "synced" to true))
            return 0
        }
        val signed = account.appSpecific.saveNewAppSpecificData()
        val ack = ctx.publish(signed, outbox)
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        ctx.graph.platform.saveAccountSettings(account.settings)
        Output.emit(
            fields +
                mapOf(
                    "changed" to true,
                    "synced" to true,
                    "event_id" to signed.id,
                    "based_on" to newest?.id,
                ) + RawEventSupport.ackFields(ack),
        )
        return 0
    }
}
