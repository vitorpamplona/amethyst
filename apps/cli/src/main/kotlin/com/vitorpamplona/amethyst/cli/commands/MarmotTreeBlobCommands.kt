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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy marmot tree-blobs` — the ratchet tree blobs this account uploaded for Welcomes sent by
 * reference (`features/ratchet-tree-reference.md`, "Availability and lifetime"): kept available
 * for 30 days after their last delivery, stored again where a host lost one, then deleted with
 * each blob's own ephemeral key. The app runs the same pass every few hours.
 */
object MarmotTreeBlobCommands {
    val USAGE: String =
        """
        |amy marmot tree-blobs — ratchet tree blobs this account keeps available
        |
        |  marmot tree-blobs list                     the blobs, their hosts and deadlines
        |  marmot tree-blobs maintain [--now UNIX]    re-upload lost blobs, delete expired ones;
        |                                              --now judges deadlines at another time
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "tree-blobs",
            tail,
            "tree-blobs <list|maintain> …",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "maintain" to { rest -> maintain(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val ledger = ctx.marmot.ratchetTreeBlobLedger ?: return Output.error("unsupported", "ratchet trees by reference are off (AMY_MARMOT_TREE_REFERENCE=off)")
            val blobs =
                ledger.all().map {
                    mapOf("sha256" to it.sha256, "roots" to it.roots, "uploaded_at" to it.uploadedAt, "available_until" to it.availableUntil, "deadline" to it.deadline())
                }
            Output.emit(mapOf("blobs" to blobs))
            return 0
        }
    }

    private suspend fun maintain(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("now"))
        val now = args.longFlag("now", TimeUtils.now())
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pass = ctx.marmot.maintainRatchetTreeBlobs(now) ?: return Output.error("unsupported", "ratchet trees by reference are off (AMY_MARMOT_TREE_REFERENCE=off)")
            Output.emit(
                mapOf(
                    "now" to now,
                    "deleted" to pass.deleted,
                    "reuploaded" to pass.reuploaded.map { (hash, root) -> mapOf("sha256" to hash, "root" to root) },
                    "kept" to pass.kept,
                ),
            )
            return 0
        }
    }
}
