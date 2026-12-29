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
package com.vitorpamplona.amethyst.commons.hosting

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A move follows the new server's copy, and gives up when that server stops answering. */
class PersonalServerMoveCopyTest {
    private val from = PersonalServerAddresses("203.0.113.7")
    private val to = PersonalServerAddresses("203.0.113.8")

    @Test
    fun aNewServerThatStopsAnsweringStopsTheMove() =
        runTest {
            var looks = 0
            val move =
                PersonalServerMove(
                    rpc = { _, _, _ -> Result.success(null) },
                    fetchStatus = {
                        // It answers once, to start the copy, then never again.
                        if (looks++ == 0) {
                            Result.success(PersonalServerStatus.parse(Json.parseToJsonElement("""{"version":"1.24.0","self":"${"c".repeat(64)}"}""").jsonObject))
                        } else {
                            Result.failure(IllegalStateException("connection refused"))
                        }
                    },
                    pollMs = 1,
                    silentLimitMs = 100,
                )
            val e =
                withContext(Dispatchers.Default) {
                    withTimeout(10_000) { assertFailsWith<PersonalServerMove.MoveException> { move.copy(from, to) } }
                }
            assertEquals(PersonalServerMove.Problem.COPY_FAILED, e.problem)
            assertTrue("connection refused" in e.message!!, e.message)
        }
}
