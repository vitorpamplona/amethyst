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
package com.vitorpamplona.amethyst.commons.softwareapps

import com.vitorpamplona.amethyst.commons.appupdate.AndroidRelease
import com.vitorpamplona.amethyst.commons.appupdate.AndroidReleaseEvents
import com.vitorpamplona.amethyst.commons.appupdate.ReleaseFilesException
import com.vitorpamplona.amethyst.commons.appupdate.SoftwareListings
import com.vitorpamplona.amethyst.commons.appupdate.ZapstoreConfig
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoftwareListingsTest {
    private val pubkey = "b".repeat(64)
    private val config = ZapstoreConfig(name = "Amethyst", description = "text", website = "https://a.example", communities = listOf("c1"))

    private fun fresh(
        config: ZapstoreConfig = this.config,
        platforms: List<String> = listOf("android-arm64-v8a"),
    ) = AndroidReleaseEvents.listing(config, null, emptyList(), platforms, createdAt = 2_000)

    private fun published(
        vararg tags: Array<String>,
        content: String = "text",
        createdAt: Long = 1_000,
    ) = SoftwareApplicationEvent("0".repeat(64), pubkey, createdAt, arrayOf(*tags), content, "")

    private fun merged(published: SoftwareApplicationEvent) = SoftwareListings.next(fresh(), published, AndroidReleaseEvents.MANAGED_LISTING_TAGS)

    @Test
    fun keepsWhatTheReleaseToolDoesNotWrite() {
        val others = listOf(arrayOf("p", "c".repeat(64)), arrayOf("zap", "c".repeat(64), "", "1"), arrayOf("x-unknown", "1"), arrayOf("a", "30267:$pubkey:apps"))
        val next = assertNotNull(merged(published(arrayOf("d", AndroidRelease.APP_ID), *others.toTypedArray())))
        others.forEach { kept -> assertTrue(next.tags.any { it.contentEquals(kept) }, kept.joinToString()) }
    }

    @Test
    fun platformsOfOlderReleasesStay() {
        val next = assertNotNull(merged(published(arrayOf("f", "android-x86"))))
        assertEquals(
            setOf("android-arm64-v8a", "android-x86"),
            next.tags
                .filter { it[0] == "f" }
                .map { it[1] }
                .toSet(),
        )
    }

    @Test
    fun whatTheYamlNoLongerSaysGoesAway() {
        val next = assertNotNull(merged(published(arrayOf("license", "MIT"), arrayOf("t", "old"), arrayOf("h", "c0"), arrayOf("a", "30617:$pubkey:repo"))))
        assertTrue(next.tags.none { it[0] in setOf("license", "t", "a") })
        assertEquals(listOf("c1"), next.tags.filter { it[0] == "h" }.map { it[1] })
    }

    @Test
    fun aBuilderWithoutAFieldLeavesItAlone() {
        val next = assertNotNull(SoftwareListings.next(fresh(), published(arrayOf("license", "MIT"))))
        assertContentEquals(arrayOf("license", "MIT"), next.tags.first { it[0] == "license" })
    }

    @Test
    fun nothingToPublishWhenOnlyTheOrderDiffers() {
        assertNull(merged(published(*fresh().tags.reversedArray())))
        assertNotNull(merged(published(*fresh().tags, content = "other")))
    }

    @Test
    fun theUpdateIsNewerThanWhatItReplaces() {
        assertEquals(5_001, merged(published(arrayOf("f", "x"), createdAt = 5_000))?.createdAt)
    }

    @Test
    fun aRepositoryOnNostrIsAnAddressWithItsRelay() {
        val relay = RelayUrlNormalizer.normalize("wss://relay.example")
        val naddr = NAddress.create(30617, pubkey, "amethyst", relay)
        val tags = fresh(config.copy(repository = naddr)).tags
        assertContentEquals(arrayOf("a", "30617:$pubkey:amethyst", relay.url), tags.first { it[0] == "a" })
        assertTrue(tags.none { it[0] == "repository" })
        assertFailsWith<ReleaseFilesException> { fresh(config.copy(repository = NAddress.create(30023, pubkey, "post", relay))) }
        assertFailsWith<ReleaseFilesException> { fresh(config.copy(repository = "naddr1broken")) }
    }
}
