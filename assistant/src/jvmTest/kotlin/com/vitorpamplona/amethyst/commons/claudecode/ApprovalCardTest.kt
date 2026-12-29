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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.frontpage.WritingEffort
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The approval cards are data: which sentence, with which names and amounts, never English. */
class ApprovalCardTest {
    private val none = JsonObject(emptyMap())

    @Test
    fun aScreenshotAsksWithItsOwnSentence() {
        val server = ScreenToolServer(onScreen = { "" })
        assertEquals(ApprovalCard(listOf(CardText.Text(CardKey.SCREEN_SCREENSHOT))), server.card(ScreenToolServer.SCREENSHOT, none))
        // Reading what is on screen asks nothing, so it has no card.
        assertNull(server.card(ScreenToolServer.ON_SCREEN, none))
    }

    @Test
    fun aBoundServerForwardsItsTargetsCards() {
        val bound = BoundToolServer(ScreenToolServer.NAME, ScreenToolServer.TOOLS)
        assertNull(bound.card(ScreenToolServer.SCREENSHOT, none))
        bound.target = ScreenToolServer(onScreen = { "" })
        assertEquals(CardKey.SCREEN_SCREENSHOT, (bound.card(ScreenToolServer.SCREENSHOT, none)!!.lines.single() as CardText.Text).key)
    }

    @Test
    fun amountsAreCountedAndAnUnknownOneIsSaid() {
        assertEquals(CardText.Count(CardCountKey.SATS, 21), satsCard(21))
        assertEquals(CardText.Text(CardKey.AMOUNT_UNKNOWN), satsCard(null))
    }

    @Test
    fun aMissingNameFallsBackToASentence() {
        assertEquals(CardText.Verbatim("Alice"), nameOr("Alice", CardKey.SOMEONE))
        assertEquals(CardText.Text(CardKey.SOMEONE), nameOr(" ", CardKey.SOMEONE))
        assertEquals(CardText.Text(CardKey.A_NOTE), noteCard(null))
    }

    @Test
    fun optionalLinesAreLeftOut() {
        assertEquals(ApprovalCard(listOf(CardText.Text(CardKey.POST_PUBLICLY))), cardOf(phrase(CardKey.POST_PUBLICLY), null, commentLine(none)))
        assertEquals(
            CardText.Text(CardKey.COMMENT, listOf(CardText.Verbatim("nice"))),
            commentLine(JsonObject(mapOf("comment" to JsonPrimitive("nice")))),
        )
        assertEquals(CardText.Text(CardKey.MARKED_SENSITIVE), sensitiveLine(""))
        assertEquals(CardText.Text(CardKey.MARKED_SENSITIVE_BECAUSE, listOf(CardText.Verbatim("spoilers"))), sensitiveLine("spoilers"))
    }

    @Test
    fun aQuoteIsOneLineAndCut() {
        assertEquals("a b", snippetOf("a\n  b"))
        assertEquals(CARD_SNIPPET + 1, snippetOf("x".repeat(200)).length)
    }

    @Test
    fun relayListsAndProfileFieldsAreNamedBySentence() {
        ConfigToolServer.RelayList.entries.forEach { assertEquals(CardText.Text::class, ConfigToolServer.relayListCard(it)::class) }
        ConfigToolServer.PROFILE_FIELDS.forEach { assertEquals(CardText.Text::class, ConfigToolServer.profileFieldCard(it)::class, it) }
    }

    @Test
    fun theObserverSaysEffortAndCostsInWords() {
        assertEquals(CardText.Text(CardKey.EFFORT_DEEP), ObserverToolServer.effortCard(WritingEffort.DEEP))
        assertEquals(CardText.Text(CardKey.UNDER_A_CENT), ObserverToolServer.usdCard(0.001))
        assertEquals(CardText.Verbatim("$1.50"), ObserverToolServer.usdCard(1.5))
    }

    @Test
    fun aNoteOnACardIsWordedAsItStandsWhenShown() {
        val event = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("gm from the card test"))
        val note = LocalCache.getOrCreateNote(event.id)
        val card = noteCard(note) as CardText.Post
        // The card holds the note itself, so the cache keeps it while the card shows.
        assertSame(note, card.note)
        // Not loaded yet: its id.
        assertEquals(CardKey.NOTE_ID, (card.resolved() as CardText.Text).key)

        LocalCache.justConsume(event, null, true)
        val loaded = card.resolved() as CardText.Text
        assertEquals(CardKey.NOTE_BY, loaded.key)
        // The author is the person, worded by the UI from their profile when it shows the card.
        assertSame(LocalCache.getUserIfExists(event.pubKey), (loaded.args[0] as CardText.Person).user)
        assertEquals(CardText.Verbatim("gm from the card test"), loaded.args[1])
    }

    @Test
    fun tidyingKeepsThePictures() {
        // The chat tidies every card before it shows it; a translation's screenshot must survive that.
        val picture = byteArrayOf(1, 2, 3)
        val card = ApprovalCard(listOf(verbatim("a\nb")), listOf(picture))
        assertEquals(listOf(picture), card.tidied().pictures)
    }
}
