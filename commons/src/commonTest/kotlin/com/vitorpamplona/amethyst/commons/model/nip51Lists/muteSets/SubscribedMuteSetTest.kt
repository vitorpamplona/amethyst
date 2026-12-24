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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Loaded
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.OverLimit
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Unavailable
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SubscribedMuteSetTest {
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    private suspend fun bobSet(
        dTag: String,
        words: List<String>,
    ) = bob.sign(MuteSetEvent.build("Set $dTag", null, words, dTag = dTag, createdAt = 1_000))

    /** [count] words, each long enough for the rules: "word-a-0", "word-a-1", … */
    private fun words(
        count: Int,
        prefix: String,
    ) = List(count) { "word-$prefix-$it" }

    @Test
    fun theSetThatCrossesTheTotalAndEveryOneAfterItAreOverTheLimit() =
        runTest {
            val sets =
                listOf(
                    bobSet("a", words(1_000, "a")),
                    bobSet("b", words(1_000, "b")),
                    bobSet("c", words(1_000, "c")),
                    bobSet("d", words(1_000, "d")),
                    bobSet("e", words(999, "e")),
                    bobSet("f", words(2, "f")),
                    bobSet("g", words(1, "g")),
                ).map { AddressBookmark(it.address()) to it }
            val gone = AddressBookmark(MuteSetEvent.createAddress(bob.pubKey, "gone")) to null

            val rows = SubscribedMuteSet.fromSubscriptions(listOf(gone) + sets)

            assertEquals(listOf(Unavailable, Loaded, Loaded, Loaded, Loaded, Loaded, OverLimit, OverLimit), rows.map { it.state })
            assertEquals(4_999, rows.sumOf { it.appliedWords.size })

            // Without the first set, the ones after the limit apply.
            val withoutFirst = SubscribedMuteSet.fromSubscriptions(listOf(gone) + sets.drop(1))
            assertEquals(listOf(Unavailable, Loaded, Loaded, Loaded, Loaded, Loaded, Loaded), withoutFirst.map { it.state })
        }

    @Test
    fun aSetWithoutWordsAppliesEvenPastTheWordLimit() =
        runTest {
            val people = bob.sign(MuteSetEvent.build("People", null, emptyList(), dTag = "people", createdAt = 1_000) { add(arrayOf("p", "a".repeat(64))) })
            val sets = List(6) { bobSet("$it", words(1_000, "$it")) } + people

            val rows = SubscribedMuteSet.fromSubscriptions(sets.map { AddressBookmark(it.address()) to it })

            assertEquals(OverLimit, rows[5].state)
            assertEquals(Loaded, rows.last().state)
        }
}
