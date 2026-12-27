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

/**
 * A server the app knows how to run on a rented machine: the image, what it needs, and where each
 * role is served. The catalog ships with the app ([ServerRecipes]).
 */
data class ServerRecipe(
    val id: String,
    val version: String,
    /** The image, `registry/name`. */
    val imageRepository: String,
    val imageTag: String,
    /**
     * `sha256:…`: the machine runs exactly that build. Null for a recipe that follows [imageTag]:
     * [RecipeRelease] looks up the digest the tag names when a machine is set up or updated.
     */
    val imageDigest: String?,
    /** The TLS front, pinned the same way. */
    val proxyImage: String,
    /**
     * The least memory a host's plan may have. On 512 MB a fresh geode, its trust list loaded and
     * idle, already used 300 MB and 400 MB of swap, so the floor is 1 GB.
     */
    val minMemoryMb: Int,
    /** The tag to run when the registry has no image for [imageTag], and its digest. */
    val fallbackTag: String? = null,
    val fallbackDigest: String? = null,
) {
    /** What `docker pull` gets: by digest when there is one, else by tag. */
    val image: String get() = imageDigest?.let { "$imageRepository@$it" } ?: "$imageRepository:$imageTag"

    /** Every image the setup pulls; a missing one stops it. */
    val images: List<String> get() = listOf(image, proxyImage)
}

object ServerRecipes {
    private const val GEODE_IMAGE = "ghcr.io/vitorpamplona/geode"

    /** A released version; first, since [GEODE_PERSONAL] reads it as the object starts. */
    private val RELEASE = Regex("[0-9]+\\.[0-9]+\\.[0-9]+(-(alpha|beta|rc)[.0-9]*)?")

    /** The first release whose geode has the personal mode; an older app's own geode can't run the recipe. */
    private val FIRST_PERSONAL = listOf(1, 23, 0)

    /**
     * The geode a build with no image of its own runs (a debug build, or a version the release
     * hasn't pushed yet): a test build of the personal mode (tag v1.23.0-personal2). Move it to the
     * first release with [personal] once that is published.
     */
    private const val FALLBACK_TAG = "1.23.0-personal2"
    private const val FALLBACK_DIGEST = "sha256:0f9d47509c9470c2bf8093bbcf0a5308563dd5a52132078ccf0db13c4c477f34"

    /**
     * geode in personal mode (`geode/plans/2026-12-20-personal-relay.md`): inbox, DMs, private
     * relay and Blossom on one address, pinned to [FALLBACK_TAG]. The app runs [geodePersonal] for
     * its own version instead; this one is for tests and the guides.
     */
    val GEODE_PERSONAL = geodePersonal("")

    /**
     * The geode released with [appVersion]: Amethyst and geode ship from the same tag, and the
     * release pushes `ghcr.io/vitorpamplona/geode:<version>`, so each app sets up and updates to
     * its own release. The digest is looked up when a machine needs it ([RecipeRelease]); a
     * version the registry doesn't have falls back to [FALLBACK_TAG]. A build that isn't a release
     * runs the fallback by its pinned digest, with no lookup.
     */
    fun geodePersonal(appVersion: String): ServerRecipe {
        val release = releaseTag(appVersion)
        return ServerRecipe(
            id = "geode-personal",
            // 2: the owner's own domain (Caddy on demand, geode's ask listener) and an optional SSH key.
            version = "2",
            imageRepository = GEODE_IMAGE,
            imageTag = release ?: FALLBACK_TAG,
            imageDigest = if (release == null) FALLBACK_DIGEST else null,
            proxyImage = "caddy:2.11",
            minMemoryMb = 1024,
            fallbackTag = FALLBACK_TAG,
            fallbackDigest = FALLBACK_DIGEST,
        )
    }

    /**
     * The image tag of a released app's version: `X.Y.Z`, or `X.Y.Z-rcN` for a prerelease. A
     * build from a branch (`1.22.2-agent-relay-blossom-DEBUG`) is not that release, whose geode may
     * lack what the branch needs, so it gets null and the fallback; so does a release from before
     * the personal mode.
     */
    fun releaseTag(appVersion: String): String? =
        appVersion
            .trim()
            .removePrefix("v")
            .takeIf { RELEASE.matches(it) && compareVersions(it, FIRST_PERSONAL.joinToString(".")) >= 0 }

    /**
     * Whether switching a server that reports geode [running] to [recipe]'s image would take it
     * back to an older release (an app not updated yet, or a debug build on the fallback). Only
     * the `X.Y.Z` of each counts; an unknown version is no downgrade.
     */
    fun isDowngrade(
        recipe: ServerRecipe,
        running: String?,
    ): Boolean = running != null && compareVersions(running, recipe.imageTag) > 0

    /** Compares the leading `X.Y.Z` of two versions; a missing part counts as 0. */
    fun compareVersions(
        a: String,
        b: String,
    ): Int {
        val x = numbers(a)
        val y = numbers(b)
        for (i in 0 until 3) {
            val c = x[i].compareTo(y[i])
            if (c != 0) return c
        }
        return 0
    }

    private fun numbers(version: String): List<Int> {
        val parts =
            version
                .trim()
                .removePrefix("v")
                .substringBefore('-')
                .split('.')
        return List(3) { parts.getOrNull(it)?.toIntOrNull() ?: 0 }
    }
}
