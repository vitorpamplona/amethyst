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
package com.vitorpamplona.amethyst.commons.calendars.create

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.composer.EditedEvent
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.parseIsoDateToUnixSeconds
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.service.uploads.CompressorQuality
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.utils.TimeUtils

class NewCalendarEventViewModel :
    ViewModel(),
    IExpiration {
    private lateinit var account: Account

    val isAllDay = mutableStateOf(false)
    val title = mutableStateOf("")
    val summary = mutableStateOf("")
    val location = mutableStateOf("")
    val imageUrl = mutableStateOf("")
    val hashtags = mutableStateOf("") // comma-separated

    /** Start instant in epoch seconds. 0 means unset; the create screen guards against publishing without a real value. */
    val startSeconds = mutableStateOf(0L)
    val endSeconds = mutableStateOf(0L)

    val isPublishing = mutableStateOf(false)
    val isUploadingImage = mutableStateOf(false)

    /** Participant pubkeys to embed as `p` tags on the published event. */
    val participants = mutableStateListOf<String>()

    /** Content warning (NIP-36): on, readers see [contentWarningDescription] before the appointment opens. */
    var wantsToMarkAsSensitive by mutableStateOf(false)
    var contentWarningDescription by mutableStateOf("")

    /**
     * Expiration (NIP-40): on, relays drop the appointment at [expirationDate]. Not the
     * appointment's own end ([endSeconds]): an event can end tonight and stay listed.
     */
    var wantsExpirationDate by mutableStateOf(false)
    override var expirationDate by mutableLongStateOf(TimeUtils.oneDayAhead())

    /**
     * In edit mode [publish] preserves the event's d-tag and kind so the broadcast replaces an
     * existing addressable appointment instead of minting a new one. The UI also locks the
     * all-day toggle in edit mode — switching kinds mid-edit would leave a stale event under
     * the original kind/d-tag combination.
     */
    private val edited = EditedEvent({ it.takeIf { it is CalendarTimeSlotEvent || it is CalendarDateSlotEvent } })

    /** Which clock each time of the form is on: the device's, or an edited event's own. */
    val zones = mutableStateOf(AppointmentZones())

    val isEditing: Boolean
        get() = edited.isEditing

    fun init(account: Account) {
        if (::account.isInitialized) return
        this.account = account
    }

    /**
     * Pre-populate from an existing appointment for edit mode. Idempotent: a recomposition that
     * calls this again is a no-op. Only the author of the appointment should reach this path —
     * the screen guards via UI affordance, but [publish] will also produce an unsigned event if
     * the current account doesn't own the address.
     */
    fun loadForEdit(
        account: Account,
        kind: Int,
        pubKeyHex: String,
        dTag: String,
    ) {
        init(account)
        val existing = edited.open(Address(kind, pubKeyHex, dTag)) ?: return

        when (existing) {
            is CalendarTimeSlotEvent -> {
                isAllDay.value = false
                zones.value = AppointmentZones(CalendarTemplates.scheduleOf(existing) as? CalendarTemplates.Schedule.Timed)
                title.value = existing.title().orEmpty()
                summary.value = existing.summary().orEmpty().ifBlank { existing.content }
                location.value = existing.location().orEmpty()
                imageUrl.value = existing.image().orEmpty()
                hashtags.value = existing.hashtags().joinToString(", ")
                startSeconds.value = existing.start() ?: 0L
                endSeconds.value = existing.end() ?: 0L
                participants.clear()
                participants.addAll(existing.participants().map { it.pubKey })
            }

            is CalendarDateSlotEvent -> {
                isAllDay.value = true
                title.value = existing.title().orEmpty()
                summary.value = existing.summary().orEmpty().ifBlank { existing.content }
                location.value = existing.location().orEmpty()
                imageUrl.value = existing.image().orEmpty()
                hashtags.value = existing.hashtags().joinToString(", ")
                startSeconds.value = parseIsoDateToUnixSeconds(existing.start()) ?: 0L
                endSeconds.value = parseIsoDateToUnixSeconds(existing.end()) ?: 0L
                participants.clear()
                participants.addAll(existing.participants().map { it.pubKey })
            }
        }
        loadOptions(existing)
    }

    /** An edit keeps the appointment's content warning and expiration unless the user turns them off. */
    private fun loadOptions(existing: Event) {
        if (existing.isSensitive()) {
            wantsToMarkAsSensitive = true
            contentWarningDescription = existing.contentWarningReason().orEmpty()
        }
        existing.expiration()?.let {
            wantsExpirationDate = true
            expirationDate = it
        }
    }

    fun toggleMarkAsSensitive() {
        wantsToMarkAsSensitive = !wantsToMarkAsSensitive
    }

    fun toggleExpirationDate() {
        wantsExpirationDate = !wantsExpirationDate
        if (wantsExpirationDate) {
            expirationDate = defaultExpiration(TimeUtils.now(), startSeconds.value, endSeconds.value)
        }
    }

    fun activeOptionCount(): Int = listOf(wantsToMarkAsSensitive, wantsExpirationDate).count { it }

    fun isValid(): Boolean = title.value.isNotBlank() && startSeconds.value > 0L

    fun isEndAfterStart(): Boolean = endSeconds.value == 0L || endSeconds.value >= startSeconds.value

    fun addParticipant(pubKeyHex: String) {
        val trimmed = pubKeyHex.trim()
        if (trimmed.isBlank() || trimmed in participants) return
        participants.add(trimmed)
    }

    fun removeParticipant(pubKeyHex: String) {
        participants.remove(pubKeyHex)
    }

    /**
     * Picks a single image from the gallery → uploads to the user's default file server →
     * writes the resulting URL into [imageUrl]. Returns true on success so the screen can
     * surface a toast on failure. Wraps [UploadOrchestrator.upload] with sensible defaults
     * (MEDIUM quality, strip metadata, no content warning) so the calendar create screen
     * doesn't have to drag in NewMediaModel's full surface area.
     */
    suspend fun uploadAndSetImage(
        uri: MediaUri,
        mimeType: String?,
        uploader: MediaUploader,
    ): Boolean {
        if (!::account.isInitialized) return false
        isUploadingImage.value = true
        try {
            val server = account.settings.defaultFileServer
            val result =
                UploadOrchestrator().upload(
                    uri = uri,
                    mimeType = mimeType,
                    alt = title.value.ifBlank { null },
                    contentWarningReason = null,
                    compressionQuality = CompressorQuality.MEDIUM,
                    server = server,
                    account = account,
                    uploader = uploader,
                )
            val serverResult =
                (result as? UploadingState.Finished)?.result as? UploadOrchestrator.OrchestratorResult.ServerResult
            return serverResult?.url?.also { imageUrl.value = it } != null
        } finally {
            isUploadingImage.value = false
        }
    }

    suspend fun publish(): Boolean {
        if (!isValid() || !isEndAfterStart() || edited.isMissing) return false
        isPublishing.value = true
        try {
            val parsedHashtags =
                hashtags.value
                    .split(',', '\n', ' ')
                    .map { it.trim().trimStart('#') }
                    .filter { it.isNotBlank() }
            // The newest version we hold, so an edit keeps what the form doesn't show.
            val original = edited.newest()
            val end = endSeconds.value.takeIf { it > 0L }

            account.signAndComputeBroadcast(
                CalendarTemplates.appointment(
                    details =
                        CalendarTemplates.Appointment(
                            title = title.value,
                            summary = summary.value,
                            imageUrl = imageUrl.value,
                            // The form edits the first location; an event may list more.
                            locations =
                                listOf(location.value) +
                                    original
                                        ?.let { CalendarTemplates.detailsOf(it) }
                                        ?.locations
                                        .orEmpty()
                                        .drop(1),
                            hashtags = parsedHashtags,
                            participants = participants.toList(),
                            contentWarning = if (wantsToMarkAsSensitive) contentWarningDescription else null,
                            expiration = if (wantsExpirationDate) expirationDate else null,
                        ),
                    schedule =
                        if (isAllDay.value) {
                            CalendarTemplates.Schedule.AllDay(toIsoDate(startSeconds.value), end?.let { toIsoDate(it) })
                        } else {
                            zones.value.schedule(startSeconds.value, end)
                        },
                    original = original,
                ),
            )
            return true
        } finally {
            isPublishing.value = false
        }
    }

    companion object {
        /**
         * Where expiration starts when turned on: a day after the appointment ends (or starts, with
         * no end), so relays don't drop it before it happens, and never sooner than a day from [now].
         * 0 is an unset [start] or [end].
         */
        fun defaultExpiration(
            now: Long,
            start: Long,
            end: Long,
        ): Long = maxOf(now, start, end) + TimeUtils.ONE_DAY
    }
}

// 31922 uses calendar-date strings; format the user's local date.
private fun toIsoDate(epochSeconds: Long): String = SearchDate.civilFromDays(LocalClock.epochDayCounter().epochDay(epochSeconds)).ymd()
