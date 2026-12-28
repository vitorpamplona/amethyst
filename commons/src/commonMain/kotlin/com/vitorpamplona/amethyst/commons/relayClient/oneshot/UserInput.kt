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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.utils.Hex
import kotlin.coroutines.cancellation.CancellationException

/** The person an input named, with the [relays] that came with the name: an nprofile's hints or a NIP-05 document's. */
class NamedUser(
    val pubKey: HexKey,
    val relays: Set<NormalizedRelayUrl> = emptySet(),
)

/** An input that names no person. The message says why and never repeats a private key. */
class UnresolvedUser(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

/**
 * A person as someone typed them. The whole input must be the name: quartz's `Nip19Parser` finds a
 * code anywhere in a text, which is right for notes and wrong here, where `~npub1…/friend` names a
 * friend of that key and acting on the key itself would pay, message or follow the wrong person.
 */
object UserInput {
    /** What the error of an input that is no person lists. */
    const val ACCEPTED = "npub, nprofile, 64-hex, name@domain or a bare domain"

    /** The NIP-19 entity [input] is, all of it, after an optional `nostr:` and `@`; null when it is anything else or more. */
    fun codeOrNull(input: String): Entity? {
        val trimmed = input.trim()
        val code = (if (trimmed.startsWith("nostr:", ignoreCase = true)) trimmed.substring(6) else trimmed).removePrefix("@")
        return Nip19Parser.uriToRoute(code)?.takeIf { it.nip19raw.length == code.length }?.entity
    }

    /** The person [input] is by key: 64 hex, an npub or an nprofile. Never an nsec. Needs no network. */
    fun keyOrNull(input: String): NamedUser? {
        val trimmed = input.trim()
        if (Hex.isHexKey(trimmed)) return NamedUser(trimmed.lowercase())
        return when (val entity = codeOrNull(trimmed)) {
            is NPub -> NamedUser(entity.hex)
            is NProfile -> NamedUser(entity.hex, entity.relay.toSet())
            else -> null
        }?.takeIf { Hex.isHexKey(it.pubKey) }
    }

    /** The key of [keyOrNull], or an [UnresolvedUser] that says what [what] takes. */
    fun requireKey(
        input: String,
        what: String,
    ): HexKey = keyOrNull(input)?.pubKey ?: throw UnresolvedUser(refusal(input) ?: "$what takes an npub, nprofile or 64-hex public key, got ${shown(input)}")

    /**
     * The person [input] names, by key or by the NIP-05 address or bare domain (its `_` name) that
     * [nip05] looks up. Keys come first, so they never cost a request.
     */
    suspend fun resolve(
        input: String,
        nip05: INip05Client,
    ): NamedUser {
        keyOrNull(input)?.let { return it }
        refusal(input)?.let { throw UnresolvedUser(it) }
        val id =
            Nip05Id.parseLenient(input.trim().removePrefix("@"))
                ?: throw UnresolvedUser("not a user: ${shown(input)} (takes an $ACCEPTED)")
        return lookUp(id, nip05)
    }

    /** The person [id] names. An unknown name and a failed lookup are told apart in the message. */
    suspend fun lookUp(
        id: Nip05Id,
        nip05: INip05Client,
    ): NamedUser {
        val info =
            try {
                nip05.get(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UnresolvedUser("could not look up ${id.toDisplayValue()}: ${e.cause?.message ?: e.message}", e)
            } ?: throw UnresolvedUser("${id.domain} does not know the name ${id.name}")
        if (!Hex.isHexKey(info.pubkey)) throw UnresolvedUser("${id.domain} gives no valid public key for ${id.name}")
        return NamedUser(info.pubkey.lowercase(), info.relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.toSet())
    }

    /** Whether [input] holds a private key, which no public field may take and no message may repeat. */
    fun isSecret(input: String): Boolean = SECRET.containsMatchIn(input)

    /**
     * Whether [text], which may mention `nsec1` like any other word, holds what looks like an actual key.
     * For anything a relay is sent: a search is kept in its logs.
     */
    fun holdsPrivateKey(text: String): Boolean = WHOLE_SECRET.containsMatchIn(text)

    /** Why [input] is refused before it is looked at any further, or null. */
    fun refusal(input: String): String? = if (isSecret(input)) "that is a private key: name a person by their npub" else null

    /** [input] as an error may repeat it: quoted, cut short, and never a private key. */
    fun shown(input: String): String =
        when {
            isSecret(input) -> "a private key"
            input.length > SHOWN_CHARS -> "'${input.take(SHOWN_CHARS)}…'"
            else -> "'$input'"
        }

    private const val SHOWN_CHARS = 80
    private val WHOLE_SECRET = Regex("(nsec|ncryptsec)1[qpzry9x8gf2tvdw0s3jn54khce6mua7l]{20,}", RegexOption.IGNORE_CASE)
    private val SECRET = Regex("(nsec|ncryptsec)1[qpzry9x8gf2tvdw0s3jn54khce6mua7l]", RegexOption.IGNORE_CASE)
}
