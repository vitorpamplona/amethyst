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
package com.vitorpamplona.geode.config

import com.vitorpamplona.geode.extraPragmas
import com.vitorpamplona.geode.personal.PERSONAL_CACHE_KIB
import com.vitorpamplona.geode.personal.personalPragmas
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonalConfigTest {
    private val owner = KeyPair().pubKey.toHexKey()

    @Test
    fun offUnlessAnOwnerIsSet() {
        assertFalse(StaticConfig().personal.enabled)
        val config = StaticConfig.fromToml("[personal]\nowner = \"$owner\"\ndata_dir = \"/var/lib/geode\"\n")
        assertTrue(config.personal.enabled)
        assertEquals("/dm", config.personal.dm_path)
        assertEquals(5, config.personal.min_rank, "the app's default minimum trust score")
        config.validate()
    }

    @Test
    fun refusesWhatWouldBreakTheRule() {
        fun fails(toml: String) = assertFailsWith<IllegalArgumentException> { StaticConfig.fromToml(toml).validate() }
        fails("[personal]\nowner = \"not a key\"\n")
        fails("[personal]\nowner = \"abcd\"\n")
        fails("[personal]\nowner = \"$owner\"\ntrust_provider = \"$owner\"\n")
        fails("[personal]\nowner = \"$owner\"\ndm_path = \"/\"\n")
        fails("[personal]\nowner = \"$owner\"\nmin_rank = 101\n")
        fails("[personal]\nowner = \"$owner\"\n\n[[mirror]]\nurl = \"wss://relay.example.com\"\n")
    }

    @Test
    fun aFormLeftEmptyMeansNoTrustProviderButNeverNoOwner() {
        val config = StaticConfig.fromToml("[personal]\nowner = \"$owner\"\ntrust_provider = \"\"\ntrust_relay = \"wss://scores.example.com\"\n")
        assertNull(config.personal.trust_provider)
        assertNull(config.personal.trust_relay)
        config.validate()
        assertFailsWith<IllegalArgumentException> { StaticConfig.fromToml("[personal]\nowner = \"\"\n").validate() }
        // A provider with no relay is still a mistake.
        assertFailsWith<IllegalArgumentException> { StaticConfig.fromToml("[personal]\nowner = \"$owner\"\ntrust_provider = \"$owner\"\n").validate() }
    }

    @Test
    fun databaseTuningBecomesPragmas() {
        assertEquals(listOf("PRAGMA synchronous = OFF;"), StaticConfig().database.extraPragmas())
        val db = StaticConfig.fromToml("[database]\ncache_size_kib = 4096\nmmap_size = 1024\n").database
        assertEquals(listOf("PRAGMA synchronous = OFF;", "PRAGMA mmap_size = 1024;", "PRAGMA cache_size = -4096;"), db.extraPragmas())
        assertEquals("PRAGMA cache_size = -8192;", StaticConfig().database.extraPragmas(PERSONAL_CACHE_KIB).last())
    }

    @Test
    fun aPersonalServerNeverWritesWithSynchronousOff() {
        assertEquals(listOf("PRAGMA synchronous = NORMAL;", "PRAGMA cache_size = -8192;"), StaticConfig().database.personalPragmas())
        val full = StaticConfig.fromToml("[database]\nsynchronous = \"FULL\"\ncache_size_kib = 4096\n").database
        assertEquals(listOf("PRAGMA synchronous = FULL;", "PRAGMA cache_size = -4096;"), full.personalPragmas())
    }
}
