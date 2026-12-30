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

import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringCatalog
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationNotes
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationPlan
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The translation tools on catalogs in memory: what they find, what a draft checks, the card, the refusals. */
class TranslationToolServerTest {
    private val english =
        """
        <resources>
            <string name="log_in">Log in</string>
            <string name="relays_title">Relays</string>
            <plurals name="replies">
                <item quantity="one">%1${'$'}d reply</item>
                <item quantity="other">%1${'$'}d replies</item>
            </plurals>
        </resources>
        """.trimIndent() + "\n"

    private val portuguese =
        """
        <resources>
            <string name="log_in">Log in</string>
        </resources>
        """.trimIndent() + "\n"

    private class Repo(
        val files: Map<String, String>,
    ) : TranslationRepository {
        override val branch = "main"
        override val parent = "0123456789abcdef"
        val proposed = mutableListOf<Pair<TranslationPlan, TranslationNotes>>()

        override suspend fun read(
            catalog: StringCatalog,
            folder: String,
        ) = if (catalog == StringCatalog.COMPOSE) files[folder] else null

        override suspend fun propose(
            plan: TranslationPlan,
            notes: TranslationNotes,
        ): GitProposalResult {
            proposed += plan to notes
            return GitProposalResult.Failed("test relay")
        }
    }

    private val repo = Repo(mapOf("values" to english, "values-pt" to portuguese))

    private fun server(canSign: Boolean = true) = TranslationToolServer(open = { repo }, canSign = { canSign })

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun TranslationToolServer.run(
        tool: String,
        json: String,
    ) = runBlocking { call(tool, args(json)) }

    @Test
    fun findsByTheTextOnScreen() {
        val found = server().run(TranslationToolServer.FIND, """{"query":"log in","locale":"pt-BR"}""")
        assertFalse(found.isError, found.text)
        assertContains(found.text, "log_in")
        assertContains(found.text, "pt-BR: \"Log in\" (from values-pt)")
    }

    @Test
    fun draftsAFixAndItsCardShowsEveryChange() {
        val server = server()
        val draft =
            server.run(
                TranslationToolServer.DRAFT,
                """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"},{"key":"replies","plural":{"one":"%1${'$'}d resposta","many":"%1${'$'}d respostas","other":"%1${'$'}d respostas"}}],"unsure_terms":["resposta"]}""",
            )
        assertFalse(draft.isError, draft.text)
        assertContains(draft.text, "Draft t1")

        val card = assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1","native_speaker":true}""")))
        val keys = card.lines.map { (it as? CardText.Text)?.key ?: (it as? CardText.Count)?.key }
        assertEquals(
            listOf(CardCountKey.TRANSLATION_PROPOSE, CardKey.TRANSLATION_CHANGED, CardKey.TRANSLATION_ADDED, CardKey.TRANSLATION_NATIVE, CardKey.TRANSLATION_UNSURE),
            keys,
        )
        assertEquals(2L, (card.lines.first() as CardText.Count).count)
        val changed = card.lines[1] as CardText.Text
        assertEquals(listOf(verbatim("log_in"), quoted("Log in"), quoted("Entrar")), changed.args)
    }

    @Test
    fun aBrokenPlaceholderIsNoDraft() {
        val server = server()
        val draft = server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"replies","plural":{"one":"uma resposta","other":"respostas"}}]}""")
        assertTrue(draft.isError)
        assertNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1"}""")))
    }

    @Test
    fun proposingAlwaysAsksAndNeedsASigner() {
        assertTrue(server().alwaysAsks(TranslationToolServer.PROPOSE))
        assertFalse(server().alwaysAsks(TranslationToolServer.DRAFT))

        val readOnly = server(canSign = false)
        readOnly.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}]}""")
        val refused = readOnly.run(TranslationToolServer.PROPOSE, """{"draft_id":"t1"}""")
        assertTrue(refused.isError)
        assertTrue(repo.proposed.isEmpty())
    }

    @Test
    fun proposesWhatWasDraftedWithTheAnswerAboutTheSpeaker() {
        val server = server()
        server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}]}""")
        val result = server.run(TranslationToolServer.PROPOSE, """{"draft_id":"t1","native_speaker":false}""")
        assertTrue(result.isError)
        assertContains(result.text, "test relay")
        val (plan, notes) = repo.proposed.single()
        assertEquals("log_in", plan.changes.single().key)
        assertEquals(false, notes.nativeSpeaker)
        // It didn't go out, so the same draft can be sent again.
        assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1"}""")))
        server.run(TranslationToolServer.PROPOSE, """{"draft_id":"t1"}""")
        assertEquals(2, repo.proposed.size)
    }

    @Test
    fun pointingGivesBothPicturesAndTheKeysDrawn() {
        val pointed = LabelPicture(mapOf("log_in" to "Log in", "relays_title" to "Relays"), byteArrayOf(1), byteArrayOf(2))
        val server = TranslationToolServer(open = { repo }, canSign = { true }, point = { pointed })
        val result = server.run(TranslationToolServer.POINT, "{}")
        assertFalse(result.isError, result.text)
        assertContains(result.text, "picture_id \"p1\"")
        assertContains(result.text, "- log_in: \"Log in\"")
        assertEquals(listOf("label-p1.png", "label-p1-keys.png"), result.images.map { it.name })
    }

    @Test
    fun pointingWhereTheAppCantAsksForAScreenshot() {
        val result = server().run(TranslationToolServer.POINT, "{}")
        assertTrue(result.isError)
        assertContains(result.text, "screenshot")
    }

    @Test
    fun theCardShowsThePictureAndThePullRequestGetsItsAddress() {
        val picture = byteArrayOf(7, 8, 9)
        val published = mutableListOf<ByteArray>()
        val server =
            TranslationToolServer(
                open = { repo },
                canSign = { true },
                point = { LabelPicture(mapOf("log_in" to "Log in"), picture, byteArrayOf(0)) },
                publishPicture = { png ->
                    published += png
                    "https://blossom.example/abc.png"
                },
            )
        server.run(TranslationToolServer.POINT, "{}")
        assertTrue(server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}],"picture_id":"p9"}""").isError)
        assertFalse(server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}],"picture_id":"p1"}""").isError)

        val card = assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1","native_speaker":true}""")))
        assertTrue(card.lines.any { (it as? CardText.Text)?.key == CardKey.TRANSLATION_PICTURE })
        assertEquals(listOf(picture), card.pictures)
        // The chat tidies the card before it shows it: the picture stays.
        assertEquals(listOf(picture), card.tidied().pictures)

        server.run(TranslationToolServer.PROPOSE, """{"draft_id":"t1","native_speaker":true}""")
        assertEquals(listOf(picture), published)
        assertEquals(
            "https://blossom.example/abc.png",
            repo.proposed
                .single()
                .second.pictures
                .single()
                .second,
        )
    }

    @Test
    fun withNowhereToPublishTheCardPromisesNoPicture() {
        val server = TranslationToolServer(open = { repo }, canSign = { true }, point = { LabelPicture(emptyMap(), byteArrayOf(1), byteArrayOf(2)) })
        server.run(TranslationToolServer.POINT, "{}")
        server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}],"picture_id":"p1"}""")
        val card = assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1"}""")))
        assertTrue(card.pictures.isEmpty())
        assertFalse(card.lines.any { (it as? CardText.Text)?.key == CardKey.TRANSLATION_PICTURE })
    }

    @Test
    fun findingShowsWhereAKeyShowsAndADraftCanUseIt() {
        val preview = byteArrayOf(4, 2)
        val server = TranslationToolServer(open = { repo }, canSign = { true }, publishPicture = { "https://b.example/p.png" }, preview = { key -> if (key == "log_in") preview else null })
        val found = server.run(TranslationToolServer.FIND, """{"query":"log in","locale":"pt"}""")
        assertFalse(found.isError, found.text)
        assertContains(found.text, "Where it shows: picture_id \"p1\"")
        assertEquals(listOf("preview-p1.png"), found.images.map { it.name })

        server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}],"picture_id":"p1"}""")
        val card = assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1"}""")))
        assertEquals(listOf(preview), card.pictures)
    }

    @Test
    fun tryingAFixShowsItInPlaceAndThePullRequestGetsBeforeAndAfter() {
        val before = byteArrayOf(1)
        val after = byteArrayOf(2)
        val shownChanges = mutableListOf<String>()
        val published = mutableListOf<ByteArray>()
        val server =
            TranslationToolServer(
                open = { repo },
                canSign = { true },
                publishPicture = { png ->
                    published += png
                    "https://b.example/${published.size}.png"
                },
                tryOut = { changes ->
                    shownChanges += changes.map { it.key }
                    TriedLabel(before, after)
                },
            )
        assertTrue(server.run(TranslationToolServer.TRY, """{"draft_id":"t1"}""").isError)
        assertFalse(server.alwaysAsks(TranslationToolServer.TRY))
        server.run(TranslationToolServer.DRAFT, """{"locale":"pt","strings":[{"key":"log_in","text":"Entrar"}]}""")
        val tried = server.run(TranslationToolServer.TRY, """{"draft_id":"t1"}""")
        assertFalse(tried.isError, tried.text)
        assertEquals(listOf("log_in"), shownChanges)
        assertEquals(listOf("before-t1.png", "after-t1.png"), tried.images.map { it.name })

        val card = assertNotNull(server.card(TranslationToolServer.PROPOSE, args("""{"draft_id":"t1"}""")))
        assertEquals(listOf(before, after), card.pictures)
        assertTrue(card.lines.any { (it as? CardText.Text)?.key == CardKey.TRANSLATION_PICTURES })

        server.run(TranslationToolServer.PROPOSE, """{"draft_id":"t1"}""")
        assertEquals(listOf(before, after), published)
        val captions =
            repo.proposed
                .single()
                .second.pictures
        assertEquals(listOf("https://b.example/1.png", "https://b.example/2.png"), captions.map { it.second })
        assertTrue(captions[0].first.startsWith("Before") && captions[1].first.startsWith("After"), captions.toString())
    }
}
