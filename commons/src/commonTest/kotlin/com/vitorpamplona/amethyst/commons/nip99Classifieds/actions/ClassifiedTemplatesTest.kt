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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.actions

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClassifiedTemplatesTest {
    private fun signed(
        template: EventTemplate<ClassifiedsEvent>,
        vararg more: Array<String>,
    ) = ClassifiedsEvent("a".repeat(64), "1".repeat(64), template.createdAt, template.tags + more, template.content, "0".repeat(128))

    private val listing =
        signed(
            ClassifiedTemplates.listing(
                ClassifiedTemplates.Listing(
                    title = "Bike",
                    priceSats = "1000",
                    description = "Red #vintage",
                    location = "Lisbon",
                    category = "Sports",
                    pictures = listOf(ProductImageMeta("https://x/1.png", mimeType = "image/png")),
                    summary = "a bike",
                ),
            ),
            arrayOf("shipping_option", "30406:${"1".repeat(64)}:post"),
        )

    @Test
    fun markingItSoldKeepsEverythingElse() {
        val sold = signed(ClassifiedTemplates.edit(listing, ClassifiedTemplates.Changes(status = StatusTag.STATUS.SOLD)))
        assertEquals("sold", sold.status())
        assertEquals(1, sold.tags.count { it[0] == "status" })
        assertEquals(listing.dTag(), sold.dTag())
        assertEquals(listing.content, sold.content)
        assertEquals(
            listing.tags
                .filter { it[0] != "status" }
                .map { it.toList() }
                .toSet(),
            sold.tags
                .filter { it[0] != "status" }
                .map { it.toList() }
                .toSet(),
        )
        assertTrue(sold.createdAt > listing.createdAt)
    }

    @Test
    fun aNewDescriptionBringsItsOwnHashtagsAndKeepsTheCategory() {
        val edited = signed(ClassifiedTemplates.edit(listing, ClassifiedTemplates.Changes(description = "Blue #racer")))
        assertEquals("Blue #racer", edited.content)
        assertEquals(listOf("Sports", "sports", "racer"), edited.categories())

        val moved = signed(ClassifiedTemplates.edit(listing, ClassifiedTemplates.Changes(category = "Transport")))
        assertEquals(listOf("Transport", "transport", "vintage"), moved.categories())
    }

    @Test
    fun blankClearsAndPicturesAreReplaced() {
        val edited =
            signed(
                ClassifiedTemplates.edit(
                    listing,
                    ClassifiedTemplates.Changes(price = PriceTag("20", "EUR", "month"), location = "", summary = "", pictures = listOf(ProductImageMeta("https://x/2.png"))),
                ),
            )
        assertNull(edited.location())
        assertNull(edited.summary())
        assertEquals(PriceTag("20", "EUR", "month"), edited.price())
        assertEquals(listOf("https://x/2.png"), edited.images())
        assertEquals(1, edited.tags.count { it[0] == "imeta" })
    }

    @Test
    fun aPictureThatStaysKeepsItsDescription() {
        val described = IMetaTag("https://x/1.png", mapOf("m" to listOf("image/png"), "dim" to listOf("400x300"), "alt" to listOf("a red bike")))
        val before = signed(ClassifiedTemplates.listing(ClassifiedTemplates.Listing("Bike", "1", "red", pictures = listOf(ProductImageMeta("https://x/1.png")))))
        val withMeta = ClassifiedsEvent(before.id, before.pubKey, before.createdAt, before.tags.filter { it[0] != "imeta" }.toTypedArray() + arrayOf(described.toTagArray()), before.content, before.sig)
        val edited = signed(ClassifiedTemplates.edit(withMeta, ClassifiedTemplates.Changes(pictures = listOf(ProductImageMeta("https://x/1.png"), ProductImageMeta("https://x/2.png")))))
        val first = edited.tags.imetas().first { it.url == "https://x/1.png" }
        assertEquals(described.properties, first.properties)
        assertEquals(2, edited.tags.count { it[0] == "imeta" })
    }
}
