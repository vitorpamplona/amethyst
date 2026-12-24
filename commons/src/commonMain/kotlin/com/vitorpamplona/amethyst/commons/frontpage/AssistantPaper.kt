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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.ObserverScheduleState
import com.vitorpamplona.amethyst.commons.model.nipFBScheduledTasks.SyncedSchedule
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.observer.ObserverSite
import com.vitorpamplona.quartz.nipFBScheduledTasks.ScheduledTask
import com.vitorpamplona.quartz.nipFBScheduledTasks.ScheduledTaskEvent

/**
 * The reader's Observer paper as their Assistant publishes it (NIP-FB, Runner): a kind 35128
 * `d=observer` by the runner the reader's own schedule names, tagging the reader. A site like it
 * arrives as a mention; this is how a notification knows it is the morning paper, so a tap opens
 * the Observer screen instead of the site.
 */
object AssistantPaper {
    /**
     * The runner the reader's newest schedule names in its public tags, without decrypting it: a
     * process woken by a push may hold the schedule but not its plaintext yet. Null with none, a
     * conflict or a schedule that isn't the reader's.
     */
    fun runnerOf(schedule: ObserverScheduleState): HexKey? {
        val event = schedule.scheduleNote.event as? ScheduledTaskEvent ?: return null
        if (event.pubKey != schedule.signer.pubKey) return null
        return ScheduledTask(event.tags, emptyArray()).runnerFor(event.pubKey)
    }

    /**
     * The runner [synced] names: from its plaintext once open, else from the newest schedule's
     * public tags ([runnerOf]), so a schedule a remote signer hasn't opened yet still finds the
     * Assistant's paper.
     */
    fun runnerNamedBy(
        synced: SyncedSchedule,
        schedule: ObserverScheduleState,
    ): HexKey? = synced.runner() ?: runnerOf(schedule)

    /** Whether [event] is [reader]'s paper by [runner]; never true without a runner. */
    fun isPaper(
        event: Event,
        runner: HexKey?,
        reader: HexKey,
    ): Boolean = runner != null && event is NamedSiteEvent && ObserverSite.isRunnerSiteFor(event, runner, reader)

    /** Whether [event] is the paper the runner [schedule] names prints for its reader. */
    fun isPaper(
        event: Event,
        schedule: ObserverScheduleState,
    ): Boolean = isPaper(event, runnerOf(schedule), schedule.signer.pubKey)

    /** The newest edition's day on [site] (`yyyy-MM-dd`), from its dated paths; null when it has none. */
    fun newestDay(site: NamedSiteEvent): String? = ObserverSite.editionsFromPaths(site.paths()).maxOfOrNull { it.day }
}
