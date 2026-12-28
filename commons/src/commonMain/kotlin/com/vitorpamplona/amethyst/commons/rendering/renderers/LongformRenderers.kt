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
package com.vitorpamplona.amethyst.commons.rendering.renderers

import com.vitorpamplona.amethyst.commons.rendering.EventRenderer
import com.vitorpamplona.amethyst.commons.rendering.RenderContext
import com.vitorpamplona.amethyst.commons.rendering.RenderSupport
import com.vitorpamplona.amethyst.commons.rendering.RenderedDetails
import com.vitorpamplona.amethyst.commons.rendering.RenderedEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiMergeRequestEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiRedirectEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent

/** kind:9802 — NIP-84 highlight. The body is the highlighted passage. */
object HighlightRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val highlight = event as? HighlightEvent ?: return RenderSupport.build(event, ctx)
        return RenderSupport.build(
            event,
            ctx,
            details =
                RenderedDetails.Highlight(
                    quote = highlight.quote(),
                    comment = highlight.comment(),
                    context = highlight.context(),
                    sourceUrl = highlight.inReference(),
                    sourceAddress = highlight.inPostAddress()?.toValue(),
                    sourceEvent = highlight.inPostVersion()?.eventId,
                    sourceAuthor = highlight.author(),
                ),
        )
    }
}

/** kind:30818 — NIP-54 wiki article. */
object WikiRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val article = event as? WikiArticleEvent ?: return RenderSupport.build(event, ctx)
        return RenderSupport.build(
            event,
            ctx,
            title = article.title(),
            summary = article.summary(),
            details =
                RenderedDetails.Wiki(
                    identifier = article.dTag(),
                    image = article.image(),
                    publishedAt = article.publishedAt(),
                    forkOf = article.forkFromAddress()?.toValue(),
                ),
        )
    }
}

/** kind:30819 — NIP-54 redirect from one slug to an article. */
object WikiRedirectRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val redirect = event as? WikiRedirectEvent ?: return RenderSupport.build(event, ctx)
        return RenderSupport.build(event, ctx, details = RenderedDetails.WikiRedirect(redirect.fromSlug(), redirect.target()?.toValue()))
    }
}

/** kind:818 — NIP-54 request to merge a fork into someone's article. */
object WikiMergeRequestRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val request = event as? WikiMergeRequestEvent ?: return RenderSupport.build(event, ctx)
        return RenderSupport.build(
            event,
            ctx,
            details = RenderedDetails.WikiMergeRequest(request.targetArticle()?.toValue(), request.destinationAuthor(), request.mergeSource(), request.baseVersion()),
        )
    }
}

/** kind:31234 — NIP-37 draft. The ciphertext is not a body: `amy draft show` reads it. */
object DraftRenderer : EventRenderer {
    override fun render(
        event: Event,
        ctx: RenderContext,
    ): RenderedEvent {
        val draft = event as? DraftWrapEvent ?: return RenderSupport.build(event, ctx)
        val kind =
            draft.tags
                .firstOrNull { it.size > 1 && it[0] == "k" }
                ?.get(1)
                ?.toIntOrNull()
        return RenderSupport.build(event, ctx, text = "", details = RenderedDetails.Draft(draft.dTag(), kind, draft.isDeleted()))
    }
}
