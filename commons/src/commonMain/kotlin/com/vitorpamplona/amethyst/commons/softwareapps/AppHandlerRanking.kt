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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent

/**
 * The order apps to recommend (kind 31990) are offered in, for the app's recommendations page and
 * `amy app search`: the ones already recommended, then those by people the reader follows, then
 * the rest, newest first in each. An app with no name is a poor candidate: it stays only when
 * already recommended, so it can be turned off.
 */
fun <T> List<T>.rankAppHandlers(
    recommended: Set<Address>,
    follows: Set<HexKey>,
    definition: (T) -> AppDefinitionEvent?,
): List<T> =
    mapNotNull { item -> definition(item)?.let { item to it } }
        .filter { (_, app) -> app.address() in recommended || !app.appMetaData()?.anyName().isNullOrBlank() }
        .sortedWith(
            compareByDescending<Pair<T, AppDefinitionEvent>> { (_, app) -> app.address() in recommended }
                .thenByDescending { (_, app) -> app.pubKey in follows }
                .thenByDescending { (_, app) -> app.createdAt },
        ).map { it.first }

/** Whether the app's name contains [query]; every app matches a blank one. */
fun AppDefinitionEvent.matchesAppName(query: String): Boolean = query.isBlank() || appMetaData()?.anyName()?.contains(query.trim(), ignoreCase = true) == true
