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
package com.vitorpamplona.amethyst.commons.notifications.composers

import com.vitorpamplona.amethyst.commons.frontpage.AssistantPaper
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.uri.frontPageUri
import com.vitorpamplona.amethyst.commons.notifications.NotificationDraft
import com.vitorpamplona.amethyst.commons.notifications.NotificationMessage
import com.vitorpamplona.amethyst.commons.notifications.NotificationRoutes
import com.vitorpamplona.amethyst.commons.notifications.NotificationTopic
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_notification_site_message
import com.vitorpamplona.amethyst.commons.resources.front_page_printed_by_assistant
import com.vitorpamplona.amethyst.commons.resources.front_page_ready_title
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent

/**
 * A NIP-5A named site (kind 35128) that tags you. The Observer paper the runner your own schedule
 * names prints for you (your Brainstorm Assistant) says your paper is ready and opens the Observer
 * screen on its newest day; any other site says who published it and opens it as a note.
 *
 * The row is keyed by the site's address, not its event id: a site is replaceable, and each
 * republish tags you again, so a new version replaces the row instead of stacking another.
 */
object SiteNotificationComposer {
    fun compose(
        account: Account,
        event: NamedSiteEvent,
    ): NotificationDraft? {
        val note = LocalCache.getNoteIfExists(event) ?: return null
        val author = LocalCache.getOrCreateUser(event.pubKey)
        val npub = NotificationRoutes.accountNpub(account)
        val key = event.addressTag()

        if (AssistantPaper.isPaper(event, account.observerSchedule)) {
            val uri = frontPageUri(AssistantPaper.newestDay(event), npub)
            return NotificationDraft(id = key, users = emptyList(), notes = listOf(note), isComplete = { true }) {
                NotificationMessage(
                    topic = NotificationTopic.ARTICLE,
                    id = key,
                    title = loadStringRes(Res.string.front_page_ready_title),
                    body = loadStringRes(Res.string.front_page_printed_by_assistant),
                    time = event.createdAt,
                    pictureUrl = author.profilePicture(),
                    uri = uri,
                )
            }
        }

        if (!account.isAcceptable(note)) return null
        val uri = NotificationRoutes.noteUri(note, npub)
        return NotificationDraft(
            id = key,
            users = listOf(author),
            notes = listOf(note),
            isComplete = { author.metadataOrNull()?.bestName() != null },
        ) {
            NotificationMessage(
                topic = NotificationTopic.ARTICLE,
                id = key,
                title = loadStringRes(Res.string.app_notification_site_message, author.toBestDisplayName()),
                body = event.title() ?: event.description() ?: event.identifier(),
                time = event.createdAt,
                pictureUrl = author.profilePicture(),
                uri = uri,
            )
        }
    }
}
