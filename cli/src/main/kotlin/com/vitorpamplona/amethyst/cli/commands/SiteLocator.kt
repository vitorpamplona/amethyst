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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.browser.NsiteTarget
import com.vitorpamplona.amethyst.commons.browser.NsiteTargetParseResult
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.amethyst.commons.service.upload.SiteBlobServers
import com.vitorpamplona.amethyst.commons.service.upload.isPublicBlossomServer
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent

/**
 * The site a SITE argument names, and where to look for it. An author ([pubKey], with [identifier] for a
 * named site), or one manifest by its [eventId]; [hints] are the relays the pointer itself carries.
 */
internal class SiteRef(
    val pubKey: HexKey?,
    val identifier: String?,
    val eventId: HexKey? = null,
    val hints: Set<NormalizedRelayUrl> = emptySet(),
    /** What the found manifest must be, when a NIP-19 pointer said so. */
    val target: NsiteTarget? = null,
)

/** Shared by the `nsite` and `napplet` verbs that read someone's manifest. */
internal object SiteLocator {
    /**
     * [input] as a site: an alias, npub, nprofile, hex or name@domain with [identifier] from `--d`; an
     * naddr, nevent or note of a manifest; or a gateway URL whose host starts with an npub. A `--d` that
     * disagrees with what the pointer names is `bad_args`.
     */
    suspend fun site(
        ctx: Context,
        input: String,
        identifier: String?,
    ): SiteRef {
        val target =
            when (val parsed = NsiteTarget.parseSite(input)) {
                is NsiteTargetParseResult.Parsed -> parsed.target
                NsiteTargetParseResult.Invalid -> throw BadArgs("'${input.take(80)}' names no NIP-5A site")
                NsiteTargetParseResult.NotNsite -> null
            }
        if (target == null) {
            if (NsiteTarget.isBase36SiteLabel(input)) throw BadArgs("named-site host labels are not read yet: give the site's naddr, or its author with --d")
            if (BlossomArgs.isUrl(input)) throw BadArgs("'${input.take(80)}' is not a gateway URL of a site (https://npub1….HOST)")
            return SiteRef(ctx.requireUserHex(input), identifier)
        }
        return when (val entity = target.entity) {
            is NPub -> {
                SiteRef(entity.hex, identifier)
            }

            is NProfile -> {
                SiteRef(entity.hex, identifier, hints = entity.relay.toSet())
            }

            is NAddress -> {
                val named = entity.dTag.ifEmpty { null }
                if (identifier != null && identifier != named) throw BadArgs("--d $identifier is not the site the naddr names" + (named?.let { " ($it)" } ?: " (the root site)"))
                SiteRef(entity.author, named, hints = entity.relay.toSet(), target = target)
            }

            is NEvent -> {
                if (identifier != null) throw BadArgs("--d does not go with an nevent, which names one manifest")
                SiteRef(entity.author, null, entity.hex, entity.relay.toSet(), target)
            }

            is NNote -> {
                if (identifier != null) throw BadArgs("--d does not go with a note, which names one manifest")
                SiteRef(null, null, entity.hex, target = target)
            }

            else -> {
                throw BadArgs("'${input.take(80)}' names no NIP-5A site")
            }
        }
    }

    /** [input] as an author, with the relays an nprofile names. */
    suspend fun author(
        ctx: Context,
        input: String,
    ): SiteRef {
        val entity = (NsiteTarget.parse(input) as? NsiteTargetParseResult.Parsed)?.target?.entity
        return SiteRef(ctx.requireUserHex(input), null, hints = (entity as? NProfile)?.relay?.toSet().orEmpty())
    }

    /**
     * Where to read [site]'s manifest: the relays the user [named] and no other, else the pointer's own,
     * the author's write relays (their kind:10002, looked up when it isn't stored here) and the
     * bootstrap set, which is all that used to be asked.
     */
    suspend fun relaysFor(
        ctx: Context,
        site: SiteRef,
        named: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Set<NormalizedRelayUrl> {
        if (named.isNotEmpty()) return named
        val seeds = ctx.bootstrapRelays()
        // A pointer is someone else's: like their relay list, it must not aim us at our own machine or LAN.
        val hints = site.hints.filterTo(LinkedHashSet()) { it.isDialableFromOthers() || it in seeds }
        val writes =
            when (val author = site.pubKey) {
                null -> {
                    emptySet()
                }

                ctx.identity.pubKeyHex -> {
                    ctx.outboxRelays()
                }

                else -> {
                    if (ctx.relaysOf(author) == null) {
                        val filter = Filter(authors = listOf(author), kinds = listOf(AdvertisedRelayListEvent.KIND), limit = 1)
                        ctx.drain((hints + seeds).associateWith { listOf(filter) }, timeoutMs)
                    }
                    ctx
                        .relaysOf(author)
                        ?.dialableWriteRelays()
                        ?.toSet()
                        .orEmpty()
                }
            }
        return hints + writes + seeds
    }

    /**
     * The servers to look for a site's blobs on: its manifest's [declared] ones, then the [author]'s
     * kind:10063 list and the [extra] ones of `--server`, asked for only when a blob is on none of the
     * first. nak publishes manifests that declare no server at all. Both lists are the author's: only
     * `--server` can name a server on this machine or its network.
     */
    fun serversFor(
        ctx: Context,
        author: HexKey,
        declared: List<String>,
        extra: List<String>,
        relays: Set<NormalizedRelayUrl>,
    ): SiteBlobServers =
        SiteBlobServers(usable(declared, extra)) {
            usable(ctx.blossomServersOf(author, relays), extra) + extra
        }

    /**
     * The servers of [listed] that may be asked. One off the public internet, or with a query in its url, is
     * left out with a warning, unless the user [named] it. `AMY_LOCAL_ONLY` allows only such servers, so then
     * none is left out; [anywhere] is a test seam.
     */
    fun usable(
        listed: List<String>,
        named: List<String>,
        anywhere: Boolean = LocalOnly.enabled,
    ): List<String> {
        val urls = listed.filter(BlossomArgs::isUrl).distinct()
        if (anywhere) return urls
        val (usable, refused) = urls.partition { it in named || isPublicBlossomServer(it) }
        if (refused.isNotEmpty()) {
            val shown = refused.take(MAX_WARNED).joinToString { it.take(80) } + if (refused.size > MAX_WARNED) ", …" else ""
            Output.warn("not asking servers off the public internet that the site names: $shown (--server URL does)")
        }
        return usable
    }

    private const val MAX_WARNED = 3
}
