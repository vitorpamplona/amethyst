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
    /** `sha256:…` once the release is published; the machine then runs exactly that build. */
    val imageDigest: String?,
    /** The TLS front, pinned the same way. */
    val proxyImage: String,
    /**
     * The least memory a host's plan may have. On 512 MB a fresh geode, its trust list loaded and
     * idle, already used 300 MB and 400 MB of swap, so the floor is 1 GB.
     */
    val minMemoryMb: Int,
) {
    /** What `docker pull` gets: by digest when there is one, else by tag. */
    val image: String get() = imageDigest?.let { "$imageRepository@$it" } ?: "$imageRepository:$imageTag"

    /** Every image the setup pulls; a missing one stops it. */
    val images: List<String> get() = listOf(image, proxyImage)
}

object ServerRecipes {
    /**
     * geode in personal mode (`geode/plans/2026-12-20-personal-relay.md`): inbox, DMs, private
     * relay and Blossom on one address. 512 MB is enough with the setup script's memory settings
     * (that plan's "Memory" section).
     */
    val GEODE_PERSONAL =
        ServerRecipe(
            id = "geode-personal",
            // 2: the owner's own domain (Caddy on demand, geode's ask listener) and an optional SSH key.
            version = "2",
            imageRepository = "ghcr.io/vitorpamplona/geode",
            // A test build of this branch (tag v1.23.0-personal2); move to the first geode release
            // with [personal] and its digest when it is published.
            imageTag = "1.23.0-personal2",
            imageDigest = "sha256:0f9d47509c9470c2bf8093bbcf0a5308563dd5a52132078ccf0db13c4c477f34",
            proxyImage = "caddy:2.11",
            minMemoryMb = 1024,
        )
}
