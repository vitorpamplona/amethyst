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
package com.vitorpamplona.amethyst.commons.ui.search

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test

/**
 * The `group:` picker lists every relay-group room in the cache, and one group id can live on two
 * relays (or one relay reached by two URLs: `ws://relay.example:7777` and `ws://127.0.0.1:7777`).
 * Both rows show (the picker marks them `ambiguous`), so a lazy key built from the bare id
 * collides and Compose throws "Key ... was already used" while measuring the list.
 */
class SearchGroupPickerKeyTest {
    @Test
    fun sameGroupIdOnTwoRelaysRendersWithoutDuplicateKeys() {
        val id = "0ac7701b-1d4e-43eb-b476-edbe1b77c7b3"
        val candidates =
            persistentListOf(
                GroupCandidate(id = id, relayUrl = "ws://relay.interop-lab.test:7777/", name = "Lab", subtitle = "relay.interop-lab.test:7777", ambiguous = true),
                GroupCandidate(id = id, relayUrl = "ws://127.0.0.1:7777/", name = "Lab", subtitle = "127.0.0.1:7777", ambiguous = true),
            )
        val scene =
            ImageComposeScene(width = 400, height = 400, density = Density(1f)) {
                AmethystPreviewTheme(dark = true) {
                    SearchGroupPicker(candidates = candidates, highlighted = 0, onPick = {})
                }
            }
        try {
            scene.render(0)
        } finally {
            scene.close()
        }
    }
}
