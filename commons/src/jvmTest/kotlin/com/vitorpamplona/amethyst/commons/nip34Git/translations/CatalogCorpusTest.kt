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
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The parser, the codec and the rules over the repository's own catalogs, which CI keeps clean:
 * every file reads and writes back byte for byte, every value survives a decode and encode, and
 * every translation the catalogs hold today passes [TranslationRules]. A rule that fails a value CI
 * accepts is stricter than CI and would refuse fixes it shouldn't.
 */
class CatalogCorpusTest {
    private val repo = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "commonsUI/src/commonMain/composeResources/values/strings.xml").isFile }

    private fun folders(catalog: StringCatalog): List<File> =
        File(repo, catalog.root)
            .listFiles()
            .orEmpty()
            .filter { it.name == "values" || it.name.startsWith("values-") }
            .filter { File(it, StringCatalog.FILE).isFile }
            .sortedBy { it.name }

    private fun text(
        catalog: StringCatalog,
        folder: String,
    ): String? = File(repo, catalog.pathText(folder)).takeIf { it.isFile }?.readText()

    @Test
    fun everyFileReadsAndWritesBackByteForByte() {
        var files = 0
        for (catalog in StringCatalog.entries) {
            for (folder in folders(catalog)) {
                val original = File(folder, StringCatalog.FILE).readText()
                val strings = LocaleStrings.parse(original)
                assertEquals(original, strings.edit(emptyList()), "${folder.name} changed with no edit")
                assertTrue(strings.duplicates.isEmpty(), "${catalog.root}/${folder.name} declares ${strings.duplicates} twice")
                files++
            }
        }
        assertTrue(files > 40, "only $files catalog files found")
    }

    @Test
    fun everyValueSurvivesDecodeAndEncode() {
        for (catalog in StringCatalog.entries) {
            for (folder in folders(catalog)) {
                val strings = LocaleStrings.parse(File(folder, StringCatalog.FILE).readText())
                for (entry in strings.entries) {
                    val raws = if (entry.type == LocaleEntryType.PLURALS) entry.rawItems.map { it.second } else listOf(entry.rawText)
                    for (raw in raws) {
                        val shown = StringEscaping.decode(raw, catalog)
                        assertEquals(shown, StringEscaping.decode(StringEscaping.encode(shown, catalog), catalog), "${folder.name}/${entry.name}: $raw")
                    }
                }
            }
        }
    }

    @Test
    fun everyTranslationTheCatalogsHoldPassesTheRules() {
        val failures = ArrayList<String>()
        for (catalog in StringCatalog.entries) {
            val english = LocaleStrings.parse(text(catalog, "values")!!)
            for (folder in folders(catalog)) {
                if (folder.name == "values") continue
                val locale = StringLocale.parse(folder.name) ?: continue
                if (!PluralCategories.isKnown(locale)) continue
                val strings = LocaleStrings.parse(File(folder, StringCatalog.FILE).readText())
                for (entry in strings.entries) {
                    val source = english[entry.name] ?: continue
                    if (!source.translatable || source.type != entry.type) continue
                    val englishValue = StringValue.of(source, catalog) ?: continue
                    val value = StringValue.of(entry, catalog) ?: continue
                    if (entry.name in knownBugs || "${folder.name}/${entry.name}" in knownBugs) continue
                    failures.addAll(TranslationRules.check(entry.name, englishValue, value, locale, catalog).map { "${catalog.name} ${folder.name}: $it" })
                }
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} existing translations fail the rules:\n" + failures.joinToString("\n"))
    }

    /**
     * Translations in the catalog today that the rules rightly refuse: real bugs these rules found
     * (2026-12-29), not rules stricter than they should be. Fixing one removes it from here.
     */
    private val knownBugs =
        setOf(
            // English moved to %1$s:%2$s; most locales still write %1$02d, which compose-resources doesn't format.
            "call_duration_minutes_seconds",
            "call_duration_hours_minutes_seconds",
            // Latvian lacks its zero category, which most counts reach.
            "values-lv/cashu_sats",
            "values-lv/cashu_sats_lost",
            "values-lv/cashu_sats_returned",
            // A one without the count, where one is not only 1 (0 too in fr and pt).
            "values-fr/assistant_card_catch_up",
            "values-pt/assistant_card_catch_up",
            "values-pt/git_file_blame_truncated",
            "values-pt/front_page_schedule_every_hours",
            "values-pt/front_page_schedule_times_a_day",
        )

    @Test
    fun aRealFixChangesOneLineOfARealFile() =
        runTest {
            val pt = LocaleStrings.parse(text(StringCatalog.COMPOSE, "values-pt")!!)
            val key = pt.entries.first { it.type == LocaleEntryType.STRING && it.translatable && "%" !in it.rawText && it.rawText.isNotBlank() && '\'' !in it.rawText }.name
            val plan = TranslationFix.plan(StringLocale("pt"), listOf(TranslationEdit(key, StringValue.Text("Um texto novo")))) { catalog, folder -> text(catalog, folder) }
            assertTrue(plan.canPropose, plan.problems.toString())
            val before = text(StringCatalog.COMPOSE, "values-pt")!!.lines()
            val after = plan.files[StringCatalog.COMPOSE.path("values-pt")]!!.lines()
            assertEquals(before.size, after.size)
            assertEquals(1, before.indices.count { before[it] != after[it] })
        }
}
