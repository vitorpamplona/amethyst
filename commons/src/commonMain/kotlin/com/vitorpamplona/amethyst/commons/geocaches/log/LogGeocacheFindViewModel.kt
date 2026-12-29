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
package com.vitorpamplona.amethyst.commons.geocaches.log

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheFindProof
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheProof
import com.vitorpamplona.amethyst.commons.geocaches.actions.GeocacheTemplates
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.Dispatchers

/** What the scanned code turned out to be. Each state is a different sentence to the user. */
enum class ScanOutcome {
    NONE,
    VERIFIED,
    NOT_A_KEY,
    WRONG_CACHE,
}

/**
 * The found-log composer's state. The verification secret it is handed goes straight to
 * [GeocacheFindProof], which is the one place in Amethyst that handles it.
 *
 * The threat model is worth stating because it is unusual: the key arrives by pointing a camera
 * at an object in the physical world, which means it is attacker-controlled input that the user
 * has been socially engineered into trusting. So:
 *
 * - it is parsed defensively (hex or nsec, exactly 32 bytes, non-zero) before it touches crypto;
 * - it is used for exactly one signature, on [Dispatchers.Default], through a throwaway
 *   signer that is not retained anywhere;
 * - it is never written to state, never logged, never persisted, and the local reference is
 *   dropped as soon as the 7517 exists;
 * - the resulting 7517 is validated against the listing before it is shown as proof, so a code
 *   from a *different* cache reads as a mistake rather than silently producing a log that every
 *   other client will reject.
 */
class LogGeocacheFindViewModel :
    ViewModel(),
    IExpiration {
    private lateinit var account: Account

    val message = mutableStateOf("")
    val missionAnswer = mutableStateOf("")
    val images = mutableStateListOf<String>()
    val isUploading = mutableStateOf(false)
    val isPublishing = mutableStateOf(false)
    val scanOutcome = mutableStateOf(ScanOutcome.NONE)

    /** Content warning (NIP-36): on, readers see [contentWarningDescription] before the log opens. */
    var wantsToMarkAsSensitive by mutableStateOf(false)
    var contentWarningDescription by mutableStateOf("")

    /** Expiration (NIP-40): on, relays drop the log at [expirationDate]. */
    var wantsExpirationDate by mutableStateOf(false)
    override var expirationDate by mutableLongStateOf(TimeUtils.oneDayAhead())

    fun toggleMarkAsSensitive() {
        wantsToMarkAsSensitive = !wantsToMarkAsSensitive
    }

    fun toggleExpirationDate() {
        wantsExpirationDate = !wantsExpirationDate
        if (wantsExpirationDate) {
            expirationDate = TimeUtils.oneDayAhead()
        }
    }

    fun activeOptionCount(): Int = listOf(wantsToMarkAsSensitive, wantsExpirationDate).count { it }

    /**
     * The signed proof, not the key. A [GeocacheVerificationEvent] is already public — it is
     * meant to be embedded in the log and read by everyone — so holding it costs nothing, while
     * holding the key that made it would be the whole problem.
     */
    private var verification: GeocacheVerificationEvent? = null

    private var cacheAddress: Address? = null

    fun init(
        account: Account,
        address: Address,
    ) {
        if (!::account.isInitialized) this.account = account
        cacheAddress = address
    }

    fun listing(): GeocacheListingEvent? = cacheAddress?.let { LocalCache.addressables.get(it)?.event as? GeocacheListingEvent }

    fun hasProof() = verification != null

    fun isValid() = message.value.isNotBlank() || images.isNotEmpty() || hasProof()

    /**
     * Turns a scanned string into a verification event for this cache, or explains why it could
     * not.
     *
     * Returns without retaining anything on every failure path — an unparseable code leaves no
     * trace, and a code for the wrong cache leaves the *proof* discarded rather than attached to
     * a log that would be rejected downstream.
     */
    suspend fun consumeScannedCode(scanned: String?) {
        val listing = listing()
        if (listing == null) {
            scanOutcome.value = ScanOutcome.NOT_A_KEY
            return
        }

        when (val proof = GeocacheFindProof.prove(scanned, listing, account.userProfile().pubkeyHex)) {
            is GeocacheProof.Verified -> {
                verification = proof.event
                scanOutcome.value = ScanOutcome.VERIFIED
            }

            // The signature is only proof if it holds up against *this* listing.
            GeocacheProof.WrongCache -> {
                verification = null
                scanOutcome.value = ScanOutcome.WRONG_CACHE
            }

            GeocacheProof.NotAKey -> {
                scanOutcome.value = ScanOutcome.NOT_A_KEY
            }
        }
    }

    suspend fun uploadImage(
        uri: MediaUri,
        mimeType: String?,
        uploader: MediaUploader,
    ): Boolean {
        if (!::account.isInitialized) return false
        isUploading.value = true
        try {
            val result =
                UploadOrchestrator().upload(
                    uri = uri,
                    mimeType = mimeType,
                    alt = null,
                    contentWarningReason = null,
                    compressionQuality = CompressorQuality.MEDIUM,
                    server = account.settings.defaultFileServer,
                    account = account,
                    uploader = uploader,
                )
            val url =
                ((result as? UploadingState.Finished)?.result as? UploadOrchestrator.OrchestratorResult.ServerResult)?.url
            url?.let { images.add(it) }
            return url != null
        } finally {
            isUploading.value = false
        }
    }

    /** Publishes the 7516, built by [GeocacheTemplates.found]. */
    suspend fun publish(): Boolean {
        val listing = listing() ?: return false
        if (!isValid()) return false

        isPublishing.value = true
        try {
            val template =
                GeocacheTemplates.found(
                    listing = listing,
                    message = message.value,
                    missionAnswer = missionAnswer.value,
                    verification = verification,
                    images = images.toList(),
                    contentWarning = if (wantsToMarkAsSensitive) contentWarningDescription else null,
                    expiration = if (wantsExpirationDate) expirationDate else null,
                )

            // The cache names where finders should log. Honouring that is what keeps the
            // thread together for someone reading the cache on a different relay set.
            return runCatchingCancellable {
                account.signAndSendPrivatelyOrBroadcast(template) { listing.logRelays().ifEmpty { null } }
            }.isSuccess
        } finally {
            isPublishing.value = false
        }
    }
}
