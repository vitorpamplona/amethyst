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
import com.vitorpamplona.amethyst.cli.SecureFileIO
import com.vitorpamplona.amethyst.commons.cordn.CordnBackupFiles
import java.io.File

/**
 * `amy cordn backup` — this account's groups and KeyPackages in one passphrase-sealed file.
 *
 * Not `migrate`: nothing is uploaded and this home keeps working. The file is the same the app's
 * backup screen writes, so either restores the other's. A restored copy and the original are one
 * MLS member twice, and if both change a group it splits for good, so a restore is for when the
 * original is gone.
 */
internal object CordnBackupCommands {
    suspend fun backup(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "cordn backup",
            tail,
            "cordn backup <export|import>",
            help = CordnCommands.USAGE,
            routes =
                mapOf(
                    "export" to { rest -> export(dataDir, rest) },
                    "import" to { rest -> import(dataDir, rest) },
                ),
        )

    /** `cordn backup export --out FILE --password-file FILE|-` */
    private suspend fun export(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val out = File(args.requireFlag("out"))
        val passwordFile = args.requireFlag("password-file")
        val force = args.bool("force")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        if (out.exists() && !force) return Output.error("exists", "$out exists; pass --force to replace it")
        val password = password(passwordFile) ?: return Output.error("bad_args", "$passwordFile holds no password")

        return Context.open(dataDir).use { ctx ->
            val configs = ctx.cordn.coordinators()
            if (configs.isEmpty()) return@use Output.error("nothing_to_back_up", "no coordinator known here, so there are no groups to back up")

            val sealed = CordnBackupFiles.export(ctx.cordn.migrationRoot, ctx.identity.pubKeyHex, ctx.cordn.blobCipher, configs, password)
            SecureFileIO.writeBytesAtomic(out, sealed)
            val archive = CordnBackupFiles.open(sealed, password, ctx.identity.pubKeyHex)
            Output.emit(
                mapOf(
                    "out" to out.absolutePath,
                    "size" to sealed.size,
                    "coordinators" to configs.map { it.pubKey },
                    "groups" to archive.groups.size,
                    "key_packages" to archive.keyPackages.size,
                    "this_device_stopped" to false,
                ),
            )
            0
        }
    }

    /** `cordn backup import FILE --password-file FILE|- --yes` */
    private suspend fun import(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int {
        val args = Args(tail)
        val file = File(args.positional(0, "file"))
        val passwordFile = args.requireFlag("password-file")
        val yes = args.bool("yes")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        if (!file.isFile) return Output.error("bad_args", "no such file: $file")
        val password = password(passwordFile) ?: return Output.error("bad_args", "$passwordFile holds no password")

        return Context.open(dataDir).use { ctx ->
            val archive =
                try {
                    CordnBackupFiles.open(file.readBytes(), password, ctx.identity.pubKeyHex)
                } catch (e: IllegalArgumentException) {
                    return@use Output.error("bad_backup", e.message ?: "not a cordn backup")
                } catch (e: Exception) {
                    // One answer for a wrong password, a cut file and an edited one.
                    return@use Output.error("bad_backup", "the backup does not open with this password, or is damaged")
                }
            if (!yes) {
                return@use Output.error(
                    "confirm",
                    "this replaces every cordn group on this home with the backup's ${archive.groups.size}; pass --yes to do it, and only if the home it came from is gone",
                )
            }

            val configs = CordnBackupFiles.restore(ctx.cordn.migrationRoot, ctx.identity.pubKeyHex, ctx.cordn.blobCipher, archive)
            ctx.cordn.replaceCoordinators(configs)
            // It holds the restored copy now, whatever it handed over before.
            ctx.cordn.restoreHandoff().resume()
            Output.emit(
                mapOf(
                    "coordinators" to configs.map { it.pubKey },
                    "groups" to archive.groups.size,
                    "key_packages" to archive.keyPackages.size,
                    "replaced_local_state" to true,
                ),
            )
            0
        }
    }

    /** The first line of [path], or of stdin for `-`. Never a flag's value, which other users can see in `ps`. */
    private fun password(path: String): String? {
        val text = if (path == "-") readlnOrNull() else File(path).takeIf { it.isFile }?.useLines { it.firstOrNull() }
        return text?.takeIf { it.isNotEmpty() }
    }
}
