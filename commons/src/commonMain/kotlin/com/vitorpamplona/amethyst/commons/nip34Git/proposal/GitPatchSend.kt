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
package com.vitorpamplona.amethyst.commons.nip34Git.proposal

import com.vitorpamplona.quartz.nip34Git.patch.tags.Committer

/**
 * One commit of a local branch as a NIP-34 patch, made the way ngit makes it
 * (https://github.com/DanConwayDev/ngit-cli, `make_patch_from_commit`): the commit as a git email,
 * `a/` and `b/` path prefixes, numbered `[PATCH i/n]` in a series.
 */
class LocalPatch(
    val commit: String,
    /** Its first parent: a root commit can't be sent as a patch. */
    val parent: String,
    /** The commit as a git email (`git format-patch --stdout`). */
    val content: String,
    /** The commit message's first line. */
    val summary: String,
    /** The whole commit message. */
    val message: String,
    val author: Committer?,
    val committer: Committer?,
    /** The commit's PGP signature, empty when unsigned. */
    val pgpSignature: String,
)

/** When ngit sends a branch as patches, and when as a pull request ([fitsAsPatches]). */
object GitPatchSend {
    /** ngit's limit on one patch: the 65 kB NIP-34 recommends, less 1 kB for the event around it. */
    const val MAX_PATCH_BYTES = (65 - 1) * 1024

    /** ngit refuses more without `--force`; more commits go as a pull request here. */
    const val MAX_PATCHES = 10

    /**
     * Whether [patches] can go as a patch series, as ngit decides: every patch within
     * [MAX_PATCH_BYTES], none touching a submodule (a gitlink, mode 160000), and no more than
     * [MAX_PATCHES]. Otherwise the branch goes as a pull request.
     */
    fun fitsAsPatches(patches: List<LocalPatch>): Boolean =
        patches.isNotEmpty() &&
            patches.size <= MAX_PATCHES &&
            patches.all { it.content.isNotEmpty() && it.content.encodeToByteArray().size <= MAX_PATCH_BYTES && !GITLINK.containsMatchIn(it.content) }

    /** A diff header that adds, removes or changes a submodule (a gitlink, mode 160000); not the number in code. */
    private val GITLINK = Regex("(?m)^(?:(?:new|deleted) file mode|old mode|new mode) 160000$|^index \\S+ 160000$")

    /** The `branch-name` ngit sends: without a `pr/` prefix, at most 60 characters, none for main or master. */
    fun branchNameTag(branch: String?): String? {
        val name = branch?.removePrefix("pr/")?.take(60)?.takeIf { it.isNotBlank() } ?: return null
        return name.takeIf { it != "main" && it != "master" }
    }

    /** The cover letter's content, as ngit writes it: an email header naming the tip, then the title and description. */
    fun coverLetter(
        tip: String,
        count: Int,
        title: String,
        description: String,
    ) = "From $tip Mon Sep 17 00:00:00 2001\nSubject: [PATCH 0/$count] $title\n\n$description"
}
