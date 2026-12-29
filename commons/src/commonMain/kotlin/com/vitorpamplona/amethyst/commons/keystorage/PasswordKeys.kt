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
package com.vitorpamplona.amethyst.commons.keystorage

import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * Private keys kept without an OS keyring: each one a NIP-49 `ncryptsec` (scrypt,
 * XChaCha20-Poly1305) under one device password. The password is asked through [KeyStoragePrompts]
 * (chosen when the first key is kept, typed once per launch after that) and held in memory for this
 * run only. Where they are stored is the subclass's part: a file on the desktop, the page's storage
 * in a browser.
 *
 * Only 32-byte private keys fit NIP-49; anything else is refused.
 */
internal abstract class PasswordKeys(
    private val logN: Int = Nip49.DEFAULT_LOG_N,
) {
    private val mutex = Mutex()

    @Volatile
    private var password: String? = null

    /** The user chose to keep no key on this device for this run. */
    @Volatile
    var declined: Boolean = false
        private set

    /** The user skipped the unlock dialog for this run: reads come back empty, no re-asking. */
    @Volatile
    private var skippedUnlock: Boolean = false

    /**
     * The entry that tried the password and what was in it, for the read that asked. A decryption
     * is slow on purpose, and with one account that read wants this very key.
     */
    private var opened: Pair<String, String>? = null

    val isUnlocked: Boolean get() = password != null

    /**
     * Whether a password was ever chosen: keys exist under one. A legacy file with nothing readable
     * in it (empty, or not the old format) does not count: no password could open it, so the user
     * could never choose a new one.
     */
    fun hasPassword(): Boolean = read().isNotEmpty() || legacyEntries().isNotEmpty()

    /** Whether [alias]'s key is kept, without unlocking anything. */
    fun has(alias: String): Boolean = alias in read() || alias in legacyEntries()

    fun status(): KeyStorageStatus =
        if (declined && !hasPassword()) {
            KeyStorageStatus.NotKept
        } else {
            KeyStorageStatus.PasswordFile(hasPassword = hasPassword(), unlocked = isUnlocked)
        }

    suspend fun get(
        alias: String,
        prompts: KeyStoragePrompts?,
    ): String? =
        mutex.withLock {
            // A key only the legacy file holds is still a key: answering "absent" for it would load
            // the account read-only, or let the legacy import mint a new metadata key.
            if (alias !in read() && alias !in legacyEntries()) return@withLock null
            val pass = password ?: unlockLocked(prompts) ?: return@withLock null
            // Unlocking moved the legacy private keys over; what could not move is read in place.
            val justOpened = opened
            opened = null
            read()[alias]?.let { return@withLock if (it == justOpened?.first) justOpened.second else Nip49().decrypt(it, pass) }
            legacyEntries()[alias]?.let { legacyDecrypt(it, pass) }
        }

    /**
     * Keeps [privKeyHex] under [alias]. Throws [KeyNotKeptException] when the user chose not to
     * keep keys, [KeyFileLockedException] when they skipped the password this run, and
     * [SecureStorageException] when nothing can ask them.
     */
    suspend fun put(
        alias: String,
        privKeyHex: String,
        prompts: KeyStoragePrompts?,
    ) {
        if (privKeyHex.length != 64 || !Hex.isHex(privKeyHex)) {
            throw SecureStorageException("Without an OS keyring only private keys can be kept")
        }
        mutex.withLock {
            val pass =
                password ?: if (hasPassword()) {
                    unlockLocked(prompts).also { opened = null } ?: throw KeyFileLockedException("The key file stayed locked")
                } else {
                    createLocked(prompts)
                }
            val entries = read().toMutableMap()
            entries[alias] = Nip49().encrypt(privKeyHex, pass, logN)
            write(entries)
        }
    }

    suspend fun delete(alias: String): Boolean =
        mutex.withLock {
            val entries = read().toMutableMap()
            if (entries.remove(alias) == null) return@withLock false
            if (entries.isEmpty()) {
                erase()
                password = null
            } else {
                write(entries)
            }
            true
        }

    /**
     * Takes back this run's "Don't save" (Save keys): the next key to keep asks for a password
     * again. A login that already declined keeps its account's choice until it logs in again.
     */
    fun allowKeeping() {
        declined = false
    }

    /** Asks for the password now (Key Backup › Unlock), even after a skip. */
    suspend fun unlock(prompts: KeyStoragePrompts?) {
        mutex.withLock {
            skippedUnlock = false
            if (password == null && hasPassword()) unlockLocked(prompts)
            opened = null
        }
    }

    private suspend fun createLocked(prompts: KeyStoragePrompts?): String {
        if (declined) throw KeyNotKeptException("Keys are not kept on this device")
        val asker = prompts ?: throw SecureStorageException("No OS keyring, and nothing can ask for a password")
        return when (val answer = asker.createPassword()) {
            is NewPasswordAnswer.Password -> {
                answer.password.also { password = it }
            }

            NewPasswordAnswer.DontRemember -> {
                declined = true
                throw KeyNotKeptException("Keys are not kept on this device")
            }
        }
    }

    private suspend fun unlockLocked(prompts: KeyStoragePrompts?): String? {
        if (skippedUnlock) return null
        val asker = prompts ?: return null
        var wrong = false
        while (true) {
            val typed = asker.unlock(wrong)
            if (typed == null) {
                skippedUnlock = true
                return null
            }
            if (opens(typed)) {
                password = typed
                migrateLegacy(typed)
                return typed
            }
            wrong = true
        }
    }

    /** Whether [candidate] opens the file: the first entry decrypts, or the legacy file does. */
    private fun opens(candidate: String): Boolean {
        val sample = read().values.firstOrNull()
        if (sample != null) return runCatching { opened = sample to Nip49().decrypt(sample, candidate) }.isSuccess
        val legacySample = legacyEntries().values.firstOrNull() ?: return false
        return runCatching { legacyDecrypt(legacySample, candidate) }.isSuccess
    }

    private suspend fun migrateLegacy(pass: String) {
        val old = legacyEntries()
        if (old.isEmpty()) return
        try {
            val entries = read().toMutableMap()
            old.forEach { (alias, ciphertext) ->
                val plain = runCatching { legacyDecrypt(ciphertext, pass) }.getOrNull() ?: return@forEach
                if (alias !in entries && plain.length == 64 && Hex.isHex(plain)) {
                    entries[alias] = Nip49().encrypt(plain, pass, logN)
                }
            }
            write(entries)
            // Kept while it holds anything these cannot (a metadata key, a URI): reads fall back to
            // it, and setting it aside would hide those for good.
            if (old.keys.all { it in entries }) retireLegacy()
            Log.d(TAG) { "Moved the private keys out of the old password file" }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not move the keys of the old password file", e)
        }
    }

    /** Every key kept, by alias, as an `ncryptsec`. */
    protected abstract fun read(): Map<String, String>

    /** Replaces what is kept with [entries]. Returns once they are on disk, and throws when they could not be. */
    protected abstract suspend fun write(entries: Map<String, String>)

    /** Keeps nothing any more. */
    protected abstract suspend fun erase()

    /** The ciphertexts of an older format under the same password; none by default. */
    protected open fun legacyEntries(): Map<String, String> = emptyMap()

    protected open fun legacyDecrypt(
        ciphertext: String,
        password: String,
    ): String = error("no legacy cipher")

    /** Sets the older format aside, once everything in it was moved. */
    protected open fun retireLegacy() {}

    private companion object {
        const val TAG = "PasswordKeys"
    }
}
