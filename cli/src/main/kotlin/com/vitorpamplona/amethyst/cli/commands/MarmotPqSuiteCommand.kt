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
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotPostQuantumSuite

/**
 * `amy marmot pq-suite show|on|off`: the account's post-quantum suite setting, the app's
 * (`MarmotPostQuantumSuiteSwitch`, the same marker file), so a test drives the path a user takes.
 * On by default. `MarmotPostQuantumSuite` says what each value does; the change applies at once:
 * off deletes the `0x0020` KeyPackage slot and republishes the primary without the suite, on fills
 * it again. Off is refused while this device is in a post-quantum device group.
 */
object MarmotPqSuiteCommand {
    val USAGE: String =
        """
        |amy marmot pq-suite — this account's post-quantum ciphersuite (0x0020) setting, on by default
        |
        |  marmot pq-suite show      the setting, the suites this run uses, the device group's suite
        |  marmot pq-suite on        run 0x0020 beside 0x0001: publish its KeyPackage, link and found on it
        |  marmot pq-suite off       run 0x0001 only: delete the 0x0020 KeyPackage, link and found classical;
        |                            refused in a post-quantum device group. Chats already joined keep working.
        |
        |  AMY_MARMOT_CIPHERSUITES, when set, overrides the setting for a run.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "pq-suite",
            tail,
            "pq-suite <show|on|off>",
            mapOf(
                "show" to { rest -> show(dataDir, rest) },
                "on" to { rest -> set(dataDir, rest, on = true) },
                "off" to { rest -> set(dataDir, rest, on = false) },
            ),
            help = USAGE,
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(state(ctx))
            return 0
        }
    }

    private suspend fun state(ctx: Context): Map<String, Any?> =
        mapOf(
            "post_quantum" to ctx.postQuantumSwitch.isEnabled(),
            "running" to ctx.marmot.supportedCiphersuites.map(::hex),
            "override" to System.getenv(Context.CIPHERSUITES_ENV)?.takeIf { it.isNotBlank() },
            "device_group_ciphersuite" to MarmotPostQuantumSuite.deviceGroupCiphersuite(ctx.marmot)?.code,
        )

    private suspend fun set(
        dataDir: DataDir,
        rest: Array<String>,
        on: Boolean,
    ): Int {
        Args(rest).rejectUnknown()
        if (!System.getenv(Context.CIPHERSUITES_ENV).isNullOrBlank()) {
            return Output.error("overridden", "${Context.CIPHERSUITES_ENV} is set in this shell and overrides the setting; unset it first")
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            MarmotPostQuantumSuite.refusal(ctx.marmot, on)?.let { refusal ->
                return Output.error(
                    refusal.name.lowercase(),
                    "this device is in a post-quantum device group, which links only post-quantum devices; it stays on until this device leaves it",
                    state(ctx),
                )
            }
            ctx.postQuantumSwitch.setEnabled(on)
            MarmotPostQuantumSuite.apply(ctx.marmot, on)
            // The KeyPackage work the app does on its next pass, now: a run per command keeps none.
            // The app's upkeep (MarmotKeyPackageUpkeep.ensurePublished): a turned-off suite's slot is
            // deleted, then every stale KeyPackage replaced, on the app's KeyPackage relays.
            var deleted: List<String> = emptyList()
            var replaced: List<String> = emptyList()
            var held: List<String> = emptyList()
            if (ctx.marmot.hasActiveKeyPackages()) {
                val publisher = CliKeyPackagePublisher(ctx)
                try {
                    MarmotKeyPackageUpkeep.ensurePublished(ctx.marmot, ctx.keyPackagePublishRelays(), publisher)
                } catch (e: CliKeyPackagePublisher.Refused) {
                    return e.exitCode
                }
                deleted =
                    publisher.slotDeletion
                        ?.tags
                        ?.filter { it.size >= 2 && it[0] == "a" }
                        ?.map { it[1].substringAfterLast(':') }
                        .orEmpty()
                replaced = publisher.published.map { it.first.id }
                held = publisher.held.map { it.id }
            }
            Output.emit(state(ctx) + mapOf("slots_deleted" to deleted, "key_packages_published" to replaced, "key_packages_held" to held))
            return 0
        }
    }

    private fun hex(id: Int): String = "0x" + id.toString(16).padStart(4, '0')
}
