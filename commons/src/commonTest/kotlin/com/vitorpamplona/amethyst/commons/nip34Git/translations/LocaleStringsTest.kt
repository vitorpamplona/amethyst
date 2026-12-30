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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocaleStringsTest {
    private val file =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <!-- A license header that must survive -->
        <resources>
            <!-- Login & Auth -->
            <string name="login">Entrar</string>
            <string name="brand" translatable="false">Amethyst</string>
            <!-- <string name="commented">Not real</string> -->
            <plurals name="relays">
                <item quantity="one">%1${'$'}d relé</item>
                <item quantity="other">%1${'$'}d relés</item>
            </plurals>
            <string name="cdata"><![CDATA[Bloquear & Ocultar </string>]]></string>
            <string name="last">Fim</string>
        </resources>

        """.trimIndent()

    @Test
    fun readsEveryElementOutsideComments() {
        val strings = LocaleStrings.parse(file)
        assertEquals(listOf("login", "brand", "relays", "cdata", "last"), strings.names)
        assertFalse(strings["brand"]!!.translatable)
        assertNull(strings["commented"])
        assertEquals(listOf("one" to "%1\$d relé", "other" to "%1\$d relés"), strings["relays"]!!.rawItems)
        assertEquals("<![CDATA[Bloquear & Ocultar </string>]]>", strings["cdata"]!!.rawText)
        assertTrue(strings.duplicates.isEmpty())
    }

    @Test
    fun noEditGivesBackTheSameBytes() {
        assertEquals(file, LocaleStrings.parse(file).edit(emptyList()))
    }

    @Test
    fun aStringEditChangesOnlyItsText() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetString("login", "Iniciar sessão")))
        assertEquals(file.replace(">Entrar<", ">Iniciar sessão<"), edited)
    }

    @Test
    fun aPluralEditKeepsTheIndentation() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetPlurals("relays", listOf("one" to "%1\$d servidor", "other" to "%1\$d servidores"))))
        val expected =
            file
                .replace("%1\$d relé<", "%1\$d servidor<")
                .replace("%1\$d relés<", "%1\$d servidores<")
        assertEquals(expected, edited)
    }

    @Test
    fun aNewKeyGoesAfterTheOneNamed() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetString("new_one", "Novo", after = "login")))
        assertEquals(file.replace("    <string name=\"login\">Entrar</string>\n", "    <string name=\"login\">Entrar</string>\n    <string name=\"new_one\">Novo</string>\n"), edited)
    }

    @Test
    fun aNewKeyWithNoPlaceGoesAtTheEnd() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetString("tail", "Cauda")))
        assertEquals(file.replace("</resources>", "    <string name=\"tail\">Cauda</string>\n</resources>"), edited)
    }

    @Test
    fun aNewPluralIsWrittenInTheFilesLayout() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetPlurals("notes", listOf("one" to "%1\$d nota", "other" to "%1\$d notas"), after = "last")))
        val block = "    <plurals name=\"notes\">\n        <item quantity=\"one\">%1\$d nota</item>\n        <item quantity=\"other\">%1\$d notas</item>\n    </plurals>\n"
        assertEquals(file.replace("</resources>", block + "</resources>"), edited)
    }

    @Test
    fun removingTakesTheWholeLine() {
        val edited = LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.Remove("last")))
        assertEquals(file.replace("    <string name=\"last\">Fim</string>\n", ""), edited)
    }

    @Test
    fun anInsertNextToAnEditedKeyLandsBetweenThem() {
        val edited =
            LocaleStrings.parse(file).edit(
                listOf(
                    LocaleFileEdit.SetString("brand_x", "X", after = "login"),
                    LocaleFileEdit.SetString("brand", "Ametista"),
                ),
            )
        assertTrue("<string name=\"login\">Entrar</string>\n    <string name=\"brand_x\">X</string>\n    <string name=\"brand\" translatable=\"false\">Ametista</string>" in edited, edited)
    }

    @Test
    fun aDuplicateIsReported() {
        val broken = file.replace("<string name=\"last\">", "<string name=\"login\">")
        assertEquals(setOf("login"), LocaleStrings.parse(broken).duplicates)
    }

    @Test
    fun anUnclosedElementIsRefused() {
        assertFailsWith<IllegalArgumentException> { LocaleStrings.parse("<resources><string name=\"a\">x</resources>") }
    }

    @Test
    fun theWrongKindIsRefused() {
        assertFailsWith<IllegalArgumentException> { LocaleStrings.parse(file).edit(listOf(LocaleFileEdit.SetString("relays", "x"))) }
    }

    @Test
    fun aStringArrayIsNotAString() {
        val strings = LocaleStrings.parse("<resources>\n    <string-array name=\"a\">\n        <item>x</item>\n    </string-array>\n    <string name=\"b\">y</string>\n</resources>\n")
        assertEquals(LocaleEntryType.STRING_ARRAY, strings["a"]!!.type)
        assertEquals("y", strings["b"]!!.rawText)
    }
}
