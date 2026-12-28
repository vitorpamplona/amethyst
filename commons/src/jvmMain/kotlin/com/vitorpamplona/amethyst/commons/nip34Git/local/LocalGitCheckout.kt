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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The repository a checkout belongs to, and what said so. */
class GitCheckoutName(
    val name: GitRepositoryName,
    val source: Source,
) {
    enum class Source(
        val code: String,
    ) {
        CONFIG("nostr.repo"),
        NAK_FILE("nip34.json"),
        REMOTE("nostr-remote"),
    }
}

/**
 * How a checkout remembers which Nostr repository it is: git config `nostr.repo` (ngit's key), nak's
 * `nip34.json`, or a `nostr://` remote, read in that order.
 */
class LocalGitCheckout(
    private val git: GitRunner,
) {
    /** The top folder of the checkout [dir] is in, or null outside one. */
    fun root(dir: File): File? = if (dir.isDirectory) git.line(dir, "rev-parse", "--show-toplevel")?.let { File(it) } else null

    fun find(root: File): GitCheckoutName? {
        git.line(root, "config", "--local", "--get", KEY)?.let { value ->
            val name = GitRepositoryName.parse(value) ?: throw IOException("git config $KEY of $root names no repository: $value")
            return GitCheckoutName(name, GitCheckoutName.Source.CONFIG)
        }
        nakFile(root)?.let { return GitCheckoutName(it, GitCheckoutName.Source.NAK_FILE) }
        return git
            .run(root, "config", "--local", "--get-regexp", "^remote\\..*\\.url$")
            .stdout
            .lineSequence()
            .map { it.substringAfter(' ', "").trim() }
            .filter { it.startsWith("nostr://") }
            .firstNotNullOfOrNull { GitRepositoryName.parse(it) }
            ?.let { GitCheckoutName(it, GitCheckoutName.Source.REMOTE) }
    }

    /**
     * Records that [root] is [announcement]'s checkout: `nostr.repo`, and a `nip34.json` nak reads,
     * kept out of commits by the repository's exclude file. A checkout of another repository is
     * left as it is: the return is what it already names, or null when it was written.
     */
    fun write(
        root: File,
        announcement: GitRepositoryEvent,
    ): Address? {
        val address = announcement.address()
        val named = find(root)?.name
        if (named != null && named.address != address) return named.address ?: Address(GitRepositoryEvent.KIND, named.owner, named.identifier)
        // An identifier too long for an naddr still has its coordinate.
        val value = NAddress.createOrNull(address.kind, address.pubKeyHex, address.dTag, announcement.relaysNorm().take(MAX_HINTS)) ?: address.toValue()
        git.run(root, "config", "--local", KEY, value).orThrow("config $KEY")
        if (!isTracked(root)) {
            exclude(root)
            val file = File(root, NAK_FILE)
            val existing = if (file.isFile) readJson(file) else null
            replace(file, JsonObject(existing.orEmpty() + nakFields(announcement)))
        }
        return null
    }

    /** The fields of a `nip34.json` that differ from [announcement], by nak's key; null when there is no file to compare. */
    fun nakDifferences(
        root: File,
        announcement: GitRepositoryEvent,
    ): Map<String, JsonElement>? {
        val file = File(root, NAK_FILE)
        if (!file.isFile || isTracked(root)) return null
        val written = readJson(file) ?: return null
        return nakFields(announcement).filter { (key, value) -> key in written && written[key] != value }.mapValues { written.getValue(it.key) }
    }

    private fun nakFile(root: File): GitRepositoryName? {
        val file = File(root, NAK_FILE)
        // One the repository itself carries would let whoever wrote it choose where this user publishes.
        if (!file.isFile || isTracked(root)) return null
        val json = readJson(file) ?: return null
        val owner = json.text("owner") ?: return null
        val identifier = json.text("identifier") ?: return null
        val relays = (json["grasp-servers"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return GitRepositoryName.parse("$owner/$identifier")?.let { name ->
            GitRepositoryName(name.owner, name.identifier, relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) })
        }
    }

    private fun nakFields(announcement: GitRepositoryEvent): Map<String, JsonElement> =
        mapOf(
            "identifier" to JsonPrimitive(announcement.dTag()),
            "name" to JsonPrimitive(announcement.name().orEmpty()),
            "description" to JsonPrimitive(announcement.description().orEmpty()),
            "owner" to JsonPrimitive(announcement.pubKey.hexToByteArray().toNpub()),
            // Host and port, as nak keeps them.
            "grasp-servers" to JsonArray(announcement.relaysNorm().map { JsonPrimitive(it.url.substringAfter("://").trimEnd('/')) }),
            "earliest-unique-commit" to JsonPrimitive(announcement.earliestUniqueCommit().orEmpty()),
        )

    private fun isTracked(root: File): Boolean = git.run(root, "ls-files", "--error-unmatch", "--", NAK_FILE).ok

    /** `.git` is a file in a linked worktree, so git says where its exclude file is. */
    private fun exclude(root: File) {
        val file = git.line(root, "rev-parse", "--git-path", "info/exclude")?.let { root.resolve(it) } ?: return
        val lines = if (file.isFile) file.readText() else ""
        if (lines.lineSequence().any { it.trim() == NAK_FILE || it.trim() == "/$NAK_FILE" }) return
        val parent = file.parentFile
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("could not create $parent")
        file.appendText((if (lines.isEmpty() || lines.endsWith("\n")) "" else "\n") + "/$NAK_FILE\n")
    }

    private fun replace(
        file: File,
        json: JsonObject,
    ) {
        val temporary = Files.createTempFile(file.parentFile.toPath(), ".nip34-", ".tmp")
        try {
            Files.writeString(temporary, PRETTY.encodeToString(JsonObject.serializer(), json) + "\n")
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readJson(file: File): JsonObject? =
        try {
            Json.parseToJsonElement(file.readText()) as? JsonObject
        } catch (_: SerializationException) {
            null
        }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        /** ngit's key. */
        const val KEY = "nostr.repo"
        const val NAK_FILE = "nip34.json"
        private const val MAX_HINTS = 3
        private val PRETTY = Json { prettyPrint = true }
    }
}
