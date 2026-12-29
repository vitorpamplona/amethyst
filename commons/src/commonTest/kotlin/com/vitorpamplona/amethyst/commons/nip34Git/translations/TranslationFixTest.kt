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
package com.vitorpamplona.amethyst.commons.nip34Git.translations

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TranslationFixTest {
    private val english =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <string name="login">Log in</string>
            <string name="missing_one">Settings</string>
            <string name="greeting">Hello, %1${'$'}s</string>
            <string name="brand" translatable="false">Amethyst</string>
            <plurals name="relays">
                <item quantity="one">%1${'$'}d relay</item>
                <item quantity="other">%1${'$'}d relays</item>
            </plurals>
            <string name="last">Done</string>
        </resources>

        """.trimIndent()

    private val portuguese =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <string name="login">Entrar</string>
            <string name="greeting">Olá, %1${'$'}s</string>
            <plurals name="relays">
                <item quantity="one">%1${'$'}d relé</item>
                <item quantity="other">%1${'$'}d relés</item>
            </plurals>
            <string name="last">Feito</string>
        </resources>

        """.trimIndent()

    private val spanish = portuguese.replace("Entrar", "Iniciar sesión").replace("Feito", "Hecho")
    private val spain = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <string name=\"login\">Acceder</string>\n</resources>\n"

    private val composeFiles =
        mapOf(
            "values" to english,
            "values-pt" to portuguese,
            "values-es" to spanish,
            "values-es-rES" to spain,
            "values-cs" to portuguese,
        )

    private val androidEnglish = "<resources>\n    <string name=\"login\">Log in</string>\n    <string name=\"share\">Share</string>\n</resources>\n"
    private val androidFiles = mapOf("values" to androidEnglish, "values-pt" to "<resources>\n    <string name=\"login\">Entrar</string>\n</resources>\n")

    private suspend fun plan(
        locale: String,
        vararg edits: TranslationEdit,
    ): TranslationPlan =
        TranslationFix.plan(StringLocale.parse(locale)!!, edits.toList()) { catalog, folder ->
            when (catalog) {
                StringCatalog.COMPOSE -> composeFiles[folder]
                StringCatalog.ANDROID -> androidFiles[folder]
            }
        }

    private fun text(
        key: String,
        value: String,
    ) = TranslationEdit(key, StringValue.Text(value))

    private fun composePath(folder: String) = StringCatalog.COMPOSE.path(folder)

    @Test
    fun aChangeTouchesOnlyItsKey() =
        runTest {
            val plan = plan("pt", text("last", "Concluído"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertEquals(TranslationChangeKind.CHANGED, plan.changes.single().kind)
            assertEquals(portuguese.replace(">Feito<", ">Concluído<"), plan.files[composePath("values-pt")])
        }

    @Test
    fun aMissingKeyIsAddedWhereEnglishHasIt() =
        runTest {
            val plan = plan("pt", text("missing_one", "Configurações"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertEquals(TranslationChangeKind.ADDED, plan.changes.single().kind)
            assertEquals(
                portuguese.replace("<string name=\"login\">Entrar</string>\n", "<string name=\"login\">Entrar</string>\n    <string name=\"missing_one\">Configurações</string>\n"),
                plan.files[composePath("values-pt")],
            )
        }

    @Test
    fun aKeyInBothCatalogsWithTheSameEnglishChangesInBoth() =
        runTest {
            val plan = plan("pt", text("login", "Iniciar sessão"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertEquals(setOf(StringCatalog.COMPOSE, StringCatalog.ANDROID), plan.changes.map { it.catalog }.toSet())
            assertEquals(2, plan.files.size)
        }

    @Test
    fun anApostropheIsEscapedOnlyInTheAndroidTree() =
        runTest {
            val plan = plan("pt", text("login", "Entre d'aqui"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertTrue(">Entre d'aqui<" in plan.files[composePath("values-pt")]!!)
            assertTrue(">Entre d\\'aqui<" in plan.files[StringCatalog.ANDROID.path("values-pt")]!!)
        }

    @Test
    fun placeholdersMustMatchEnglish() =
        runTest {
            val plan = plan("pt", text("greeting", "Olá!"))
            assertFalse(plan.canPropose)
            assertTrue(plan.problems.single().contains("placeholders"), plan.problems.toString())
            assertTrue(plan.files.isEmpty())
        }

    @Test
    fun barePlaceholdersAreRefused() =
        runTest {
            val plan = plan("pt", text("greeting", "Olá, %s"))
            assertFalse(plan.canPropose)
        }

    @Test
    fun aPluralNeedsEveryCategoryOfTheLanguage() =
        runTest {
            val czechMissing = plan("cs", TranslationEdit("relays", StringValue.Plural(mapOf("one" to "%1\$d relé", "other" to "%1\$d relé"))))
            assertFalse(czechMissing.canPropose)
            assertTrue(czechMissing.problems.any { "few" in it && "many" in it }, czechMissing.problems.toString())

            val czech = plan("cs", TranslationEdit("relays", StringValue.Plural(mapOf("one" to "%1\$d relé", "few" to "%1\$d relé", "many" to "%1\$d relé", "other" to "%1\$d relé"))))
            assertTrue(czech.canPropose, czech.problems.toString())
        }

    @Test
    fun aPluralIsNotAString() =
        runTest {
            assertFalse(plan("pt", text("relays", "%1\$d relés")).canPropose)
            assertFalse(plan("pt", TranslationEdit("last", StringValue.Plural(mapOf("one" to "a", "other" to "b")))).canPropose)
        }

    @Test
    fun englishIsNeverWritten() =
        runTest {
            val plan = plan("en", text("login", "Sign in"))
            assertFalse(plan.canPropose)
            assertTrue(plan.files.isEmpty())
        }

    @Test
    fun aLanguageWithNoFolderIsRefused() =
        runTest {
            assertFalse(plan("de", text("login", "Anmelden")).canPropose)
        }

    @Test
    fun aRegionWithNoFolderOfItsOwnFixesTheLanguageItReads() =
        runTest {
            // The app shows pt-BR values-pt: the fix goes there, not to a values-pt-rBR that doesn't exist.
            val plan = plan("pt-BR", text("last", "Concluído"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertEquals("values-pt", plan.locale.folder)
            assertEquals(portuguese.replace(">Feito<", ">Concluído<"), plan.files[composePath("values-pt")])
            // en-US reads English, which is never written.
            assertFalse(plan("en-US", text("login", "Sign in")).canPropose)
        }

    @Test
    fun untranslatableAndUnknownKeysAreRefused() =
        runTest {
            assertFalse(plan("pt", text("brand", "Ametista")).canPropose)
            assertFalse(plan("pt", text("no_such_key", "x")).canPropose)
        }

    @Test
    fun aRegionalValueTheSameAsItsBaseIsRemoved() =
        runTest {
            val plan = plan("es-ES", text("login", "Iniciar sesión"))
            assertTrue(plan.canPropose, plan.problems.toString())
            assertEquals(TranslationChangeKind.REMOVED_SAME_AS_BASE, plan.changes.single().kind)
            assertEquals("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n", plan.files[composePath("values-es-rES")])
        }

    @Test
    fun sayingWhatItAlreadySaysChangesNothing() =
        runTest {
            val plan = plan("pt", text("last", "Feito"))
            assertFalse(plan.canPropose)
            assertTrue(plan.changes.isEmpty())
            assertEquals(1, plan.unchanged.size)
        }

    @Test
    fun androidEscapesInTheComposeCatalogAreRefused() =
        runTest {
            assertFalse(plan("pt", text("last", "Feito\\'")).canPropose)
        }

    @Test
    fun theDescriptionNamesTheLocaleAndKeys() =
        runTest {
            val plan = plan("pt", text("last", "Concluído"))
            val description = TranslationMessages.description(plan, TranslationNotes(nativeSpeaker = true, unsureTerms = listOf("relé"), draftedBy = "the Amethyst assistant"))
            assertTrue("`values-pt`" in description)
            assertTrue("`last`" in description)
            assertTrue("“Feito” → “Concluído”" in description)
            assertTrue("native speaker of pt" in description)
            assertTrue("\"relé\"" in description)
            assertEquals("fix(i18n): pt translation of last", TranslationMessages.title(plan))
        }

    @Test
    fun theDescriptionShowsThePictureOnlyAtAPlainAddress() =
        runTest {
            val plan = plan("pt", text("last", "Concluído"))
            val shown = TranslationMessages.description(plan, TranslationNotes(true, draftedBy = "test", pictures = listOf("On screen" to "https://b.example/abc.png")))
            assertTrue("## Where it shows\n\n![On screen](https://b.example/abc.png)" in shown, shown)
            // A server's answer can't close the link and write its own markdown.
            val hostile = TranslationMessages.description(plan, TranslationNotes(true, draftedBy = "test", pictures = listOf("x" to "https://b.example/a.png) [click](https://evil.example")))
            assertFalse("Where it shows" in hostile, hostile)
            assertFalse("evil" in hostile, hostile)
        }
}
