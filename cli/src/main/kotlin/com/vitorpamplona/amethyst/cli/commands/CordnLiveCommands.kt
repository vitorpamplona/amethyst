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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.cordn.appLiveSignals.CordnLiveLeases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * `cordn live` — cordn's live signals (draft `live-signals.md`: who is online, who is typing)
 * through the same [CordnLiveLeases] the app's chat screen takes, while a stream with live frames
 * is open, so what the other members say back is heard in the same run.
 *
 * A process can't stay in a chat, so it holds its leases for `--hold` ms and then gives them
 * back, which says `offline` and `stop` the way leaving the app does. Where the coordinator has
 * no live signals nothing is posted and nothing is heard, and that is not an error
 * (`live_signals: false`), as in the app.
 */
internal object CordnLiveCommands {
    private const val DEFAULT_HOLD_MS = 15_000L

    /** How often the box is "edited" while `--typing` holds a lease: under its 5 s idle stop. */
    private const val TYPING_EDIT_MS = 2_000L

    /** Time for the closing states to reach the coordinator before the session closes. */
    private const val CLOSE_GRACE_MS = 2_000L

    suspend fun live(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail, booleanFlags = setOf("online", "typing"))
        val online = args.bool("online")
        val typing = args.bool("typing")
        val holdMs = args.longFlag("hold", DEFAULT_HOLD_MS)
        args.rejectUnknown("coordinator", "relay", "gid", "online", "typing", "hold")
        args.rejectExtraPositionals(0)
        if (holdMs < 1) return Output.error("bad_args", "--hold must be positive")

        return CordnRun.withSession(dataDir, args) { _, scope ->
            val gid = CordnRun.gid(args, scope)
            val manager = scope.manager
            val supported = manager.liveSignalsSupported()
            val sent = mutableListOf<String>()
            // Its own scope: the leases keep a loop running until it is cancelled.
            val leaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val leases =
                CordnLiveLeases(leaseScope) { g, state ->
                    manager.sendLive(g, state).also { ok -> if (ok) synchronized(sent) { sent += "${state.kind}:${state.state}" } }
                }
            val onlineSeen = linkedSetOf<String>()
            val typingSeen = linkedSetOf<String>()
            val timeline = mutableListOf<Map<String, Any?>>()
            val started = System.currentTimeMillis()

            coroutineScope {
                val stream = launch { manager.subscribe(holdMs + CLOSE_GRACE_MS) { } }
                val watcher =
                    launch {
                        manager.liveRoster.changes.collect {
                            val room = manager.liveRoster.room(gid)
                            onlineSeen += room.online
                            typingSeen += room.typing
                            timeline += mapOf("at_ms" to System.currentTimeMillis() - started, "online" to room.online.sorted(), "typing" to room.typing.sorted())
                        }
                    }
                if (online) leases.holdPresence(gid)
                val deadline = started + holdMs
                while (System.currentTimeMillis() < deadline) {
                    if (typing) leases.typed(gid, nonEmpty = true)
                    delay(minOf(TYPING_EDIT_MS, (deadline - System.currentTimeMillis()).coerceAtLeast(1)))
                }
                leases.close()
                delay(CLOSE_GRACE_MS)
                watcher.cancel()
                stream.cancel()
            }
            leaseScope.cancel()

            val room = manager.liveRoster.room(gid)
            Output.emit(
                mapOf(
                    "coordinator" to scope.config.pubKey,
                    "gid" to gid,
                    "live_signals" to supported,
                    "held_ms" to holdMs,
                    "sent" to synchronized(sent) { sent.toList() },
                    "online_seen" to onlineSeen.toList(),
                    "typing_seen" to typingSeen.toList(),
                    "online_now" to room.online.sorted(),
                    "typing_now" to room.typing.sorted(),
                    "timeline" to timeline,
                ),
            )
            0
        }
    }
}
