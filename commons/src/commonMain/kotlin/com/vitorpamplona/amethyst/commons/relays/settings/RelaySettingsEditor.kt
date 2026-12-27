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
package com.vitorpamplona.amethyst.commons.relays.settings

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.util.ownNotice
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class RelayEditKind { ADDED, REMOVED, REPLACED, MOVED, DEFAULTS, BLOCKED, UNBLOCKED }

/** The last thing the user changed, for the message that offers to undo it. */
@Immutable
data class RelayEdit(
    val id: Long,
    val kind: RelayEditKind,
    /** The relay added, removed, blocked or, for [RelayEditKind.REPLACED], taken out. */
    val relay: NormalizedRelayUrl?,
    /** The relay that took [relay]'s place. */
    val replacement: NormalizedRelayUrl?,
    val madeAt: Long,
    /** The lists the edit changed, as they were. */
    val before: RelaysByJob,
    /** The jobs of [before] that had no list, only the app's defaults. */
    val onDefaults: Set<RelayJob> = emptySet(),
)

/**
 * The relay settings' one copy of every relay list, shared by all their screens so an edit made on
 * one shows, and can be undone, on the next.
 *
 * An edit changes [lists] at once and is signed and published by itself after a short quiet period
 * ([RelayListAutoSaver]), or on [flush] when a screen closes. While a list has an edit waiting or
 * being signed, changes the account reports for it wait. The save itself reads the account's list
 * again and keeps every relay the user did not take out here: one another device added meanwhile, or
 * a private one the signer had not decrypted yet. A save that fails puts the account's list back, so
 * the screens never show a list that isn't there.
 *
 * Call it on [scope]'s dispatcher (the main thread). [launchSave] runs a save on a scope that
 * outlives the screens and reports the signer's errors.
 */
@Stable
class RelaySettingsEditor(
    private val account: RelayJobLists,
    private val scope: CoroutineScope,
    private val launchSave: (suspend () -> Unit) -> Unit,
) {
    private val _lists = MutableStateFlow(RelayJob.entries.associateWith { account.current(it).distinct() })
    val lists: StateFlow<RelaysByJob> = _lists.asStateFlow()

    /** The defaults in use for the jobs with no list of their own. */
    val assumedDefaults: StateFlow<Map<RelayJob, Set<NormalizedRelayUrl>>> =
        account.assumedDefaults.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val _lastEdit = MutableStateFlow<RelayEdit?>(null)
    val lastEdit: StateFlow<RelayEdit?> = _lastEdit.asStateFlow()

    private val savers = RelayListUnit.entries.associateWith { RelayListAutoSaver<RelaysByJob>(scope).apply { persisted = snapshot(it) } }
    private val dirty = mutableSetOf<RelayListUnit>()

    /** Units whose list changed in the account while an edit of theirs was on its way out. */
    private val missed = mutableSetOf<RelayListUnit>()

    /** What the user took out of each list since the account's was last adopted. */
    private val removed = mutableMapOf<RelayJob, Set<NormalizedRelayUrl>>()

    /** Jobs given their defaults only because the job saved with them was edited (see [defaultsSavedWith]). */
    private val filled = mutableSetOf<RelayJob>()

    private val _refused = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The signer turned a save down, or didn't answer, which nothing else tells the user. */
    val refused: SharedFlow<Unit> = _refused.asSharedFlow()

    /** The job whose relays are being dragged: its list is not published halfway. */
    private var dragged: RelayJob? = null
    private var editCount = 0L

    init {
        RelayJob.entries.forEach { job ->
            scope.launch { account.changes(job).collect { refresh(RelayListUnit.of(job)) } }
        }
    }

    private fun snapshot(unit: RelayListUnit): RelaysByJob = unit.jobs.associateWith { _lists.value[it].orEmpty() }

    private fun saver(unit: RelayListUnit) = savers.getValue(unit)

    /** Takes the account's lists for [unit], unless an edit of them is still on its way out. */
    private fun refresh(unit: RelayListUnit) {
        if (unit in dirty || !saver(unit).isIdle) {
            missed += unit
            return
        }
        missed -= unit
        val before = snapshot(unit)
        adopt(
            unit.jobs.associateWith { job ->
                val here = list(job)
                val theirs = account.current(job).distinct()
                when {
                    // Not decrypted: what is missing from it may well still be listed.
                    !account.isReadable(job) -> (here + theirs).distinct()

                    // The flows behind some lists hold sets, which equal their reordering: they never report the order the user just saved.
                    here.toSet() == theirs.toSet() -> here

                    else -> theirs
                }
            },
        )
        // An undo restores whole lists, so it would take back this change too.
        snapshot(unit).filter { (job, relays) -> relays.toSet() != before[job]?.toSet() }.keys.let(::forgetEditOf)
    }

    /** [fresh], every list of one unit, is what the account holds. */
    private fun adopt(fresh: RelaysByJob) {
        saver(RelayListUnit.of(fresh.keys.first())).persisted = fresh
        removed -= fresh.keys
        _lists.value += fresh
    }

    private fun forgetEditOf(jobs: Set<RelayJob>) {
        _lastEdit.value?.let { if (it.before.keys.any(jobs::contains)) forget(it) }
    }

    // ------------------------------------------------------------------------------------------
    // Edits
    // ------------------------------------------------------------------------------------------

    /** Gives [relay] the [job]. A blocked relay is unblocked too: the app would never connect to it. */
    fun add(
        job: RelayJob,
        relay: NormalizedRelayUrl,
    ) {
        if (job == RelayJob.BLOCKED) return block(relay)
        edit(RelayEditKind.ADDED, relay, mapOf(job to list(job) + relay) + unblocked(relay))
    }

    /** Takes the [job] away from [relay]. */
    fun remove(
        job: RelayJob,
        relay: NormalizedRelayUrl,
    ) {
        val kind = if (job == RelayJob.BLOCKED) RelayEditKind.UNBLOCKED else RelayEditKind.REMOVED
        edit(kind, relay, mapOf(job to list(job) - relay))
    }

    /** Puts [replacement] where [relay] was in [job]. */
    fun replace(
        job: RelayJob,
        relay: NormalizedRelayUrl,
        replacement: NormalizedRelayUrl,
    ) {
        if (relay !in list(job)) return
        val change = mapOf(job to list(job).map { if (it == relay) replacement else it }) + unblocked(replacement)
        edit(RelayEditKind.REPLACED, relay, change, replacement)
    }

    /** Moves a relay within [job]. A drag calls it once per slot it crosses: one undo takes them all back. */
    fun move(
        job: RelayJob,
        from: Int,
        to: Int,
    ) {
        val current = list(job)
        if (from !in current.indices || to !in current.indices) return
        val moved = current.toMutableList().apply { add(to, removeAt(from)) }
        val drag = _lastEdit.value?.takeIf { it.kind == RelayEditKind.MOVED && it.before.keys == setOf(job) && saver(RelayListUnit.of(job)).isPending }
        if (drag != null) apply(mapOf(job to moved)) else edit(RelayEditKind.MOVED, null, mapOf(job to moved))
    }

    /** The user picked up a relay of [job], or let it go ([dragging] false): the save waits for the drop. */
    fun drag(
        job: RelayJob,
        dragging: Boolean,
    ) {
        if (dragging) {
            dragged = job
        } else if (dragged == job) {
            dragged = null
        }
    }

    /** Replaces the list of [job] with the app's defaults. */
    fun useDefaults(job: RelayJob) {
        if (job.defaults.isEmpty()) return
        val blocked = list(RelayJob.BLOCKED)
        val unblocked = if (blocked.any { it in job.defaults }) mapOf(RelayJob.BLOCKED to blocked - job.defaults) else emptyMap()
        edit(RelayEditKind.DEFAULTS, null, mapOf(job to job.defaults.toList()) + unblocked)
    }

    /** Takes every job away from [relay] and puts it in the blocked list. */
    fun block(relay: NormalizedRelayUrl) {
        val change = _lists.value.filterValues { relay in it }.mapValues { it.value - relay }
        edit(RelayEditKind.BLOCKED, relay, change + (RelayJob.BLOCKED to list(RelayJob.BLOCKED) - relay + relay))
    }

    private fun list(job: RelayJob) = _lists.value[job].orEmpty()

    private fun unblocked(relay: NormalizedRelayUrl): RelaysByJob = if (relay in list(RelayJob.BLOCKED)) mapOf(RelayJob.BLOCKED to list(RelayJob.BLOCKED) - relay) else emptyMap()

    private fun edit(
        kind: RelayEditKind,
        relay: NormalizedRelayUrl?,
        change: RelaysByJob,
        replacement: NormalizedRelayUrl? = null,
    ) {
        val edited = change.mapValues { it.value.distinct() }.filter { (job, relays) -> relays != list(job) }
        if (edited.isEmpty()) return
        val changed = withDefaultsSavedToo(edited)
        val before = changed.keys.associateWith { list(it) }
        val onDefaults = changed.keys.filterTo(mutableSetOf(), ::isOnDefaults)
        apply(changed)
        _lastEdit.value = RelayEdit(++editCount, kind, relay, replacement, TimeUtils.now(), before, onDefaults)
    }

    private fun isOnDefaults(job: RelayJob) = list(job).isEmpty() && !assumedDefaults.value[job].isNullOrEmpty()

    /**
     * The first save of a list ends the defaults of every job saved with it. The ones the user is
     * not editing keep theirs, now as their list: posting somewhere must not turn off the replies.
     */
    private fun defaultsSavedWith(edited: RelaysByJob): RelaysByJob =
        edited.keys
            .filter { edited.getValue(it).isNotEmpty() }
            .flatMapTo(mutableSetOf()) { RelayListUnit.of(it).jobs }
            .filter { it !in edited && isOnDefaults(it) }
            .associateWith(::defaultsOf)

    private fun withDefaultsSavedToo(edited: RelaysByJob): RelaysByJob {
        val added = defaultsSavedWith(edited)
        filled -= edited.keys
        filled += added.keys
        return edited + added
    }

    /** The app's defaults the user has not blocked. */
    private fun defaultsOf(job: RelayJob): List<NormalizedRelayUrl> = job.defaults.toList() - list(RelayJob.BLOCKED).toSet()

    /** Takes the defaults [withDefaultsSavedToo] added back out when the edit they came with was itself taken back. */
    private fun dropUnneededDefaults(unit: RelayListUnit) {
        val added = unit.jobs.filter { it in filled }
        filled -= added.toSet()
        val persisted = saver(unit).persisted.orEmpty()
        if (added.isNotEmpty() && unit.jobs.all { it in added || list(it) == persisted[it].orEmpty() }) {
            _lists.value += added.associateWith { persisted[it].orEmpty() }
        }
    }

    /**
     * Puts back the lists [edit] changed. Nothing happens once a newer edit replaced it. A job that
     * was on the app's defaults gets them as its list if the edit already went out: a published
     * empty list means the user wants none.
     */
    fun undo(edit: RelayEdit) {
        if (_lastEdit.value?.id != edit.id) return
        _lastEdit.value = null
        apply(withDefaultsSavedToo(edit.before.mapValues { (job, relays) -> if (job in edit.onDefaults && isSaved(job)) defaultsOf(job) else relays }))
    }

    /** Whether an edit of [job]'s list was published, or is about to be whatever happens now. */
    private fun isSaved(job: RelayJob): Boolean {
        val saver = saver(RelayListUnit.of(job))
        return saver.isSaving || !saver.persisted?.get(job).isNullOrEmpty()
    }

    /** The undo offer for [edit] is over. */
    fun forget(edit: RelayEdit) {
        if (_lastEdit.value?.id == edit.id) _lastEdit.value = null
    }

    // ------------------------------------------------------------------------------------------
    // Saves
    // ------------------------------------------------------------------------------------------

    private fun apply(change: RelaysByJob) {
        change.forEach { (job, relays) -> removed[job] = removed[job].orEmpty() + list(job) - relays.toSet() }
        _lists.value += change
        change.keys.mapTo(mutableSetOf()) { RelayListUnit.of(it) }.forEach { unit ->
            dirty += unit
            schedule(unit)
        }
    }

    private fun schedule(unit: RelayListUnit) {
        saver(unit).schedule { if (dragged in unit.jobs) schedule(unit) else flush(unit) }
    }

    /** Publishes the edits still waiting now, instead of after their quiet period. */
    fun flush() {
        dragged = null
        dirty.toList().forEach(::flush)
    }

    /**
     * [flush], and returns once the account has the lists shown here, for what reads them from the
     * account next. Gives up after [SAVE_WAIT_MS]: a remote signer can take as long as it likes.
     */
    suspend fun flushAndWait() {
        flush()
        withTimeoutOrNull(SAVE_WAIT_MS) {
            savers.values.forEach { it.awaitSaves() }
            while (RelayJob.entries.any { account.current(it).toSet() != list(it).toSet() }) delay(20)
        }
    }

    private fun flush(unit: RelayListUnit) {
        val saver = saver(unit)
        saver.cancelPending()
        if (!dirty.remove(unit)) return
        dropUnneededDefaults(unit)
        val snapshot = snapshot(unit)
        val takenOut = unit.jobs.associateWith { removed[it].orEmpty() }

        saver.save(snapshot, launchSave, onDone = { scope.launch { if (unit in missed) refresh(unit) } }) { relays ->
            try {
                account.save(unit, relays.mapValues { (job, list) -> (list + (account.listed(job) - takenOut.getValue(job))).distinct() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is SignerExceptions && e.ownNotice() == null) _refused.tryEmit(Unit)
                scope.launch { revert(unit, snapshot) }
                throw e
            }
        }
    }

    /** [failed] could not be saved: back to the account's lists, unless the user already edited them again. */
    private fun revert(
        unit: RelayListUnit,
        failed: RelaysByJob,
    ) {
        if (unit in dirty || snapshot(unit) != failed) return
        val saved = saver(unit).persisted.orEmpty()
        adopt(
            unit.jobs.associateWith { job ->
                val theirs = account.current(job).distinct()
                saved[job]?.takeIf { !account.isReadable(job) || it.toSet() == theirs.toSet() } ?: theirs
            },
        )
        // What else the edit changed (a block touches many lists) can still be undone.
        _lastEdit.value?.let { edit ->
            val left = edit.before - unit.jobs.toSet()
            _lastEdit.value = if (left.isEmpty()) null else edit.copy(before = left)
        }
    }

    private companion object {
        const val SAVE_WAIT_MS = 5_000L
    }
}
