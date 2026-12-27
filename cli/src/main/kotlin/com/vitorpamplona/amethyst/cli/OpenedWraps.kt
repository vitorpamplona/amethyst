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

import com.vitorpamplona.crypto.chacha.ChaCha20Poly1305
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verifyId
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * What the gift wraps to this account hold, each opened once: opening one costs the signer two
 * decryptions, and a remote signer (NIP-46) a round trip for each, in every amy run.
 *
 * With a local key it lives in memory only: decrypting again is cheap, and no private text is
 * written that the key's passphrase doesn't protect. With a bunker it is also kept in [file]
 * (owner-only), each entry encrypted with [key], which comes from the account's transport key and
 * so is as well protected as the login itself. An entry that key doesn't open is opened again.
 */
class OpenedWraps(
    private val signer: NostrSigner,
    private val file: File? = null,
    private val key: ByteArray? = null,
) {
    /** What a wrap was found to hold; null when it holds no seal, which no later look changes. */
    private class Entry(
        val rumor: Event?,
    )

    private val opened = ConcurrentHashMap<HexKey, Entry>()

    /** The lines of [file] not needed yet, by wrap id. */
    private val sealed: ConcurrentHashMap<HexKey, String> by lazy { readFile() }

    /** The private event in [wrap], its author proven by the seal; null when it can't be opened or holds none. */
    suspend fun open(wrap: GiftWrapEvent): Event? = open(listOf(wrap))[wrap.id]

    /** [open] for many at once, by wrap id, without those that hold nothing for us. */
    suspend fun open(wraps: Collection<GiftWrapEvent>): Map<HexKey, Event> {
        val missing = wraps.distinctBy { it.id }.filter { known(it.id) == null }
        val slots = Semaphore(PARALLEL)
        val fresh =
            coroutineScope {
                missing
                    .map { wrap -> async { slots.withPermit { unwrap(wrap) }?.let { wrap to it } } }
                    .awaitAll()
                    .filterNotNull()
                    // Kept by its id, so only when that id is really this wrap's.
                    .filter { (wrap, _) -> wrap.verifyId() }
            }
        fresh.forEach { (wrap, entry) -> opened[wrap.id] = entry }
        append(fresh.map { (wrap, entry) -> line(wrap.id, entry) })
        return wraps.mapNotNull { wrap -> opened[wrap.id]?.rumor?.let { wrap.id to it } }.toMap()
    }

    /** Forgets every wrap but [wrapIds]: what expired or was deleted from the event store must not stay here. */
    fun retain(wrapIds: Set<HexKey>) {
        opened.keys.retainAll(wrapIds)
        if (file == null || key == null || !sealed.keys.retainAll(wrapIds)) return
        write { SecureFileIO.writeTextAtomic(file, sealed.values.joinToString("") { it + "\n" }) }
    }

    private fun known(id: HexKey): Entry? {
        opened[id]?.let { return it }
        val line = sealed[id] ?: return null
        val entry = read(id, line) ?: return null
        opened[id] = entry
        return entry
    }

    /** Null when the signer could not say, so the next look asks again. */
    private suspend fun unwrap(wrap: GiftWrapEvent): Entry? =
        try {
            Entry((wrap.unwrapThrowing(signer) as? SealEvent)?.unsealThrowing(signer))
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Log.d(TAG) { "could not open the gift wrap ${wrap.id}: ${e.message}" }
            null
        }

    private fun line(
        id: HexKey,
        entry: Entry,
    ): Pair<HexKey, String>? {
        if (key == null) return null
        val nonce = RandomInstance.bytes(NONCE_LENGTH)
        val text =
            entry.rumor
                ?.toJson()
                .orEmpty()
                .encodeToByteArray()
        val blob = nonce + ChaCha20Poly1305.encrypt(text, id.encodeToByteArray(), nonce, key)
        return id to "$id ${Base64.getEncoder().encodeToString(blob)}"
    }

    private fun read(
        id: HexKey,
        line: String,
    ): Entry? =
        try {
            val blob = Base64.getDecoder().decode(line.substring(id.length + 1))
            val text = ChaCha20Poly1305.decrypt(blob.copyOfRange(NONCE_LENGTH, blob.size), id.encodeToByteArray(), blob.copyOfRange(0, NONCE_LENGTH), checkNotNull(key))
            Entry(if (text.isEmpty()) null else Event.fromJson(text.decodeToString()))
        } catch (e: Exception) {
            // Another login's key, or a line cut short.
            Log.d(TAG) { "the kept copy of the gift wrap $id can't be read: ${e.message}" }
            null
        }

    private fun append(lines: List<Pair<HexKey, String>?>) {
        val added = lines.filterNotNull()
        if (file == null || added.isEmpty()) return
        added.forEach { (id, line) -> sealed[id] = line }
        write { SecureFileIO.appendText(file, added.joinToString("") { (_, line) -> line + "\n" }) }
    }

    private fun readFile(): ConcurrentHashMap<HexKey, String> {
        val lines = ConcurrentHashMap<HexKey, String>()
        if (key == null || file == null || !file.exists()) return lines
        write { file.forEachLine { line -> if (line.length > ID_LENGTH && line[ID_LENGTH] == ' ') lines[line.substring(0, ID_LENGTH)] = line } }
        return lines
    }

    /** Losing the kept copy costs decryptions, never a verb's answer. */
    private inline fun write(block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            Log.w(TAG, "could not use $file", e)
        }
    }

    companion object {
        private const val TAG = "OpenedWraps"
        private const val NONCE_LENGTH = 12
        private const val ID_LENGTH = 64

        /** How many wraps a signer is asked to open at a time. */
        private const val PARALLEL = 8

        fun of(
            dataDir: DataDir,
            identity: Identity,
            signer: NostrSigner,
        ): OpenedWraps =
            if (dataDir.hasAccount && identity.bunker != null) {
                val transport = checkNotNull(identity.clientKeyPair().privKey)
                OpenedWraps(signer, File(dataDir.root, "opened-wraps"), sha256("amy opened wraps".encodeToByteArray() + transport))
            } else {
                OpenedWraps(signer)
            }
    }
}
