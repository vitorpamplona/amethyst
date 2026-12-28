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
package com.vitorpamplona.amethyst.cli

import java.io.File

/**
 * The native libraries amy ships inside its jars, and which platforms each has a build for: macOS on
 * Intel has no SQLite, for one. It looks the build up in the jar, under the path the library's own
 * loader reads, so a dependency update that adds or drops a platform needs no change here.
 */
enum class NativeLibrary(
    val label: String,
    /** What the classes that load it are called, for finding it in a failure. */
    private val packageName: String,
    /** The system property naming a folder that holds the library, which its loader then doesn't unpack. */
    private val folderProperty: String,
    private val resource: (os: Os, arm64: Boolean) -> String,
) {
    SQLITE("SQLite", "androidx.sqlite.driver.bundled", "androidx.sqlite.driver.bundled.path", { os, arm64 -> "natives/${os.sqlite}_${if (arm64) "arm64" else "x64"}/${os.sqliteFile}" }),
    SECP256K1(
        "secp256k1",
        "fr.acinq.secp256k1",
        "fr.acinq.secp256k1.lib.path",
        { os, arm64 ->
            // The macOS build is one file for both CPUs.
            val cpu =
                if (os == Os.MACOS) {
                    ""
                } else if (arm64) {
                    "-aarch64"
                } else {
                    "-x86_64"
                }
            "fr/acinq/secp256k1/jni/native/${os.secp}$cpu/${os.secpFile}"
        },
    ),
    ;

    enum class Os(
        val sqlite: String,
        val sqliteFile: String,
        val secp: String,
        val secpFile: String,
    ) {
        LINUX("linux", "libsqliteJni.so", "linux", "libsecp256k1-jni.so"),
        MACOS("osx", "libsqliteJni.dylib", "darwin", "libsecp256k1-jni.dylib"),
        WINDOWS("windows", "sqliteJni.dll", "mingw", "secp256k1-jni.dll"),
    }

    /** Whether amy's jars hold this library for the platform, this machine's by default. */
    fun isBundled(
        osName: String = System.getProperty("os.name"),
        osArch: String = System.getProperty("os.arch"),
    ): Boolean = resourcePath(osName, osArch)?.let { NativeLibrary::class.java.classLoader.getResource(it) } != null

    private fun resourcePath(
        osName: String,
        osArch: String,
    ): String? {
        val name = osName.lowercase()
        val os =
            when {
                name.startsWith("linux") -> Os.LINUX
                name.startsWith("mac") -> Os.MACOS
                name.startsWith("windows") -> Os.WINDOWS
                else -> return null
            }
        val arm64 =
            when (osArch.lowercase()) {
                "aarch64", "arm64" -> true
                "amd64", "x86_64", "x64" -> false
                else -> return null
            }
        return resource(os, arm64)
    }

    companion object {
        private const val FOLDER = "amy.native.dir"

        /**
         * Points each loader at its library in [folder], where the release images keep them unpacked: out of
         * the jar, every command that signs would write 6 MB to the temporary folder first. A loader
         * given a folder without its library fails, so one that isn't there still comes from the jar.
         */
        fun useUnpacked(
            folder: String? = System.getProperty(FOLDER),
            osName: String = System.getProperty("os.name"),
            osArch: String = System.getProperty("os.arch"),
        ) {
            if (folder.isNullOrBlank()) return
            for (library in entries) {
                val file = library.resourcePath(osName, osArch)?.substringAfterLast('/') ?: continue
                if (System.getProperty(library.folderProperty) == null && File(folder, file).isFile) {
                    System.setProperty(library.folderProperty, folder)
                }
            }
        }

        fun platform(): String = "${System.getProperty("os.name")}/${System.getProperty("os.arch")}"

        /**
         * The error for a [failure] to link a class or load a library, as code to detail. Java wraps the
         * first one in an ExceptionInInitializerError and gives every later use of the class a
         * NoClassDefFoundError, so the reason is at the end of the causes. A class that is really missing
         * (a JDK module the bundled runtime lacks) is a bug in amy's packaging and says so.
         */
        fun describe(
            failure: LinkageError,
            isBundled: (NativeLibrary) -> Boolean = { it.isBundled() },
        ): Pair<String, String> {
            val chain = generateSequence<Throwable>(failure) { it.cause }.take(MAX_CAUSES).toList()
            val root = chain.last()
            val library = entries.firstOrNull { library -> chain.any { library.isNamedBy(it) } }
            if (root is ClassNotFoundException || (library == null && root !is UnsatisfiedLinkError)) {
                return "runtime" to "${root::class.simpleName}: ${root.message}"
            }
            val reason = "${root::class.simpleName}: ${root.message}"
            return when {
                library == null -> {
                    "native_load_failed" to reason
                }

                !isBundled(library) -> {
                    "unsupported_platform" to "${library.label} has no build for ${platform()}"
                }

                else -> {
                    val unpacked = System.getProperty(library.folderProperty)
                    val where =
                        if (unpacked != null) {
                            "its library is in $unpacked, which must allow running files"
                        } else {
                            "its library is unpacked into ${System.getProperty("java.io.tmpdir")}, which must be writable and allow running files"
                        }
                    "native_load_failed" to "could not load ${library.label} for ${platform()}: $reason ($where)"
                }
            }
        }

        private fun NativeLibrary.isNamedBy(error: Throwable): Boolean =
            error.message?.replace('/', '.')?.contains(packageName) == true ||
                error.stackTrace.any { it.className.startsWith(packageName) }

        private const val MAX_CAUSES = 20
    }
}

/** This machine lacks a native library the command needs: `unsupported_platform`, exit 1. */
class UnsupportedPlatform(
    message: String,
) : RuntimeException(message)
