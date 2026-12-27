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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.actions.RawEventActions.Overrides
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.crypto.verifyId
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RawEventActionsTest {
    private val signer = NostrSignerInternal(KeyPair())

    @Test
    fun missingFieldsGetTheirDefaults() {
        val draft = RawEventActions.merge(Rumor.fromJson("""{"tags":[["t","spam"]]}"""), Overrides(), now = 1700000000)
        assertEquals(1, draft.kind)
        assertEquals("", draft.content)
        assertEquals(1700000000, draft.createdAt)
        assertContentEquals(arrayOf("t", "spam"), draft.tags.single())
        assertTrue(draft.changed)
    }

    @Test
    fun aFieldGivenAsZeroIsNotMissing() {
        val draft = RawEventActions.merge(Rumor.fromJson("""{"kind":0,"created_at":0,"content":"{}","tags":[]}"""), Overrides(), now = 1700000000)
        assertEquals(0, draft.kind)
        assertEquals(0, draft.createdAt)
        assertFalse(draft.changed)
    }

    @Test
    fun overridesReplaceValuesAndAppendTags() {
        val partial = Rumor.fromJson("""{"kind":7,"content":"a","created_at":5,"tags":[["t","one"]]}""")
        val draft = RawEventActions.merge(partial, Overrides(kind = 1, content = "b", createdAt = 6, tags = arrayOf(arrayOf("t", "two"))))
        assertEquals(1, draft.kind)
        assertEquals("b", draft.content)
        assertEquals(6, draft.createdAt)
        assertEquals(listOf("one", "two"), draft.tags.map { it[1] })
        assertTrue(draft.changed)
    }

    @Test
    fun aSignedEventStandsUntilItIsChanged() =
        runTest {
            val signed = RawEventActions.sign(RawEventActions.merge(null, Overrides(content = "hi")), signer)
            assertTrue(signed.verify())
            assertTrue(signed.tags.isEmpty())

            val same = RawEventActions.merge(Rumor.create(signed), Overrides())
            assertTrue(RawEventActions.stands(signed, same))
            assertFalse(RawEventActions.stands(signed, RawEventActions.merge(Rumor.create(signed), Overrides(content = "no"))))
            assertFalse(RawEventActions.stands(null, same))

            val forged = Event(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, "other", signed.sig)
            assertFalse(RawEventActions.stands(forged, RawEventActions.merge(Rumor.create(forged), Overrides())))
        }

    @Test
    fun anUnsignedEventHasItsId() {
        val event = RawEventActions.unsigned(RawEventActions.merge(null, Overrides(content = "hi")), signer.pubKey)
        assertTrue(event.verifyId())
        assertEquals("", event.sig)
        assertEquals(signer.pubKey, event.pubKey)
    }
}
