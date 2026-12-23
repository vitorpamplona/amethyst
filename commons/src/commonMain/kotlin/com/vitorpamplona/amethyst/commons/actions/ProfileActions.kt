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

import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip68Picture.PictureMeta

/**
 * The profile edit's read-modify-write, for the app's profile screen (`UserMetadataState`)
 * and `amy profile edit` alike: a kind:0 patched from the newest one, and the NIP-39
 * identities in their own kind:10011, never in kind:0. A null field keeps the old value, a
 * blank one removes it. Both go everywhere the user is known (the planner's
 * `computeEverywhereRelays`).
 */
object ProfileActions {
    /** The profile fields the editor writes. */
    data class Fields(
        val name: String? = null,
        val displayName: String? = null,
        val picture: String? = null,
        val banner: String? = null,
        val website: String? = null,
        val pronouns: String? = null,
        val about: String? = null,
        val nip05: String? = null,
        val lnAddress: String? = null,
        val lnURL: String? = null,
        val clinkOffer: String? = null,
        /** NIP-68 metadata (dimensions, blurhash, hash) of [picture], as an upload reports it. */
        val pictureMeta: PictureMeta? = null,
        val bannerMeta: PictureMeta? = null,
    ) {
        fun isEmpty() = this == Fields()
    }

    /** The new kind:0: [latest] (null when there is none) with [fields] applied. */
    fun metadata(
        latest: MetadataEvent?,
        fields: Fields,
    ): EventTemplate<MetadataEvent> =
        with(fields) {
            if (latest != null) {
                MetadataEvent.updateFromPast(
                    latest = latest,
                    name = name,
                    displayName = displayName,
                    picture = picture,
                    banner = banner,
                    website = website,
                    pronouns = pronouns,
                    about = about,
                    nip05 = nip05,
                    lnAddress = lnAddress,
                    lnURL = lnURL,
                    clinkOffer = clinkOffer,
                    pictureMeta = pictureMeta,
                    bannerMeta = bannerMeta,
                )
            } else {
                MetadataEvent.createNew(
                    name = name,
                    displayName = displayName,
                    picture = picture,
                    banner = banner,
                    website = website,
                    pronouns = pronouns,
                    about = about,
                    nip05 = nip05,
                    lnAddress = lnAddress,
                    lnURL = lnURL,
                    clinkOffer = clinkOffer,
                    pictureMeta = pictureMeta,
                    bannerMeta = bannerMeta,
                )
            }
        }

    /**
     * The new kind:10011: [latest]'s claims with these replaced. Each value is the claim's
     * proof URL (`https://x.com/<user>/status/<id>`, `https://gist.github.com/<user>/<id>`,
     * `https://<instance>/@<user>/<id>`).
     */
    fun identities(
        latest: ExternalIdentitiesEvent?,
        twitter: String? = null,
        mastodon: String? = null,
        github: String? = null,
    ): EventTemplate<ExternalIdentitiesEvent> =
        if (latest != null) {
            ExternalIdentitiesEvent.updateFromPast(latest = latest, twitter = twitter, mastodon = mastodon, github = github)
        } else {
            ExternalIdentitiesEvent.createNew(twitter = twitter, mastodon = mastodon, github = github)
        }
}
