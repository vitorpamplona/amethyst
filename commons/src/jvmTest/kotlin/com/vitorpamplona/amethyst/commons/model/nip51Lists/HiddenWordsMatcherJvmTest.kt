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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.sun.management.ThreadMXBean
import com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata
import java.lang.management.ManagementFactory
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HiddenWordsMatcherJvmTest {
    /**
     * Every text field of quartz's [UserMetadata], the ones `anyPropertyContains` scans and the
     * ones it does not, with a word planted in each in turn: the matcher's profile check must
     * agree with quartz's on each, so a field quartz starts to scan cannot be missed here.
     */
    @Test
    fun theProfileCheckAgreesWithQuartzOnEveryTextField() {
        val matcher = HiddenWordsMatcher.of(setOf("airdrop"))
        val fields =
            UserMetadata::class.java.declaredFields
                .filter { it.type == String::class.java && !Modifier.isStatic(it.modifiers) }
                .onEach { it.isAccessible = true }
        assertTrue(fields.size >= 9, "UserMetadata's text fields were found: ${fields.map { it.name }}")

        val scanned = mutableListOf<String>()
        for (field in fields) {
            val profile = UserMetadata()
            field.set(profile, "a free AIRDROP here")
            val quartz = profile.anyPropertyContains(matcher.terms)
            assertEquals(quartz, matcher.matches(profile), "field ${field.name}")
            if (quartz) scanned.add(field.name)
        }
        assertEquals(
            setOf("name", "displayName", "picture", "banner", "about", "lud06", "lud16", "nip05", "website"),
            scanned.toSet(),
            "the nine fields quartz scans today",
        )
        assertEquals(UserMetadata().anyPropertyContains(matcher.terms), matcher.matches(UserMetadata()), "no field set")
    }

    /**
     * [HiddenWordsMatcher.matches] allocates nothing, at any number of words: on the automaton,
     * on a candidate its confirmation turns down, and on the terms scanned the old way.
     */
    @Test
    fun matchingAllocatesNothing() {
        val threads = ManagementFactory.getThreadMXBean() as? ThreadMXBean ?: return
        val matcher = HiddenWordsMatcher.of(List(1_000) { "spamword$it" }.toSet() + "airdrop", setOf("straße", "ΟΔΟΣ"))
        // "aırdrop" (dotless ı) folds to a word and is turned down; "straße" is one of the terms
        // scanned the old way. No char in it is one the matching skeleton rewrites.
        val text = "An ordinary note about coffee, relays and the weather, with no aırdrop in it at all. ".repeat(4)
        var found = 0
        repeat(2_000) { if (matcher.matches(text)) found++ }

        val thread = Thread.currentThread().id
        val before = threads.getThreadAllocatedBytes(thread)
        repeat(10_000) { if (matcher.matches(text)) found++ }
        val allocated = threads.getThreadAllocatedBytes(thread) - before

        assertEquals(0, found)
        // The bean's own call allocates a little; 10,000 scans that allocated would show megabytes.
        assertTrue(allocated < 64_000, "10,000 scans allocated $allocated bytes")
    }
}
