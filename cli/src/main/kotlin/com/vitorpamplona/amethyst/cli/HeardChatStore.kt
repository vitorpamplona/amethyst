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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * What this account recently heard (and said) in chats whose messages relays pass on but never
 * store: ephemeral rooms (kind 23333) and location channels (20000). The apps hold them in memory
 * while they run; amy runs once per command, so without this nothing it heard could be listed,
 * answered or reacted to. One owner-only file per chat under `<account>/heard-chats/`, the newest
 * [MAX_PER_CHAT] of the last day.
 */
class HeardChatStore(
    dataDir: DataDir,
) {
    /** Without an account there is no directory to keep it in. */
    private val dir = if (dataDir.hasAccount) File(dataDir.root, "heard-chats") else null

    private fun fileOf(chat: String): File? = dir?.let { File(it, sha256(chat.encodeToByteArray()).toHexKey().take(32) + ".jsonl") }

    /** What was heard in [chat] with the relay that sent it, oldest first. */
    fun read(chat: String): List<Pair<NormalizedRelayUrl?, Event>> {
        val file = fileOf(chat)?.takeIf { it.exists() } ?: return emptyList()
        val now = TimeUtils.now()
        return file
            .readLines()
            .mapNotNull { line ->
                val space = line.indexOf(' ')
                if (space < 0) return@mapNotNull null
                val event = Event.fromJsonOrNull(line.substring(space + 1)) ?: return@mapNotNull null
                RelayUrlNormalizer.normalizeOrNull(line.substring(0, space)) to event
            }.filter { it.second.createdAt in now - TimeUtils.ONE_DAY..now + MAX_AHEAD_SECS }
    }

    /** Adds [heard] to [chat]. Callers pass verified events only. */
    fun add(
        chat: String,
        heard: Collection<Pair<NormalizedRelayUrl, Event>>,
    ) {
        val file = fileOf(chat) ?: return
        val latest = TimeUtils.now() + MAX_AHEAD_SECS
        val believable = heard.filter { it.second.createdAt <= latest }
        if (believable.isEmpty()) return
        try {
            SecureFileIO.secureMkdirs(file.parentFile)
            // Another amy listening to the same chat reads, merges and writes this file too.
            locked(file.parentFile) {
                val kept =
                    (read(chat) + believable)
                        .distinctBy { it.second.id }
                        .sortedBy { it.second.createdAt }
                        .takeLast(MAX_PER_CHAT)
                SecureFileIO.writeTextAtomic(file, kept.joinToString("\n", postfix = "\n") { (relay, event) -> "${relay?.url ?: "-"} ${event.toJson()}" })
            }
        } catch (e: IOException) {
            Log.w("HeardChatStore", "could not keep what was heard in $chat", e)
        }
    }

    /** One writer at a time, in this process (a file lock is held per JVM) and across processes. */
    private fun locked(
        dir: File,
        write: () -> Unit,
    ) = synchronized(LOCK) {
        RandomAccessFile(File(dir, ".lock"), "rw").use { file -> file.channel.lock().use { write() } }
    }

    companion object {
        const val MAX_PER_CHAT = 500

        /**
         * How far ahead of this clock a message may be dated. Anyone can post in these rooms, and the
         * newest are kept: enough of them dated next year would push out everything said today.
         */
        const val MAX_AHEAD_SECS = 15L * TimeUtils.ONE_MINUTE

        private val LOCK = Any()
    }
}
