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
package com.vitorpamplona.amethyst.commons.video.hls

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.resolveHttpUrl
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the low-latency HLS streams AVFoundation refuses, so only those take the loopback relay's
 * plain-HLS rewrite and every other stream plays direct, keeping low latency and AirPlay (a TV
 * can't reach the phone's 127.0.0.1).
 *
 * AVFoundation drops every variant whose parts run past their target (RFC 8216bis 4.4.4.9: a
 * Partial Segment's duration must not exceed PART-TARGET) and then the stream, where other players
 * shrug: zap.stream's parts run 0.52 s against a PART-TARGET of 0.5. The check reads the playlist
 * and, for a multivariant one, its first variant and first rendition, the way the player would.
 *
 * A verdict is kept per URL for [TTL_SECONDS]. A check that can't finish (no answer, not a
 * playlist, slower than [TIMEOUT_MS]) says the stream is fine and isn't kept: playing direct is
 * what happened before, and the next play asks again.
 */
class HlsPartTargetCheck(
    /** Fetches a playlist: its text and the URL it really came from, or null when it is not one. */
    private val fetch: suspend (url: String) -> Fetched?,
) {
    data class Fetched(
        val body: String,
        val url: String,
    )

    private val lock = KmpLock()

    // URL to (refused, checked at), the oldest first. Guarded by [lock].
    private val verdicts = LinkedHashMap<String, Pair<Boolean, Long>>()

    /** Whether AVFoundation would refuse the HLS stream at [url] as it is. */
    suspend fun refusedByAvFoundation(url: String): Boolean {
        val now = TimeUtils.now()
        lock.withLock { verdicts[url] }?.let { (refused, at) -> if (now - at < TTL_SECONDS) return refused }
        val refused =
            try {
                withTimeoutOrNull(TIMEOUT_MS) { check(url) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return false
        lock.withLock {
            verdicts.remove(url)
            verdicts[url] = refused to now
            while (verdicts.size > MAX_KEPT) verdicts.remove(verdicts.keys.first())
        }
        return refused
    }

    // Null when it could not tell.
    private suspend fun check(url: String): Boolean? {
        val top = fetch(url) ?: return null
        if (LOW_LATENCY in top.body) return partsOverrunTarget(top.body)
        val children = firstChildren(top.body, top.url)
        if (children.isEmpty()) return false
        val fetched = coroutineScope { children.map { async { fetch(it) } }.awaitAll() }
        if (fetched.all { it == null }) return null
        return fetched.any { it != null && partsOverrunTarget(it.body) }
    }

    companion object {
        const val TTL_SECONDS = 10 * 60L
        const val TIMEOUT_MS = 4_000L
        private const val MAX_KEPT = 256

        private const val LOW_LATENCY = "#EXT-X-PART-INF:"
        private val partTarget = Regex("""PART-TARGET=([0-9]+(?:\.[0-9]+)?)""")
        private val partDuration = Regex("""[:,]DURATION=([0-9]+(?:\.[0-9]+)?)""")
        private val uriAttribute = Regex("""[:,]URI="([^"]*)"""")

        /** Whether a media playlist names a part longer than its PART-TARGET. */
        fun partsOverrunTarget(playlist: String): Boolean {
            var target: Double? = null
            var overrun = false
            playlist.lineSequence().forEach { raw ->
                val line = raw.trimEnd('\r')
                when {
                    line.startsWith(LOW_LATENCY) -> {
                        target =
                            partTarget
                                .find(line)
                                ?.groupValues
                                ?.get(1)
                                ?.toDoubleOrNull()
                    }

                    line.startsWith("#EXT-X-PART:") -> {
                        val duration =
                            partDuration
                                .find(line)
                                ?.groupValues
                                ?.get(1)
                                ?.toDoubleOrNull()
                        val limit = target
                        if (duration != null && limit != null && duration > limit) overrun = true
                    }
                }
            }
            return overrun
        }

        /**
         * The playlists of a multivariant playlist the player opens first: its first variant and
         * its first rendition, resolved against [base]. Empty for a media playlist.
         */
        fun firstChildren(
            playlist: String,
            base: String,
        ): List<String> {
            var variant: String? = null
            var rendition: String? = null
            var nextIsVariant = false
            for (raw in playlist.lineSequence()) {
                val line = raw.trimEnd('\r').trim()
                when {
                    line.isEmpty() -> {}

                    line.startsWith("#EXT-X-STREAM-INF") -> {
                        nextIsVariant = variant == null
                    }

                    line.startsWith("#EXT-X-MEDIA:") -> {
                        if (rendition == null) rendition = uriAttribute.find(line)?.groupValues?.get(1)
                    }

                    line.startsWith("#") -> {}

                    nextIsVariant -> {
                        variant = line
                        nextIsVariant = false
                    }
                }
                if (variant != null && rendition != null) break
            }
            return listOfNotNull(variant, rendition).mapNotNull { resolveHttpUrl(base, it) }.distinct()
        }
    }
}
