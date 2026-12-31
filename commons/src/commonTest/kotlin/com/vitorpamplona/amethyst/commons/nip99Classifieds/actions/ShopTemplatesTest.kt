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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingProblem
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ShippingService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShopTemplatesTest {
    private val seller = "1".repeat(64)
    private val id = "a".repeat(64)
    private val sig = "0".repeat(128)

    private fun names(tags: Array<Array<String>>) = tags.map { it.toList() }.toSet()

    private val post =
        ShippingForm(
            title = "Post",
            price = "4,50",
            currency = "eur",
            countries = listOf("PT", "ES"),
            durationMin = "2",
            durationMax = "5",
            regions = "pt-11, ES-MD",
            maxWeight = "2",
            pricePerWeight = "0.75",
            carrier = "CTT",
        )

    @Test
    fun aShippingOptionFollowsTheSpec() {
        assertEquals(emptySet(), post.problems())
        val tags = names(ShippingTemplates.create(post.toDetails(), "post", 100).tags)
        assertTrue(tags.contains(listOf("price", "4.50", "EUR")))
        assertTrue(tags.contains(listOf("country", "PT", "ES")))
        assertTrue(tags.contains(listOf("service", "standard")))
        assertTrue(tags.contains(listOf("duration", "2", "5", "D")))
        assertTrue(tags.contains(listOf("weight-max", "2", "kg")))
        assertTrue(tags.contains(listOf("price-weight", "0.75", "EUR", "kg")))
        assertTrue(tags.any { it[0] == "region" && it.contains("PT-11") })
    }

    @Test
    fun editingAShippingOptionKeepsOtherTagsAndClearsItsOwn() {
        val made = ShippingTemplates.create(post.toDetails(), "post", 100)
        val option = ShippingOptionEvent(id, seller, 100, made.tags + arrayOf(arrayOf("dim-max", "10x10x10", "cm"), arrayOf("x-app", "1")), "", sig)
        assertEquals(post.copy(price = "4.50", currency = "EUR", regions = "PT-11, ES-MD"), ShippingForm.of(option))

        val edited = ShippingTemplates.edit(option, ShippingForm.of(option).copy(price = "0", carrier = "", maxWeight = "", pricePerWeight = "", regions = "").toDetails(), 50)
        val tags = names(edited.tags)
        assertEquals(101, edited.createdAt)
        assertTrue(tags.containsAll(listOf(listOf("dim-max", "10x10x10", "cm"), listOf("x-app", "1"), listOf("d", "post"), listOf("price", "0", "EUR"))))
        assertTrue(edited.tags.none { it[0] in setOf("carrier", "weight-max", "price-weight", "region") })
    }

    @Test
    fun aShippingOptionSaysWhatIsMissing() {
        assertEquals(setOf(ShippingProblem.NO_TITLE, ShippingProblem.BAD_PRICE, ShippingProblem.NO_COUNTRY), ShippingForm().problems())
        assertEquals(setOf(ShippingProblem.NO_PICKUP_PLACE), post.copy(service = ShippingService.PICKUP).problems())
        assertEquals(setOf(ShippingProblem.BAD_REGION, ShippingProblem.BAD_DURATION), post.copy(regions = "Lisbon", durationMin = "9").problems())
    }

    @Test
    fun aCollectionEditKeepsWhatItDoesNotName() {
        val mug = Address(30402, seller, "mug")
        val hat = Address(30402, seller, "hat")
        val collection =
            ProductCollectionEvent(
                id,
                seller,
                100,
                arrayOf(arrayOf("d", "c"), arrayOf("title", "Old"), arrayOf("a", mug.toValue(), "wss://r/"), arrayOf("a", "31990:$seller:app"), arrayOf("shipping_option", "30406:$seller:post"), arrayOf("x-app", "1")),
                "about",
                sig,
            )
        val edited = CollectionTemplates.edit(collection, CollectionTemplates.Details(title = "New", products = listOf(mug, hat)), 200)
        assertEquals(
            setOf(
                listOf("d", "c"),
                listOf("title", "New"),
                listOf("a", mug.toValue(), "wss://r/"),
                listOf("a", hat.toValue()),
                listOf("a", "31990:$seller:app"),
                listOf("shipping_option", "30406:$seller:post"),
                listOf("x-app", "1"),
            ),
            names(edited.tags),
        )
        assertEquals("about", edited.content)
    }

    @Test
    fun thePaymentPreferenceKeepsTheRestOfTheProfile() {
        val profile = MetadataEvent(id, seller, 100, arrayOf(arrayOf("i", "github:x", "p"), arrayOf("payment_preference", "ecash")), """{"name":"Ana","lud16":"ana@x.com","custom":{"a":1}}""", sig)
        assertEquals(PaymentPreference.ECASH, profile.paymentPreference())
        val template = MetadataEvent.updatePaymentPreference(profile, PaymentPreference.LUD16, 101)
        val saved = MetadataEvent(id, seller, template.createdAt, template.tags, template.content, sig)
        assertEquals(101, saved.createdAt)
        assertEquals(listOf("payment_preference", "lud16"), saved.tags.single { it[0] == "payment_preference" }.toList())
        assertTrue(names(saved.tags).contains(listOf("i", "github:x", "p")))
        assertEquals(profile.contactMetadataJson(), saved.contactMetadataJson())
    }

    @Test
    fun anEditKeepsConduitsShippingTable() {
        val table = """{"currency":"USD","domestic":{"rules":[{"country":"US","bands":[{"maxWeightGrams":1000,"priceMinor":500}]}]}}"""
        val option = ShippingOptionEvent(id, seller, 100, arrayOf(arrayOf("d", "x"), arrayOf("title", "Rates"), arrayOf("conduit_shipping_table", "1", table)), "", sig)
        val form = ShippingForm.of(option)
        assertEquals(emptySet(), form.problems())
        val edited = ShippingTemplates.edit(option, form.copy(title = "US rates").toDetails(), 100)
        assertEquals(table, edited.tags.single { it[0] == "conduit_shipping_table" }[2])
        assertTrue(edited.tags.none { it[0] == "price" })
        assertTrue(names(edited.tags).contains(listOf("title", "US rates")))
    }

    @Test
    fun aShippingPriceNobodyCanReadIsAskedForAgain() {
        val option = ShippingOptionEvent(id, seller, 100, arrayOf(arrayOf("d", "x"), arrayOf("title", "Post"), arrayOf("price", "1000,00", "EUR"), arrayOf("country", "PT"), arrayOf("service", "standard")), "", sig)
        val form = ShippingForm.of(option)
        assertEquals("1000,00", form.price)
        assertEquals(setOf(ShippingProblem.BAD_PRICE), form.problems())
        assertEquals(emptySet(), form.copy(price = "10").problems())
    }

    @Test
    fun aShippingEditWritesOnlyWhatTheSellerChanged() {
        val foreign =
            arrayOf(
                arrayOf("d", "x"),
                arrayOf("title", "Post"),
                arrayOf("price", "4.50", "EUR"),
                arrayOf("country", "PT"),
                arrayOf("service", "standard"),
                arrayOf("duration", "1", "2", "M"),
                arrayOf("weight-min", "100", "g"),
                arrayOf("weight-max", "2", "kg"),
                arrayOf("price-weight", "0.75", "USD", "lb"),
            )
        val option = ShippingOptionEvent(id, seller, 100, foreign, "", sig)
        val form = ShippingForm.of(option)
        assertEquals(emptySet(), form.problems())
        val edited = ShippingTemplates.edit(option, form.copy(title = "Parcel").toDetails(), 200)
        assertEquals(names(foreign) - setOf(listOf("title", "Post")) + setOf(listOf("title", "Parcel")), names(edited.tags))
    }

    @Test
    fun aRateWithoutACurrencyIsKeptAndOneWrittenHasIt() {
        val foreign = arrayOf(arrayOf("d", "x"), arrayOf("title", "Post"), arrayOf("price", "4.50"), arrayOf("country", "PT"), arrayOf("service", "standard"), arrayOf("price-weight", "0.75", "kg"))
        val option = ShippingOptionEvent(id, seller, 100, foreign, "", sig)
        assertNull(option.unitPrices().single().currency)
        val form = ShippingForm.of(option)

        // Untouched, it stays as another app wrote it.
        val renamed = ShippingTemplates.edit(option, form.copy(title = "Parcel").toDetails(), 200)
        assertTrue(listOf("price-weight", "0.75", "kg") in names(renamed.tags))
        // The form asks for the currency, and the rate gets it.
        assertTrue(ShippingProblem.BAD_CURRENCY in form.copy(pricePerWeight = "1").problems())
        val priced = ShippingTemplates.edit(option, form.copy(pricePerWeight = "1", currency = "EUR").toDetails(), 200)
        assertTrue(listOf("price-weight", "1", "EUR", "kg") in names(priced.tags))
        assertFailsWith<IllegalArgumentException> { ShippingTemplates.edit(option, form.toDetails().copy(pricePerWeight = ShippingTemplates.WeightRate("1", "", "kg")), 200) }
    }

    @Test
    fun eachWeightHasItsOwnUnit() {
        val form = post.copy(minWeight = "500", minWeightUnit = "g", rateUnit = "lb")
        assertEquals(emptySet(), form.problems())
        assertEquals(setOf(ShippingProblem.BAD_WEIGHT_LIMIT), form.copy(minWeight = "2500").problems())
        val tags = names(ShippingTemplates.create(form.toDetails(), "post", 100).tags)
        assertTrue(tags.containsAll(listOf(listOf("weight-min", "500", "g"), listOf("weight-max", "2", "kg"), listOf("price-weight", "0.75", "EUR", "lb"))))
    }
}
