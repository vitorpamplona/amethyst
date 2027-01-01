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
import com.vitorpamplona.amethyst.cli.CommitBarrier
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.commons.model.marmot.devices.BackupEnableResult
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceLinkEndReason
import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceLinkPrompt
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevices
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevicesSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.NewDeviceLinkState
import com.vitorpamplona.amethyst.commons.model.marmot.devices.RecoveryWordsSetup
import com.vitorpamplona.amethyst.commons.model.marmot.devices.SasSymbol
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.marmot.features.accountSync.BackupRestoreOutcome
import com.vitorpamplona.marmot.features.accountSync.BackupWriteOutcome
import com.vitorpamplona.marmot.features.accountSync.SmallStateItem
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.File

/**
 * `amy marmot devices …`: Marmot device groups, one account's devices linked with the seven-emoji
 * comparison (`features/device-pairing.md`). Thin over commons [MarmotDevices]; the pairing secrets
 * live only in the process, so a link is one long-running `link` run per side.
 */
object MarmotDevicesCommands {
    private const val USAGE =
        "marmot devices <enable|disable|list|sync|link|move|remove|rename|chats|read|pin|mute|archive|sign-in|clear-work|backup>\n" +
            "  enable | disable                          the device-group switch (off by default)\n" +
            "  list                                      this account's devices and any link in progress\n" +
            "  sync [--timeout SECS]                     one pass: pairing, group catch-up, device-group duties\n" +
            "  link --new [--confirm yes|no|stdin] [--code-file PATH] [--timeout SECS] [--settle SECS]\n" +
            "  link --existing [--label L] [--confirm yes|no|stdin] [--code-file PATH] [--timeout SECS] [--settle SECS]\n" +
            "  move [--confirm yes|no|stdin] [--code-file PATH] [--timeout SECS] [--settle SECS]\n" +
            "                                            leave this device group for the one of the device that answers\n" +
            "                                            (it runs `link --existing`); done once the move is made\n" +
            "  remove SLOT                               remove a linked device\n" +
            "  rename SLOT LABEL                         rename a device, this one included (its slot or `self`)\n" +
            "  chats                                     each Marmot chat's pin, mute, archive and synced read position\n" +
            "  read GROUP                                share that this account read GROUP up to its newest message\n" +
            "  pin|mute|archive GROUP [on|off]           change one, on every linked device\n" +
            "  sign-in SLOT mine|not-me                  answer a sign-in: That was me, or This wasn't me\n" +
            "  clear-work --yes                          start the device-group work over when `list` shows work_unreadable\n" +
            "  backup status                             whether the account's chats are backed up, and by which device\n" +
            "  backup enable [--words-file PATH] [--confirm stdin|skip]\n" +
            "                                            new 24 recovery words (stderr, and PATH if given), then two of them\n" +
            "                                            typed back on stdin, one per line; replaces the account's words\n" +
            "  backup now                                write a backup now when this device is the writer\n" +
            "  backup restore                            restore chat history: the recovery words on one stdin line\n" +
            "  backup disable                            turn backups off for the account"

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            name = "marmot devices",
            tail = tail,
            usage = USAGE,
            routes =
                mapOf(
                    "enable" to noArgs(USAGE) { setSwitch(dataDir, true) },
                    "disable" to noArgs(USAGE) { disable(dataDir) },
                    "list" to { rest -> list(dataDir, rest) },
                    "sync" to { rest -> sync(dataDir, rest) },
                    "link" to { rest -> link(dataDir, rest) },
                    "move" to { rest -> link(dataDir, arrayOf("--new") + rest, move = true) },
                    "remove" to { rest -> remove(dataDir, rest) },
                    "rename" to { rest -> rename(dataDir, rest) },
                    "chats" to { rest -> chats(dataDir, rest) },
                    "read" to { rest -> markRead(dataDir, rest) },
                    "pin" to { rest -> chatSetting(dataDir, MarmotChatSetting.PIN, rest) },
                    "mute" to { rest -> chatSetting(dataDir, MarmotChatSetting.MUTE, rest) },
                    "archive" to { rest -> chatSetting(dataDir, MarmotChatSetting.ARCHIVE, rest) },
                    "sign-in" to { rest -> signIn(dataDir, rest) },
                    "clear-work" to { rest -> clearWork(dataDir, rest) },
                    "backup" to { rest -> backup(dataDir, rest) },
                ),
        )

    private fun setSwitch(
        dataDir: DataDir,
        on: Boolean,
    ): Int {
        val file = dataDir.deviceGroupSwitchFile
        if (on) {
            SecureFileIO.secureMkdirs(checkNotNull(file.parentFile))
            SecureFileIO.writeTextAtomic(file, "1\n")
        } else if (file.exists() && !file.delete()) {
            return Output.error("io", "could not delete ${file.absolutePath}")
        }
        Output.emit(mapOf("device_groups" to on))
        return 0
    }

    /**
     * Off only while this device is not linked: with the switch off, the next run would treat the
     * device group as a chat and the siblings would keep this device.
     */
    private suspend fun disable(dataDir: DataDir): Int {
        if (dataDir.deviceGroupSwitchFile.exists()) {
            val linked =
                withDevices(dataDir) { _, devices ->
                    devices.start(announce = false)
                    devices.state.value.linked
                }
            if (linked == true) return Output.error("linked", "this device is linked: remove it from another device first")
        }
        return setSwitch(dataDir, false)
    }

    private suspend fun <T> withDevices(
        dataDir: DataDir,
        block: suspend (Context, MarmotDevices) -> T,
    ): T? =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val devices = ctx.marmotDevices ?: return null
            block(ctx, devices)
        }

    private fun disabled() = Output.error("device_groups_off", "run `amy marmot devices enable` first")

    // ── Backups (features/account-sync.md, "Backups") ───────────────────────────────────────────

    private suspend fun backup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val verb = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot devices backup <status|enable|now|restore|disable>")
        val wordsFile = if (verb == "enable") args.flag("words-file")?.let(::File) else null
        val confirm = if (verb == "enable") args.flag("confirm") ?: "stdin" else null
        if (confirm != null && confirm !in setOf("stdin", "skip")) return Output.error("bad_args", "--confirm must be stdin or skip")
        args.rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            if (devices.backups == null && verb != "status") {
                return@withDevices Output.error("backups_unavailable", "backups are not available on this account")
            }
            ctx.syncIncoming(4_000)
            devices.start(announce = false)
            when (verb) {
                "status" -> {
                    Output.emit(backupRender(devices.state.value))
                    0
                }

                "enable" -> {
                    backupEnable(devices, wordsFile, confirm == "skip")
                }

                "now" -> {
                    backupNow(devices)
                }

                "restore" -> {
                    // The words come from stdin only: argv shows in process lists and shell history.
                    val words = readlnOrNull()?.trim().orEmpty()
                    backupRestore(devices, words)
                }

                "disable" -> {
                    if (!devices.disableBackups()) return@withDevices Output.error("not_confirmed", "no relay confirmed turning backups off")
                    Output.emit(backupRender(devices.state.value))
                    0
                }

                else -> {
                    Output.error("bad_args", "unknown backup verb: $verb")
                }
            }
        } ?: disabled()
    }

    private suspend fun backupEnable(
        devices: MarmotDevices,
        wordsFile: File?,
        skipConfirm: Boolean,
    ): Int {
        val setup = RecoveryWordsSetup.fresh()
        System.err.println("recovery words (write them down; anyone with them can read the backups):")
        setup.words.chunked(6).forEachIndexed { row, chunk ->
            System.err.println(chunk.mapIndexed { i, w -> "${row * 6 + i + 1}. $w" }.joinToString("  "))
        }
        wordsFile?.let { SecureFileIO.writeTextAtomic(it, setup.words.joinToString(" ") + "\n") }
        val typed =
            if (skipConfirm) {
                setup.positions.map { setup.words[it] }
            } else {
                System.err.println("type word " + setup.positions.joinToString(" and word ") { (it + 1).toString() } + ", one per line:")
                setup.positions.map { readlnOrNull().orEmpty() }
            }
        return when (devices.enableBackups(setup, typed)) {
            BackupEnableResult.MISMATCH -> {
                Output.error("mismatch", "the typed words do not match")
            }

            BackupEnableResult.CHANGED -> {
                Output.error("changed", "another device changed the backup settings: run it again")
            }

            BackupEnableResult.NOT_CONFIRMED -> {
                Output.error("not_confirmed", "no relay confirmed the new recovery key")
            }

            BackupEnableResult.ENABLED -> {
                Output.emit(backupRender(devices.state.value) + mapOf("confirm_positions" to setup.positions.map { it + 1 }))
                0
            }
        }
    }

    private suspend fun backupNow(devices: MarmotDevices): Int =
        when (val o = devices.backupNow()) {
            is BackupWriteOutcome.Written -> {
                Output.emit(
                    backupRender(devices.state.value) +
                        mapOf("written" to o.id, "written_at" to o.writtenAt, "chats" to o.chats, "blobs" to o.blobs),
                )
                0
            }

            is BackupWriteOutcome.Unpublished -> {
                Output.error("not_confirmed", "backup ${o.id} uploaded but no relay took the pointer")
            }

            BackupWriteOutcome.Off -> {
                Output.error("backups_off", "backups are off: run `amy marmot devices backup enable`")
            }

            BackupWriteOutcome.NotWriter -> {
                Output.error("not_writer", "another device writes this account's backups")
            }

            BackupWriteOutcome.PointerUnavailable -> {
                Output.error("pointer_unavailable", "no write relay answered for the backup pointer")
            }

            BackupWriteOutcome.NotDue -> {
                Output.error("not_due", "no backup is due")
            }

            // Not a failure, as in the app: there is simply no chat history to write yet.
            BackupWriteOutcome.NothingToBackUp -> {
                Output.emit(backupRender(devices.state.value) + mapOf("written" to null, "status" to "nothing_to_back_up"))
                0
            }

            BackupWriteOutcome.UploadFailed -> {
                Output.error("upload_failed", "no Blossom server took the backup")
            }
        }

    private suspend fun backupRestore(
        devices: MarmotDevices,
        words: String,
    ): Int =
        when (val o = devices.restoreFromBackup(words)) {
            BackupRestoreOutcome.InvalidWords -> {
                Output.error("invalid_words", "those are not valid recovery words")
            }

            BackupRestoreOutcome.PointerUnavailable -> {
                Output.error("pointer_unavailable", "no write relay answered for the backup pointer")
            }

            BackupRestoreOutcome.NoBackup -> {
                Output.error("no_backup", "no backup opens with those words")
            }

            is BackupRestoreOutcome.Restored -> {
                Output.emit(
                    mapOf(
                        "backups" to o.backups,
                        "backups_read" to o.backupsRead,
                        "chats_restored" to o.chatsRestored,
                        "chats_skipped" to o.chatsSkipped,
                        "blobs_imported" to o.blobsImported,
                        "blobs_failed" to o.blobsFailed,
                        "complete" to o.complete,
                    ),
                )
                if (o.complete) 0 else 1
            }
        }

    private fun backupRender(s: MarmotDevicesSnapshot): Map<String, Any?> {
        val b = s.backups
        return mapOf(
            "backups_available" to (b != null),
            "backups_enabled" to b?.enabled,
            "this_device_writes" to b?.isWriter,
            "writer_label" to b?.writerLabel,
            "kept_on_this_device" to b?.keptLocally,
            "last_backup_at" to b?.lastBackupAt,
            "legacy_key" to b?.legacyKey,
        )
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            // The device group's MLS ciphersuite: the linked KeyPackage's ("0x0001" or "0x0020").
            val deviceGroupId =
                ctx.marmot.deviceGroups
                    ?.trust()
                    ?.trustedNostrGroupId
            val suite =
                deviceGroupId
                    ?.let { ctx.marmot.groupManager.getGroup(it) }
                    ?.let {
                        "0x" +
                            it.cipherSuite.id
                                .toString(16)
                                .padStart(4, '0')
                    }
            Output.emit(
                render(devices.state.value) +
                    mapOf(
                        "device_group_ciphersuite" to suite,
                        "device_group_id" to deviceGroupId,
                        "device_group_mls_id" to deviceGroupId?.let { ctx.marmot.mlsGroupIdHex(it) },
                    ),
            )
            0
        } ?: disabled()
    }

    private suspend fun sync(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            devices.start(announce = true)
            pass(ctx, devices, timeoutMs)
            // A run ends long before the first scheduled sign-in check (5 to 45 s after start), so
            // sync asks for one, as MDK's host does: the first run takes the baseline, later ones
            // list what signed in since.
            devices.checkSignInsNow()
            Output.emit(render(devices.state.value))
            0
        } ?: disabled()
    }

    private suspend fun remove(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slot = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot devices remove SLOT")
        args.rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            ctx.syncIncoming(4_000)
            if (devices.state.value.devices
                    .none { it.slot == slot && !it.isThisDevice }
            ) {
                return@withDevices Output.error("not_found", "no linked device in slot $slot")
            }
            if (!devices.removeDevice(slot)) {
                return@withDevices Output.error("not_confirmed", "no relay confirmed the removal of $slot")
            }
            Output.emit(render(devices.state.value) + mapOf("removed" to slot))
            0
        } ?: disabled()
    }

    /**
     * `clear-work --yes`: the device group's work record could not be read (`work_unreadable` in
     * `list`), so the histories this device owes, the deliveries it keeps and its roster edits wait.
     * Starting over drops them, so `--yes` is required.
     */
    private suspend fun clearWork(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val confirmed = args.bool("yes")
        args.rejectUnknown()
        if (!confirmed) {
            return Output.error(
                "needs_confirmation",
                "clearing drops the histories and deliveries this device still owes or keeps for its siblings; pass --yes",
            )
        }
        return withDevices(dataDir) { _, devices ->
            if (!devices.clearUnreadableWork()) return@withDevices Output.error("io", "could not clear the device group's work record")
            Output.emit(render(devices.state.value) + mapOf("cleared_work" to true))
            0
        } ?: disabled()
    }

    private suspend fun rename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot devices rename SLOT LABEL")
        val label = args.positionalOrNull(1) ?: return Output.error("bad_args", "marmot devices rename SLOT LABEL")
        args.rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            ctx.syncIncoming(4_000)
            val slot = if (target == "self") devices.state.value.ownSlot else target
            if (slot == null ||
                devices.state.value.devices
                    .none { it.slot == slot }
            ) {
                return@withDevices Output.error("not_found", "no linked device in slot $target")
            }
            // An interop test racing two renames holds this one's Commit until both are staged.
            ctx.commitBarrier = CommitBarrier.fromEnv()
            if (!devices.renameDevice(slot, label)) return@withDevices Output.error("not_confirmed", "no relay confirmed the rename of $slot")
            Output.emit(render(devices.state.value) + mapOf("renamed" to slot))
            0
        } ?: disabled()
    }

    /** Each chat this account is in, with its settings and the read position the device group holds. */
    private suspend fun chats(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        Args(rest).rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            Output.emit(mapOf("chats" to chatRows(ctx)))
            0
        }
    }

    private suspend fun chatRows(ctx: Context): List<Map<String, Any?>> {
        val devices = ctx.marmotDevices
        val settings = ctx.marmotChatSettings.state.value
        val small = devices?.groups?.takeIf { it.trust().trustsDeviceGroup }?.smallState()
        return ctx.marmot
            .activeGroupIds()
            .filter { devices?.isDeviceGroup(it) != true }
            .sorted()
            .map { id ->
                val read = ctx.marmot.mlsGroupIdHex(id)?.let { mls -> small?.held("$mls/read") as? SmallStateItem.Read }
                mapOf(
                    "group_id" to id,
                    "pinned" to settings.isPinned(id),
                    "muted" to settings.isMuted(id),
                    "archived" to settings.isArchived(id),
                    "read_at" to read?.at,
                    "read_id" to read?.id,
                )
            }
    }

    /** `read GROUP`: the read position of the newest message this device holds, sent to the linked devices. */
    private suspend fun markRead(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val group = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot devices read GROUP")
        args.rejectUnknown()
        return withDevices(dataDir) { ctx, devices ->
            ctx.syncIncoming(4_000)
            val id = ctx.resolveGroupId(group)
            if (!ctx.marmot.isMember(id)) return@withDevices Output.error("not_member", "not a member of $group")
            val newest = newestPosition(ctx, id) ?: return@withDevices Output.error("no_messages", "no message of $group to mark read")
            devices.markRead(id, newest.first, newest.second, newest.third)
            Output.emit(mapOf("group_id" to id, "epoch" to newest.first, "read_at" to newest.second, "read_id" to newest.third))
            0
        } ?: disabled()
    }

    /** The newest message of [groupId] as a read position: its epoch, time and id. */
    internal suspend fun newestPosition(
        ctx: Context,
        groupId: String,
    ): Triple<Long, Long, String>? {
        val epochs = ctx.marmot.storedEpochs(groupId)
        // An edit names no read position (`account-sync.md` "Read positions").
        return ctx.marmot
            .loadStoredMessages(groupId)
            .mapNotNull { Event.fromJsonOrNull(it) }
            .filter { it.kind != 1009 }
            .mapNotNull { e -> epochs[e.id]?.let { Triple(it, e.createdAt, e.id) } }
            .maxWithOrNull(compareBy<Triple<Long, Long, String>> { it.first }.thenBy { it.second }.thenBy { it.third })
    }

    /** `pin|mute|archive GROUP [on|off]`: here, and on the account's linked devices when this one is linked. */
    internal suspend fun chatSetting(
        dataDir: DataDir,
        setting: MarmotChatSetting,
        rest: Array<String>,
        /** How the caller spells the verb, for its usage line. */
        verb: String = "devices ${setting.wireName}",
    ): Int {
        val args = Args(rest)
        val group = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot $verb GROUP [on|off]")
        val on =
            when (args.positionalOrNull(1) ?: "on") {
                "on", "yes", "true" -> true
                "off", "no", "false" -> false
                else -> return Output.error("bad_args", "the value is on or off")
            }
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val id = ctx.resolveGroupId(group)
            if (!ctx.marmot.isMember(id) || ctx.marmotDevices?.isDeviceGroup(id) == true) return@use Output.error("not_member", "not a member of $group")
            // An archived chat is never pinned (MDK): unarchive it first.
            if (setting == MarmotChatSetting.PIN && on &&
                ctx.marmotChatSettings.state.value
                    .isArchived(id)
            ) {
                return@use Output.error("archived", "an archived chat cannot be pinned; unarchive it first")
            }
            // Archiving also unpins: every change goes to the linked devices.
            val changes = ctx.marmotChatSettings.setAll(id, setting, on)
            val devices = ctx.marmotDevices
            val shared = devices != null && devices.state.value.linked
            if (devices != null && shared) changes.forEach { (changed, value) -> devices.changeSetting(id, changed, value) }
            val settings = ctx.marmotChatSettings.state.value
            Output.emit(
                mapOf(
                    "group_id" to id,
                    setting.wireName to on,
                    "pinned" to settings.isPinned(id),
                    "archived" to settings.isArchived(id),
                    "shared_with_devices" to shared,
                ),
            )
            0
        }
    }

    /** `sign-in SLOT mine|not-me`: "That was me" is kept on this device; "This wasn't me" goes to the roster. */
    private suspend fun signIn(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val slot = args.positionalOrNull(0) ?: return Output.error("bad_args", "marmot devices sign-in SLOT mine|not-me")
        val answer = args.positionalOrNull(1)
        args.rejectUnknown()
        if (answer != "mine" && answer != "not-me") return Output.error("bad_args", "the answer is mine or not-me")
        return withDevices(dataDir) { _, devices ->
            if (answer == "mine") {
                if (!devices.acceptSignIn(slot)) return@withDevices Output.error("io", "could not save the answer")
            } else {
                devices.rejectSignIn(slot)
            }
            Output.emit(render(devices.state.value) + mapOf("answered" to slot))
            0
        } ?: disabled()
    }

    /**
     * `link --new` / `link --existing`, and `move`: a linked device linking again as the new device,
     * which moves it to the answering device's group (`device-group.md` "Moving between device
     * groups"); it ends once the move is made, then settles while the old group hears `moved`.
     */
    private suspend fun link(
        dataDir: DataDir,
        rest: Array<String>,
        move: Boolean = false,
    ): Int {
        val args = Args(rest)
        val asNew = args.bool("new")
        val asExisting = args.bool("existing")
        val confirm = args.flag("confirm", "stdin")
        val codeFile = args.flag("code-file")?.let(::File)
        val label = args.flag("label", "amy") ?: "amy"
        val timeoutMs = args.timeoutMs(600)
        val settleMs = args.longFlag("settle", 20) * 1000
        args.rejectUnknown()
        if (asNew == asExisting) return Output.error("bad_args", "pass exactly one of --new or --existing")
        if (confirm !in setOf("yes", "no", "stdin")) return Output.error("bad_args", "--confirm is yes, no or stdin")
        // Approving without comparing the seven emoji links whichever device asked: tests only.
        if (asExisting && confirm == "yes") {
            if (System.getenv(AUTO_CONFIRM_ENV) != "1") {
                return Output.error("bad_args", "--existing --confirm yes approves any request unseen; compare the code (--confirm stdin), or set $AUTO_CONFIRM_ENV=1 in a test")
            }
            System.err.println("warning: $AUTO_CONFIRM_ENV=1: approving the link request without comparing the code")
        }
        return withDevices(dataDir) { ctx, devices ->
            devices.start(announce = true)
            if (move && !devices.state.value.linked) return@withDevices Output.error("not_linked", "this device is in no device group: link it with `link --new`")
            val deadline = System.currentTimeMillis() + timeoutMs
            // Requests made before this run (a slack for clock skew) are earlier tests' or people's.
            val runStartedAt = TimeUtils.now() - RUN_START_SLACK_SECS
            // Read on a daemon thread, outside the coroutine scope: a blocking read is not
            // cancellable, so a reader inside the scope kept the run alive after the link ended.
            val lines = if (confirm == "stdin") stdinLines() else null
            coroutineScope {
                var shown: List<SasSymbol>? = null

                fun decision(code: List<SasSymbol>): Boolean? {
                    if (shown != code) {
                        shown = code
                        showCode(code, codeFile)
                        // An answer typed before this code was shown is not an answer to it.
                        while (lines?.tryReceive()?.isSuccess == true) {}
                    }
                    return when (confirm) {
                        "yes" -> {
                            true
                        }

                        "no" -> {
                            false
                        }

                        else -> {
                            lines
                                ?.tryReceive()
                                ?.getOrNull()
                                ?.trim()
                                ?.lowercase()
                                ?.let { it == "yes" || it == "y" }
                        }
                    }
                }

                if (asNew) devices.startLinkAsNewDevice()
                var decided = false
                // The request whose code this run showed: if the new device ends it (its person
                // cancels) before ours answers, the run ends too instead of waiting out --timeout.
                var shownSession: String? = null
                var linkedAt: Long? = null
                while (System.currentTimeMillis() < deadline) {
                    pass(ctx, devices, 3_000)
                    val s = devices.state.value
                    if (asNew) {
                        when (val st = s.newDevice) {
                            is NewDeviceLinkState.Comparing -> {
                                if (!decided) {
                                    decision(st.code)?.let { ok ->
                                        decided = true
                                        if (ok) devices.confirmMatch() else devices.rejectMatch()
                                    }
                                }
                            }

                            is NewDeviceLinkState.Ended -> {
                                return@coroutineScope linkEnded(st.reason)
                            }

                            // A move is done once it is made: the destination's roster holds this device's first Commit.
                            NewDeviceLinkState.Linked -> {
                                if (linkedAt == null && !s.moving) linkedAt = System.currentTimeMillis()
                            }

                            else -> {}
                        }
                    } else {
                        // Refused before any code (mdk#4237, marmot-spec #565): the suites forbid it. Any
                        // prompt requested during this run, not only the last: an earlier request of a
                        // linked device (its echo) can sit after it, never ended. One made before the run
                        // (a stale request this device refuses as it reads it) is not the one it waits for.
                        if (!decided) {
                            s.prompts
                                .firstNotNullOfOrNull { p ->
                                    (p.state as? DeviceLinkPrompt.State.Ended)?.reason?.takeIf { r -> r in REFUSED_BEFORE_CODE && p.requestedAt >= runStartedAt }
                                }?.let { return@coroutineScope linkEnded(it) }
                        }
                        val prompt = s.prompts.lastOrNull { it.state !is DeviceLinkPrompt.State.Ended } ?: s.prompts.lastOrNull()
                        when (val st = prompt?.state) {
                            is DeviceLinkPrompt.State.Comparing -> {
                                if (!decided && st.canLink) {
                                    shownSession = prompt.sessionId
                                    decision(st.code)?.let { ok ->
                                        decided = true
                                        if (ok) devices.approveLink(prompt.sessionId, label) else devices.rejectLink(prompt.sessionId)
                                    }
                                }
                            }

                            is DeviceLinkPrompt.State.Ended -> {
                                if (decided || prompt.sessionId == shownSession) return@coroutineScope linkEnded(st.reason)
                            }

                            DeviceLinkPrompt.State.Linked -> {
                                if (linkedAt == null && s.devices.count { it.status.name == "ACTIVE" } >= 2) linkedAt = System.currentTimeMillis()
                            }

                            else -> {}
                        }
                    }
                    // Linked: keep running a little, so private KeyPackages and the first chat Adds go out.
                    linkedAt?.let { if (System.currentTimeMillis() - it >= settleMs) break }
                    delay(POLL_MS)
                }
                lines?.cancel()
                val s = devices.state.value
                if (linkedAt == null) return@coroutineScope Output.error("timeout", "the link did not complete in ${timeoutMs / 1000}s")
                Output.emit(
                    render(s) +
                        mapOf(
                            "role" to
                                if (move) {
                                    "moved"
                                } else if (asNew) {
                                    "new"
                                } else {
                                    "existing"
                                },
                            "code" to shown?.map { it.emoji },
                            "code_numbers" to shown?.map { it.number },
                        ),
                )
                0
            }
        } ?: disabled()
    }

    /** Lines of stdin, read on a daemon thread that never keeps the process alive. */
    private fun stdinLines(): Channel<String> {
        val lines = Channel<String>(Channel.UNLIMITED)
        val reader =
            Thread({
                try {
                    while (true) lines.trySend(readlnOrNull() ?: break)
                } finally {
                    lines.close()
                }
            }, "amy-stdin")
        reader.isDaemon = true
        reader.start()
        return lines
    }

    private fun showCode(
        code: List<SasSymbol>,
        file: File?,
    ) {
        System.err.println("code: " + code.joinToString(" ") { it.emoji } + "   (" + code.joinToString(", ") { it.englishDescription } + ")")
        System.err.println("Compare all seven emoji on both devices before confirming.")
        file?.let { f ->
            val json = code.joinToString(",", "[", "]") { "{\"number\":${it.number},\"emoji\":\"${it.emoji}\",\"description\":\"${it.englishDescription}\"}" }
            SecureFileIO.writeTextAtomic(f, "{\"code\":$json}\n")
        }
    }

    /** One device-group pass: own pairing wraps, the Marmot catch-up, then the device-group duties. */
    private suspend fun pass(
        ctx: Context,
        devices: MarmotDevices,
        timeoutMs: Long,
    ) {
        val me = ctx.identity.pubKeyHex
        // Gift wraps carry a created_at up to two days in the past (NIP-59), so look back past that.
        val since = TimeUtils.now() - PAIRING_LOOKBACK_SECS
        val filter = Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), since = since)
        ctx.drain(ctx.inboxRelays().associateWith { listOf(filter) }, idleTimeoutMs = timeoutMs).forEach { (_, event) ->
            if (event is GiftWrapEvent) devices.onGiftWrap(event)
        }
        val adoptedBefore = ctx.marmot.accountPqKeyAdoptedAt.value
        ctx.syncIncoming(timeoutMs)
        devices.tick()
        // This device took the account's post-quantum key (kind 478): what carried the old one is
        // stale. Replace it in this run (a run per command keeps no timer): KeyPackages first, then
        // every leaf, the device group's included, which stops the linker's repeats.
        if (ctx.marmot.accountPqKeyAdoptedAt.value != adoptedBefore) {
            ctx.replaceStaleKeyPackages()
            ctx.marmot.refreshStaleLeaves()
            devices.tick()
        } else {
            // A leaf refresh this device committed earlier can lose its epoch to another member's
            // Commit (protocol-core/convergence.md: the losing branch's effects are withdrawn), which
            // leaves this device's leaf on a key it no longer holds. The app's periodic
            // refreshStaleLeaves commits it again; a run per command keeps no timer, so each pass
            // does. Only a leaf whose post-quantum key differs is due at once here (amy's window is 0).
            val again = ctx.marmot.refreshStaleLeaves()
            if (again.isNotEmpty()) {
                Log.w(TAG) { "re-committed this device's leaf in ${again.size} group(s): its post-quantum key was not the one this device holds" }
                devices.tick()
            }
        }
    }

    fun render(s: MarmotDevicesSnapshot): Map<String, Any?> =
        mapOf(
            "this_slot" to s.ownSlot,
            "linked" to s.linked,
            "unlinked" to s.unlinked,
            "devices" to
                s.devices.map {
                    mapOf(
                        "slot" to it.slot,
                        "label" to it.label,
                        "client" to it.client,
                        "platform" to it.platform,
                        "bring_history" to it.bringHistory,
                        "is_this_device" to it.isThisDevice,
                        "status" to it.status.name.lowercase(),
                        "linked_at" to it.linkedAt,
                        "linked_by" to it.linkedBy,
                        "add_to_all_chats" to it.addToAllChats,
                        "last_active_at" to it.lastActiveAt,
                        // The verified 0x8011 key its device-group leaf carries (SHA-256), null for none or
                        // in a classical device group; whether it equals this device's own.
                        "pq_pubkey_hash" to it.pqKeyHash,
                        "account_key" to if (it.isThisDevice) it.pqKeyHash?.let { true } else it.sameAccountKey,
                        "history_key_bytes" to it.historyKeyBytes,
                    )
                },
            "new_device" to s.newDevice?.let(::stateName),
            "prompts" to
                s.prompts.map {
                    mapOf(
                        "session_id" to it.sessionId,
                        "slot" to it.slot,
                        "state" to it.state::class.simpleName?.lowercase(),
                        "reason" to (it.state as? DeviceLinkPrompt.State.Ended)?.reason?.name?.lowercase(),
                    )
                },
            "remaining_chats" to s.remainingChats,
            "moving" to s.moving,
            "owed_histories" to s.owedHistories,
            "kept_deliveries" to s.keptDeliveries,
            // The device group's work record could not be read: that work waits; `clear-work --yes` starts it over.
            "work_unreadable" to s.workUnreadable,
            // The account post-quantum key's transfer (kind 478); null outside a device group.
            "pq_seed" to
                s.pqKeyShare?.let {
                    mapOf(
                        "post_quantum" to it.postQuantum,
                        "holds_account_key" to it.holdsAccountKey,
                        "linker" to it.linkerSlot,
                        "linker_present" to it.linkerPresent,
                        "shared_by_linker" to it.sharedByLinker,
                        "hold_until" to it.holdUntil,
                        "pending_sends" to it.pendingSends,
                    )
                },
            "sign_ins" to s.signIns.map { mapOf("slot" to it.slot, "published_at" to it.publishedAt, "kind" to it.kind.name.lowercase(), "confirmed" to it.confirmed) },
        )

    private fun stateName(s: NewDeviceLinkState): String =
        when (s) {
            NewDeviceLinkState.WaitingForAnswer -> "waiting_for_answer"
            is NewDeviceLinkState.Comparing -> "comparing"
            NewDeviceLinkState.WaitingForOtherDevice -> "waiting_for_other_device"
            NewDeviceLinkState.Joining -> "joining"
            NewDeviceLinkState.Linked -> "linked"
            is NewDeviceLinkState.Ended -> "ended:" + s.reason.name.lowercase()
        }

    /** Reasons an existing device ends a link with before any code is shown: the suites forbid it. */
    private val REFUSED_BEFORE_CODE =
        setOf(
            DeviceLinkEndReason.UPDATE_NEW_DEVICE,
            DeviceLinkEndReason.NEW_DEVICE_CLASSICAL,
            DeviceLinkEndReason.UPDATE_THIS_DEVICE,
            DeviceLinkEndReason.CLASSICAL_DEVICE_GROUP,
        )

    /**
     * `link_ended` with the reason as `detail` and, for a suite refusal, what the user can do: the
     * same advice as the app's link screen, with `amy marmot pq-suite` for its post-quantum setting.
     */
    private fun linkEnded(reason: DeviceLinkEndReason): Int =
        Output.error(
            "link_ended",
            reason.name.lowercase(),
            mapOf(
                "explanation" to linkEndExplanation(reason),
                "post_quantum_setting_helps" to reason.postQuantumSettingHelps.takeIf { it },
            ),
        )

    fun linkEndExplanation(reason: DeviceLinkEndReason): String? =
        when (reason) {
            DeviceLinkEndReason.UPDATE_NEW_DEVICE -> {
                "this account's devices are linked with post-quantum protection and the new device does not support it: update the app on the new device"
            }

            DeviceLinkEndReason.NEW_DEVICE_CLASSICAL -> {
                "the new device does not support post-quantum protection and this device links only with it: update the app on the new device, or run `amy marmot pq-suite off` here and link again"
            }

            DeviceLinkEndReason.UPDATE_THIS_DEVICE -> {
                "the new device uses post-quantum protection, which is off for this account here: run `amy marmot pq-suite on` and link again"
            }

            DeviceLinkEndReason.CLASSICAL_DEVICE_GROUP -> {
                "this account's devices are linked without post-quantum protection, so a device that uses it cannot join them: turn post-quantum protection off on the new device and link again"
            }

            DeviceLinkEndReason.UPDATE_OTHER_DEVICE -> {
                "the other device could not link this one with post-quantum protection: update the app there, or run `amy marmot pq-suite off` here and link again"
            }

            DeviceLinkEndReason.OTHER_DEVICE_NEEDS_POST_QUANTUM -> {
                "the other device could not link this one; if it uses post-quantum protection it links only devices that do: run `amy marmot pq-suite on` here and link again"
            }

            else -> {
                null
            }
        }

    private const val POLL_MS = 1_500L

    /** Lets `link --existing --confirm yes` approve without comparing, for interop tests only. */
    const val AUTO_CONFIRM_ENV = "AMY_TEST_AUTO_CONFIRM"
    private const val PAIRING_LOOKBACK_SECS = 2 * 24 * 60 * 60L + 15 * 60L
    private const val RUN_START_SLACK_SECS = 30L
    private const val TAG = "MarmotDevicesCommands"
}
