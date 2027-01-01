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
package com.vitorpamplona.amethyst.commons.model.nip78AppSpecific

import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelaySettingsTest {
    private val wine = NormalizedRelayUrl("wss://nostr.wine/")
    private val nos = NormalizedRelayUrl("wss://nos.lol/")

    @Test
    fun aRelayFollowsTheDefaultUntilOverridden() {
        val settings = RelaySettings()
        assertFalse(settings.postsOnlyTo(wine))

        val exclusiveWine = settings.withPostsOnlyTo(wine, true)
        assertTrue(exclusiveWine.postsOnlyTo(wine))
        assertFalse(exclusiveWine.postsOnlyTo(nos))

        val exclusiveByDefault = RelaySettings(defaults = RelayDefaults(postOnlyHere = true))
        assertTrue(exclusiveByDefault.postsOnlyTo(nos))
        assertFalse(exclusiveByDefault.withPostsOnlyTo(nos, false).postsOnlyTo(nos))
    }

    @Test
    fun goingBackToTheDefaultDropsTheOverride() {
        val back = RelaySettings().withPostsOnlyTo(wine, true).withPostsOnlyTo(wine, false)
        assertEquals(RelaySettings(), back)
        assertEquals(emptyMap(), back.relays)
    }

    @Test
    fun survivesJsonAndIgnoresFieldsFromNewerVersions() {
        val settings = RelaySettings().withPostsOnlyTo(wine, true)
        assertEquals(settings, JsonMapper.fromJson<RelaySettings>(JsonMapper.toJson(settings)))

        val newer = """{"defaults":{"postOnlyHere":false,"future":1},"relays":{"wss://nostr.wine/":{"postOnlyHere":true,"readOnly":true}},"other":[]}"""
        assertTrue(JsonMapper.fromJson<RelaySettings>(newer).postsOnlyTo(wine))
    }
}
