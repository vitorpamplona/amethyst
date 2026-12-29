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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringCatalog
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringValue
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChange
import com.vitorpamplona.amethyst.commons.nip34Git.translations.TranslationChangeKind
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a draft's changes draw in place while the user tries them. */
class LabelOverridesTest {
    private fun change(
        key: String,
        english: StringValue,
        before: StringValue?,
        after: StringValue,
        catalog: StringCatalog = StringCatalog.COMPOSE,
    ) = TranslationChange(catalog, key, english, before, after, if (before == null) TranslationChangeKind.ADDED else TranslationChangeKind.CHANGED)

    @Test
    fun aTextDrawsItsNewText() {
        val overrides = labelOverrides(listOf(change("log_in", StringValue.Text("Log in"), StringValue.Text("Log in"), StringValue.Text("Entrar"))))
        assertEquals("Entrar", overrides.getValue("log_in").templateFor("Log in"))
    }

    @Test
    fun aPluralDrawsTheFormOfTheCategoryTheAppPicked() {
        val english = StringValue.Plural(mapOf("one" to "%1\$d reply", "other" to "%1\$d replies"))
        val before = StringValue.Plural(mapOf("one" to "%1\$d resposta", "other" to "%1\$d respostas"))
        val after = StringValue.Plural(mapOf("one" to "%1\$d comentário", "many" to "%1\$d de comentários", "other" to "%1\$d comentários"))
        val replies = labelOverrides(listOf(change("replies", english, before, after))).getValue("replies")
        assertEquals("%1\$d comentário", replies.templateFor("%1\$d resposta"))
        assertEquals("%1\$d comentários", replies.templateFor("%1\$d respostas"))
        // The English the app showed while the locale had none.
        assertEquals("%1\$d comentário", replies.templateFor("%1\$d reply"))
        // A form it can't place takes `other`.
        assertEquals("%1\$d comentários", replies.templateFor("something else"))
    }

    @Test
    fun aKeyInBothCatalogsTakesTheSharedOne() {
        val overrides =
            labelOverrides(
                listOf(
                    change("log_in", StringValue.Text("Log in"), null, StringValue.Text("Android"), StringCatalog.ANDROID),
                    change("log_in", StringValue.Text("Log in"), null, StringValue.Text("Shared")),
                ),
            )
        assertEquals("Shared", overrides.getValue("log_in").templateFor("Log in"))
    }
}
