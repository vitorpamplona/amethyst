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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.awaitCancellation

/**
 * Passes everything to [inner], counting what reaches [sign], and refuses as a NIP-46 bunker or a
 * NIP-55 app would: every NIP-44 decryption while [refuseDecrypt], the next [decryptRefusals]
 * ones, and every signature of a kind in [refuseSignKinds]. A refusal must not reach a sign at
 * all: with those signers every sign is a prompt or a round trip. A signature of a kind in
 * [hangSignKinds] never answers, until the caller is cancelled. [signError] throws what it returns
 * for a signature, as a signer app whose answer cannot be parsed or verified does.
 */
internal class RefusingSigner(
    val inner: NostrSigner,
    var refuseDecrypt: Boolean = false,
    var refuseSignKinds: Set<Int> = emptySet(),
    var hangSignKinds: Set<Int> = emptySet(),
    var signError: (kind: Int, tags: Array<Array<String>>, content: String) -> Exception? = { _, _, _ -> null },
    /** How many of the next NIP-44 decryptions to refuse before passing them on. */
    var decryptRefusals: Int = 0,
    /** What a refused decryption throws: a manual refusal unless a test says otherwise. */
    var decryptRefusal: () -> Exception = { SignerExceptions.ManuallyUnauthorizedException("the user refused to decrypt") },
    /** Runs at every NIP-44 decryption asked for, refused or not, before the answer. */
    var onDecrypt: (ciphertext: String) -> Unit = {},
    /** Whether the signer app could show a prompt now, as a NIP-55 app can only from the foreground. */
    var foreground: Boolean = false,
) : NostrSigner(inner.pubKey) {
    // The state decrypts and signs from its own coroutines on Dispatchers.Default while a test
    // calls it too, so what the fake records is guarded: an unguarded ArrayList.add from two
    // threads threw ArrayIndexOutOfBoundsException, which reached a test as the failure's cause.
    private val lock = KmpLock()

    var signed = 0
        get() = lock.withLock { field }
        private set

    /** How many signatures reached [hangSignKinds] and are waiting. */
    var hanging = 0
        get() = lock.withLock { field }
        private set

    /** The ciphertext of every NIP-44 decryption asked for, refused or not. */
    val decryptAttempts: List<String> get() = lock.withLock { attempts.toList() }
    private val attempts = mutableListOf<String>()

    override fun isWriteable() = true

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        if (kind in refuseSignKinds) throw SignerExceptions.ManuallyUnauthorizedException("the user refused to sign kind $kind")
        signError(kind, tags, content)?.let { throw it }
        if (kind in hangSignKinds) {
            lock.withLock { hanging++ }
            awaitCancellation()
        }
        lock.withLock { signed++ }
        return inner.sign(createdAt, kind, tags, content)
    }

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ) = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String {
        lock.withLock { attempts.add(ciphertext) }
        onDecrypt(ciphertext)
        if (refuseDecrypt) throw decryptRefusal()
        val refused =
            lock.withLock {
                if (decryptRefusals > 0) {
                    decryptRefusals--
                    true
                } else {
                    false
                }
            }
        if (refused) throw decryptRefusal()
        return inner.nip44Decrypt(ciphertext, fromPublicKey)
    }

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey) = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

    override fun hasForegroundSupport() = foreground

    companion object {
        /**
         * What quartz builds when a NIP-46 or NIP-55 signer's answer does not verify: an
         * `IllegalStateException` whose message holds the event's JSON, here with [secrets] in it
         * too. Only for the kinds in [kinds].
         */
        fun failsToVerify(
            kinds: Set<Int>,
            vararg secrets: String,
        ): (Int, Array<Array<String>>, String) -> Exception? =
            { kind, tags, content ->
                if (kind !in kinds) {
                    null
                } else {
                    val json = tags.joinToString(",", "[", "]") { tag -> tag.joinToString(",", "[", "]") { "\"$it\"" } }
                    IllegalStateException("Could not sign: Failed to verify event: {\"kind\":$kind,\"tags\":$json,\"content\":\"$content\",\"note\":\"${secrets.joinToString(" ")}\"}")
                }
            }
    }
}
