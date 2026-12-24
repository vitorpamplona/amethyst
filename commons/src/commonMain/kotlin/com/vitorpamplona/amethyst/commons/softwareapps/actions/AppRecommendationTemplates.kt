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
package com.vitorpamplona.amethyst.commons.softwareapps.actions

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip89AppHandlers.PlatformType
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.tags.RecommendationTag

/**
 * NIP-89 app recommendations (kind 31989, one per event kind) as the app's app pages
 * (`AppRecommendationsState`) and `amy app recommend` build them. Pure: the callers sign, dating
 * each past the version it replaces, and send to their public and private outboxes.
 */
object AppRecommendationTemplates {
    /** The recommendation of [app] for [supportedKind] added to [current]; null when it is already there. */
    fun recommend(
        supportedKind: String,
        current: List<RecommendationTag>,
        app: Address,
        relayHint: NormalizedRelayUrl?,
        createdAt: Long,
        platform: String = PlatformType.ANDROID.code,
    ): EventTemplate<AppRecommendationEvent>? {
        if (current.any { it.address == app }) return null
        return AppRecommendationEvent.buildFromTags(supportedKind, current + RecommendationTag(app, relayHint, platform), createdAt)
    }

    /** [current] without [app]; null when it was not there. */
    fun unrecommend(
        supportedKind: String,
        current: List<RecommendationTag>,
        app: Address,
        createdAt: Long,
    ): EventTemplate<AppRecommendationEvent>? {
        val updated = current.filterNot { it.address == app }
        if (updated.size == current.size) return null
        return AppRecommendationEvent.buildFromTags(supportedKind, updated, createdAt)
    }
}
