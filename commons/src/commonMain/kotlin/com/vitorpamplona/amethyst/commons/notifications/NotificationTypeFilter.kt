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
package com.vitorpamplona.amethyst.commons.notifications

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.feeds.NotificationFeedOrderCard
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.serialization.Serializable

/**
 * Per-column notification type filter matching the four activity buckets in the summary bar
 * (replies & mentions, reposts, reactions, zaps). Applied at the [Card] layer so multiple
 * notification surfaces (dock panel, full screen, deck columns) can each filter independently
 * without duplicating or rebuilding the underlying [CardFeedContentState].
 */
@Immutable
@Serializable
enum class NotificationTypeFilter {
    ALL,
    REPLIES,
    REPOSTS,
    REACTIONS,
    ZAPS,
}

/**
 * Narrows [cards] to those matching [filter]. Grouped [MultiSetCard] rows are sliced to keep only
 * the matching interaction sub-lists (e.g. only zaps or only reactions), and re-sorted by
 * [NotificationFeedOrderCard] so each sliced card orders by the newest matching event rather than
 * an excluded one.
 */
fun filterNotificationCards(
    cards: ImmutableList<Card>,
    filter: NotificationTypeFilter,
): ImmutableList<Card> {
    if (filter == NotificationTypeFilter.ALL) return cards
    return cards
        .mapNotNull { it.filterByType(filter) }
        .sortedWith(NotificationFeedOrderCard)
        .toImmutableList()
}

internal fun Card.filterByType(filter: NotificationTypeFilter): Card? =
    when (filter) {
        NotificationTypeFilter.ALL -> {
            this
        }

        NotificationTypeFilter.REPLIES -> {
            if (this is NoteCard && !isZapNote(note)) this else null
        }

        NotificationTypeFilter.REPOSTS -> {
            when (this) {
                is MultiSetCard -> {
                    when {
                        boostEvents.isEmpty() -> {
                            null
                        }

                        likeEvents.isEmpty() && zapEvents.isEmpty() && nutzapEvents.isEmpty() -> {
                            this
                        }

                        else -> {
                            MultiSetCard(
                                note = note,
                                boostEvents = boostEvents,
                                likeEvents = persistentListOf(),
                                zapEvents = persistentListOf(),
                                nutzapEvents = persistentListOf(),
                            )
                        }
                    }
                }

                else -> {
                    null
                }
            }
        }

        NotificationTypeFilter.REACTIONS -> {
            when (this) {
                is MultiSetCard -> {
                    when {
                        likeEvents.isEmpty() -> {
                            null
                        }

                        boostEvents.isEmpty() && zapEvents.isEmpty() && nutzapEvents.isEmpty() -> {
                            this
                        }

                        else -> {
                            MultiSetCard(
                                note = note,
                                boostEvents = persistentListOf(),
                                likeEvents = likeEvents,
                                zapEvents = persistentListOf(),
                                nutzapEvents = persistentListOf(),
                            )
                        }
                    }
                }

                else -> {
                    null
                }
            }
        }

        NotificationTypeFilter.ZAPS -> {
            when (this) {
                is ZapUserSetCard,
                is NutzapUserSetCard,
                -> {
                    this
                }

                is MultiSetCard -> {
                    when {
                        zapEvents.isEmpty() && nutzapEvents.isEmpty() -> {
                            null
                        }

                        boostEvents.isEmpty() && likeEvents.isEmpty() -> {
                            this
                        }

                        else -> {
                            MultiSetCard(
                                note = note,
                                boostEvents = persistentListOf(),
                                likeEvents = persistentListOf(),
                                zapEvents = zapEvents,
                                nutzapEvents = nutzapEvents,
                            )
                        }
                    }
                }

                is NoteCard -> {
                    if (isZapNote(note)) this else null
                }

                else -> {
                    null
                }
            }
        }
    }

internal fun isZapNote(note: Note): Boolean {
    val event = note.event
    return event is OnchainZapEvent || event is Bolt12ZapEvent
}
