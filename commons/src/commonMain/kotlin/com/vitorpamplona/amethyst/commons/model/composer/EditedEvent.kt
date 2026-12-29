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
package com.vitorpamplona.amethyst.commons.model.composer

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event

/**
 * The addressable event an editor replaces. LocalCache holds its notes weakly, so the event the
 * form was filled from can be gone from it by the time the user saves: this keeps that copy. Saving
 * without one would mint a new `d` tag, a duplicate beside the event the user meant to change.
 */
class EditedEvent<T : Event>(
    private val typed: (Event) -> T?,
    private val cached: (Address) -> Event? = { LocalCache.addressables.get(it)?.event },
) {
    private var address: Address? = null
    private var loaded: T? = null

    /** Also when the event to edit was not found: the form is an edit that can't be saved, never a new event. */
    val isEditing: Boolean get() = address != null

    /** True when saving would duplicate the event instead of replacing it. */
    val isMissing: Boolean get() = address != null && loaded == null

    /** The event at [at] to fill the form from; null when it is not here, or the form was filled already. */
    fun open(at: Address): T? {
        if (loaded != null) return null
        address = at
        return cached(at)?.let(typed)?.also { loaded = it }
    }

    /** The newest version we hold, so an edit keeps what the form doesn't show; null for a new event. */
    fun newest(): T? {
        val opened = loaded ?: return null
        val now = address?.let(cached)?.let(typed) ?: return opened
        return if (now.createdAt >= opened.createdAt) now else opened
    }
}
