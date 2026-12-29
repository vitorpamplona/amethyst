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
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The owner-only NIP-86 calls a move makes on the two servers, signed by the owner's key. */
fun interface PersonalServerRpc {
    suspend fun call(
        relay: NormalizedRelayUrl,
        method: String,
        params: JsonArray,
    ): Result<JsonElement?>

    companion object {
        val None = PersonalServerRpc { _, _, _ -> Result.failure(UnsupportedOperationException("no server calls")) }
    }
}

/**
 * Copies one of the owner's servers into another, the servers doing the work: the old one lets
 * the new one's key read it (geode's `grantread`), the new one copies it (`importfrom`) and says
 * how far it got in its `stats`. Nothing goes through the phone but these calls, so a large
 * archive moves at the machines' speed. Run it again and only what is new comes over.
 */
class PersonalServerMove(
    private val rpc: PersonalServerRpc,
    private val fetchStatus: suspend (PersonalServerAddresses) -> Result<PersonalServerStatus>,
    private val pollMs: Long = 5_000,
    /** How long the new server may go without reporting its copy before the move stops and says so. */
    private val silentLimitMs: Long = 10 * 60_000,
) {
    enum class Problem {
        /** The new server runs a geode from before moves: it has no key to sign in with. */
        NEW_SERVER_TOO_OLD,

        /** The old server can't grant reads: it needs the update first. */
        OLD_SERVER_TOO_OLD,

        /** The copy ran and a part of it failed ([ServerTransfer.error]). */
        COPY_FAILED,
    }

    class MoveException(
        val problem: Problem,
        detail: String? = null,
    ) : Exception(detail ?: problem.name)

    /**
     * Lets [to] read [from], copies [from]'s bans to [to] (so a spam DM the owner removed stays
     * out), and has [to] copy [from], following it until it ends. [progress] sees each report.
     */
    suspend fun copy(
        from: PersonalServerAddresses,
        to: PersonalServerAddresses,
        progress: (ServerTransfer) -> Unit = {},
    ): ServerTransfer {
        val status = fetchStatus(to).getOrThrow()
        val self = status.self ?: throw MoveException(Problem.NEW_SERVER_TOO_OLD)
        rpc.call(from.inbox, GRANT, JsonArray(listOf(JsonPrimitive(self)))).onFailure { throw MoveException(Problem.OLD_SERVER_TOO_OLD, it.message) }
        copyBans(from, to)
        // A copy the app was following before it stopped goes on; another one starts.
        if (status.transfer?.running != true) {
            rpc.call(to.inbox, IMPORT, JsonArray(listOf(JsonPrimitive(from.inbox.url)))).onFailure { e ->
                if (e.message?.contains("already running") != true) throw e
            }
        }
        var heardAt = TimeUtils.nowMillis()
        var lastFailure: String? = null
        while (true) {
            delay(pollMs)
            val read = fetchStatus(to)
            val transfer = read.getOrNull()?.transfer
            if (transfer == null) {
                lastFailure = read.exceptionOrNull()?.message ?: lastFailure
                // A restart or a slow answer is fine; a server silent this long won't finish the copy.
                if (TimeUtils.nowMillis() - heardAt > silentLimitMs) {
                    throw MoveException(Problem.COPY_FAILED, "${to.host} stopped reporting the copy" + (lastFailure?.let { ": $it" } ?: ""))
                }
                continue
            }
            heardAt = TimeUtils.nowMillis()
            progress(transfer)
            if (!transfer.running) {
                if (transfer.failed) throw MoveException(Problem.COPY_FAILED, transfer.error)
                return transfer
            }
        }
    }

    /** Each relay's banned keys and events, from the old server to the new one. A ban that fails is logged, not fatal. */
    private suspend fun copyBans(
        from: PersonalServerAddresses,
        to: PersonalServerAddresses,
    ) {
        listOf(from.inbox to to.inbox, from.dm to to.dm, from.private to to.private).forEach { (source, target) ->
            copyList(source, target, Nip86Method.LIST_BANNED_PUBKEYS, Nip86Method.BAN_PUBKEY, "pubkey")
            copyList(source, target, Nip86Method.LIST_BANNED_EVENTS, Nip86Method.BAN_EVENT, "id")
        }
    }

    private suspend fun copyList(
        source: NormalizedRelayUrl,
        target: NormalizedRelayUrl,
        list: String,
        add: String,
        key: String,
    ) {
        try {
            val entries = rpc.call(source, list, JsonArray(emptyList())).getOrThrow() as? JsonArray ?: return
            entries.forEach { entry ->
                val obj = entry as? JsonObject ?: return@forEach
                val value = obj[key]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val reason = obj["reason"]?.jsonPrimitive?.contentOrNull
                val params = JsonArray(listOfNotNull(JsonPrimitive(value), reason?.let(::JsonPrimitive)))
                rpc.call(target, add, params).onFailure { Log.w(TAG) { "Could not copy $add $value to ${target.url}: ${it.message}" } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not copy $list from ${source.url}", e)
        }
    }

    companion object {
        private const val TAG = "PersonalServerMove"
        const val GRANT = "grantread"
        const val IMPORT = "importfrom"
    }
}
