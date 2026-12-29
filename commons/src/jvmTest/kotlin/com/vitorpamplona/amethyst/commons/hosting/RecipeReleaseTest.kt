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

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Each app sets up and updates to the geode released with it, pinned to the digest its tag names. */
class RecipeReleaseTest {
    /** A registry that has [tags] (tag to digest), or answers 500 to everything when [down]. */
    private class Registry(
        private val tags: Map<String, String>,
        var down: Boolean = false,
    ) : HostingHttp {
        val asked = ArrayList<String>()

        override suspend fun request(
            method: String,
            url: String,
            jsonBody: String?,
            headers: Map<String, String>,
        ): HostingHttpResponse {
            asked += url
            if (down) return HostingHttpResponse(500, "")
            val tag = url.substringAfterLast("/manifests/")
            val digest = tags[tag] ?: return HostingHttpResponse(404, "")
            return HostingHttpResponse(200, "{}", mapOf("docker-content-digest" to digest))
        }

        override suspend fun postForm(
            url: String,
            fields: Map<String, String>,
        ) = throw UnsupportedOperationException()
    }

    private val released = "sha256:" + "1".repeat(64)

    @Test
    fun aReleasedAppGetsItsOwnReleasePinnedToTheDigestItsTagNames() =
        runTest {
            val registry = Registry(mapOf("1.23.0" to released))
            val release = RecipeRelease(ServerRecipes.geodePersonal("1.23.0"), ImageRegistry(registry))
            val recipe = release.resolve()
            assertEquals("1.23.0", recipe.imageTag)
            assertEquals("ghcr.io/vitorpamplona/geode@$released", recipe.image)
            assertEquals(listOf("https://ghcr.io/v2/vitorpamplona/geode/manifests/1.23.0"), registry.asked)
            // Fresh for a while: the screen's refreshes don't ask the registry each time.
            release.resolve()
            assertEquals(1, registry.asked.size)
            assertEquals(released, release.current.value.imageDigest)
        }

    @Test
    fun aVersionTheRegistryDoesntHaveRunsTheFallback() =
        runTest {
            val release = RecipeRelease(ServerRecipes.geodePersonal("9.9.9"), ImageRegistry(Registry(emptyMap())))
            val recipe = release.resolve()
            assertEquals(ServerRecipes.GEODE_PERSONAL.imageTag, recipe.imageTag)
            assertEquals(ServerRecipes.GEODE_PERSONAL.imageDigest, recipe.imageDigest)
        }

    @Test
    fun aRegistryThatCantBeAskedLeavesTheTagAndIsAskedAgain() =
        runTest {
            val registry = Registry(emptyMap(), down = true)
            val release = RecipeRelease(ServerRecipes.geodePersonal("1.23.0"), ImageRegistry(registry))
            val recipe = release.resolve()
            assertEquals("ghcr.io/vitorpamplona/geode:1.23.0", recipe.image)
            assertNull(recipe.imageDigest)
            release.resolve()
            assertEquals(2, registry.asked.size)
        }

    @Test
    fun aPinnedRecipeIsTakenAsItIs() =
        runTest {
            val registry = Registry(emptyMap())
            assertEquals(ServerRecipes.GEODE_PERSONAL, RecipeRelease(ServerRecipes.GEODE_PERSONAL, ImageRegistry(registry)).resolve())
            assertEquals(0, registry.asked.size)
        }

    @Test
    fun onlyAReleasedVersionNamesAnImage() {
        assertEquals("1.23.0", ServerRecipes.releaseTag("1.23.0"))
        assertEquals("1.23.0", ServerRecipes.releaseTag("v1.23.0"))
        assertEquals("1.23.0-rc1", ServerRecipes.releaseTag("1.23.0-rc1"))
        // A branch build is not that release, whose geode may lack what the branch needs.
        assertNull(ServerRecipes.releaseTag("1.22.2-agent-relay-blossom-DEBUG"))
        assertNull(ServerRecipes.releaseTag("1.23.0-DEBUG"))
        assertNull(ServerRecipes.releaseTag("test"))
        // A release from before the personal mode: its own geode can't run the recipe.
        assertNull(ServerRecipes.releaseTag("1.22.2"))
        assertEquals("2.0.0", ServerRecipes.releaseTag("2.0.0"))
        assertEquals(ServerRecipes.GEODE_PERSONAL.imageTag, ServerRecipes.geodePersonal("test").imageTag)
    }

    @Test
    fun aDigestFoundBeforeOutlivesARegistryThatStopsAnswering() =
        runTest {
            val registry = Registry(mapOf("1.23.0" to released))
            val release = RecipeRelease(ServerRecipes.geodePersonal("1.23.0"), ImageRegistry(registry), freshMs = 0)
            assertEquals(released, release.resolve().imageDigest)
            registry.down = true
            // Past the fresh window and the registry answers 500: the update stays on offer, pinned.
            assertEquals(released, release.resolve().imageDigest)
            assertEquals(released, release.current.value.imageDigest)
            assertEquals(2, registry.asked.size)
        }

    @Test
    fun aBuildThatIsntAPersonalReleaseRunsTheFallbackPinnedWithNoLookup() =
        runTest {
            for (version in listOf("1.22.2", "1.22.2-agent-relay-blossom-DEBUG", "1.23.0-DEBUG")) {
                val registry = Registry(mapOf("1.22.2" to released), down = true)
                val recipe = RecipeRelease(ServerRecipes.geodePersonal(version), ImageRegistry(registry)).resolve()
                assertEquals(ServerRecipes.GEODE_PERSONAL.image, recipe.image, version)
                assertEquals(0, registry.asked.size, version)
            }
        }

    @Test
    fun anOlderReleaseIsNoUpdate() {
        val recipe = ServerRecipes.geodePersonal("1.23.0")
        assertTrue(ServerRecipes.isDowngrade(recipe, "1.24.0"))
        assertTrue(ServerRecipes.isDowngrade(recipe, "1.23.1"))
        assertFalse(ServerRecipes.isDowngrade(recipe, "1.23.0"))
        assertFalse(ServerRecipes.isDowngrade(recipe, "1.22.2"))
        assertFalse(ServerRecipes.isDowngrade(recipe, null))
        // The test build reports the version it was built from, older than the tag it carries.
        assertFalse(ServerRecipes.isDowngrade(ServerRecipes.GEODE_PERSONAL, "1.22.2"))
    }
}
