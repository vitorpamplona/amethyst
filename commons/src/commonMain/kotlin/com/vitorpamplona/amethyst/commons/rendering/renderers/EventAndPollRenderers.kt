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
package com.vitorpamplona.amethyst.commons.rendering.renderers

import com.vitorpamplona.amethyst.commons.polls.ZapPollRules
import com.vitorpamplona.amethyst.commons.rendering.EventRenderer
import com.vitorpamplona.amethyst.commons.rendering.RenderContext
import com.vitorpamplona.amethyst.commons.rendering.RenderSupport
import com.vitorpamplona.amethyst.commons.rendering.RenderedDetails
import com.vitorpamplona.amethyst.commons.rendering.RenderedEvent
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.cacheName
import com.vitorpamplona.quartz.nipCCGeocaching.listing.difficulty
import com.vitorpamplona.quartz.nipCCGeocaching.listing.terrain

/** kind:1068 and kind:6969: the question is the content, the options are tags. */
object PollRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val details =
            when (event) {
                is PollEvent -> {
                    RenderedDetails.Poll(event.options().map { it.code to it.label }, event.pollType() == PollType.MULTI_CHOICE, event.endsAt())
                }

                is ZapPollEvent -> {
                    val rules = ZapPollRules(event)
                    RenderedDetails.Poll(rules.options.map { (index, text) -> index.toString() to text }, true, rules.closesAt, zaps = true, minSats = rules.minimum, maxSats = rules.maximum)
                }

                else -> {
                    null
                }
            }
        return RenderSupport.build(event, ctx, details = details)
    }
}

/** kind:31922 / 31923 calendar events and kind:31924 calendars (NIP-52). */
object CalendarRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent =
        when (event) {
            is CalendarTimeSlotEvent -> {
                RenderSupport.build(
                    event,
                    ctx,
                    title = event.title(),
                    summary = event.summary(),
                    details = RenderedDetails.Appointment(false, event.start()?.toString(), event.end()?.toString(), event.startTzId(), event.locations(), event.participantKeys()),
                )
            }

            is CalendarDateSlotEvent -> {
                RenderSupport.build(
                    event,
                    ctx,
                    title = event.title(),
                    summary = event.summary(),
                    details = RenderedDetails.Appointment(true, event.start(), event.end(), null, event.locations(), event.participantKeys()),
                )
            }

            is CalendarCollectionEvent -> {
                RenderSupport.build(event, ctx, title = event.title(), details = RenderedDetails.Calendar(event.calendarEventAddresses().map { it.toValue() }))
            }

            else -> {
                RenderSupport.build(event, ctx)
            }
        }
}

/** kind:37516 geocache listings (NIP-CC). */
object GeocacheRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val cache = event as? GeocacheListingEvent ?: return RenderSupport.build(event, ctx)
        return RenderSupport.build(
            event,
            ctx,
            title = cache.cacheName(),
            details =
                RenderedDetails.Geocache(
                    geohash = cache.location(),
                    difficulty = cache.difficulty(),
                    terrain = cache.terrain(),
                    size = cache.cacheSizeCode(),
                    type = cache.cacheTypeCode(),
                    archived = cache.isArchived(),
                    hint = cache.hintOnWire(),
                ),
        )
    }
}

/** kind:30311 live streams and kind:30312 audio rooms (NIP-53). */
object LiveActivityRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent =
        when (event) {
            is LiveActivitiesEvent -> {
                RenderSupport.build(
                    event,
                    ctx,
                    title = event.title(),
                    summary = event.summary(),
                    details = RenderedDetails.LiveActivity(event.status()?.code, event.starts(), event.streaming(), event.image(), event.participants().map { it.pubKey to it.role }),
                )
            }

            is MeetingSpaceEvent -> {
                RenderSupport.build(
                    event,
                    ctx,
                    title = event.room(),
                    summary = event.summary(),
                    details = RenderedDetails.LiveActivity(event.status()?.code, event.starts(), event.service(), event.image(), event.participants().map { it.pubKey to it.role }),
                )
            }

            else -> {
                RenderSupport.build(event, ctx)
            }
        }
}
