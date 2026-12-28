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

import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.IdentityProofs
import com.vitorpamplona.quartz.nip39ExtIdentities.GitHubIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.TwitterIdentity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfileIdentitiesTest {
    private val twitter = TwitterIdentity("alice", "1")
    private val github = GitHubIdentity("alice", "aa11")

    private fun claims(tags: Array<Array<String>>) = tags.filter { it[0] == "i" }.map { it[1] }

    @Test
    fun aFirstListKeepsTheClaimsOfTheOldProfile() {
        val list = ProfileActions.identities(null, github = "https://gist.github.com/alice/bb22", legacyClaims = listOf(twitter, github))
        assertEquals(listOf("twitter:alice", "github:alice"), claims(list.tags))
    }

    @Test
    fun aBlankValueRemovesAClaimOfTheOldProfile() {
        val list = ProfileActions.identities(null, twitter = "", legacyClaims = listOf(twitter, github))
        assertEquals(listOf("github:alice"), claims(list.tags))
    }

    @Test
    fun theEditorsFieldsComeFromTheClaims() {
        val proofs = IdentityProofs.of(listOf(twitter, github))
        assertEquals(twitter.toProofUrl(), proofs.twitter)
        assertEquals(github.toProofUrl(), proofs.github)
        assertNull(proofs.mastodon)
    }
}
