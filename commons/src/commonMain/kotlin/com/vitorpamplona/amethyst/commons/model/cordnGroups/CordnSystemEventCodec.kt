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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Hex

/**
 * The on-disk form of a room's [CordnSystemEvent]s: a version line, then one line per event,
 * tab-separated: a type letter (`A` added, `R` removed, `N` renamed, `D` admins changed), the cursor, the member (or
 * the new name as hex of its UTF-8 bytes, so a tab or a newline in it cannot break the line) and
 * the committer, empty when unknown. `D` has no third field (empty).
 *
 * A persisted format, so a change to it is a new version line that [decode] still reads beside
 * this one. A line it cannot read is skipped, not fatal: one bad row costs that row.
 */
object CordnSystemEventCodec {
    private const val VERSION_LINE = "cordn-system-events 1"

    fun encode(events: List<CordnSystemEvent>): ByteArray =
        buildString {
            append(VERSION_LINE)
            events.forEach { event ->
                append('\n')
                when (event) {
                    is CordnSystemEvent.MemberAdded -> append("A\t").append(event.cursor).append('\t').append(event.member)
                    is CordnSystemEvent.MemberRemoved -> append("R\t").append(event.cursor).append('\t').append(event.member)
                    is CordnSystemEvent.Renamed -> append("N\t").append(event.cursor).append('\t').append(Hex.encode(event.name.encodeToByteArray()))
                    is CordnSystemEvent.AdminsChanged -> append("D\t").append(event.cursor).append('\t')
                }
                append('\t').append(event.by.orEmpty())
            }
        }.encodeToByteArray()

    /** The rows in [bytes]; none when they are in a version this build cannot read ([decodeOrNull]). */
    fun decode(bytes: ByteArray): List<CordnSystemEvent> = decodeOrNull(bytes).orEmpty()

    /** The rows in [bytes], or null when their version line is not one this build reads. */
    fun decodeOrNull(bytes: ByteArray): List<CordnSystemEvent>? {
        val lines = bytes.decodeToString().split('\n')
        if (lines.firstOrNull() != VERSION_LINE) return null
        return lines.drop(1).mapNotNull(::decodeLine)
    }

    /**
     * What to write so the file holds [recorded] beside the rows already [saved] (null: no file
     * yet), or null when nothing should be written: every row is there already, or [saved] is in
     * a version this build cannot read, which a newer build wrote and replacing would lose.
     */
    fun mergeForWrite(
        saved: ByteArray?,
        recorded: List<CordnSystemEvent>,
    ): ByteArray? {
        val existing = if (saved == null) emptyList() else decodeOrNull(saved) ?: return null
        val merged = (existing + recorded).distinct().sortedBy { it.cursor }
        return if (merged.size == existing.size) null else encode(merged)
    }

    private fun decodeLine(line: String): CordnSystemEvent? {
        val parts = line.split('\t')
        if (parts.size != 4) return null
        val cursor = parts[1].toLongOrNull() ?: return null
        val by: HexKey? = parts[3].takeIf { Hex.isHexKey(it) }
        return when (parts[0]) {
            "A" -> parts[2].takeIf { Hex.isHexKey(it) }?.let { CordnSystemEvent.MemberAdded(cursor, it, by) }
            "R" -> parts[2].takeIf { Hex.isHexKey(it) }?.let { CordnSystemEvent.MemberRemoved(cursor, it, by) }
            "D" -> CordnSystemEvent.AdminsChanged(cursor, by)
            "N" -> runCatching { Hex.decode(parts[2]).decodeToString() }.getOrNull()?.let { CordnSystemEvent.Renamed(cursor, it, by) }
            else -> null
        }
    }
}
