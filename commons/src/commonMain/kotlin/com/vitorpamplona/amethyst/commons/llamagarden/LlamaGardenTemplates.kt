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
package com.vitorpamplona.amethyst.commons.llamagarden

import com.vitorpamplona.quartz.llamagarden.curation.LlamaGardenCuration
import com.vitorpamplona.quartz.llamagarden.modelRequest.ModelRequestEvent
import com.vitorpamplona.quartz.llamagarden.seederRequest.SeederRequestEvent
import com.vitorpamplona.quartz.llamagarden.torrent.ModelTorrentEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent

/**
 * The events [LlamaGardenActions] sends, unsigned. A torrent listing is [TorrentSubmissionForm.template].
 * All but the verdicts are mined to [LlamaGardenDefaults.POW_BITS] before they are signed.
 */
object LlamaGardenTemplates {
    /** Signals that [listing] has no seeders. */
    fun seederRequest(
        listing: EventHintBundle<ModelTorrentEvent>,
        me: HexKey,
    ): EventTemplate<SeederRequestEvent> = SeederRequestEvent.build(listing, me)

    /** Asks for [name] in the catalog. One open request per user: this replaces the last. */
    fun modelRequest(
        me: HexKey,
        name: String,
        links: List<String>,
        type: String,
        vramGb: Int?,
    ): EventTemplate<ModelRequestEvent> = ModelRequestEvent.build(me, name.trim(), links, type, vramGb)

    /** A curator's approval or rejection of [listing]. */
    fun verdict(
        listing: EventHintBundle<ModelTorrentEvent>,
        approve: Boolean,
    ): EventTemplate<LabelEvent> = if (approve) LlamaGardenCuration.buildApproval(listing) else LlamaGardenCuration.buildRejection(listing)
}

/** Whether llama.garden's viewer shows a listing. */
enum class LlamaGardenListingState {
    /** A curator wrote it. */
    CURATED,

    /** Someone else wrote it and a curator approved it. */
    APPROVED,

    /** A curator turned it down. */
    REJECTED,

    /** No curator has said anything yet. */
    PENDING,

    ;

    val inCatalog get() = this == CURATED || this == APPROVED

    companion object {
        /** The state of [listing] given the [labels] seen: only a curator's count, and the latest one stands. */
        fun of(
            listing: ModelTorrentEvent,
            labels: Collection<LabelEvent>,
        ): LlamaGardenListingState {
            val verdict =
                labels
                    .filter { LlamaGardenDefaults.isCurator(it.pubKey) && listing.id in it.labeledEvents() && LlamaGardenCuration.verdict(it) != null }
                    .maxByOrNull { it.createdAt }
                    ?.let(LlamaGardenCuration::verdict)
            return when {
                verdict == LlamaGardenCuration.Verdict.REJECT -> REJECTED
                LlamaGardenDefaults.isCurator(listing.pubKey) -> CURATED
                verdict == LlamaGardenCuration.Verdict.APPROVE -> APPROVED
                else -> PENDING
            }
        }
    }
}
