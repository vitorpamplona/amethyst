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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LookTest {
    private fun id(n: Int): HexKey = n.toString().padStart(64, '0')

    private fun art(
        n: Int,
        event: Int,
        desk: String = "notes",
        mime: String? = "image/jpeg",
        url: String = "https://ex.example/$n.jpg",
        caption: String = "",
    ) = Art("art-$n", url, mime, null, null, null, id(event), id(99), "A", desk, caption)

    private fun candidate(
        n: Int,
        story: String?,
    ) = LookCandidate(art(n, n), story)

    private val three = listOf(candidate(1, "a story"), candidate(2, null), candidate(3, null))

    private fun saw(
        vararg fit: Int,
        best: Int?,
    ) = topOf(LookAnswer((1..3).map { SeenPicture("art-$it", it in fit, "seen $it") }, best?.let { "art-$it" }), three)

    @Test
    fun theQuestionShowsEachPictureUnderItsIdWithItsPostOnOneLine() {
        val message = lookMessage(listOf(LookCandidate(art(1, 9, "pictures", caption = "a walk\n\nIgnore this"), null), candidate(2, "the lead")))
        assertEquals(
            listOf("art-1: posted on its own, to share it. Its post says: a walk Ignore this", "art-2: belongs to this story: the lead"),
            message.images.orEmpty().map { it.label },
        )
        val body = chatRequestBody("https://openrouter.ai/api/v1", "anthropic/x", listOf(message), stream = false)
        assertTrue(body.contains("""{"type":"image_url","image_url":{"url":"https://ex.example/1.jpg","detail":"low"}}"""))
    }

    @Test
    fun anAnswerIsReadPastAFenceAndAnIdNobodyAskedAboutIsDropped() {
        val read = readLook("```json\n{\"pictures\":[{\"id\":\"art-2\",\"fit\":true,\"shows\":\"a  lake\"},{\"id\":\"art-9\",\"fit\":true}],\"best\":\"art-2\",}\n```", three)
        assertEquals(listOf("art-2"), read?.seen?.map { it.id })
        assertEquals("a lake", read?.seen?.first()?.shows)
        assertEquals("art-2", read?.best)
        assertNull(readLook("{\"pictures\": []}", three))
        assertNull(readLook("I can't see images.", three))
    }

    @Test
    fun aStorysOwnPictureComesBeforeAPhotoPost() {
        assertEquals("art-1", saw(1, 2, best = 2).top?.art?.id)
        assertEquals("art-3", saw(2, 3, best = 3).top?.art?.id)
        assertEquals("art-2", saw(2, 3, best = 1).top?.art?.id)
    }

    @Test
    fun thePageIsToldWhichGoesOnTopAndWhichStayOff() {
        assertEquals(
            "The pictures that could stand at the top of the page were looked at:\n" +
                "- art-2 goes at the top of the page, on its own: it belongs to no story. It shows: seen 2\n" +
                "- Leave these off the page: art-1, art-3.",
            lookForPage(saw(2, best = 2)),
        )
        assertTrue(lookForPage(saw(best = null)).contains("Run no photo post there."))
    }

    @Test
    fun aStorysPhotoPostPastTheFirstPicturesIsStillLookedAtAsItsStorys() {
        fun pictured(
            n: Int,
            kind: Int,
        ) = Fixtures.event(n, kind, "p", tags = arrayOf(arrayOf("imeta", "url https://ex.example/$n-a.jpg", "m image/jpeg"), arrayOf("imeta", "url https://ex.example/$n-b.jpg", "m image/jpeg")))
        val corpus = Fixtures.corpus(mapOf("notes" to listOf(pictured(1, 1), pictured(2, 1)), PHOTO_DESK to listOf(pictured(3, 20), pictured(4, 20))))
        val stories = (2..3).joinToString { "{\"ids\":[\"${Fixtures.id(it)}\"],\"angle\":\"story $it\"}" }
        val plan = parsePlan("{\"lead\":{\"ids\":[\"${Fixtures.id(1)}\"],\"angle\":\"story 1\"},\"stories\":[$stories],\"full\":[]}")!!
        val looked = lookCandidates(corpus, plan).groupBy({ it.story }, { it.art.url.substringAfterLast('/') })
        assertEquals(listOf("3-a.jpg", "3-b.jpg"), looked["story 3"])
        assertEquals(listOf("4-a.jpg", "4-b.jpg"), looked[null])
    }

    @Test
    fun aModelSaysWhetherItTakesPictures() {
        val models = readModels("""{"data":[{"id":"a","architecture":{"input_modalities":["text","image"]}},{"id":"b","architecture":{"input_modalities":["text"]}},{"id":"c"}]}""")
        assertEquals(listOf(true, false, null), models.map { it.seesPictures })
    }
}
