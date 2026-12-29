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
package com.vitorpamplona.amethyst.commons.ui.navigation

import com.vitorpamplona.amethyst.commons.model.navigation.MediaFeedRoute
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.routes.getRouteWithArguments
import com.vitorpamplona.quartz.nip84Highlights.parse.SharedHighlightParser

/**
 * The targets a share of files of [mimeTypes] (none for a text) can go to, for a platform whose share
 * sheet shows Amethyst once and leaves the choice to the app. Android's manifest declares the same per
 * type, except that a new post here takes several files, and sounds.
 */
fun shareTargetsFor(mimeTypes: List<String>): List<ShareTarget> {
    if (mimeTypes.isEmpty()) return listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE, ShareTarget.HIGHLIGHT)

    val images = mimeTypes.count { it.startsWith("image/", ignoreCase = true) }
    val videos = mimeTypes.count { it.startsWith("video/", ignoreCase = true) }
    val isSingle = mimeTypes.size == 1

    return buildList {
        add(ShareTarget.NEW_POST)
        // A message and the QR reader take one file.
        if (isSingle) add(ShareTarget.DIRECT_MESSAGE)
        if (images == mimeTypes.size) add(ShareTarget.PICTURE)
        if (videos == mimeTypes.size) add(ShareTarget.SHORT_VIDEO)
        // The media feed's composer is the one that mixes pictures and videos.
        if (videos > 0 && images + videos == mimeTypes.size) add(ShareTarget.VIDEO)
        if (isSingle && images == 1) add(ShareTarget.SCAN_QR)
    }
}

/**
 * What a share says in words, from the fields a browser hands a web app: the [text] with its [url],
 * once, or the [title] when there is neither. Android passes no title on either.
 */
fun sharedTextOf(
    title: String,
    text: String,
    url: String,
): String? =
    when {
        url.isBlank() || url.trim() in text -> text
        text.isBlank() -> url
        else -> text.trimEnd() + "\n" + url
    }.ifBlank { title }.trim().ifEmpty { null }

/**
 * Opens [target]'s composer on what another app shared: [message], already cut to what a route can
 * carry, and the addresses of its files. Nothing is published: the user still has to send it.
 */
fun Nav.openShare(
    target: ShareTarget,
    message: String?,
    attachments: List<String>,
) {
    when (target) {
        ShareTarget.HIGHLIGHT -> {
            val parsed = message?.let { SharedHighlightParser.parse(it) }
            newStack(Route.NewHighlight(quote = parsed?.quote, url = parsed?.url, prefix = parsed?.prefix, suffix = parsed?.suffix))
        }

        ShareTarget.DIRECT_MESSAGE -> {
            newStack(Route.ShareToDM(message = message, attachment = attachments.firstOrNull()))
        }

        ShareTarget.PICTURE -> {
            openSharedFeed(Route.Pictures(attachments = attachments, message = message))
        }

        ShareTarget.SHORT_VIDEO -> {
            openSharedFeed(Route.Shorts(attachments = attachments, message = message))
        }

        ShareTarget.VIDEO -> {
            openSharedFeed(Route.Video(attachments = attachments, message = message))
        }

        ShareTarget.NEW_POST -> {
            newStack(Route.NewShortNote(message = message, attachment = attachments.firstOrNull(), attachments = attachments.drop(1)))
        }

        ShareTarget.SCAN_QR -> {
            attachments.firstOrNull()?.let { newStack(Route.ScanQrImage(it)) }
        }
    }
}

/**
 * Opens a media feed on a share. Sharing again while an earlier share is still on screen replaces
 * it instead of stacking a second copy of the feed, but only when the entry on top is itself a
 * share (it carries attachments). A feed the user opened from the bottom bar carries none, so it
 * stays put underneath and keeps its tab-root marker.
 */
private inline fun <reified T> Nav.openSharedFeed(route: T) where T : Route, T : MediaFeedRoute {
    val current = getRouteWithArguments(T::class, this)
    if (current is MediaFeedRoute && current.attachments.isNotEmpty()) {
        popUpTo(route, T::class)
    } else {
        newStack(route)
    }
}
