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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip01UserMetadata.UserMetadataState
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip68Picture.PictureMeta
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The profile screen ([UserMetadataState]) and `amy profile edit` ([ProfileActions] over the
 * newest copies amy knows) write the same kind:0 and kind:10011.
 */
class ProfileParityTest {
    // Keys no other LocalCache test uses: the app's state reads the global cache.
    private val me = NostrSignerInternal(KeyPair(0xf021.toString(16).padStart(64, '0').hexToByteArray()))

    private val picture = "https://image.example.com/me.png"
    private val github = "https://gist.github.com/me/abc123"

    private fun MetadataEvent.json() = contactMetadataJson()?.toMap()

    @Test
    fun amysEditIsTheProfileScreensEdit() =
        runTest {
            val oldProfile = me.sign(MetadataEvent.createNew(name = "me", about = "old about", website = "https://me.example.com", createdAt = 1_000))
            val oldIdentities = me.sign(ExternalIdentitiesEvent.createNew(twitter = "https://x.com/me/status/1", createdAt = 1_000))
            LocalCache.justConsume(oldProfile, null, true)
            LocalCache.justConsume(oldIdentities, null, true)

            val meta = PictureMeta(picture, mimeType = "image/png", dimension = DimensionTag(400, 400), blurhash = "LKO2?U%2Tw=w")
            val state = UserMetadataState(me, LocalCache, backgroundScope, AccountSettings(KeyPair()))
            val apps = state.sendNewUserMetadata(about = "new about", picture = picture, website = "", pictureMeta = meta)
            val appsIds = state.sendNewUserIdentities(github = github)

            val amys = me.sign(ProfileActions.metadata(oldProfile, ProfileActions.Fields(about = "new about", picture = picture, website = "", pictureMeta = meta)))
            val amysIds = me.sign(ProfileActions.identities(oldIdentities, github = github))

            assertEquals(apps.json(), amys.json())
            assertEquals(apps.tags.map { it.toList() }, amys.tags.map { it.toList() })
            assertEquals(appsIds.tags.map { it.toList() }, amysIds.tags.map { it.toList() })

            // Kept, patched and dropped fields; the picture carries its NIP-68 metadata.
            val json = amys.json()!!
            assertEquals("me", json["name"]?.toString()?.trim('"'))
            assertEquals("new about", json["about"]?.toString()?.trim('"'))
            assertFalse("website" in json)
            assertTrue(amys.tags.any { it[0] == "imeta" && it.contains("url $picture") && it.contains("dim 400x400") })

            // The identities live in kind:10011, the old claim kept and the new one added.
            val claims = amysIds.tags.filter { it[0] == "i" }.map { it[1] }
            assertEquals(setOf("twitter:me", "github:me"), claims.toSet())
        }
}
