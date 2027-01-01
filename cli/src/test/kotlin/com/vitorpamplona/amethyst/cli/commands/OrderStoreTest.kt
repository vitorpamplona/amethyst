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
package com.vitorpamplona.amethyst.cli.commands

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OrderStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aDamagedFileIsRenamedAndRemembered() {
        val file = File(folder.root, "market.json")
        file.writeText("{\"payments\":[{")
        val lostAt =
            assertNotNull(
                OrderCommands
                    .marketStore(file)
                    .flow.value.paymentsLostAt,
            )
        assertEquals("{\"payments\":[{", File(folder.root, "market.json.damaged1").readText())
        assertEquals(
            lostAt,
            OrderCommands
                .marketStore(file)
                .flow.value.paymentsLostAt,
        )
        assertFalse(File(folder.root, "market.json.damaged2").exists())
    }

    @Test
    fun noFileIsNoLoss() {
        val file = File(folder.root, "market.json")
        assertNull(
            OrderCommands
                .marketStore(file)
                .flow.value.paymentsLostAt,
        )
        assertFalse(file.exists())
    }
}
