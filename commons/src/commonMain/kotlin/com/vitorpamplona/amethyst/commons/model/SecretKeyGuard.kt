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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.utils.Log

private const val NSEC_PREFIX = "nsec1"

/** `nsec1`, the 52 characters of a 32-byte key and the 6 of the checksum. */
private const val NSEC_LENGTH = 63

private const val SECRET_KEY_BYTES = 32

private const val HEX_KEY_LENGTH = 64

/**
 * True when a private key (a bech32 `nsec1…` whose checksum is right) is anywhere in [text], in any
 * case and glued to anything. A placeholder such as `nsec1...` or a mistyped key is not one, nor is
 * an encrypted `ncryptsec1…`. Bare hex is never flagged here: it could as well be an event id.
 */
fun containsSecretKey(text: CharSequence): Boolean {
    var at = text.indexOf(NSEC_PREFIX, ignoreCase = true)
    while (at >= 0) {
        val end = at + NSEC_LENGTH
        if (end > text.length) return false
        // Lowercased: anyone can read a key whose case was mangled.
        if (Bech32.decodeBytesOrNull(text.substring(at, end).lowercase(), "nsec")?.size == SECRET_KEY_BYTES) return true
        at = text.indexOf(NSEC_PREFIX, at + NSEC_PREFIX.length, ignoreCase = true)
    }
    return false
}

/**
 * True when any of [texts] holds a private key: any nsec ([containsSecretKey]), or this account's
 * own key in hex, which can only be compared when the key is on this device.
 */
fun NostrSigner.leaksSecretKey(vararg texts: CharSequence): Boolean = leaksSecretKey(texts.asList())

private fun NostrSigner.leaksSecretKey(texts: List<CharSequence>): Boolean {
    if (texts.any { containsSecretKey(it) }) return true
    if (texts.none { it.length >= HEX_KEY_LENGTH }) return false
    val ownKey = localPrivKeyOrNull()?.toHexKey() ?: return false
    return texts.any { it.contains(ownKey, ignoreCase = true) }
}

/** [leaksSecretKey] for everything readable in an event: its content and its tags. */
fun NostrSigner.leaksSecretKey(
    tags: Array<Array<String>>,
    content: String,
): Boolean = leaksSecretKey(content) || leaksSecretKey(tags.flatMap { it.asList() })

/**
 * Throws [UserNoticeException] ([NoteActionNotice.ContainsSecretKey]) when any of [texts] holds a
 * private key. A composer calls it before it clears itself, so the user keeps the text to fix.
 */
fun NostrSigner.refuseSecretKey(vararg texts: CharSequence) {
    if (leaksSecretKey(*texts)) throwSecretKeyRefusal()
}

/** [refuseSecretKey] for everything readable in an event: its content and its tags. */
fun NostrSigner.refuseSecretKey(
    tags: Array<Array<String>>,
    content: String,
) {
    if (leaksSecretKey(tags, content)) throwSecretKeyRefusal()
}

/** [refuseSecretKey] for a [template] about to be mined, sealed, saved as a draft or signed. */
fun NostrSigner.refuseSecretKey(template: EventTemplate<out Event>) = refuseSecretKey(template.tags, template.content)

private fun throwSecretKeyRefusal(): Nothing {
    // Never the text, nor where the key was in it.
    Log.w("SecretKeyGuard", "Refused to sign or send a text that contains a secret key")
    throw UserNoticeException(NoteActionNotice.ContainsSecretKey)
}

/**
 * The account signer's last check: refuses to sign an event whose content or tags hold a private key
 * ([refuseSecretKey]), before [inner], maybe a remote signer reached over relays, sees it. Every
 * event the account signs goes through here, whichever screen wrote it.
 *
 * Only what gets signed in the clear is checked. Encryption passes through untouched, because
 * settings, wallets, backups and other apps' messages may store keys on purpose; code that encrypts
 * what the user typed (a direct message, a draft, a group message) calls [refuseSecretKey] itself.
 */
class SecretKeyGuardSigner(
    override val inner: NostrSigner,
) : NostrSigner(inner.pubKey),
    ForwardingNostrSigner {
    override fun isWriteable(): Boolean = inner.isWriteable()

    override suspend fun <T : Event> sign(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): T {
        if (kind !in NOT_WRITTEN_BY_THE_USER) refuseSecretKey(tags, content)
        return inner.sign(createdAt, kind, tags, content)
    }

    override fun finalTags(tags: Array<Array<String>>): Array<Array<String>> = inner.finalTags(tags)

    override suspend fun nip04Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = inner.nip04Encrypt(plaintext, toPublicKey)

    override suspend fun nip04Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = inner.nip04Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44Encrypt(
        plaintext: String,
        toPublicKey: HexKey,
    ): String = inner.nip44Encrypt(plaintext, toPublicKey)

    override suspend fun nip44Decrypt(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = inner.nip44Decrypt(ciphertext, fromPublicKey)

    override suspend fun nip44DecryptOnce(
        ciphertext: String,
        fromPublicKey: HexKey,
    ): String = inner.nip44DecryptOnce(ciphertext, fromPublicKey)

    override suspend fun decryptZapEvent(event: ZapRequestEvent): PrivateZapEvent = inner.decryptZapEvent(event)

    override suspend fun deriveKey(nonce: HexKey): HexKey = inner.deriveKey(nonce)

    override suspend fun signPsbt(psbtHex: String): String = inner.signPsbt(psbtHex)

    override fun supportsSilentPayments(): Boolean = inner.supportsSilentPayments()

    override suspend fun silentPaymentEcdhShare(scanKey: ByteArray): ByteArray = inner.silentPaymentEcdhShare(scanKey)

    override fun hasForegroundSupport(): Boolean = inner.hasForegroundSupport()

    companion object {
        /**
         * Kinds that only carry text of someone else: a repost or an approval holds the whole
         * public event it is about, and a relay login the challenge the relay chose.
         */
        private val NOT_WRITTEN_BY_THE_USER =
            setOf(RepostEvent.KIND, GenericRepostEvent.KIND, CommunityPostApprovalEvent.KIND, RelayAuthEvent.KIND)
    }
}
