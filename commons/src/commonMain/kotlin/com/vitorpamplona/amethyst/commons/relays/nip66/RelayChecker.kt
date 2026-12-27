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
package com.vitorpamplona.amethyst.commons.relays.nip66

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.RelayDiscoveryEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.tags.RequirementTag
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.tags.SupportedNipTag
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayProber
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.toDiscoveryEventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils

/** What a NIP-66 monitor can ask of a relay. */
enum class Nip66Check(
    val label: String,
) {
    OPEN("open"),
    READ("read"),

    /** Publishes one ephemeral event under a key made for it. */
    WRITE("write"),
    NIP11("nip11"),
}

/** A relay's NIP-11 document: as it was served, and as read. */
class ServedNip11(
    val json: String,
    val info: Nip11RelayInformation,
)

/** What the checks of one relay found. A time is null when it was not asked for or not observed. */
class Nip66Result(
    val relay: NormalizedRelayUrl,
    val reachable: Boolean,
    val openMs: Long?,
    val readMs: Long?,
    val writeMs: Long?,
    /** Whether the relay took the write; null when it was not asked or never answered. */
    val writeAccepted: Boolean?,
    /** The first thing that went wrong, by check. Empty when all of them passed. */
    val problems: Map<Nip66Check, String>,
    /** The unsigned kind 30166, for a monitor to sign. None for a relay that could not be reached. */
    val event: EventTemplate<RelayDiscoveryEvent>?,
)

/**
 * Checks relays as a NIP-66 monitor does and writes down the result as one. [client] must hold no key
 * that answers NIP-42 challenges: signing in would hide that the relay asks for it.
 */
class RelayChecker(
    private val client: INostrClient,
    private val fetchNip11: suspend (NormalizedRelayUrl) -> ServedNip11,
) {
    suspend fun check(
        relay: NormalizedRelayUrl,
        checks: Set<Nip66Check>,
        timeoutMs: Long = TIMEOUT_MS,
        createdAt: Long = TimeUtils.now(),
    ): Nip66Result {
        val prober = RelayProber(client)
        val open = prober.probe(listOf(relay), timeoutMs).verdicts.single()
        if (!open.reachable) {
            return Nip66Result(relay, false, null, null, null, null, mapOf(Nip66Check.OPEN to (open.error?.removePrefix("cannot:") ?: "no answer")), null)
        }
        val problems = LinkedHashMap<Nip66Check, String>()

        // Both run on the socket the probe opened, or their times would include the connection.
        val read = if (Nip66Check.READ in checks) prober.probe(listOf(relay), timeoutMs, filters = RelayProber.readTestFilter()).verdicts.single() else null
        if (read != null && read.rttEoseMs < 0) problems[Nip66Check.READ] = read.error?.removePrefix("closed:") ?: "no answer"

        val write =
            if (Nip66Check.WRITE in checks) {
                // It reads too, which is left out below: without `read` nobody asked for that number.
                prober.readWriteCheck(listOf(relay), NostrSignerInternal(KeyPair()), timeoutMs)[relay]
            } else {
                null
            }
        val accepted = write?.writeAccepted?.let { it || write.writeMessage?.startsWith(MUTE) == true }
        if (write != null && accepted != true) problems[Nip66Check.WRITE] = write.writeMessage ?: "no answer"

        val nip11 =
            if (Nip66Check.NIP11 in checks) {
                runCatching { fetchNip11(relay) }.onFailure { problems[Nip66Check.NIP11] = it.message ?: "could not be read" }.getOrNull()
            } else {
                null
            }

        // A refused read says as much about sign-in as a refused probe, so the event gets whichever saw it.
        val seen = if (read?.error?.startsWith("closed:") == true) read else open
        val measured =
            RelayProber.ReadWriteVerdict(
                relay = relay,
                rttReadMs = if (read != null && Nip66Check.READ !in problems) read.rttEoseMs else -1,
                rttWriteMs = write?.rttWriteMs ?: -1,
                writeAccepted = accepted,
                writeMessage = write?.writeMessage,
            )
        val verdict = RelayProber.Verdict(relay, true, open.rttOpenMs, open.rttEoseMs, seen.error)
        val event = verdict.toDiscoveryEventTemplate(createdAt, measured).withClaims(nip11, readWorked = measured.rttReadMs >= 0, writeAccepted = accepted == true)
        return Nip66Result(
            relay = relay,
            reachable = true,
            openMs = open.rttOpenMs.takeIf { it >= 0 },
            readMs = measured.rttReadMs.takeIf { it >= 0 },
            writeMs = measured.rttWriteMs.takeIf { it >= 0 },
            writeAccepted = accepted,
            problems = problems,
            event = event,
        )
    }

    companion object {
        const val TIMEOUT_MS = 7_000L

        /** NIP-01: the event was accepted, and nobody is subscribed to hear an ephemeral one. */
        private const val MUTE = "mute:"
        private const val TOPIC = "t"

        /**
         * This event with what [nip11] says about the relay. Those are the relay's own words, so one that
         * the checks contradict or already settled is left out: an unknown key that could write has shown
         * there is no sign-in, no proof of work and no restriction on writing.
         */
        internal fun EventTemplate<RelayDiscoveryEvent>.withClaims(
            nip11: ServedNip11?,
            readWorked: Boolean,
            writeAccepted: Boolean,
        ): EventTemplate<RelayDiscoveryEvent> {
            if (nip11 == null) return this
            val settled = tags.mapNotNullTo(HashSet()) { RequirementTag.parse(it)?.value }
            val claims =
                RequirementTag.fromNip11(nip11.info.limitation).filter { claim ->
                    val refuted =
                        !claim.negated &&
                            when (claim.value) {
                                RequirementTag.AUTH -> readWorked || writeAccepted
                                RequirementTag.POW, RequirementTag.WRITES, RequirementTag.PAYMENT -> writeAccepted
                                else -> false
                            }
                    claim.value !in settled && !refuted
                }
            // Tags are written by hand where the document has text: `FE` is a NIP and not a number.
            val nips =
                nip11.info.supported_nips
                    .orEmpty()
                    .distinct()
                    .map { arrayOf(SupportedNipTag.TAG_NAME, it) }
            val topics =
                nip11.info.tags
                    .orEmpty()
                    .distinct()
                    .map { arrayOf(TOPIC, it) }
            return EventTemplate(createdAt, kind, tags + nips + topics + RequirementTag.assemble(claims), nip11.json)
        }
    }
}
