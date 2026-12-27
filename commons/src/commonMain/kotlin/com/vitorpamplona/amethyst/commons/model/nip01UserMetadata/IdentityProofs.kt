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
package com.vitorpamplona.amethyst.commons.model.nip01UserMetadata

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip39ExtIdentities.BlueskyIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.DiscordIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.GitHubIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.IdentityClaimTag
import com.vitorpamplona.quartz.nip39ExtIdentities.MastodonIdentity
import com.vitorpamplona.quartz.nip39ExtIdentities.TwitterIdentity

/**
 * The NIP-39 fields of the profile editor, one proof link per platform. Null leaves a platform as
 * it is and blank removes it, as [UserMetadataState.sendNewUserIdentities] reads them.
 */
@Immutable
data class IdentityProofs(
    val twitter: String? = null,
    val mastodon: String? = null,
    val github: String? = null,
    val bluesky: String? = null,
    val discordUsername: String? = null,
    val discord: String? = null,
) {
    /**
     * Only what the user changed since [loaded] was shown. The editor has room for one account per
     * platform, so writing back an untouched field would delete a second one. While nothing is
     * [published] (the fields came from kind 0) every filled one goes.
     */
    fun changedSince(
        loaded: IdentityProofs,
        published: Boolean,
    ): IdentityProofs {
        fun String?.unless(other: String?) = takeIf { it != other || (!published && !it.isNullOrBlank()) }

        val sameDiscord = discord.unless(loaded.discord) == null && discordUsername.unless(loaded.discordUsername) == null
        return IdentityProofs(
            twitter = twitter.unless(loaded.twitter),
            mastodon = mastodon.unless(loaded.mastodon),
            github = github.unless(loaded.github),
            bluesky = bluesky.unless(loaded.bluesky),
            discordUsername = discordUsername.takeIf { !sameDiscord },
            discord = discord.takeIf { !sameDiscord },
        )
    }

    fun isEmpty() = this == NONE

    /** Which of the fields can't be saved as they are. One that is as [loaded] is never wrong: it is kept as it was. */
    fun problems(loaded: IdentityProofs): Set<Field> =
        buildSet {
            fun check(
                field: Field,
                proof: String?,
                before: String?,
                parse: (String) -> Any?,
            ) {
                if (!proof.isNullOrBlank() && proof != before && parse(proof) == null) add(field)
            }
            check(Field.TWITTER, twitter, loaded.twitter, TwitterIdentity::parseProofUrl)
            check(Field.MASTODON, mastodon, loaded.mastodon, MastodonIdentity::parseProofUrl)
            check(Field.GITHUB, github, loaded.github, GitHubIdentity::parseProofUrl)
            check(Field.BLUESKY, bluesky, loaded.bluesky, BlueskyIdentity::parseProofUrl)

            // The message link doesn't name its author, so Discord needs both or neither.
            val name = discordUsername.orEmpty()
            val link = discord.orEmpty()
            val isChanged = name != loaded.discordUsername.orEmpty() || link != loaded.discord.orEmpty()
            if (isChanged && (name.isNotBlank() || link.isNotBlank())) {
                if (DiscordIdentity.parseProofUrl(ANY_NAME, link) == null) add(Field.DISCORD)
                if (DiscordIdentity.parseProofUrl(name, ANY_MESSAGE) == null) add(Field.DISCORD_USERNAME)
            }
        }

    enum class Field { TWITTER, MASTODON, GITHUB, BLUESKY, DISCORD_USERNAME, DISCORD }

    companion object {
        private val NONE = IdentityProofs()

        /** The fields as the editor shows [claims]: the last claim of a platform wins, as there. */
        fun of(claims: List<IdentityClaimTag>): IdentityProofs {
            val byPlatform = claims.associateBy { it.platform() }
            return IdentityProofs(
                twitter = byPlatform[TwitterIdentity.platform]?.toProofUrl(),
                mastodon = byPlatform[MastodonIdentity.platform]?.toProofUrl(),
                github = byPlatform[GitHubIdentity.platform]?.toProofUrl(),
                bluesky = byPlatform[BlueskyIdentity.platform]?.toProofUrl(),
                discordUsername = byPlatform[DiscordIdentity.platform]?.identity,
                discord = byPlatform[DiscordIdentity.platform]?.toProofUrl(),
            )
        }

        private const val ANY_NAME = "name"
        private const val ANY_MESSAGE = "https://discord.com/channels/1/2/3"
    }
}
