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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzAdminAddsTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzUnlistedTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.SupportedKindsTag

/** What a group's `supported_kinds` becomes: [kinds], where an empty list means none, or every kind when null. */
data class RelayGroupKinds(
    val kinds: List<Int>?,
)

/** Buzz's own channel settings on a 9002; an absent (null) one leaves the setting as it is. */
data class BuzzGroupSettings(
    val adminAdds: Boolean? = null,
    val unlisted: Boolean? = null,
    val handle: String? = null,
    val mentionable: Boolean? = null,
) {
    fun tags(): List<Array<String>> =
        listOfNotNull(
            adminAdds?.let(BuzzAdminAddsTag::assemble),
            unlisted?.let(BuzzUnlistedTag::assemble),
            handle?.let(BuzzGroupHandleTag::assemble),
            mentionable?.let(BuzzMentionableTag::assemble),
        )
}

/**
 * The kind-9002 that gives a group exactly these values. NIP-29 makes a 9002 a full replacement, so
 * every value is the final one and what isn't a parameter rides along from [current] (quartz's
 * `buildEdit`): on NIP-29 [livekit] and [supportedKinds] ride along too when null.
 *
 * Lifting `hidden` or `restricted` also names its opposite, `visible` or `unrestricted`, as
 * `buildEdit` does with `public` and `open`: relays that patch the group instead of replacing it
 * never drop a flag they are not told to.
 *
 * Buzz patches the channel and announces every setting it is handed, so there the edit carries only
 * what differs from [current] (`GroupEditMetadataEvent.changesNothingOnBuzz` tells when nothing
 * does). [topic] is Buzz's too: "" clears it.
 */
fun relayGroupEditTemplate(
    groupId: String,
    current: GroupMetadataEvent?,
    isBuzz: Boolean,
    name: String?,
    about: String?,
    picture: String?,
    banner: String?,
    status: Set<GroupMetadataEvent.GroupStatus>,
    hashtags: List<String>,
    geohashes: List<String>,
    parent: String?,
    children: List<String>,
    livekit: Boolean? = null,
    supportedKinds: RelayGroupKinds? = null,
    buzz: BuzzGroupSettings = BuzzGroupSettings(),
    topic: String? = null,
): EventTemplate<GroupEditMetadataEvent> {
    val edit =
        GroupEditMetadataEvent.buildEdit(
            groupId,
            currentMetadata = current,
            isBuzz = isBuzz,
            name = name,
            about = about,
            picture = picture,
            banner = banner,
            status = status,
            hashtags = hashtags,
            geohashes = geohashes,
            parent = parent,
            children = children,
            buzzLabels = null,
            topic = topic,
            buzzUnlisted = buzz.unlisted,
            onlyChanges = isBuzz,
        )
    val tags =
        if (isBuzz) {
            // `buildEdit` wrote `unlisted`, if it changes.
            edit.tags.toList() + buzz.copy(unlisted = null).tags()
        } else {
            edit.tags.filterNot { tag ->
                (livekit != null && tag[0] == LIVEKIT) || (supportedKinds != null && tag[0] == SupportedKindsTag.TAG_NAME)
            } +
                listOfNotNull(
                    arrayOf(LIVEKIT).takeIf { livekit == true },
                    supportedKinds?.kinds?.let(SupportedKindsTag::assemble),
                    arrayOf("visible").takeIf { current?.isHidden() == true && GroupMetadataEvent.GroupStatus.HIDDEN !in status },
                    arrayOf("unrestricted").takeIf { current?.isRestricted() == true && GroupMetadataEvent.GroupStatus.RESTRICTED !in status },
                )
        }
    return EventTemplate(edit.createdAt, edit.kind, tags.toTypedArray(), edit.content)
}

/** The settings of a group a caller wants changed; null leaves one as it is. */
data class RelayGroupChanges(
    val name: String? = null,
    val about: String? = null,
    val picture: String? = null,
    val banner: String? = null,
    val isPrivate: Boolean? = null,
    val isClosed: Boolean? = null,
    val isHidden: Boolean? = null,
    val isRestricted: Boolean? = null,
    val livekit: Boolean? = null,
    val supportedKinds: RelayGroupKinds? = null,
    val parent: String? = null,
    /** Detach from the parent. */
    val toRoot: Boolean = false,
    /** The children in their new order. NIP-29 relays refuse one that leaves a child out: see [missingChildren]. */
    val children: List<String>? = null,
    val buzz: BuzzGroupSettings = BuzzGroupSettings(),
) {
    /** The status the group has after these changes to [current]. */
    fun status(current: GroupMetadataEvent?): Set<GroupMetadataEvent.GroupStatus> =
        relayGroupStatus(
            isPrivate = isPrivate ?: (current?.isPrivate() == true),
            isClosed = isClosed ?: (current?.isClosed() == true),
            isHidden = isHidden ?: (current?.isHidden() == true),
            isRestricted = isRestricted ?: (current?.isRestricted() == true),
        )

    /** The children of [current] that [children] leaves out: a 9002 can reorder them, not drop them. */
    fun missingChildren(current: GroupMetadataEvent?): List<String> = if (children == null) emptyList() else current?.children().orEmpty() - children.toSet()

    /** [relayGroupEditTemplate] with every setting these changes don't name taken from [current]. */
    fun toTemplate(
        groupId: String,
        current: GroupMetadataEvent?,
        isBuzz: Boolean,
    ): EventTemplate<GroupEditMetadataEvent> =
        relayGroupEditTemplate(
            groupId = groupId,
            current = current,
            isBuzz = isBuzz,
            name = name ?: current?.name(),
            about = about ?: current?.about(),
            picture = picture ?: current?.picture(),
            banner = banner ?: current?.banner(),
            status = status(current),
            hashtags = current?.hashtags().orEmpty(),
            // A 39000 lists every prefix of its geohash; the edit rebuilds them from the longest.
            geohashes = listOfNotNull(current?.geohashes()?.maxByOrNull { it.length }),
            parent = if (toRoot) null else parent ?: current?.parent(),
            children = children ?: current?.children().orEmpty(),
            livekit = livekit,
            supportedKinds = supportedKinds,
            buzz = buzz,
        )
}

private const val LIVEKIT = "livekit"
