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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.secrets.runProc
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import java.io.File
import java.io.IOException

/**
 * `--sec machine`: one key per machine, with nothing to set up. It is the sha256 of the machine's id, as
 * nak's default key is, so both tools sign as the same author here. The id is readable by every user of
 * the machine and copied with its image, so the key identifies and protects nothing.
 */
object MachineKey {
    private const val TAG = "MachineKey"
    private const val FALLBACK_FILE = "machine-key"

    /** Where systemd and D-Bus keep the id, in the order nak reads them. */
    private val ID_FILES = listOf("/var/lib/dbus/machine-id", "/etc/machine-id")

    /** The key; on a machine without an id (many containers), a random one kept in [root]. */
    fun load(
        root: File,
        id: String? = machineId(),
    ): ByteArray {
        if (id != null) return sha256(id.encodeToByteArray())
        val file = File(root, FALLBACK_FILE)
        if (file.isFile) {
            val saved = file.readText().trim()
            check(saved.length == 64 && saved.all { it in '0'..'9' || it in 'a'..'f' } && Secp256k1Instance.isPrivateKeyValid(saved.hexToByteArray())) { "${file.path} does not hold a key: delete it to get a new one" }
            return saved.hexToByteArray()
        }
        val key = checkNotNull(KeyPair().privKey)
        SecureFileIO.writeTextAtomic(file, key.toHexKey())
        return key
    }

    private fun machineId(): String? =
        ID_FILES.firstNotNullOfOrNull { path ->
            try {
                usable(File(path).takeIf { it.isFile }?.readText())
            } catch (e: IOException) {
                Log.d(TAG) { "could not read $path: ${e.message}" }
                null
            }
        } ?: macId()

    private fun macId(): String? {
        if (!File("/usr/sbin/ioreg").canExecute()) return null
        val said = runProc("/usr/sbin/ioreg", "-rd1", "-c", "IOPlatformExpertDevice").stdout
        return usable(Regex("\"IOPlatformUUID\" = \"([^\"]+)\"").find(said)?.groupValues?.get(1))
    }

    /** An image ships an empty id, or `uninitialized`, for the first boot to replace: every copy of it has the same. */
    private fun usable(id: String?): String? = id?.trim()?.takeUnless { it.isEmpty() || it == "uninitialized" }
}
