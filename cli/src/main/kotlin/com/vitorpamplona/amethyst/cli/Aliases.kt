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

/**
 * Per-account `aliases.json` — short human-friendly names that map to
 * npubs, taken wherever a command wants a USER. `init`, `create` and `login`
 * write the account's own name; `amy alias set bob npub1…` adds the rest.
 *
 * Shape on disk: a JSON object of `{name: npub}` pairs. We persist the
 * npub form (not hex) so `cat aliases.json` is human-inspectable.
 */
object Aliases {
    /** Read the alias map; returns empty when the file doesn't exist. */
    fun load(dataDir: DataDir): MutableMap<String, String> {
        val f = dataDir.aliasesFile
        if (!f.exists()) return linkedMapOf()
        return CliJson.files.decodeFromString<Map<String, String>>(f.readText()).toMutableMap()
    }

    /** Upsert one entry. Idempotent. */
    fun set(
        dataDir: DataDir,
        name: String,
        npub: String,
    ) {
        val map = load(dataDir)
        map[name] = npub
        SecureFileIO.writeTextAtomic(dataDir.aliasesFile, CliJson.files.encodeToString<Map<String, String>>(map))
    }

    /** The account's own name for itself, unless the user already gave that name to somebody. */
    fun setSelf(
        dataDir: DataDir,
        npub: String,
    ) {
        if (load(dataDir)[dataDir.accountName] == null) set(dataDir, dataDir.accountName, npub)
    }

    /** Drops [name]; the npub it stood for, or null when there was none. */
    fun remove(
        dataDir: DataDir,
        name: String,
    ): String? {
        val map = load(dataDir)
        val was = map.remove(name) ?: return null
        SecureFileIO.writeTextAtomic(dataDir.aliasesFile, CliJson.files.encodeToString<Map<String, String>>(map))
        return was
    }

    /** Whether [name] can be looked up as an alias: a word that can't be read as any key or address. */
    fun isValidName(name: String): Boolean {
        val nameShaped = name.length in 1..64 && name.all { it.isLetterOrDigit() || it == '_' || it == '-' }
        val hexShaped = name.length == 64 && name.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return nameShaped && !hexShaped && ENTITY_PREFIXES.none { name.startsWith(it) }
    }

    private val ENTITY_PREFIXES = listOf("npub1", "nprofile1", "nsec1", "ncryptsec1")
}
