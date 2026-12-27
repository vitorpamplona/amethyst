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
@file:OptIn(InternalResourceApi::class)

package com.vitorpamplona.amethyst.commons.resources

import org.jetbrains.compose.resources.DensityQualifier
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.FontResource
import org.jetbrains.compose.resources.InternalResourceApi
import org.jetbrains.compose.resources.LanguageQualifier
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.Qualifier
import org.jetbrains.compose.resources.RegionQualifier
import org.jetbrains.compose.resources.Resource
import org.jetbrains.compose.resources.ResourceItem
import org.jetbrains.compose.resources.ScriptQualifier
import org.jetbrains.compose.resources.StringArrayResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.ThemeQualifier
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `gradle/compact-resource-accessors.gradle.kts` replaces Compose's generated accessors with
 * table-driven ones. This builds every resource through the compact code, renders it back the way
 * Compose writes it (`GeneratedResClassSpec`, Compose 1.13), and compares that text with the
 * accessor Compose generated, kept aside by the build: the same ids, keys, qualifiers, paths,
 * offsets and sizes, in the same order, for every resource of every type. It also calls every
 * accessor property, so a getter pointing at the wrong table row fails too.
 */
class CompactResourceAccessorsTest {
    private val originalDir =
        File(
            System.getProperty("compose.originalAccessors")
                ?: fail("compose.originalAccessors is not set: run through Gradle's :commonsUI:jvmTest"),
        )

    private class Original(
        val file: File,
        val accessor: String,
        val name: String,
        val body: String,
    )

    private val declaration =
        Regex(
            """(?:public|internal)[ \n]+val[ \n]+[A-Za-z_][A-Za-z0-9_]*\.([a-z]+)\.([A-Za-z_][A-Za-z0-9_]*):[ \n]+[A-Za-z]+[ \n]+by[ \n]+lazy \{\n(.*?)\n    }\n""",
            RegexOption.DOT_MATCHES_ALL,
        )
    private val moduleDirLine = Regex("""private const val MD: String = "([^"]*)"""")

    private fun originals(): List<Original> {
        val files = originalDir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
        assertTrue(files.isNotEmpty(), "no original accessors in $originalDir")
        return files.flatMap { file ->
            val text = file.readText()
            declaration.findAll(text).map { Original(file, it.groupValues[1], it.groupValues[2], it.groupValues[3]) }.toList()
        }
    }

    private fun moduleDir(): String =
        originalDir
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .firstNotNullOf { moduleDirLine.find(it.readText())?.groupValues?.get(1) }

    private fun field(
        owner: Class<*>,
        target: Any,
        name: String,
    ): Any? = owner.getDeclaredField(name).also { it.isAccessible = true }.get(target)

    private fun qualifier(qualifier: Qualifier): String =
        when (qualifier) {
            is LanguageQualifier -> "LanguageQualifier(\"${qualifier.language}\")"
            is RegionQualifier -> "RegionQualifier(\"${qualifier.region}\")"
            is ScriptQualifier -> "ScriptQualifier(\"${qualifier.script}\")"
            is ThemeQualifier -> "ThemeQualifier.${qualifier.name}"
            is DensityQualifier -> "DensityQualifier.${qualifier.name}"
            else -> fail("unknown qualifier $qualifier")
        }

    /** Renders [resource] as Compose's `lazy` initializer body. */
    private fun render(
        resource: Resource,
        moduleDir: String,
    ): String {
        val id = field(Resource::class.java, resource, "id") as String
        val key =
            when (resource) {
                is StringResource -> resource.key
                is PluralStringResource -> resource.key
                is StringArrayResource -> resource.key
                else -> null
            }
        val head = resource::class.simpleName + "(\"$id\", " + (key?.let { "\"$it\", " } ?: "") + "setOf("

        @Suppress("UNCHECKED_CAST")
        val items = field(Resource::class.java, resource, "items") as Set<ResourceItem>
        val lines =
            items.map { item ->
                @Suppress("UNCHECKED_CAST")
                val qualifiers = field(ResourceItem::class.java, item, "qualifiers") as Set<Qualifier>
                val path = field(ResourceItem::class.java, item, "path") as String
                assertTrue(path.startsWith(moduleDir), "$id: $path is outside $moduleDir")
                val offset = field(ResourceItem::class.java, item, "offset")
                val size = field(ResourceItem::class.java, item, "size")
                val qualifierText = qualifiers.joinToString("") { qualifier(it) + ", " }
                "        ResourceItem(setOf($qualifierText), \"\${MD}${path.removePrefix(moduleDir)}\", $offset, $size),"
            }
        return (listOf("      $head") + lines + "      ))").joinToString("\n")
    }

    private fun runtime(accessor: String): Map<String, Resource> =
        when (accessor) {
            "string" -> Res.allStringResources
            "plurals" -> Res.allPluralStringResources
            "array" -> Res.allStringArrayResources
            "drawable" -> Res.allDrawableResources
            "font" -> Res.allFontResources
            else -> fail("unknown accessor type $accessor")
        }

    @Test
    fun everyResourceMatchesComposesOriginalAccessor() {
        val moduleDir = moduleDir()
        val byType = originals().groupBy { it.accessor }
        assertTrue((byType["string"]?.size ?: 0) > 1000, "expected the string catalog, found ${byType.mapValues { it.value.size }}")
        assertTrue((byType["plurals"]?.size ?: 0) > 10, "expected plurals, found ${byType.mapValues { it.value.size }}")

        for ((accessor, originals) in byType) {
            val resources = runtime(accessor)
            assertEquals(originals.map { it.name }.toSet(), resources.keys, "$accessor: resource names")
            for (original in originals) {
                val resource = resources.getValue(original.name)
                assertEquals(original.body, render(resource, moduleDir), "$accessor ${original.name} in ${original.file.name}")
            }
        }
    }

    @Test
    fun everyAccessorPropertyReturnsItsOwnResource() {
        val receivers: Map<String, Any> =
            mapOf(
                "string" to Res.string,
                "plurals" to Res.plurals,
                "array" to Res.array,
                "drawable" to Res.drawable,
                "font" to Res.font,
            )
        for ((file, originals) in originals().groupBy { it.file }) {
            val facade = Class.forName("${Res::class.java.packageName}.${file.name.removeSuffix(".kt").replace('.', '_')}Kt")
            val accessor = originals.first().accessor
            val receiver = receivers.getValue(accessor)
            val map = runtime(accessor)
            val getters = facade.declaredMethods.filter { it.parameterCount == 1 && it.parameterTypes[0] == receiver::class.java }
            assertEquals(originals.size, getters.size, "getters in ${facade.name}")
            for (getter in getters) {
                val resource = getter.invoke(null, receiver) as Resource
                val id = field(Resource::class.java, resource, "id") as String
                val name = id.substringAfter(':')
                val expected = "get" + name.replaceFirstChar { it.uppercaseChar() }
                assertTrue(getter.name == expected || getter.name == name, "${getter.name} returned $id")
                assertSame(map.getValue(name), resource, "$id: the accessor and Res.all*Resources share one instance")
                assertSame(resource, getter.invoke(null, receiver), "$id is built once")
            }
        }
    }

    @Test
    fun spotChecksThroughTheAccessors() {
        assertEquals("about_legal", Res.string.about_legal.key)
        assertEquals("accounts_found", Res.plurals.accounts_found.key)
        val drawable: DrawableResource = Res.drawable.amethyst_logo
        assertEquals(Res.allDrawableResources.getValue("amethyst_logo"), drawable)
        val fonts: Map<String, FontResource> = Res.allFontResources
        assertTrue(fonts.isNotEmpty())
    }
}
