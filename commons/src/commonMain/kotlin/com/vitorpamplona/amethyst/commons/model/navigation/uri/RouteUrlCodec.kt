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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.UrlEncoder

/**
 * The address of a screen on the web: the part after `#/`, such as `p/npub1…`, `e/nevent1…`, `t/nostr`
 * or `messages`. It follows the `#` so any static host serves every address with the same page.
 *
 * Only places worth sharing have one. A route that carries what the user typed, a secret or an
 * action has none, so a link from a stranger opens a place to read and never starts something.
 */
object RouteUrlCodec {
    /** The address of [route], or null when it has none. Home's is empty. */
    fun encode(route: Route): String? =
        when (route) {
            is Route.Profile -> if (isKey(route.id)) "p/" + Hex.decode(route.id).toNpub() else null
            is Route.Note -> if (isKey(route.id)) "e/" + NEvent.create(route.id, author = null, kind = null, relay = null) else null
            is Route.EventRedirect -> if (route.isPrivate) null else redirect(route.id)?.let { "e/$it" }
            is Route.Hashtag -> "t/" + UrlEncoder.encode(route.hashtag)
            is Route.Nip -> "nip/" + UrlEncoder.encode(route.number)
            is Route.Discover -> "discover"
            is Route.Notification -> "notifications"
            is Route.Search -> "search"
            is Route.Video -> "media"
            is Route.Pictures -> "pictures"
            is Route.Shorts -> "shorts"
            else -> PLACES_BY_ROUTE[route]
        }

    /**
     * The screen at [address], with or without its leading `/` or `#/`; null when it names none. Also
     * reads a bare NIP-19 id (`#/npub1…`), as other Nostr sites write their links. An event given by
     * its id opens through [Route.EventRedirect], which finds the screen for its kind.
     */
    fun decode(address: String): Route? {
        val path = address.removePrefix("#").removePrefix("/").trimEnd('/')
        if (path.isEmpty()) return Route.Home
        val kind = path.substringBefore('/')
        val value = path.substringAfter('/', "")
        return when {
            value.contains('/') -> null
            value.isEmpty() -> PLACES[kind] ?: nip19(kind)
            kind == "p" || kind == "e" -> nip19(value)
            kind == "t" -> decoded(value)?.let { Route.Hashtag(it.lowercase()) }
            kind == "nip" -> decoded(value)?.takeIf(NIP_NUMBER::matches)?.let { Route.Nip(it) }
            else -> null
        }
    }

    /** An event still being looked for keeps the address it was opened by, or a reload would lose it. */
    private fun redirect(id: String): String? =
        if (isKey(id)) {
            NEvent.create(id, author = null, kind = null, relay = null)
        } else {
            Address.parse(id)?.let { NAddress.createOrNull(it.kind, it.pubKeyHex, it.dTag, relay = null) }
        }

    private fun nip19(id: String): Route? =
        when (val entity = Nip19Parser.uriToRoute(id)?.entity) {
            is NPub -> Route.Profile(entity.hex)
            is NProfile -> Route.Profile(entity.hex)
            is NNote -> Route.EventRedirect(entity.hex)
            is NEvent -> Route.EventRedirect(entity.hex)
            is NAddress -> Route.EventRedirect(entity.aTag())
            else -> null
        }

    private fun decoded(value: String): String? = runCatching { UrlEncoder.decode(value) }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun isKey(id: String) = Hex.isHex64(id)

    private val NIP_NUMBER = Regex("^[0-9A-Za-z]{2}$")

    private val PLACES: Map<String, Route> =
        mapOf(
            "home" to Route.Home,
            "messages" to Route.Message,
            "notifications" to Route.Notification(),
            "discover" to Route.Discover(),
            "search" to Route.Search(),
            "media" to Route.Video(),
            "pictures" to Route.Pictures(),
            "shorts" to Route.Shorts(),
            "communities" to Route.Communities,
            "polls" to Route.Polls,
            "articles" to Route.Articles,
            "highlights" to Route.Highlights,
            "calendars" to Route.Calendars,
            "products" to Route.Products,
            "my-shop" to Route.MyShop,
            "saved-products" to Route.SavedProducts,
            "my-orders" to Route.MyOrders,
            "bounties" to Route.Bounties(),
            "chats" to Route.PublicChats,
            "live" to Route.LiveStreams,
            "music" to Route.MusicTracks,
            "podcasts" to Route.Podcasts,
            "chess" to Route.Chess,
            "wallet" to Route.Wallet,
            "bookmarks" to Route.Bookmarks,
            "lists" to Route.Lists,
            "drafts" to Route.Drafts,
            "git" to Route.GitRepositories,
            "badges" to Route.Badges,
            "nips" to Route.Nips,
            "settings" to Route.AllSettings,
            "relays" to Route.EditRelays,
        )

    private val PLACES_BY_ROUTE: Map<Route, String> = PLACES.entries.associate { (address, route) -> route to address } + (Route.Home to "")
}
